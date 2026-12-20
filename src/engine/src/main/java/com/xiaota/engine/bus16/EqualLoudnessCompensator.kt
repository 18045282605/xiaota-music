package com.xiaota.engine.bus16

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 7.3 音量相关等响补偿（跟随系统音量曲线）：
 *
 *  - 小音量温和补低频（宽缓 low shelf，默认 120 Hz）+ 高频空气感（宽缓 high shelf，默认 8 kHz）；
 *  - 大音量自动收敛到 0 dB（音量 ≥ kneeVolume 时逐位直通）；
 *  - 参数插值慢速平滑（默认 1500 ms 时间常数），避免泵动/呼吸感；
 *  - 不做固定 V 型轰头调音；不在 90/118/149 Hz 模态频点做窄带大增益；
 *  - 12 路输出共享同一条补偿曲线，音频线程零分配、无锁。
 */
class EqualLoudnessCompensator(private val sampleRate: Int = 48000) {
    private var enabled = true
    private var targetVolume = 1.0
    private var currentVolume = 1.0
    private var initialized = false

    private var lowShelfHz = 120.0
    private var lowShelfMaxDb = 2.5
    private var highShelfHz = 8000.0
    private var highShelfMaxDb = 1.5
    private var kneeVolume = 0.85
    private var smoothMs = 1500

    private val lowFilters = Array(CHANNELS) { ShelfBiquad() }
    private val highFilters = Array(CHANNELS) { ShelfBiquad() }
    private var bypassed = true

    @Volatile
    var lowGainDb: Double = 0.0
        private set

    @Volatile
    var highGainDb: Double = 0.0
        private set

    @Volatile
    var effectiveVolume: Double = 1.0
        private set

    fun applyConfig(cfg: EqualLoudnessConfig) {
        enabled = cfg.enabled
        lowShelfHz = cfg.lowShelfHz.coerceIn(20.0, 1000.0)
        lowShelfMaxDb = cfg.lowShelfMaxDb.coerceIn(0.0, 6.0)
        highShelfHz = cfg.highShelfHz.coerceIn(2000.0, 16000.0)
        highShelfMaxDb = cfg.highShelfMaxDb.coerceIn(0.0, 6.0)
        kneeVolume = cfg.kneeVolume.coerceIn(0.1, 1.0)
        smoothMs = cfg.smoothMs.coerceAtLeast(0)
        val v = cfg.volume.coerceIn(0.0, 1.0)
        targetVolume = v
        if (!initialized) {
            currentVolume = v
            initialized = true
        }
    }

    /** 跟随系统音量 0..1（控制线程/块边界调用）。 */
    fun setVolume(volume: Double) {
        targetVolume = volume.coerceIn(0.0, 1.0)
    }

    fun reset() {
        for (f in lowFilters) f.reset()
        for (f in highFilters) f.reset()
        currentVolume = targetVolume
        lowGainDb = 0.0
        highGainDb = 0.0
        effectiveVolume = currentVolume
        bypassed = true
    }

    /** 处理 12 路输出平面（前 frames 帧），原地写回。音频线程零分配。 */
    fun process(planes: Array<FloatArray>, channels: Int, frames: Int) {
        if (frames <= 0) return
        // 慢速平滑音量
        if (currentVolume != targetVolume) {
            if (smoothMs <= 0) {
                currentVolume = targetVolume
            } else {
                val tauSamples = smoothMs * sampleRate / 1000.0
                val alpha = 1.0 - exp(-frames / tauSamples)
                currentVolume += (targetVolume - currentVolume) * alpha
                if (abs(targetVolume - currentVolume) < 1e-4) currentVolume = targetVolume
            }
        }
        effectiveVolume = currentVolume
        if (!enabled) {
            lowGainDb = 0.0
            highGainDb = 0.0
            bypassed = true
            return
        }
        val boost = ((kneeVolume - currentVolume) / kneeVolume).coerceIn(0.0, 1.0)
        // 温和曲线：boost^1.5 让小/中音量过渡更自然
        val shaped = boost * sqrt(boost)
        val lowDb = lowShelfMaxDb * shaped
        val highDb = highShelfMaxDb * shaped
        lowGainDb = lowDb
        highGainDb = highDb
        if (lowDb < 1e-6 && highDb < 1e-6) {
            bypassed = true
            return
        }
        bypassed = false
        val fs = sampleRate.toDouble()
        val n = minOf(channels, CHANNELS)
        for (c in 0 until n) {
            lowFilters[c].setLowShelf(fs, lowShelfHz, Q_SHELF, lowDb)
            highFilters[c].setHighShelf(fs, highShelfHz, Q_SHELF, highDb)
        }
        for (c in 0 until n) {
            val plane = planes[c]
            val lf = lowFilters[c]
            val hf = highFilters[c]
            for (i in 0 until frames) {
                var x = plane[i]
                if (!x.isFinite()) x = 0f
                val y = hf.tick(lf.tick(x.toDouble()))
                plane[i] = y.toFloat()
            }
        }
    }

    private companion object {
        const val CHANNELS = 12
        const val Q_SHELF = 0.7071067811865476
    }

    /** RBJ 架式滤波器；增益变化时保留状态，避免切换瞬态。 */
    private class ShelfBiquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun reset() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }

        fun setLowShelf(fs: Double, f0: Double, q: Double, gainDb: Double) {
            val bigA = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * f0 / fs
            val cw = cos(w0)
            val sw = sin(w0)
            val alpha = sw / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(bigA) * alpha
            val a0 = (bigA + 1) + (bigA - 1) * cw + twoSqrtAAlpha
            b0 = bigA * ((bigA + 1) - (bigA - 1) * cw + twoSqrtAAlpha) / a0
            b1 = 2 * bigA * ((bigA - 1) - (bigA + 1) * cw) / a0
            b2 = bigA * ((bigA + 1) - (bigA - 1) * cw - twoSqrtAAlpha) / a0
            a1 = -2 * ((bigA - 1) + (bigA + 1) * cw) / a0
            a2 = ((bigA + 1) + (bigA - 1) * cw - twoSqrtAAlpha) / a0
        }

        fun setHighShelf(fs: Double, f0: Double, q: Double, gainDb: Double) {
            val bigA = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * f0 / fs
            val cw = cos(w0)
            val sw = sin(w0)
            val alpha = sw / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(bigA) * alpha
            val a0 = (bigA + 1) - (bigA - 1) * cw + twoSqrtAAlpha
            b0 = bigA * ((bigA + 1) + (bigA - 1) * cw + twoSqrtAAlpha) / a0
            b1 = -2 * bigA * ((bigA - 1) + (bigA + 1) * cw) / a0
            b2 = bigA * ((bigA + 1) + (bigA - 1) * cw - twoSqrtAAlpha) / a0
            a1 = 2 * ((bigA - 1) - (bigA + 1) * cw) / a0
            a2 = ((bigA + 1) - (bigA - 1) * cw - twoSqrtAAlpha) / a0
        }

        fun tick(input: Double): Double {
            val v = if (input.isFinite()) input else 0.0
            val y = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = denorm(x1); x1 = denorm(v)
            y2 = denorm(y1); y1 = denorm(y)
            return denorm(y)
        }

        private fun denorm(v: Double): Double = if (abs(v) < 1e-15) 0.0 else v
    }
}
