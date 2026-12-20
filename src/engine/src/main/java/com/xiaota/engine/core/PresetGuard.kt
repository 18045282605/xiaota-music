package com.xiaota.engine.core

import com.xiaota.engine.api.AutoEqCfg
import com.xiaota.engine.api.GuardCfg
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
import kotlin.math.abs

/**
 * 把 [CurveGuard] 的三道守卫接到 [TuningPreset] 的逐通道 PEQ 与 AutoEQ 独立层上（契约 §4）。
 *
 * 守卫按实际生效曲线判定：
 *  - 逐通道 PEQ 单独跑 `CurveGuard.report`（无 PEQ 的通道跳过）；
 *  - `autoEq` 启用且 `amount > 0` 时，按与实时链一致的 `amount` 缩放系数取有效 bands
 *    （`band.gainDb * amount`）跑守卫，并与各通道 PEQ 合成后再跑一次（覆盖两层叠加峰值）；
 *  - 可选 [baselineModalDb] 透传给 [CurveGuard]：`cap_modal = max(capModalDb, baseline + 0.5)`，
 *    未传时保持绝对 `capModalDb`（默认 7.0 dB）；
 *  - 超限时在曲线域回缩：`cap_modal` 单独违规时只减半保护点 ±0.35 oct 窗口内的正增益；
 *    `cap_curve`/`cap_side` 违规沿用原曲线域减半逻辑。最多 8 轮；仍不通过则按同样窗口规则清零，
 *    返回实际应用的预设与最终报告。
 *  - `autoEq.preampDb` / 全局 `preampDb` 是整体增益，不属于曲线守卫；`amount` 本身不被守卫改写。
 */
object PresetGuard {

    data class Result(
        val preset: TuningPreset,
        val report: GuardReport,
    )

    private const val MAX_SHRINK_STEPS = 8
    private val ZERO_MAIN = DoubleArray(10)

    fun enforce(preset: TuningPreset, baselineModalDb: Double? = null): Result {
        val caps = preset.guards
        val modalCap = CurveGuard.modalCapDb(caps, baselineModalDb)
        var candidate = preset
        var report = report(candidate, caps, baselineModalDb)
        if (report.ok) return Result(candidate, report)

        var step = 0
        while (!report.ok && step++ < MAX_SHRINK_STEPS) {
            val next = shrinkOnce(candidate, caps, modalCap, baselineModalDb)
            if (next == candidate) break
            candidate = next
            report = report(candidate, caps, baselineModalDb)
        }
        if (!report.ok) {
            val final = zeroViolations(candidate, caps, modalCap, baselineModalDb)
            report = report(final, caps, baselineModalDb)
            return Result(final, report)
        }
        return Result(candidate, report)
    }

    /** 按实时链同一口径计算 AutoEQ 有效曲线段（enabled、amount 夹 0..1、增益同乘 amount）。 */
    private fun autoEqEffectiveBands(eq: AutoEqCfg): List<PeqBand> {
        if (!eq.enabled || eq.bands.isEmpty()) return emptyList()
        val amount = if (eq.amount.isFinite()) eq.amount.coerceIn(0.0, 1.0) else 1.0
        if (amount <= 0.0) return emptyList()
        return eq.bands.map { band ->
            val gain = if (band.gainDb.isFinite()) band.gainDb * amount else 0.0
            if (gain == band.gainDb) band else band.copy(gainDb = gain)
        }
    }

    private fun reportAutoEq(preset: TuningPreset, caps: GuardCfg, baselineModalDb: Double?): GuardReport {
        val bands = autoEqEffectiveBands(preset.autoEq)
        if (bands.isEmpty()) return GuardReport(true, 0.0, 0.0, 0.0)
        return CurveGuard.report(ZERO_MAIN, bands, null, caps, baselineModalDb)
    }

    private fun report(preset: TuningPreset, caps: GuardCfg, baselineModalDb: Double?): GuardReport {
        var ok = true
        var maxPeak = -1e9
        var maxModal = -1e9
        var sideWorst = 0.0
        val hits = ArrayList<String>()
        val softHits = ArrayList<String>()

        fun merge(r: GuardReport, prefix: String) {
            if (!r.ok) ok = false
            if (r.maxPeakDb > maxPeak) maxPeak = r.maxPeakDb
            if (r.modalMaxDb > maxModal) maxModal = r.modalMaxDb
            if (r.sideWorstDb < sideWorst) sideWorst = r.sideWorstDb
            for (h in r.hits) hits.add(prefix + h)
            for (h in r.softHits) softHits.add(prefix + h)
        }

        val autoBands = autoEqEffectiveBands(preset.autoEq)
        if (autoBands.isNotEmpty()) {
            merge(CurveGuard.report(ZERO_MAIN, autoBands, null, caps, baselineModalDb), "autoEq:")
        }
        for (ch in preset.channels) {
            if (ch.peq.isEmpty()) continue
            val extra = if (autoBands.isEmpty()) ch.peq else ch.peq + autoBands
            merge(CurveGuard.report(ZERO_MAIN, extra, null, caps, baselineModalDb), "ch${ch.index}:")
        }
        if (maxPeak < -1e8) maxPeak = 0.0
        if (maxModal < -1e8) maxModal = 0.0
        return GuardReport(ok, maxPeak, maxModal, sideWorst, hits, softHits)
    }

    private fun shrinkOnce(
        candidate: TuningPreset,
        caps: GuardCfg,
        modalCap: Double,
        baselineModalDb: Double?,
    ): TuningPreset {
        val autoEqBefore = candidate.autoEq
        var autoEqAfter = autoEqBefore
        val eqReport = reportAutoEq(candidate, caps, baselineModalDb)
        if (!eqReport.ok) {
            autoEqAfter = shrinkAutoEq(autoEqBefore, eqReport, caps, modalCap)
        }
        val autoBands = autoEqEffectiveBands(autoEqAfter)
        var channelsChanged = false
        var firstFailReport: GuardReport? = null
        val newChannels = candidate.channels.map { ch ->
            if (ch.peq.isEmpty()) {
                ch
            } else {
                val extra = if (autoBands.isEmpty()) ch.peq else ch.peq + autoBands
                val chReport = CurveGuard.report(ZERO_MAIN, extra, null, caps, baselineModalDb)
                if (chReport.ok) {
                    ch
                } else {
                    if (firstFailReport == null) firstFailReport = chReport
                    val shrunk = shrinkBands(ch.peq, chReport, caps, modalCap)
                    if (shrunk != ch.peq) {
                        channelsChanged = true
                        ch.copy(peq = shrunk)
                    } else {
                        ch
                    }
                }
            }
        }
        var result = candidate.copy(autoEq = autoEqAfter, channels = newChannels)
        if (!channelsChanged && autoEqAfter == autoEqBefore) {
            // AutoEQ 单独未违规但合成曲线违规，且通道没有可削的保护窗内正增益时，尝试削 AutoEQ
            val fail = firstFailReport
            if (fail != null) {
                val shrunk = shrinkAutoEq(autoEqAfter, fail, caps, modalCap)
                if (shrunk != autoEqAfter) result = result.copy(autoEq = shrunk)
            }
        }
        return result
    }

    private fun zeroViolations(
        candidate: TuningPreset,
        caps: GuardCfg,
        modalCap: Double,
        baselineModalDb: Double?,
    ): TuningPreset {
        val eqReport = reportAutoEq(candidate, caps, baselineModalDb)
        val autoEqAfter = if (!eqReport.ok) {
            candidate.autoEq.copy(
                bands = zeroBands(candidate.autoEq.bands, eqReport, caps, modalCap),
            )
        } else {
            candidate.autoEq
        }
        val autoBands = autoEqEffectiveBands(autoEqAfter)
        val channels = candidate.channels.map { ch ->
            if (ch.peq.isEmpty()) {
                ch
            } else {
                val extra = if (autoBands.isEmpty()) ch.peq else ch.peq + autoBands
                val chReport = CurveGuard.report(ZERO_MAIN, extra, null, caps, baselineModalDb)
                if (chReport.ok) {
                    ch
                } else {
                    ch.copy(peq = zeroBands(ch.peq, chReport, caps, modalCap))
                }
            }
        }
        return candidate.copy(autoEq = autoEqAfter, channels = channels)
    }

    private fun isModalOnly(report: GuardReport, caps: GuardCfg, modalCap: Double): Boolean {
        val modal = report.modalMaxDb > modalCap + 1e-6
        val peak = report.maxPeakDb > caps.capCurveDb + 1e-6
        val side = report.hits.any { it.startsWith("side_neg") }
        return modal && !peak && !side
    }

    private fun shrinkBands(
        bands: List<PeqBand>,
        report: GuardReport,
        caps: GuardCfg,
        modalCap: Double,
    ): List<PeqBand> {
        if (bands.isEmpty()) return bands
        return if (isModalOnly(report, caps, modalCap)) {
            bands.map { band ->
                if (band.gainDb > 0.0 && band.gainDb.isFinite() &&
                    CurveGuard.isInModalProtectionWindow(band.fcHz)
                ) {
                    band.copy(gainDb = band.gainDb * 0.5)
                } else {
                    band
                }
            }
        } else {
            bands.map { band ->
                if (abs(band.gainDb) < 1e-12) band else band.copy(gainDb = band.gainDb * 0.5)
            }
        }
    }

    private fun zeroBands(
        bands: List<PeqBand>,
        report: GuardReport,
        caps: GuardCfg,
        modalCap: Double,
    ): List<PeqBand> {
        if (bands.isEmpty()) return bands
        return if (isModalOnly(report, caps, modalCap)) {
            bands.map { band ->
                if (band.gainDb > 0.0 && band.gainDb.isFinite() &&
                    CurveGuard.isInModalProtectionWindow(band.fcHz)
                ) {
                    band.copy(gainDb = 0.0)
                } else {
                    band
                }
            }
        } else {
            bands.map { band -> band.copy(gainDb = 0.0) }
        }
    }

    private fun shrinkAutoEq(eq: AutoEqCfg, report: GuardReport, caps: GuardCfg, modalCap: Double): AutoEqCfg {
        if (eq.bands.isEmpty()) return eq
        val shrunk = shrinkBands(eq.bands, report, caps, modalCap)
        return if (shrunk == eq.bands) eq else eq.copy(bands = shrunk)
    }
}
