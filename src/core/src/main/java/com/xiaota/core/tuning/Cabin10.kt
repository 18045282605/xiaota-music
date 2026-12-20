package com.xiaota.core.tuning

import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.PeqBand
import kotlin.math.abs

/**
 * 座舱 10 段主 EQ 网格：与 `EngineSpec.CABIN10_HZ` / 引擎 `CurveResponse.cabin10Bands` 同口径。
 * 0 = 低架 60 Hz，9 = 高架 14 kHz，其余 = 峰值 Q=1.414（引擎守卫按这条曲线算峰值/模态/侧段）。
 */
object Cabin10 {
    val HZ: List<Double> = EngineSpec.CABIN10_HZ.toList()
    const val BAND_COUNT: Int = 10
    const val MIN_GAIN_DB: Double = -12.0
    const val MAX_GAIN_DB: Double = 12.0

    fun typeLabel(index: Int): String = when (index) {
        0 -> "LS"
        BAND_COUNT - 1 -> "HS"
        else -> "PK"
    }

    fun qOf(index: Int): Double =
        if (index == 0 || index == BAND_COUNT - 1) EngineSpec.BUTTERWORTH_Q else EngineSpec.DEFAULT_PEAK_Q

    /** 紧凑频点标签：60 / 90 / 118 / 149 / 230 / 480 / 910 / 2k / 3.6k / 14k。 */
    fun freqLabel(hz: Double): String = when {
        hz >= 1000.0 -> {
            val k = hz / 1000.0
            if (abs(k - k.toInt()) < 0.05) "${k.toInt()}k" else "%.1fk".format(k)
        }

        else -> "%.0f".format(hz)
    }

    /** 补齐/裁剪到 10 段。 */
    fun normalized(gains: List<Double>): List<Double> = List(BAND_COUNT) { i -> gains.getOrElse(i) { 0.0 } }

    /** 10 段增益 → 示意图用的 PEQ 段（LS/PK/HS）。 */
    fun draftBands(gains: List<Double>): List<PeqBandDraft> = HZ.indices.map { i ->
        PeqBandDraft(
            id = i,
            type = when (typeLabel(i)) {
                "LS" -> PeqType.LS
                "HS" -> PeqType.HS
                else -> PeqType.PK
            },
            fcHz = HZ[i],
            gainDb = gains.getOrElse(i) { 0.0 },
            q = qOf(i),
        )
    }

    /** 10 段增益 → 引擎契约 PEQ 段。 */
    fun toPeqBands(gains: List<Double>): List<PeqBand> = HZ.indices.map { i ->
        PeqBand(
            type = typeLabel(i),
            fcHz = HZ[i],
            gainDb = gains.getOrElse(i) { 0.0 },
            q = qOf(i),
        )
    }

    /** 引擎契约 PEQ 段 → 10 段增益（只认 cabin10 网格频点，HP/LP 忽略）。 */
    fun fromPeqBands(bands: List<PeqBand>): List<Double> = HZ.indices.map { i ->
        bands.firstOrNull { band ->
            val type = band.type.uppercase()
            type != "HP" && type != "LP" && abs(band.fcHz - HZ[i]) < 0.5
        }?.gainDb ?: 0.0
    }
}
