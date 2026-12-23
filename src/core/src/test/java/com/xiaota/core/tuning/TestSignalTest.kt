package com.xiaota.core.tuning

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TestSignalTest {

    @Test
    fun fiveProtocolSignalKindsCarryProtocolDurationsLevelsAndFades() {
        val ess = TestSignalKind.ESS
        assertEquals(10_000, ess.durationMs)
        assertEquals(-20.0, ess.levelDbfs, 1e-9)
        assertEquals("峰值", ess.levelMode)
        assertEquals(50, ess.fadeInMs)
        assertEquals(100, ess.fadeOutMs)

        val chirp = TestSignalKind.CHIRP
        assertEquals(2_000, chirp.durationMs)
        assertEquals(-18.0, chirp.levelDbfs, 1e-9)
        assertEquals(20, chirp.fadeInMs)
        assertEquals(40, chirp.fadeOutMs)

        val pink = TestSignalKind.PINK_NOISE
        assertEquals(5_000, pink.durationMs)
        assertEquals(-24.0, pink.levelDbfs, 1e-9)
        assertEquals("RMS", pink.levelMode)
        assertEquals(50, pink.fadeInMs)
        assertEquals(100, pink.fadeOutMs)

        val tick = TestSignalKind.SHORT_TICK
        assertEquals(330, tick.durationMs) // 30ms 脉冲 + 300ms 静默
        assertEquals(-12.0, tick.levelDbfs, 1e-9)

        val tone = TestSignalKind.TONE_1K
        assertEquals(3_000, tone.durationMs)
        assertEquals(-20.0, tone.levelDbfs, 1e-9)
        assertEquals(20, tone.fadeInMs)
        assertEquals(20, tone.fadeOutMs)

        assertEquals(5, TestSignalKind.entries.size)
        assertTrue(TestSignalKind.entries.all { it.description.isNotBlank() })
    }

    @Test
    fun specLocks48k24bitAndRejectsOtherRatesOrDepths() {
        val spec = TestSignalGenerator.spec(TestSignalKind.ESS, TestSignalChannels.DUAL)
        assertEquals(48_000, spec.sampleRate)
        assertEquals(24, spec.bitsPerSample)
        assertEquals(2, spec.channels.count)
        assertEquals(480_000, spec.durationSamples)
        assertTrue(spec.formatLabel.contains("48k / 24bit"))
        assertTrue(spec.formatLabel.contains("-20.0 dBFS"))
        assertTrue(spec.formatLabel.contains("待验"))

        assertFailsWith<IllegalArgumentException> {
            TestSignalSpec(kind = TestSignalKind.ESS, sampleRate = 44_100)
        }
        assertFailsWith<IllegalArgumentException> {
            TestSignalSpec(kind = TestSignalKind.ESS, bitsPerSample = 16)
        }
    }

    @Test
    fun essAndChirpInstantFrequenciesFollowProtocolRanges() {
        assertEquals(20.0, TestSignalGenerator.essInstantFrequencyHz(0.0, 10.0), 1e-6)
        assertEquals(20_000.0, TestSignalGenerator.essInstantFrequencyHz(10.0, 10.0), 1e-3)
        // 对数中点 = sqrt(20*20000) ≈ 632.46 Hz
        assertEquals(632.4555, TestSignalGenerator.essInstantFrequencyHz(5.0, 10.0), 0.01)
        assertEquals(20_000.0, TestSignalGenerator.essInstantFrequencyHz(99.0, 10.0), 1e-3)

        assertEquals(30.0, TestSignalGenerator.chirpInstantFrequencyHz(0.0, 2.0), 1e-6)
        assertEquals(8_015.0, TestSignalGenerator.chirpInstantFrequencyHz(1.0, 2.0), 1e-6)
        assertEquals(16_000.0, TestSignalGenerator.chirpInstantFrequencyHz(2.0, 2.0), 1e-3)
    }

    @Test
    fun essSamplesHaveExpectedPeakFadeAndLength() {
        val spec = TestSignalGenerator.spec(TestSignalKind.ESS, TestSignalChannels.MONO)
        val samples = TestSignalGenerator.monoFloatSamples(spec)
        assertEquals(480_000, samples.size)
        val peak = samples.maxOf { abs(it) }
        assertTrue(peak <= 0.1 + 1e-6, "ESS 峰值不应超过 -20dBFS 峰值，实际=$peak")
        assertEquals(0.0, samples.first(), 1e-9)
        assertEquals(0.0, samples.last(), 1e-9)
    }

    @Test
    fun shortTickHas30msPulseThenSilence() {
        val spec = TestSignalGenerator.spec(TestSignalKind.SHORT_TICK, TestSignalChannels.MONO)
        val samples = TestSignalGenerator.monoFloatSamples(spec)
        assertEquals(330 * 48, samples.size)
        val pulse = 30 * 48
        val peakAmp = 10.0.pow(-12.0 / 20.0)
        val pulsePeak = samples.take(pulse).maxOf { abs(it) }
        assertTrue(pulsePeak <= peakAmp + 1e-6)
        assertTrue(pulsePeak > peakAmp * 0.9)
        assertTrue(samples.drop(pulse).all { abs(it) < 1e-12 }, "30ms 脉冲后应为 300ms 静默")
        assertEquals(0.0, samples.first(), 1e-9)
    }

    @Test
    fun pinkNoiseIsDeterministicAndNormalizedToRmsLevel() {
        val spec = TestSignalGenerator.spec(TestSignalKind.PINK_NOISE, TestSignalChannels.MONO)
        val a = TestSignalGenerator.monoFloatSamples(spec)
        val b = TestSignalGenerator.monoFloatSamples(spec)
        assertTrue(a.contentEquals(b), "粉噪应确定性可复现")
        assertEquals(240_000, a.size)
        // 中段（避开淡入淡出）RMS 应贴近 -24 dBFS
        val mid = a.copyOfRange(a.size / 4, a.size * 3 / 4)
        val midRms = sqrt(mid.sumOf { it * it } / mid.size)
        val expectedRms = 10.0.pow(-24.0 / 20.0)
        assertEquals(expectedRms, midRms, expectedRms * 0.08)
        assertTrue(a.all { abs(it) < 1.0 }, "粉噪不得削波")
        assertEquals(0.0, a.first(), 1e-9)
        assertEquals(0.0, a.last(), 1e-9)
    }

    @Test
    fun pcm24AndWav24HeaderMatchProtocol() {
        val spec = TestSignalGenerator.spec(TestSignalKind.CHIRP, TestSignalChannels.MONO)
        val pcm = TestSignalGenerator.pcm24(spec)
        assertEquals(2_000 * 48 * 3, pcm.size)

        val dualSpec = TestSignalGenerator.spec(TestSignalKind.TONE_1K, TestSignalChannels.DUAL)
        val dual = TestSignalGenerator.pcm24(dualSpec)
        assertEquals(3_000 * 48 * 2 * 3, dual.size)
        // 双通道 L/R 交错同信号
        for (i in 0 until 10) {
            val base = i * 6
            assertEquals(dual[base], dual[base + 3])
            assertEquals(dual[base + 1], dual[base + 4])
            assertEquals(dual[base + 2], dual[base + 5])
        }

        val wav = TestSignalGenerator.wav24(dualSpec)
        assertEquals(44 + dual.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        fun le16(offset: Int): Int = (wav[offset].toInt() and 0xFF) or ((wav[offset + 1].toInt() and 0xFF) shl 8)
        fun le32(offset: Int): Int = le16(offset) or (le16(offset + 2) shl 16)
        assertEquals(1, le16(20), "PCM 格式")
        assertEquals(2, le16(22), "双通道")
        assertEquals(48_000, le32(24), "48kHz")
        assertEquals(48_000 * 2 * 3, le32(28), "byteRate")
        assertEquals(6, le16(32), "blockAlign")
        assertEquals(24, le16(34), "24bit")
        assertEquals(dual.size, le32(40), "data 字节数")
    }
}
