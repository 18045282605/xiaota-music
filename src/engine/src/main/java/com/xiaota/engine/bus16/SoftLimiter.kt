package com.xiaota.engine.bus16

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.tanh

/**
 * 末级主增益 + 软限幅（峰值保护）：
 *
 *  - 主增益 0 dB 且未在斜坡中时跳过乘法，逐位直通；
 *  - 限幅拐点以下逐位直通；超过拐点按 tanh 软压缩并最终 clamp 到 ceiling，保证 |y| ≤ ceiling；
 *  - 默认 ceiling = -1 dBFS；配置关闭时旁路；
 *  - 主增益变化用 raised-cosine 平滑（默认 130 ms），启动/切歌/切预设无硬跳变；
 *  - 音频线程零分配、无锁。
 */
class SoftLimiter(private val sampleRate: Int = 48000) {
    private var enabled = true
    private var ceiling = 0.8912509381337456 // -1 dBFS
    private var knee = ceiling * 0.8
    private var masterRampSamples = 6240

    @Volatile
    private var targetGain = 1.0
    private var currentGain = 1.0
    private var rampStart = 1.0
    private var rampTarget = 1.0
    private var rampPos = 0
    private var rampTotal = 0

    @Volatile
    var limitedSamples: Long = 0L
        private set

    @Volatile
    var peakOut: Float = 0f
        private set

    fun applyConfig(cfg: LimiterConfig, masterGainDb: Double) {
        enabled = cfg.enabled
        val c = 10.0.pow(cfg.ceilingDb.coerceIn(-60.0, 0.0) / 20.0)
        ceiling = c
        val kr = cfg.kneeRatio.coerceIn(0.0, 1.0)
        knee = c * kr
        masterRampSamples = (cfg.masterRampMs.coerceAtLeast(0) * sampleRate / 1000)
        setMasterGainLinear(10.0.pow(masterGainDb / 20.0))
    }

    fun setMasterGainLinear(linear: Double) {
        val g = if (linear.isFinite()) linear.coerceAtLeast(0.0) else 1.0
        targetGain = g
    }

    fun reset() {
        currentGain = targetGain
        rampStart = currentGain
        rampTarget = currentGain
        rampPos = 0
        rampTotal = 0
        limitedSamples = 0L
        peakOut = 0f
    }

    /** 处理 12 条输出平面（前 frames 帧），原地写回。音频线程零分配。 */
    fun process(planes: Array<FloatArray>, channels: Int, frames: Int) {
        val target = targetGain
        if (target != rampTarget) {
            rampStart = currentGain
            rampTarget = target
            rampPos = 0
            rampTotal = masterRampSamples
            if (rampTotal <= 0) {
                currentGain = rampTarget
                rampStart = currentGain
            }
        }
        val gainActive = rampPos < rampTotal || currentGain != 1.0
        val limActive = enabled
        if (!gainActive && !limActive) return

        var peak = peakOut
        var limited = limitedSamples
        val ceil = ceiling.toFloat()
        val kn = knee.toFloat()
        val span = ceil - kn
        for (i in 0 until frames) {
            var g = currentGain
            if (rampPos < rampTotal) {
                rampPos++
                val p = rampPos.toDouble() / rampTotal
                g = rampStart + (rampTarget - rampStart) * (0.5 - 0.5 * cos(PI * p))
                currentGain = g
            } else if (currentGain != rampTarget) {
                currentGain = rampTarget
                g = currentGain
            }
            val gf = g.toFloat()
            for (c in 0 until channels) {
                val plane = planes[c]
                var x = plane[i]
                if (!x.isFinite()) x = 0f
                if (gainActive) x *= gf
                if (limActive) {
                    val ax = abs(x)
                    if (ax > kn) {
                        if (span > 1e-12f) {
                            val t = (ax - kn) / span
                            val compressed = kn + span * tanh(t.toDouble()).toFloat()
                            x = if (x < 0f) -compressed else compressed
                        } else {
                            x = if (x < 0f) -ceil else ceil
                        }
                        limited++
                    }
                    if (x > ceil) x = ceil
                    if (x < -ceil) x = -ceil
                }
                plane[i] = x
                val ax = abs(x)
                if (ax > peak) peak = ax
            }
        }
        peakOut = peak
        limitedSamples = limited
    }
}
