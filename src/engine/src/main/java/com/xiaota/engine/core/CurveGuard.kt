package com.xiaota.engine.core

import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.GuardCfg
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.PeqBand
import kotlin.math.abs
import kotlin.math.pow

/**
 * 曲线响应与三道守卫（移植自云屿 484 EqProfile.kt 的 CurveResponse / CurveGuard）。
 *
 * 守卫一律作用在“合成曲线上”（主 EQ + 附加参数段 + 补偿层），不只看单段：
 *  1) cap_curve：曲线峰 ≤ 8.0 dB（只收正）
 *  2) cap_side ：非模态段负偏差 ≤ 2.5 dB（软线 1.2 dB，只收负；点 230/480/910/2k/3.6k/14k）
 *  3) cap_modal：80–170 Hz 合成峰 ≤ 7.0 dB；可选改前基线时按 rel = max(7.0, 基线 + 0.5) 判定
 *
 * `cap_modal` 回缩只削 90.3/118.3/149.1 Hz 保护点 ±0.35 oct 窗口内的正增益，保护点外频段与负增益不动。
 * 求解器（主动集 + λ=0.3）在 tools/tuning-solver；这里提供 App 运行时守卫与回缩。
 */
object CurveResponse {
    /** 单段幅频响应（dB）。直接复用 [Biquad] 系数，避免与实时链公式漂移。 */
    fun bandGainDb(b: PeqBand, freq: Double, fs: Double = EngineSpec.SAMPLE_RATE.toDouble()): Double {
        val type = b.type.uppercase()
        if (type == "PK" || type == "LS" || type == "HS") {
            if (abs(b.gainDb) < 1e-9) return 0.0
        }
        val f = Biquad()
        f.set(type, fs, b.fcHz, b.gainDb, b.q)
        return f.responseDb(fs, freq)
    }

    fun profileGainDb(bands: List<PeqBand>, freq: Double, fs: Double = EngineSpec.SAMPLE_RATE.toDouble()): Double {
        var sum = 0.0
        for (b in bands) sum += bandGainDb(b, freq, fs)
        return sum
    }

    /** 座舱 10 段增益 → EqProfile 段（0=LS 60、9=HS 14k、其余 PK Q=1.414）。 */
    fun cabin10Bands(gains: DoubleArray): List<PeqBand> =
        EngineSpec.CABIN10_HZ.indices.map { i ->
            val f = EngineSpec.CABIN10_HZ[i]
            val g = gains.getOrElse(i) { 0.0 }
            when (i) {
                0 -> PeqBand("LS", f, g, Biquad.Q_BUTTERWORTH)
                EngineSpec.CABIN10_HZ.size - 1 -> PeqBand("HS", f, g, Biquad.Q_BUTTERWORTH)
                else -> PeqBand("PK", f, g, EngineSpec.DEFAULT_PEAK_Q)
            }
        }
}

object CurveGuard {
    const val MAX_PEAK_DB = 8.0
    const val MAX_SIDE_NEG_DB = 2.5
    const val SOFT_SIDE_NEG_DB = 1.2
    const val MAX_MODAL_DB = 7.0
    const val MODAL_REL_MARGIN_DB = 0.5
    const val MODAL_PROTECT_OCT = 0.35
    const val MODAL_LO_HZ = 80.0
    const val MODAL_HI_HZ = 170.0
    val MODALS: DoubleArray = EngineSpec.MODAL_HZ
    private val protectLo: DoubleArray = DoubleArray(MODALS.size) { MODALS[it] * 2.0.pow(-MODAL_PROTECT_OCT) }
    private val protectHi: DoubleArray = DoubleArray(MODALS.size) { MODALS[it] * 2.0.pow(MODAL_PROTECT_OCT) }

    /**
     * `cap_modal` 实际上限：未传基线（或非有限值）时保持绝对 `caps.capModalDb`（默认 7.0 dB）；
     * 传入改前基线时 `max(caps.capModalDb, baseline + 0.5)`。
     */
    fun modalCapDb(caps: GuardCfg = GuardCfg(), baselineModalDb: Double? = null): Double {
        val baseline = baselineModalDb?.takeIf { it.isFinite() } ?: return caps.capModalDb
        return maxOf(caps.capModalDb, baseline + MODAL_REL_MARGIN_DB)
    }

    /** 频点是否落在 90.3 / 118.3 / 149.1 Hz 任一保护点的 ±0.35 oct 窗口内。 */
    fun isInModalProtectionWindow(hz: Double): Boolean {
        if (!hz.isFinite()) return false
        for (i in MODALS.indices) {
            if (hz >= protectLo[i] - 1e-9 && hz <= protectHi[i] + 1e-9) return true
        }
        return false
    }

    private val probeHz = doubleArrayOf(
        20.0, 31.5, 40.0, 50.0, 60.0, 70.0, 80.0, 85.0, 90.3, 95.0, 105.0, 118.3, 130.0, 140.0, 149.1, 160.0, 170.0,
        200.0, 230.0, 300.0, 400.0, 480.0, 600.0, 800.0, 910.0, 1000.0, 1200.0, 1600.0, 2000.0, 2500.0, 3150.0,
        3600.0, 4500.0, 6000.0, 8000.0, 10000.0, 14000.0, 16000.0, 20000.0,
    )
    private val sideHz = doubleArrayOf(230.0, 480.0, 910.0, 2000.0, 3600.0, 14000.0)

    private fun combinedGain(
        main: DoubleArray,
        extra: List<PeqBand>,
        comp: DoubleArray?,
        hz: Double,
    ): Double {
        var v = CurveResponse.profileGainDb(CurveResponse.cabin10Bands(main), hz)
        if (extra.isNotEmpty()) v += CurveResponse.profileGainDb(extra, hz)
        if (comp != null && comp.size == EngineSpec.CABIN10_HZ.size) {
            v += CurveResponse.profileGainDb(CurveResponse.cabin10Bands(comp), hz)
        }
        return v
    }

    fun report(
        mainGains: DoubleArray,
        extra: List<PeqBand> = emptyList(),
        comp: DoubleArray? = null,
        caps: GuardCfg = GuardCfg(),
        baselineModalDb: Double? = null,
    ): GuardReport {
        val modalCap = modalCapDb(caps, baselineModalDb)
        var peak = -1e9
        var modalMax = -1e9
        var sideWorst = 0.0
        val hits = ArrayList<String>()
        val soft = ArrayList<String>()
        for (hz in probeHz) {
            val g = combinedGain(mainGains, extra, comp, hz)
            if (g > peak) peak = g
            if (hz in MODAL_LO_HZ..MODAL_HI_HZ && g > modalMax) modalMax = g
        }
        for (hz in sideHz) {
            val g = combinedGain(mainGains, extra, comp, hz)
            if (g < sideWorst) sideWorst = g
            if (g < -caps.capSideHardDb) hits.add("side_neg@${hz.toInt()}Hz=${"%.1f".format(g)}")
            else if (g < -caps.capSideSoftDb) soft.add("side_soft@${hz.toInt()}Hz=${"%.1f".format(g)}")
        }
        if (peak > caps.capCurveDb + 1e-6) hits.add("peak=${"%.2f".format(peak)}dB>${caps.capCurveDb}")
        if (modalMax > modalCap + 1e-6) hits.add("modal=${"%.2f".format(modalMax)}dB>${"%.2f".format(modalCap)}")
        return GuardReport(hits.isEmpty(), peak, modalMax, sideWorst, hits, soft)
    }

    /**
     * 对 10 段主增益做守卫：超限时按比例收正增益（抬谷不动），迭代到全部 ≤ 上限。
     * `cap_modal` 支持可选改前基线：`modalCap = max(caps.capModalDb, baseline + 0.5)`；未传基线保持绝对上限。
     * 模态超限只在 90.3 / 118.3 / 149.1 Hz ±0.35 oct 保护窗内削正增益；`cap_curve`/`cap_side` 逻辑不变。
     * 全 0 时原样返回（逐位直通）。
     */
    fun enforce(
        gains: DoubleArray,
        q: Double = EngineSpec.DEFAULT_PEAK_Q,
        caps: GuardCfg = GuardCfg(),
        baselineModalDb: Double? = null,
    ): DoubleArray {
        val out = gains.copyOf()
        if (out.all { abs(it) < 1e-12 }) return out
        val modalCap = modalCapDb(caps, baselineModalDb)
        var guard = 0
        while (guard++ < 8) {
            val rep = report(out, caps = caps, baselineModalDb = baselineModalDb)
            if (rep.ok) break
            if (rep.maxPeakDb > caps.capCurveDb) {
                val scale = (caps.capCurveDb / rep.maxPeakDb).coerceIn(0.3, 0.98)
                for (i in out.indices) if (out[i] > 0) out[i] *= scale
            }
            if (rep.modalMaxDb > modalCap + 1e-6) {
                val excess = rep.modalMaxDb - modalCap
                for (i in out.indices) {
                    if (out[i] > 0.0 && isInModalProtectionWindow(EngineSpec.CABIN10_HZ[i])) {
                        out[i] = (out[i] - excess).coerceAtLeast(0.0)
                    }
                }
            }
            for (idx in 4..9) {
                if (out[idx] < -caps.capSideHardDb) out[idx] = -caps.capSideHardDb
            }
        }
        return out
    }

    /** 供求解器/测试：合成响应在任意频点的 dB 值。 */
    fun combinedDb(mainGains: DoubleArray, hz: Double, extra: List<PeqBand> = emptyList()): Double =
        combinedGain(mainGains, extra, null, hz)
}

/** 随速/音量补偿的固定权重表（方案 §3.6，和云屿 484 AvtrTuning 同值，禁止插值）。 */
object CompensationWeights {
    val SPEED_WEIGHTS = doubleArrayOf(1.0, 0.6, 0.6, 0.6, 1.0, 0.80, 0.62, 0.50, 0.35, 0.0)
    val VOLUME_15 = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    val VOLUME_9 = doubleArrayOf(5.5, 4.5, 3.8, 3.2, 2.5, 1.2, 0.4, 0.0, -0.5, 0.0)
    val VOLUME_1 = doubleArrayOf(6.0, 5.9, 5.8, 5.7, 5.5, 3.5, 1.5, 0.5, -0.5, 0.0)
    val SPEED_LEVELS_DB = intArrayOf(0, 3, 6)

    /** 档位切换的迟滞：相邻档差 <0.5 dB 不切。 */
    const val HYSTERESIS_DB = 0.5

    /** 两层低频取 max（不相加）。 */
    fun combine(speedLevelDb: Int, volumeGains: DoubleArray, volumeEnabled: Boolean): DoubleArray =
        DoubleArray(EngineSpec.CABIN10_HZ.size) { i ->
            val s = speedLevelDb.toDouble() * SPEED_WEIGHTS[i]
            val v = if (volumeEnabled) volumeGains.getOrElse(i) { 0.0 } else 0.0
            maxOf(s, v)
        }

    /** 随速三档判定：中位掩蔽 (200–2000 Hz) <6 dB → 0；6–14 → 3；>14 → 6。 */
    fun speedLevelForMasking(maskingDb: Double): Int = when {
        maskingDb < 6.0 -> 0
        maskingDb <= 14.0 -> 3
        else -> 6
    }
}
