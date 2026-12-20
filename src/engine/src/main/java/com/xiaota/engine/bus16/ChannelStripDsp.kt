package com.xiaota.engine.bus16

import com.xiaota.engine.core.Biquad
import kotlin.math.floor
import kotlin.math.pow

/**
 * 单路通道条 DSP（16 路各自独立）：
 *
 *   输入 → 输入增益 → 极性 → 分数延时 → PEQ（biquad 级联）→ 输出
 *
 *  - 全部阶段可旁路；默认参数（0 dB / +1 / 0 ms / 无 PEQ）逐位直通。
 *  - 分数延时用 4 点 Lagrange（因果，仅用当前与过去样本），整数延时逐位精确。
 *  - 所有缓冲/滤波器在构造时预分配；[processInPlace] 音频线程零分配、无锁。
 *  - [applyConfig] 在控制线程/块边界调用，不分配。
 */
class ChannelStripDsp(
    private val sampleRate: Int = 48000,
    private val maxPeqBands: Int = 16,
    maxDelaySamples: Int = 4096,
) {
    private var active = false
    private var gainLin = 1.0f
    private var polarity = 1.0f
    private var delayInt = 0
    private var delayFrac = 0.0
    private var delayActive = false
    private val delayRing: FloatArray
    private val delayMask: Int
    private var delayWrite = 0
    private var peqActive = false
    private val peqCount: Int
    private val filters: Array<Biquad> = Array(maxPeqBands) { Biquad() }
    private val maxDelaySamples: Int

    init {
        require(sampleRate > 0) { "invalid sampleRate" }
        require(maxPeqBands >= 0) { "invalid maxPeqBands" }
        this.maxDelaySamples = maxDelaySamples.coerceAtLeast(0)
        var ringSize = 4
        while (ringSize < this.maxDelaySamples + 4) ringSize = ringSize shl 1
        delayRing = FloatArray(ringSize)
        delayMask = ringSize - 1
        peqCount = maxPeqBands
    }

    fun applyConfig(cfg: ChannelStripConfig) {
        if (cfg.bypass) {
            active = false
            peqActive = false
            delayActive = false
            gainLin = 1.0f
            polarity = 1.0f
            delayInt = 0
            delayFrac = 0.0
            for (i in 0 until peqCount) filters[i].setIdentity()
            return
        }
        gainLin = 10.0.pow(cfg.gainDb / 20.0).toFloat()
        polarity = if (cfg.polarity < 0) -1.0f else 1.0f
        val delaySamples = (cfg.delayMs * sampleRate / 1000.0).coerceAtLeast(0.0)
            .coerceAtMost(maxDelaySamples.toDouble())
        val dInt = floor(delaySamples).toInt()
        val dFrac = delaySamples - dInt
        delayActive = !cfg.delayBypass && delaySamples > 0.0
        delayInt = dInt
        delayFrac = dFrac

        peqActive = !cfg.peqBypass && cfg.peq.isNotEmpty()
        if (peqActive) {
            val n = minOf(cfg.peq.size, peqCount)
            for (i in 0 until n) {
                val b = cfg.peq[i]
                filters[i].set(b.type, sampleRate.toDouble(), b.fcHz, b.gainDb, b.q)
            }
            for (i in n until peqCount) filters[i].setIdentity()
        } else {
            for (i in 0 until peqCount) filters[i].setIdentity()
        }

        active = gainLin != 1.0f || polarity != 1.0f || delayActive || peqActive
    }

    fun reset() {
        delayRing.fill(0f)
        delayWrite = 0
        for (i in 0 until peqCount) filters[i].reset()
    }

    /** 处理整条平面（前 frames 帧），结果原地写回 [plane]。音频线程零分配。 */
    fun processInPlace(plane: FloatArray, frames: Int) {
        if (!active || frames <= 0) return
        val g = gainLin
        val pol = polarity
        val useDelay = delayActive
        val usePeq = peqActive
        val dInt = delayInt
        val dFrac = delayFrac
        val ring = delayRing
        val mask = delayMask
        var w = delayWrite

        if (!useDelay && !usePeq) {
            if (g == 1.0f && pol == 1.0f) return
            for (i in 0 until frames) {
                var x = plane[i]
                if (!x.isFinite()) x = 0f
                plane[i] = x * g * pol
            }
            return
        }

        for (i in 0 until frames) {
            var x = plane[i]
            if (!x.isFinite()) x = 0f
            x *= g
            if (pol < 0f) x = -x
            if (useDelay) {
                ring[w] = x
                val k = (w - dInt) and mask
                val y: Float = if (dFrac <= 0.0) {
                    ring[k]
                } else {
                    val t = -dFrac
                    val t1 = t + 1.0
                    val t2 = t + 2.0
                    val t3 = t + 3.0
                    val l0 = t1 * t2 * t3 / 6.0
                    val l1 = -t * t2 * t3 / 2.0
                    val l2 = t * t1 * t3 / 2.0
                    val l3 = -t * t1 * t2 / 6.0
                    val x0 = ring[k].toDouble()
                    val x1 = ring[(k - 1) and mask].toDouble()
                    val x2 = ring[(k - 2) and mask].toDouble()
                    val x3 = ring[(k - 3) and mask].toDouble()
                    (l0 * x0 + l1 * x1 + l2 * x2 + l3 * x3).toFloat()
                }
                w = (w + 1) and mask
                x = y
            }
            if (usePeq) {
                var v = x.toDouble()
                for (f in filters) {
                    if (f.isIdentity) continue
                    v = f.tick(v)
                }
                x = v.toFloat()
            }
            plane[i] = x
        }
        delayWrite = w
    }

    val isBypassed: Boolean get() = !active
}
