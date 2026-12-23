package com.xiaota.core.tuning

import com.xiaota.engine.api.AutoEqCfg
import com.xiaota.engine.api.TuningPreset
import kotlin.math.abs
import kotlin.math.roundToInt

/** 预设对比表的一行（preamp / AutoEQ / 通道 PEQ / limiter）。 */
data class PresetDiffRow(
    val field: String,
    val a: String,
    val b: String,
    val diff: String,
    val changed: Boolean,
)

/** A/B 曲线对比结果：同一频率网格上的 A/B 与差值（diff = B - A）。 */
data class CurveComparison(
    val labelA: String,
    val labelB: String,
    val frequenciesHz: List<Double>,
    val aDb: List<Double>,
    val bDb: List<Double>,
    val diffDb: List<Double>,
) {
    val maxAbsDiffDb: Double get() = diffDb.maxOfOrNull { abs(it) } ?: 0.0
    val meanAbsDiffDb: Double get() = if (diffDb.isEmpty()) 0.0 else diffDb.sumOf { abs(it) } / diffDb.size
}

object PresetCompare {
    /** 预设对比表：preamp / AutoEQ / 通道 PEQ / limiter 四项差异。 */
    fun rows(a: TuningPreset, b: TuningPreset): List<PresetDiffRow> {
        fun numericDiff(x: Double, y: Double): String {
            val d = y - x
            return if (abs(d) < 1e-9) "0 dB" else "%+.1f dB".format(d)
        }
        fun row(field: String, va: String, vb: String, diff: String) =
            PresetDiffRow(field, va, vb, diff, va != vb)
        return listOf(
            row("Preamp", formatDb(a.preampDb), formatDb(b.preampDb), numericDiff(a.preampDb, b.preampDb)),
            row("AutoEQ", autoEqSummary(a.autoEq), autoEqSummary(b.autoEq), if (a.autoEq == b.autoEq) "同" else "不同"),
            row("通道 PEQ", channelPeqSummary(a), channelPeqSummary(b), if (channelPeqSummary(a) == channelPeqSummary(b)) "同" else "不同"),
            row(
                "Limiter",
                "%.1f dBFS".format(a.limiter.thresholdDb),
                "%.1f dBFS".format(b.limiter.thresholdDb),
                numericDiff(a.limiter.thresholdDb, b.limiter.thresholdDb),
            ),
        )
    }

    private fun formatDb(v: Double): String = "%+.1f dB".format(v)

    private fun autoEqSummary(cfg: AutoEqCfg): String {
        if (!cfg.enabled) return "关"
        val amount = (cfg.amount * 100.0).roundToInt()
        val name = cfg.name.trim().ifEmpty { cfg.strategy.name.lowercase() }
        return "开 · $name · ${cfg.bands.size} 段 · preamp ${formatDb(cfg.preampDb)} · ${amount}%"
    }

    private fun channelPeqSummary(preset: TuningPreset): String {
        val activeChannels = preset.channels.count { it.peq.isNotEmpty() }
        val bands = preset.channels.sumOf { it.peq.size }
        val maxGain = preset.channels.flatMap { it.peq }.maxOfOrNull { abs(it.gainDb) } ?: 0.0
        return "${activeChannels}/12 路 · ${bands} 段 · 最大 %.1f dB".format(maxGain)
    }

    /**
     * 预设通道响应示意曲线：FL 通道 10 段/额外 PEQ（StubResponseModel）+ preamp；
     * 不含 AutoEQ 独立层与 limiter（仅用于 A/B 形状/差值对比，非实测）。
     */
    fun responseCurve(
        preset: TuningPreset,
        frequenciesHz: List<Double>,
        channelIndex: Int = 0,
    ): List<Double> {
        val draft = EnginePresets.draftOf(preset)
        val ch = draft.channels.firstOrNull { it.index == channelIndex } ?: draft.channels.first()
        return frequenciesHz.map { f ->
            StubResponseModel.magnitudeDb(ch, f) + preset.preampDb
        }
    }

    /** 把任意两条 `frequency,gainDb` 曲线重采样到公共对数网格并求差值（B - A）。 */
    fun compareCurves(
        labelA: String,
        pointsA: List<CurvePoint>,
        labelB: String,
        pointsB: List<CurvePoint>,
        gridFrequenciesHz: List<Double> = StubResponseModel.sampleFrequencies(64),
    ): CurveComparison {
        val a = gridFrequenciesHz.map { CurveCsv.interpolateDb(pointsA, it) }
        val b = gridFrequenciesHz.map { CurveCsv.interpolateDb(pointsB, it) }
        return CurveComparison(
            labelA = labelA,
            labelB = labelB,
            frequenciesHz = gridFrequenciesHz,
            aDb = a,
            bDb = b,
            diffDb = a.indices.map { b[it] - a[it] },
        )
    }

    fun comparePresets(
        a: TuningPreset,
        b: TuningPreset,
        gridFrequenciesHz: List<Double> = StubResponseModel.sampleFrequencies(64),
    ): CurveComparison {
        val av = responseCurve(a, gridFrequenciesHz)
        val bv = responseCurve(b, gridFrequenciesHz)
        return CurveComparison(
            labelA = a.meta.name.ifBlank { a.id },
            labelB = b.meta.name.ifBlank { b.id },
            frequenciesHz = gridFrequenciesHz,
            aDb = av,
            bDb = bv,
            diffDb = av.indices.map { bv[it] - av[it] },
        )
    }
}
