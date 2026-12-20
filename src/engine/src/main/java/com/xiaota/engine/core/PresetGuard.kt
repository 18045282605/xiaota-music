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
 *  - 超限时在曲线域把违规层 PEQ/AutoEQ 增益逐次减半回缩，直到通过守卫
 *    （最多 8 轮；仍不通过则清零违规层增益），返回实际应用的预设与最终报告。
 *  - `autoEq.preampDb` / 全局 `preampDb` 是整体增益，不属于曲线守卫；`amount` 本身不被守卫改写。
 */
object PresetGuard {

    data class Result(
        val preset: TuningPreset,
        val report: GuardReport,
    )

    private const val MAX_SHRINK_STEPS = 8
    private val ZERO_MAIN = DoubleArray(10)

    fun enforce(preset: TuningPreset): Result {
        val caps = preset.guards
        var candidate = preset
        var report = report(candidate, caps)
        if (report.ok) return Result(candidate, report)

        var step = 0
        while (!report.ok && step++ < MAX_SHRINK_STEPS) {
            val autoEqOk = reportAutoEq(candidate, caps).ok
            candidate = if (!autoEqOk) {
                candidate.copy(autoEq = halveAutoEq(candidate.autoEq))
            } else {
                candidate.copy(
                    channels = candidate.channels.map { ch ->
                        if (ch.peq.isEmpty()) ch else ch.copy(
                            peq = ch.peq.map { band ->
                                if (abs(band.gainDb) < 1e-12) band else band.copy(gainDb = band.gainDb * 0.5)
                            },
                        )
                    },
                )
            }
            report = report(candidate, caps)
        }
        if (!report.ok) {
            var final = candidate
            if (!reportAutoEq(final, caps).ok) {
                final = final.copy(autoEq = zeroAutoEq(final.autoEq))
            }
            final = final.copy(
                channels = final.channels.map { ch ->
                    if (ch.peq.isEmpty()) ch else ch.copy(
                        peq = ch.peq.map { band -> band.copy(gainDb = 0.0) },
                    )
                },
            )
            report = report(final, caps)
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

    private fun reportAutoEq(preset: TuningPreset, caps: GuardCfg): GuardReport {
        val bands = autoEqEffectiveBands(preset.autoEq)
        if (bands.isEmpty()) return GuardReport(true, 0.0, 0.0, 0.0)
        return CurveGuard.report(ZERO_MAIN, bands, null, caps)
    }

    private fun report(preset: TuningPreset, caps: GuardCfg): GuardReport {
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
            merge(CurveGuard.report(ZERO_MAIN, autoBands, null, caps), "autoEq:")
        }
        for (ch in preset.channels) {
            if (ch.peq.isEmpty()) continue
            val extra = if (autoBands.isEmpty()) ch.peq else ch.peq + autoBands
            merge(CurveGuard.report(ZERO_MAIN, extra, null, caps), "ch${ch.index}:")
        }
        if (maxPeak < -1e8) maxPeak = 0.0
        if (maxModal < -1e8) maxModal = 0.0
        return GuardReport(ok, maxPeak, maxModal, sideWorst, hits, softHits)
    }

    private fun halveAutoEq(eq: AutoEqCfg): AutoEqCfg {
        if (eq.bands.isEmpty()) return eq
        return eq.copy(
            bands = eq.bands.map { band ->
                if (abs(band.gainDb) < 1e-12) band else band.copy(gainDb = band.gainDb * 0.5)
            },
        )
    }

    private fun zeroAutoEq(eq: AutoEqCfg): AutoEqCfg {
        if (eq.bands.isEmpty()) return eq
        return eq.copy(bands = eq.bands.map { band -> band.copy(gainDb = 0.0) })
    }
}
