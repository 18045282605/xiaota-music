package com.xiaota.engine.core

import com.xiaota.engine.api.AutoEqCfg
import com.xiaota.engine.api.AutoEqStrategy
import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.CrossoverCfg
import com.xiaota.engine.api.LimiterCfg
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.api.UpmixCfg
import com.xiaota.engine.api.VocalRiderCfg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class ThreeDaDspTest {

    private val upmixSafeHeight = UpmixCfg(mode = "safe", widthDb = 0.0, heightMode = "decorrelated")
    private val upmixSafeNoHeight = UpmixCfg(mode = "safe", widthDb = 0.0, heightMode = "off")
    private val noCrossover = CrossoverCfg(type = "none")

    private fun preset(
        upmix: UpmixCfg = UpmixCfg(),
        crossover: CrossoverCfg = CrossoverCfg(),
        limiter: LimiterCfg = LimiterCfg(),
        preampDb: Double = 0.0,
        autoEq: AutoEqCfg = AutoEqCfg(),
        vocalRider: VocalRiderCfg = VocalRiderCfg(),
        channels: List<ChannelParams> = TuningPreset.defaultChannels(),
    ): TuningPreset = TuningPreset(
        id = "test",
        channels = channels,
        upmix = upmix,
        crossover = crossover,
        limiter = limiter,
        preampDb = preampDb,
        autoEq = autoEq,
        vocalRider = vocalRider,
    )

    private fun pcm16(frames: Int, gen: (Int, Int) -> Double): ByteBuffer {
        val bb = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            for (ch in 0 until 2) {
                val v = (gen(i, ch) * 32767.0).roundToInt().coerceIn(-32768, 32767)
                bb.putShort(v.toShort())
            }
        }
        bb.flip()
        return bb
    }

    private fun render(
        p: TuningPreset,
        frames: Int,
        gen: (Int, Int) -> Double,
    ): Array<DoubleArray> {
        val pipe = ThreeDaRenderPipeline(48000)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        pipe.setPreset(p)
        val input = pcm16(frames, gen)
        val out = Array(12) { DoubleArray(frames) }
        var pos = 0
        while (input.hasRemaining()) {
            val n = pipe.processNext(input)
            if (n <= 0) break
            for (i in 0 until n) {
                if (pos + i < frames) {
                    for (c in 0 until 12) out[c][pos + i] = pipe.outFrames[i * 12 + c]
                }
            }
            pos += n
        }
        while (true) {
            val n = pipe.drainTail()
            if (n <= 0) break
            for (i in 0 until n) {
                if (pos + i < frames) {
                    for (c in 0 until 12) out[c][pos + i] = pipe.outFrames[i * 12 + c]
                }
            }
            pos += n
        }
        assertEquals("rendered frames", frames, pos)
        return out
    }

    private fun rms(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from).coerceAtLeast(1))
    }

    private fun tone(hz: Double, l: Double = 0.05, r: Double = 0.02): (Int, Int) -> Double = { i, ch ->
        val t = 2.0 * PI * hz * i / 48000.0
        if (ch == 0) l * sin(t) else r * sin(t)
    }

    private fun flatChannels(): MutableList<ChannelParams> = TuningPreset.defaultChannels().toMutableList()

    @Test
    fun perChannelGainPolarityMuteApplyToAllTwelveChannels() {
        val frames = 512
        val signal = tone(3000.0)
        val base = preset(upmix = upmixSafeHeight, crossover = noCrossover)
        val baseline = render(base, frames, signal)
        for (c in 0 until 12) {
            assertTrue("channel $c should carry signal in baseline", rms(baseline[c]) > 1e-4)
        }
        val ratio = -10.0.pow(-6.0206 / 20.0)
        for (c in 0 until 12) {
            val channels = flatChannels()
            channels[c] = channels[c].copy(gainDb = -6.0206, polarity = -1)
            val out = render(preset(upmix = upmixSafeHeight, crossover = noCrossover, channels = channels), frames, signal)
            for (i in 0 until frames) {
                assertEquals("gain/polarity ch$c frame$i", baseline[c][i] * ratio, out[c][i], 1e-6)
            }

            val mutedChannels = flatChannels()
            mutedChannels[c] = mutedChannels[c].copy(mute = true)
            val muted = render(preset(upmix = upmixSafeHeight, crossover = noCrossover, channels = mutedChannels), frames, signal)
            for (i in 0 until frames) {
                assertEquals("mute ch$c frame$i", 0.0, muted[c][i], 0.0)
            }
        }
    }

    @Test
    fun perChannelDelayAppliesToAllTwelveChannels() {
        val frames = 512
        val signal = tone(3000.0)
        val base = preset(upmix = upmixSafeHeight, crossover = noCrossover)
        val baseline = render(base, frames, signal)
        val delaySamples = 48 // 1.0 ms @ 48 kHz
        for (c in 0 until 12) {
            val channels = flatChannels()
            channels[c] = channels[c].copy(delayMs = 1.0)
            val out = render(preset(upmix = upmixSafeHeight, crossover = noCrossover, channels = channels), frames, signal)
            for (i in 0 until delaySamples) {
                assertEquals("delay ch$c frame$i", 0.0, out[c][i], 0.0)
            }
            for (i in delaySamples until frames) {
                assertEquals("delay ch$c frame$i", baseline[c][i - delaySamples], out[c][i], 1e-9)
            }
        }
    }

    @Test
    fun perChannelPeqAppliesToAllTwelveChannels() {
        val frames = 1200
        val signal = tone(3000.0)
        val base = preset(upmix = upmixSafeHeight, crossover = noCrossover)
        val baseline = render(base, frames, signal)
        val expected = 10.0.pow(6.0 / 20.0)
        for (c in 0 until 12) {
            val channels = flatChannels()
            channels[c] = channels[c].copy(
                peq = listOf(PeqBand("PK", 3000.0, 6.0, 1.4142135623730951)),
            )
            val out = render(preset(upmix = upmixSafeHeight, crossover = noCrossover, channels = channels), frames, signal)
            val ratio = rms(out[c], 600, 1200) / rms(baseline[c], 600, 1200)
            assertTrue("ch$c peq ratio=$ratio", abs(ratio - expected) < 0.08)
        }
    }

    @Test
    fun upmixSafeMapsStereoToTwelveChannelsAndRespectsWidthAndHeightMode() {
        val frames = 64
        val constant = { _: Int, ch: Int -> if (ch == 0) 0.1 else 0.05 }
        val out = render(preset(upmix = upmixSafeNoHeight, crossover = noCrossover), frames, constant)
        val fl = 0.100006
        val fr = 0.049988
        val mono = 0.5 * (fl + fr)
        val lp = 0.75 * fl - 0.25 * fr
        val rp = 0.75 * fr - 0.25 * fl
        val sl = 0.5 * (lp - 0.8 * rp)
        val sr = 0.5 * (rp - 0.8 * lp)
        val fc = 0.75 * mono
        for (i in 0 until frames) {
            assertEquals("FL", fl, out[0][i], 1e-3)
            assertEquals("FR", fr, out[1][i], 1e-3)
            assertEquals("FC", fc, out[2][i], 1e-3)
            assertEquals("LFE", mono, out[3][i], 1e-3)
            assertEquals("BL", sl, out[4][i], 1e-3)
            assertEquals("BR", sr, out[5][i], 1e-3)
            assertEquals("SL", sl, out[6][i], 1e-3)
            assertEquals("SR", sr, out[7][i], 1e-3)
            for (c in 8 until 12) assertEquals("height ch$c", 0.0, out[c][i], 0.0)
        }

        // 宽度 +3 dB 只改变 FL/FR 的 side 分量，M 保持不变
        val wide = render(
            preset(upmix = UpmixCfg("safe", widthDb = 3.0, heightMode = "off"), crossover = noCrossover),
            frames,
            constant,
        )
        val widthLin = 10.0.pow(3.0 / 20.0)
        val side = 0.5 * (fl - fr)
        val flWide = mono + side * widthLin
        val frWide = mono - side * widthLin
        assertEquals(flWide, wide[0][frames - 1], 1e-3)
        assertEquals(frWide, wide[1][frames - 1], 1e-3)
        assertEquals(mono, wide[3][frames - 1], 1e-3)

        // 高度层默认 off 静音；decorrelated 时 3 kHz 进入 2–6 kHz 频带
        val toneSignal = tone(3000.0)
        val heightsOff = render(preset(upmix = upmixSafeNoHeight, crossover = noCrossover), 512, toneSignal)
        val heightsOn = render(preset(upmix = upmixSafeHeight, crossover = noCrossover), 512, toneSignal)
        for (c in 8 until 12) {
            assertEquals(0.0, rms(heightsOff[c]), 0.0)
            assertTrue("height ch$c rms=${rms(heightsOn[c])}", rms(heightsOn[c]) > 1e-4)
        }
    }

    @Test
    fun lr24CrossoverSplitsBassToLfeAndHighsToMainChannels() {
        val frames = 4800
        val p = preset(
            upmix = upmixSafeNoHeight,
            crossover = CrossoverCfg(type = "LR24", hpHz = 200.0, lpHz = 120.0, lfeLpHz = 120.0),
        )
        val low = render(p, frames) { i, _ -> 0.1 * sin(2.0 * PI * 60.0 * i / 48000.0) }
        val high = render(p, frames) { i, _ -> 0.1 * sin(2.0 * PI * 6000.0 * i / 48000.0) }

        val lfeLow = rms(low[3], 2400, 4800)
        val flLow = rms(low[0], 2400, 4800)
        val lfeHigh = rms(high[3], 2400, 4800)
        val flHigh = rms(high[0], 2400, 4800)
        assertTrue("lfeLow=$lfeLow flLow=$flLow", lfeLow > 0.05 && flLow < lfeLow * 0.2)
        assertTrue("flHigh=$flHigh lfeHigh=$lfeHigh", flHigh > 0.05 && lfeHigh < flHigh * 0.05)
    }

    @Test
    fun masterLimiterCapsAndLinksAllChannelsAtPresetThreshold() {
        val ceiling6 = 10.0.pow(-6.0 / 20.0)
        val out = render(preset(limiter = LimiterCfg(thresholdDb = -6.0)), 64) { _, ch ->
            if (ch == 0) 0.9 else 0.1
        }
        for (i in 0 until 64) {
            assertEquals("FL limited", ceiling6, out[0][i], 1e-4)
            assertEquals("FR linked", 0.1 * ceiling6 / 0.9, out[1][i], 1e-4)
            for (c in 2 until 12) assertEquals(0.0, out[c][i], 0.0)
        }

        val linkedPreset = preset(
            upmix = upmixSafeHeight,
            crossover = noCrossover,
            limiter = LimiterCfg(thresholdDb = -6.0),
        )
        val frames = 1024
        val linked = render(linkedPreset, frames) { i, ch ->
            val t = 2.0 * PI * 3000.0 * i / 48000.0
            if (ch == 0) 0.9 * sin(t) else 0.6 * sin(t + 0.3)
        }
        for (c in 0 until 12) {
            for (i in 0 until frames) {
                assertTrue("ch$c frame$i=${linked[c][i]}", abs(linked[c][i]) <= ceiling6 + 1e-6)
            }
        }
        assertTrue(linked[0].maxOf { abs(it) } > ceiling6 * 0.95)

        // 默认阈值 -1.0 dBFS
        val defaultOut = render(TuningPreset.default(), 16) { _, _ -> 1.0 }
        val ceiling1 = 10.0.pow(-1.0 / 20.0)
        assertEquals(ceiling1, defaultOut[0][0], 1e-4)
        assertEquals(ceiling1, defaultOut[1][0], 1e-4)
    }

    @Test
    fun preampAndAutoEqIndependentLayer() {
        val frames = 1200
        val signal = tone(1000.0, 0.1, 0.05)
        val flat = render(preset(), frames, signal)

        val pre = render(preset(preampDb = -6.0206), frames, signal)
        for (i in 0 until frames) {
            assertEquals("preamp FL", flat[0][i] * 0.5, pre[0][i], 1e-6)
            assertEquals("preamp FR", flat[1][i] * 0.5, pre[1][i], 1e-6)
        }

        val band = PeqBand("PK", 1000.0, 6.0, 1.4142135623730951)
        val eqDisabled = render(
            preset(autoEq = AutoEqCfg(enabled = false, bands = listOf(band), amount = 1.0)),
            frames,
            signal,
        )
        for (c in 0 until 12) for (i in 0 until frames) {
            assertEquals("autoEq disabled ch$c frame$i", flat[c][i], eqDisabled[c][i], 1e-12)
        }

        val eqOn = render(
            preset(autoEq = AutoEqCfg(enabled = true, bands = listOf(band), preampDb = 0.0, amount = 1.0)),
            frames,
            signal,
        )
        val ratio = rms(eqOn[0], 600, 1200) / rms(flat[0], 600, 1200)
        assertTrue("autoEq ratio=$ratio", abs(ratio - 10.0.pow(6.0 / 20.0)) < 0.08)

        val eqZero = render(
            preset(autoEq = AutoEqCfg(enabled = true, bands = listOf(band), preampDb = -1.5, amount = 0.0)),
            frames,
            signal,
        )
        for (c in 0 until 12) for (i in 0 until frames) {
            assertEquals("autoEq amount=0 ch$c frame$i", flat[c][i], eqZero[c][i], 1e-12)
        }

        val eqPre = render(
            preset(autoEq = AutoEqCfg(enabled = true, bands = listOf(band), preampDb = -6.0206, amount = 1.0)),
            frames,
            signal,
        )
        for (i in 0 until frames) {
            assertEquals("autoEq preamp FL", eqOn[0][i] * 0.5, eqPre[0][i], 1e-6)
        }

        // preampDb 与 bands 同一 amount 缩放系数：amount=0.5 时 −6.0206 dB 只生效一半（−3.0103 dB）
        val flatBand = PeqBand("PK", 1000.0, 0.0, 1.4142135623730951)
        val eqHalfPreamp = render(
            preset(
                autoEq = AutoEqCfg(
                    enabled = true,
                    strategy = AutoEqStrategy.NATURAL,
                    bands = listOf(flatBand),
                    preampDb = -6.0206,
                    amount = 0.5,
                ),
            ),
            frames,
            signal,
        )
        val halfGain = 10.0.pow(-6.0206 * 0.5 / 20.0)
        for (i in 0 until frames) {
            assertEquals("autoEq preamp scales with amount FL", flat[0][i] * halfGain, eqHalfPreamp[0][i], 1e-6)
            assertEquals("autoEq preamp scales with amount FR", flat[1][i] * halfGain, eqHalfPreamp[1][i], 1e-6)
        }
    }

    @Test
    fun vocalRiderV1IsPassThroughOnlyAndDoesNotAffectAudio() {
        val frames = 512
        val signal = tone(1000.0, 0.1, 0.05)
        val baseline = render(preset(), frames, signal)
        val riderOn = render(
            preset(vocalRider = VocalRiderCfg(enabled = true, amount = 1.0)),
            frames,
            signal,
        )
        for (c in 0 until 12) for (i in 0 until frames) {
            assertEquals("vocalRider pass-through ch$c frame$i", baseline[c][i], riderOn[c][i], 0.0)
        }
        assertEquals(false, VocalRiderCfg().enabled)
        assertEquals(0.0, VocalRiderCfg().amount, 0.0)
    }
}
