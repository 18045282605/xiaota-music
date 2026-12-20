package com.xiaota.engine.core

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * ITU-R BS.1770-4 响度与 4× 过采样真峰值（移植自云屿 484 LoudnessMeter.kt）。
 *
 * K 加权：De Man 设计（48 kHz 与 BS.1770-4 官方系数逐位一致；RBJ 近似在 1 kHz 偏低约 0.26 dB，已弃用）。
 * 400 ms 块 / 100 ms 步长，绝对门 -70 LUFS、相对门 -10 LUFS；LFE 权重 0。
 * 真峰值：逐通道 Catmull-Rom 4× 插值估计 inter-sample peak（不改音频数据）。
 */
class LoudnessMeter(
    private val maxChannels: Int = 12,
    private val weights: DoubleArray = DEFAULT_WEIGHTS_12,
) {
    companion object {
        /** 12ch：FL FR FC LFE(0) BL BR SL SR TFL TFR TBL TBR；侧/后按 1.41（近似 5.1 环绕 +1.5 dB）。 */
        val DEFAULT_WEIGHTS_12 = doubleArrayOf(1.0, 1.0, 1.0, 0.0, 1.41, 1.41, 1.41, 1.41, 1.0, 1.0, 1.0, 1.0)
        val STEREO_WEIGHTS = doubleArrayOf(1.0, 1.0)
        private const val STEP_MS = 100
        private const val HIST_BLOCKS = 300 // ~120 s 集成窗口，固定内存

        /** BS.1770-4 K 加权第一级（高架）：De Man 设计，48 kHz 下与标准表系数逐位一致。 */
        fun kShelf(fs: Double): DoubleArray {
            val f0 = 1681.974450955533
            val g = 3.999843853973347
            val q = 0.7071752369554196
            val k = kotlin.math.tan(Math.PI * f0 / fs)
            val vh = 10.0.pow(g / 20.0)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1.0 + k / q + k * k
            val b0 = (vh + vb * k / q + k * k) / a0
            val b1 = 2.0 * (k * k - vh) / a0
            val b2 = (vh - vb * k / q + k * k) / a0
            val a1 = 2.0 * (k * k - 1.0) / a0
            val a2 = (1.0 - k / q + k * k) / a0
            return doubleArrayOf(b0, b1, b2, a1, a2)
        }

        /** BS.1770-4 K 加权第二级（RLB 高通）。 */
        fun kHighPass(fs: Double): DoubleArray {
            val f0 = 38.13547087602444
            val q = 0.5003270373238773
            val k = kotlin.math.tan(Math.PI * f0 / fs)
            val a0 = 1.0 + k / q + k * k
            val a1 = 2.0 * (k * k - 1.0) / a0
            val a2 = (1.0 - k / q + k * k) / a0
            return doubleArrayOf(1.0, -2.0, 1.0, a1, a2)
        }
    }

    data class Reading(
        val lufsM: Double,
        val lufsS: Double,
        val lufsI: Double,
        val truePeakDb: Double,
        val samplePeakDb: Double = -120.0,
    )

    private var fs = 48000
    private var nCh = 2
    private var segSamples = 4800
    private var segCount = 0
    private var segEnergy = 0.0
    private val segRing = DoubleArray(4)
    private var segIdx = 0

    private val shelf = Array(maxChannels) { Biquad() }
    private val hp = Array(maxChannels) { Biquad() }
    private val hist = Array(maxChannels) { DoubleArray(3) }
    private val blockRing = DoubleArray(HIST_BLOCKS)
    private var blockCount = 0
    private var blockWrite = 0
    private var maxTp = 0.0
    private var tpResetCounter = 0

    var lufsM = -120.0
        private set
    var lufsS = -120.0
        private set
    var lufsI = -120.0
        private set
    var truePeakDb = -120.0
        private set
    var samplePeakDb = -120.0
        private set

    fun configure(fs: Int, channels: Int) {
        this.fs = fs
        this.nCh = channels.coerceIn(1, maxChannels)
        segSamples = (fs * STEP_MS / 1000).coerceAtLeast(1)
        for (c in 0 until maxChannels) {
            // BS.1770-4 官方口径（De Man 设计，48k 与标准表系数逐位一致；44.1k 同样适用）
            val shelfCoef = kShelf(fs.toDouble())
            val hpCoef = kHighPass(fs.toDouble())
            shelf[c].setCoefficients(shelfCoef[0], shelfCoef[1], shelfCoef[2], shelfCoef[3], shelfCoef[4])
            hp[c].setCoefficients(hpCoef[0], hpCoef[1], hpCoef[2], hpCoef[3], hpCoef[4])
            hist[c].fill(0.0)
        }
        reset()
    }

    fun reset() {
        segEnergy = 0.0; segCount = 0; segIdx = 0; blockCount = 0; blockWrite = 0
        segRing.fill(0.0); blockRing.fill(0.0)
        maxTp = 0.0; tpResetCounter = 0
        for (c in 0 until maxChannels) {
            shelf[c].reset(); hp[c].reset(); hist[c].fill(0.0)
        }
        lufsM = -120.0; lufsS = -120.0; lufsI = -120.0; truePeakDb = -120.0; samplePeakDb = -120.0
    }

    /** 每帧调用：frame 为交错 nCh 个样本（已乘前级/限幅/主音量后的最终输出）。 */
    fun push(frame: DoubleArray, offset: Int = 0) {
        var sumG = 0.0
        var sp = 0.0
        for (c in 0 until nCh) {
            val x = frame[offset + c].let { if (it.isFinite()) it else 0.0 }
            val ax = abs(x)
            if (ax > sp) sp = ax
            val y = hp[c].tick(shelf[c].tick(x))
            val w = weights.getOrElse(c) { 1.0 }
            sumG += w * y * y
            // Catmull-Rom 4× inter-sample peak（p1→p2 之间 t=0.25, 0.5, 0.75）
            val h = hist[c]
            val p0 = h[0]; val p1 = h[1]; val p2 = h[2]; val p3 = x
            val a = -0.5 * p0 + 1.5 * p1 - 1.5 * p2 + 0.5 * p3
            val b = p0 - 2.5 * p1 + 2.0 * p2 - 0.5 * p3
            val cc = -0.5 * p0 + 0.5 * p2
            var v = ((a * 0.25 + b) * 0.25 + cc) * 0.25 + p1
            var av = abs(v); if (av > maxTp) maxTp = av
            v = ((a * 0.5 + b) * 0.5 + cc) * 0.5 + p1
            av = abs(v); if (av > maxTp) maxTp = av
            v = ((a * 0.75 + b) * 0.75 + cc) * 0.75 + p1
            av = abs(v); if (av > maxTp) maxTp = av
            if (ax > maxTp) maxTp = ax
            h[0] = h[1]; h[1] = h[2]; h[2] = p3
        }
        if (sp > 0.0) samplePeakDb = maxOf(samplePeakDb, 20.0 * log10(sp.coerceAtLeast(1e-9)))
        segEnergy += sumG
        segCount++
        if (segCount >= segSamples) {
            segRing[segIdx % 4] = segEnergy
            segIdx++
            segEnergy = 0.0; segCount = 0
            if (segIdx >= 4) {
                // 每 100 ms 滑动一次 400 ms 块能量
                var e = 0.0
                for (k in 0 until 4) e += segRing[(segIdx - 1 - k) and 3]
                e /= (4.0 * segSamples)
                pushBlock(e)
            }
        }
        if (++tpResetCounter >= fs) {
            tpResetCounter = 0
            truePeakDb = if (maxTp > 1e-9) 20.0 * log10(maxTp) else -120.0
            maxTp = 0.0
            samplePeakDb = -120.0
        }
    }

    private fun blockLoudness(e: Double): Double = if (e > 1e-12) -0.691 + 10.0 * log10(e) else -120.0

    private fun pushBlock(e: Double) {
        val l = blockLoudness(e)
        if (l > -70.0) {
            blockRing[blockWrite % HIST_BLOCKS] = e
            blockWrite++
            if (blockCount < HIST_BLOCKS) blockCount++
        }
        lufsM = l
        val nS = minOf(blockCount, 30) // 短期 3 s = 最近 30 个 100 ms 步进
        if (nS > 0) {
            var sum = 0.0
            for (k in 0 until nS) sum += blockRing[(blockWrite - 1 - k + HIST_BLOCKS) % HIST_BLOCKS]
            lufsS = blockLoudness(sum / nS)
        }
        if (blockCount > 0) {
            var sumAll = 0.0
            for (k in 0 until blockCount) sumAll += blockRing[k]
            val meanAll = sumAll / blockCount
            val relGate = blockLoudness(meanAll) - 10.0
            var sumG = 0.0; var nG = 0
            for (k in 0 until blockCount) {
                val e2 = blockRing[k]
                if (blockLoudness(e2) > relGate) { sumG += e2; nG++ }
            }
            lufsI = if (nG > 0) blockLoudness(sumG / nG) else -120.0
        }
    }

    fun reading(): Reading = Reading(lufsM, lufsS, lufsI, truePeakDb, samplePeakDb)
}
