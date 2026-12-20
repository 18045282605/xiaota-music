package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.GuardCfg
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.TuningPreset
import kotlin.math.abs

/**
 * 把 [CurveGuard] 的三道守卫接到 [TuningPreset] 的逐通道 PEQ 上（契约 §4）。
 *
 * 12 通道预设每个通道都有自己的 PEQ 列表；这里按通道跑 `CurveGuard.report` 并合并成一份
 * [GuardReport]（曲线峰/模态峰取最大，侧段负偏差取最差），超限时在曲线域把 PEQ 增益逐次减半
 * 回缩，直到通过守卫（最多 8 轮；仍不通过则清零全部 PEQ 增益），返回实际应用的预设与最终报告。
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
        val rawReport = report(preset.channels, caps)
        if (rawReport.ok) return Result(preset, rawReport)

        var candidate = preset
        var report = rawReport
        var step = 0
        while (!report.ok && step++ < MAX_SHRINK_STEPS) {
            candidate = candidate.copy(
                channels = candidate.channels.map { ch ->
                    if (ch.peq.isEmpty()) ch else ch.copy(
                        peq = ch.peq.map { band ->
                            if (abs(band.gainDb) < 1e-12) band else band.copy(gainDb = band.gainDb * 0.5)
                        },
                    )
                },
            )
            report = report(candidate.channels, caps)
        }
        if (!report.ok) {
            candidate = candidate.copy(
                channels = candidate.channels.map { ch ->
                    if (ch.peq.isEmpty()) ch else ch.copy(
                        peq = ch.peq.map { band -> band.copy(gainDb = 0.0) },
                    )
                },
            )
            report = report(candidate.channels, caps)
        }
        return Result(candidate, report)
    }

    private fun report(channels: List<ChannelParams>, caps: GuardCfg): GuardReport {
        var ok = true
        var maxPeak = -1e9
        var maxModal = -1e9
        var sideWorst = 0.0
        val hits = ArrayList<String>()
        val softHits = ArrayList<String>()
        for (ch in channels) {
            if (ch.peq.isEmpty()) continue
            val r = CurveGuard.report(ZERO_MAIN, ch.peq, null, caps)
            if (!r.ok) ok = false
            if (r.maxPeakDb > maxPeak) maxPeak = r.maxPeakDb
            if (r.modalMaxDb > maxModal) maxModal = r.modalMaxDb
            if (r.sideWorstDb < sideWorst) sideWorst = r.sideWorstDb
            for (h in r.hits) hits.add("ch${ch.index}:$h")
            for (h in r.softHits) softHits.add("ch${ch.index}:$h")
        }
        if (maxPeak < -1e8) maxPeak = 0.0
        if (maxModal < -1e8) maxModal = 0.0
        return GuardReport(ok, maxPeak, maxModal, sideWorst, hits, softHits)
    }
}
