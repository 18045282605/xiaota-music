package com.xiaota.engine.core

import com.xiaota.engine.api.EngineSpec
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * 12 路联动主 limiter（末级安全限幅，零延迟峰值检测）：
 *
 *  - 所有通道取同一帧峰值联动（不拉偏声像）；
 *  - 瞬时峰值超过阈值（`thresholdDb`，dBFS）时立即下压到 `ceiling / peak`，保证输出样本峰值 ≤ 阈值；
 *  - 释放按 60 ms 一阶时间常数回升（496 链 5 ms 前瞻限幅的 60 ms release 口径；本实现为
 *    零延迟前馈，避免给 3DA 输出增加额外延迟/相位偏移）；
 *  - 音频线程零分配、无锁、无日志。
 */
class MasterLimiter(
    private val maxChannels: Int = EngineSpec.OUT_CHANNELS,
    private val sampleRate: Int = EngineSpec.SAMPLE_RATE,
) {
    var thresholdDb: Double = -1.0
        private set

    private var ceiling: Double = dbToLin(-1.0)
    private val releaseCoef: Double = exp(-1.0 / (sampleRate * RELEASE_S).coerceAtLeast(1.0))
    private var gain: Double = 1.0

    /** 当前增益（线性，1.0 = 未限幅），供诊断/测试读取。 */
    val currentGain: Double
        get() = gain

    fun configure(thresholdDb: Double) {
        val t = if (thresholdDb.isNaN() || thresholdDb.isInfinite()) {
            DEFAULT_THRESHOLD_DB
        } else {
            thresholdDb.coerceIn(MIN_THRESHOLD_DB, MAX_THRESHOLD_DB)
        }
        if (t != this.thresholdDb) {
            this.thresholdDb = t
            ceiling = dbToLin(t)
        }
    }

    fun reset() {
        gain = 1.0
    }

    /** 原地处理交错帧 `buf[base .. base+channels)`。 */
    fun process(buf: DoubleArray, base: Int, channels: Int) {
        val n = minOf(channels, maxChannels)
        var peak = 0.0
        for (c in 0 until n) {
            val v = buf[base + c]
            if (v.isFinite()) {
                val a = if (v < 0.0) -v else v
                if (a > peak) peak = a
            }
        }
        val target = if (peak > ceiling && peak > 0.0) ceiling / peak else 1.0
        if (target < gain) {
            gain = target
        } else {
            gain = target + (gain - target) * releaseCoef
        }
        if (!gain.isFinite()) gain = 1.0
        for (c in 0 until n) {
            val v = buf[base + c] * gain
            buf[base + c] = if (v.isFinite()) v else 0.0
        }
    }

    private companion object {
        const val DEFAULT_THRESHOLD_DB = -1.0
        const val MIN_THRESHOLD_DB = -60.0
        const val MAX_THRESHOLD_DB = 0.0
        const val RELEASE_S = 0.060
        fun dbToLin(db: Double): Double = 10.0.pow(db / 20.0)
    }
}
