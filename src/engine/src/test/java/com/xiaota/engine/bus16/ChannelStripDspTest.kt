package com.xiaota.engine.bus16

import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** 第 5 节 #4：DSP 测试（增益、极性、整数/分数延时、PEQ 频响、旁路、无相邻通道串扰）。 */
class ChannelStripDspTest {

    private val fs = 48000

    @Test
    fun gainPolarityAndBypass() {
        val p = ChannelStripDsp(fs)
        p.applyConfig(ChannelStripConfig(index = 0, gainDb = -6.020599913279624))
        val src = floatArrayOf(0.5f, -0.25f, 0.125f, 0f)
        p.processInPlace(src, 4)
        assertEquals(0.25f, src[0], 1e-6f)
        assertEquals(-0.125f, src[1], 1e-6f)
        assertEquals(0.0625f, src[2], 1e-6f)
        assertEquals(0f, src[3], 0f)

        val inv = ChannelStripDsp(fs)
        inv.applyConfig(ChannelStripConfig(index = 0, polarity = -1))
        val s2 = floatArrayOf(0.5f, -0.25f, 0.125f)
        inv.processInPlace(s2, 3)
        assertEquals(-0.5f, s2[0], 0f)
        assertEquals(0.25f, s2[1], 0f)
        assertEquals(-0.125f, s2[2], 0f)

        // 默认/旁路逐位直通
        val bypass = ChannelStripDsp(fs)
        bypass.applyConfig(
            ChannelStripConfig(
                index = 0, bypass = true, gainDb = 12.0, polarity = -1, delayMs = 5.0,
                peq = listOf(PeqBand("PK", 1000.0, 6.0)),
            ),
        )
        val s3 = FloatArray(16) { (it - 8) * 0.01f }
        val copy = s3.copyOf()
        bypass.processInPlace(s3, 16)
        for (i in s3.indices) assertEquals(copy[i], s3[i], 0f)
        assertTrue(bypass.isBypassed)
    }

    @Test
    fun integerDelayIsSampleExact() {
        val p = ChannelStripDsp(fs)
        p.applyConfig(ChannelStripConfig(index = 0, delayMs = 1.0)) // 48 samples
        val src = FloatArray(200)
        src[5] = 1.0f
        p.processInPlace(src, 200)
        for (i in 0 until 53) assertEquals("i=$i", 0f, src[i], 0f)
        assertEquals(1.0f, src[53], 0f)
        for (i in 54 until 200) assertEquals(0f, src[i], 0f)

        // delayBypass 时不延时
        val b = ChannelStripDsp(fs)
        b.applyConfig(ChannelStripConfig(index = 0, delayMs = 1.0, delayBypass = true))
        val s2 = FloatArray(100)
        s2[5] = 1.0f
        b.processInPlace(s2, 100)
        assertEquals(1.0f, s2[5], 0f)
        assertEquals(0f, s2[53], 0f)
    }

    @Test
    fun fractionalDelayMatchesIdealDelayedSine() {
        val delaySamples = 0.5
        val delayMs = delaySamples * 1000.0 / fs
        val p = ChannelStripDsp(fs)
        p.applyConfig(ChannelStripConfig(index = 0, delayMs = delayMs))
        val n = 4096
        val freq = 100.0
        val src = FloatArray(n) { i -> sin(2.0 * PI * freq * i / fs).toFloat() }
        val inputCopy = src.copyOf()
        p.processInPlace(src, n)
        var maxErr = 0.0
        // 跳过起始 16 个样本（延迟线填充）
        for (i in 16 until n) {
            val ideal = sin(2.0 * PI * freq * (i - delaySamples) / fs)
            val err = abs(src[i] - ideal)
            if (err > maxErr) maxErr = err
        }
        assertTrue("fractional delay maxErr=$maxErr", maxErr < 2e-3)
        // 能量不能明显衰减
        var inE = 0.0
        var outE = 0.0
        for (i in 16 until n) {
            inE += inputCopy[i] * inputCopy[i]
            outE += src[i] * src[i]
        }
        val ratio = sqrt(outE / inE)
        assertTrue("fractional delay gain=$ratio", ratio > 0.99 && ratio < 1.01)

        // 1.5 样本分数延时
        val p2 = ChannelStripDsp(fs)
        p2.applyConfig(ChannelStripConfig(index = 0, delayMs = 1.5 * 1000.0 / fs))
        val src2 = FloatArray(n) { i -> sin(2.0 * PI * freq * i / fs).toFloat() }
        p2.processInPlace(src2, n)
        var maxErr2 = 0.0
        for (i in 16 until n) {
            val ideal = sin(2.0 * PI * freq * (i - 1.5) / fs)
            val err = abs(src2[i] - ideal)
            if (err > maxErr2) maxErr2 = err
        }
        assertTrue("1.5-sample delay maxErr=$maxErr2", maxErr2 < 2e-3)
    }

    @Test
    fun peqFrequencyResponseMatchesBiquadAndBypassWorks() {
        fun measureGainDb(band: PeqBand?, freq: Double, bypass: Boolean = false): Double {
            val p = ChannelStripDsp(fs)
            p.applyConfig(
                ChannelStripConfig(
                    index = 0,
                    peq = if (band == null) emptyList() else listOf(band),
                    peqBypass = bypass,
                ),
            )
            val n = 48000
            val amp = 0.1
            val src = FloatArray(n) { i -> (amp * sin(2.0 * PI * freq * i / fs)).toFloat() }
            p.processInPlace(src, n)
            var sum = 0.0
            for (i in n - 4800 until n) sum += src[i] * src[i]
            val rms = sqrt(sum / 4800)
            return 20.0 * log10(rms / (amp / sqrt(2.0)))
        }

        val pk = PeqBand("PK", 1000.0, 6.0, 1.4142135623730951)
        val g1k = measureGainDb(pk, 1000.0)
        assertTrue("PK 1k gain=$g1k", abs(g1k - 6.0) < 0.15)
        val g100 = measureGainDb(pk, 100.0)
        assertTrue("PK 100Hz gain=$g100 should be near 0", abs(g100) < 0.6)
        // PEQ 旁路
        val gBypass = measureGainDb(pk, 1000.0, bypass = true)
        assertTrue("bypassed PEQ gain=$gBypass", abs(gBypass) < 0.05)

        // HP / LP 类型也走同一 biquad 级联
        val hp = PeqBand("HP", 200.0, 0.0, 0.7071067811865476)
        val gHpLow = measureGainDb(hp, 50.0)
        val gHpHigh = measureGainDb(hp, 2000.0)
        assertTrue("HP@50Hz=$gHpLow should attenuate", gHpLow < -10.0)
        assertTrue("HP@2kHz=$gHpHigh should pass", abs(gHpHigh) < 0.5)
    }

    @Test
    fun sixteenStripsAreIndependentWithNoAdjacentCrosstalk() {
        val channels = Bus16Config.defaultChannels().map { ch ->
            when (ch.index) {
                3 -> ch.copy(gainDb = -6.020599913279624, polarity = -1)
                9 -> ch.copy(peq = listOf(PeqBand("PK", 1000.0, 6.0, 1.4142135623730951)))
                else -> ch
            }
        }
        val cfg = Bus16Config.passthrough().copy(channels = channels)
        val pipeline = Bus16Pipeline(cfg)
        val block = AudioBlock16(256)
        for (b in 0 until 4) {
            for (i in 0 until 256) {
                val n = b * 256 + i
                for (c in 0 until 16) block.planes[c][i] = 0f
                block.planes[3][i] = (0.5 * sin(2.0 * PI * 440.0 * n / fs)).toFloat()
                block.planes[9][i] = (0.25 * sin(2.0 * PI * 1000.0 * n / fs)).toFloat()
            }
            block.setFrames(256)
            pipeline.processBus16Block(block)
        }
        val shorts = Bus16TestSupport.packetPayloadShorts(pipeline.drainPacketToArray()!!)
        // 未注入的通道必须全 0（无相邻通道串扰）
        var max3 = 0
        var max9 = 0
        for (f in 0 until 1024) {
            val base = f * 12
            for (c in 0 until 12) {
                if (c != 3 && c != 9) assertEquals("ch$c crosstalk at frame $f", 0, shorts[base + c].toInt())
            }
            // ch3: -6.02 dB + 反相；输入 0.5 → 输出峰值 0.25*32768 ≈ 8192
            if (f > 100) max3 = maxOf(max3, abs(shorts[base + 3].toInt()))
            // ch9: +6 dB PEQ 对 1k 正弦放大；输入 0.25 → 输出峰值约 0.5*32768
            if (f > 500) max9 = maxOf(max9, abs(shorts[base + 9].toInt()))
        }
        assertTrue("ch3 peak=$max3", max3 in 7800..8300)
        assertTrue("ch9 peak=$max9", max9 > 12000)
    }

    @Test
    fun stageOrderIsGainPolarityDelayThenPeq() {
        // 线性系统下顺序不影响稳态频响；这里验证延时后的 PEQ 状态是因果的且无相邻样本污染
        val p = ChannelStripDsp(fs)
        p.applyConfig(
            ChannelStripConfig(
                index = 0,
                gainDb = -6.020599913279624,
                polarity = -1,
                delayMs = 1.0,
                peq = listOf(PeqBand("PK", 1000.0, 3.0, 1.4142135623730951)),
            ),
        )
        val src = FloatArray(300)
        src[0] = 1.0f
        p.processInPlace(src, 300)
        // 前 48 样本延时线为空 → 输出为 0
        for (i in 0 until 48) assertEquals(0f, src[i], 0f)
        assertTrue("delayed+PEQ impulse should appear after 48 samples", abs(src[48]) > 0.1f)
    }
}
