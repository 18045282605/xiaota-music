package com.xiaota.core.tuning

import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.core.CurveGuard
import com.xiaota.engine.core.PresetGuard
import kotlin.math.abs

/** 守卫回缩明细：某通道某段从请求值被收正/清零到应用值。 */
data class GuardShrink(
    val channelIndex: Int,
    val channelName: String,
    val bandIndex: Int,
    val freqHz: Double,
    val requestedDb: Double,
    val appliedDb: Double,
)

/** 一次预下设防的结果：原始命中（哪条超标） + 回缩后实际应用值 + 回缩明细。 */
data class GuardUiInfo(
    val presetId: String,
    val presetName: String,
    val rawReport: GuardReport,
    val appliedReport: GuardReport,
    val appliedPreset: TuningPreset,
    val shrink: List<GuardShrink>,
    val clearedAll: Boolean,
) {
    val rawOk: Boolean get() = rawReport.ok

    /** 状态短标签：守卫通过 / 守卫回缩 N 段 / 守卫清零。 */
    val label: String get() = when {
        rawOk -> "守卫通过"
        clearedAll -> "守卫清零"
        else -> "守卫回缩 ${shrink.size} 段"
    }

    /** 某通道某段的实际下发值（按 cabin10 频点匹配）；未找到返回 null。 */
    fun appliedGain(channelIndex: Int, bandIndex: Int): Double? {
        val hz = Cabin10.HZ.getOrNull(bandIndex) ?: return null
        val ch = appliedPreset.channels.firstOrNull { it.index == channelIndex } ?: return null
        return ch.peq.firstOrNull { abs(it.fcHz - hz) < 0.5 }?.gainDb
    }
}

/**
 * 守卫回缩预览：直接复用引擎公开的 `PresetGuard.enforce` 与 `CurveGuard.report`（不改引擎、不重造守卫），
 * 额外把「原始请求命中」与「回缩后实际值」的差异列出来给工作台展示。
 */
object GuardPreview {

    fun guard(preset: TuningPreset): GuardUiInfo {
        val raw = rawReport(preset)
        val enforced = PresetGuard.enforce(preset)
        val applied = enforced.preset
        val shrink = ArrayList<GuardShrink>()
        preset.channels.forEach { requested ->
            val appliedCh = applied.channel(requested.index)
            requested.peq.forEachIndexed { idx, band ->
                val appliedGain = appliedCh.peq.getOrNull(idx)?.gainDb ?: 0.0
                if (abs(band.gainDb - appliedGain) > 1e-6) {
                    val bandIndex = Cabin10.HZ.indexOfFirst { abs(it - band.fcHz) < 0.5 }
                    shrink += GuardShrink(
                        channelIndex = requested.index,
                        channelName = EngineSpec.CHANNEL_NAMES.getOrElse(requested.index) { "CH${requested.index}" },
                        bandIndex = bandIndex,
                        freqHz = band.fcHz,
                        requestedDb = band.gainDb,
                        appliedDb = appliedGain,
                    )
                }
            }
        }
        val nonZeroChannels = applied.channels.filter { ch -> ch.peq.any { abs(it.gainDb) > 1e-9 } }
        val clearedAll = !raw.ok && nonZeroChannels.isEmpty()
        return GuardUiInfo(
            presetId = preset.id,
            presetName = preset.meta.name,
            rawReport = raw,
            appliedReport = enforced.report,
            appliedPreset = applied,
            shrink = shrink,
            clearedAll = clearedAll,
        )
    }

    /** 与引擎 PresetGuard 内部 raw report 同口径：逐通道跑 CurveGuard 后合并最大值/最差值。 */
    private fun rawReport(preset: TuningPreset): GuardReport {
        var ok = true
        var maxPeak = -1e9
        var maxModal = -1e9
        var sideWorst = 0.0
        val hits = ArrayList<String>()
        val softHits = ArrayList<String>()
        val zeroMain = DoubleArray(EngineSpec.CABIN10_HZ.size)
        for (ch in preset.channels) {
            if (ch.peq.isEmpty()) continue
            val r = CurveGuard.report(zeroMain, ch.peq, null, preset.guards)
            if (!r.ok) ok = false
            if (r.maxPeakDb > maxPeak) maxPeak = r.maxPeakDb
            if (r.modalMaxDb > maxModal) maxModal = r.modalMaxDb
            if (r.sideWorstDb < sideWorst) sideWorst = r.sideWorstDb
            r.hits.forEach { hits += "ch${ch.index}:$it" }
            r.softHits.forEach { softHits += "ch${ch.index}:$it" }
        }
        if (maxPeak < -1e8) maxPeak = 0.0
        if (maxModal < -1e8) maxModal = 0.0
        return GuardReport(
            ok = ok,
            maxPeakDb = maxPeak,
            modalMaxDb = maxModal,
            sideWorstDb = sideWorst,
            hits = hits,
            softHits = softHits,
        )
    }
}
