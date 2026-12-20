package com.xiaota.engine.android

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class EngineAudioSinkTest {

    private fun format(sampleRate: Int, channels: Int, encoding: Int): Format =
        Format.Builder()
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .setPcmEncoding(encoding)
            .build()

    @Test
    fun formatSupportMatrix() {
        val sink = EngineAudioSink(FakeAudioOutputFactory(), null)
        assertEquals(
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            sink.getFormatSupport(format(48000, 2, PcmEncoding.PCM_16BIT)),
        )
        assertTrue(sink.supportsFormat(format(44100, 1, PcmEncoding.PCM_FLOAT)))
        assertEquals(
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            sink.getFormatSupport(format(96000, 6, PcmEncoding.PCM_24BIT)),
        )
        assertEquals(
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            sink.getFormatSupport(format(48000, 8, PcmEncoding.PCM_32BIT)),
        )
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(format(48000, 16, PcmEncoding.PCM_16BIT)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(format(48000, 2, C.ENCODING_PCM_8BIT)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(format(48000, 2, C.ENCODING_INVALID)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(format(0, 2, PcmEncoding.PCM_16BIT)))
        assertFalse(sink.supportsFormat(format(48000, 2, C.ENCODING_INVALID)))
    }

    @Test
    fun localWavFilePlaysThrough2chSinkAt48k() {
        val wav = File.createTempFile("xiaota-local-", ".wav")
        try {
            // 真实本地文件：44.1 kHz / PCM16 / stereo / 1 kHz / -6 dBFS / 0.5 s
            writeLocalWavPcm16Stereo(wav, 44100, 22050, 1000.0, 0.5)
            val data = readWavPcmData(wav)
            assertEquals(22050 * 4, data.remaining())

            val out = FakeAudioOutput()
            val factory = FakeAudioOutputFactory(out)
            val sink = EngineAudioSink(factory, null)
            sink.configure(format(44100, 2, PcmEncoding.PCM_16BIT), 0, null)
            assertEquals(48000, factory.openedSampleRate)
            sink.play()

            assertTrue(sink.handleBuffer(data, 0L, 1))
            assertFalse(data.hasRemaining())
            sink.playToEndOfStream()
            assertTrue(sink.isEnded())

            val produced = out.bytes()
            // 0.5 s @ 44.1k 重采样到 48k = 24000 帧 stereo PCM16
            assertEquals(24000 * 4, produced.size)
            val rmsDb = rmsDbOfPcm16(produced)
            assertTrue("rmsDb=$rmsDb", abs(rmsDb - (-9.03)) < 0.8)

            val posUs = sink.getCurrentPositionUs(false)
            assertTrue("posUs=$posUs", posUs in 490_000L..500_000L)
        } finally {
            wav.delete()
        }
    }

    @Test
    fun handleBufferBackpressureDrainsPendingWithoutReprocessingDsp() {
        val limitedOut = FakeAudioOutput(maxWritePerCall = 64)
        val referenceOut = FakeAudioOutput()
        val limited = EngineAudioSink(FakeAudioOutputFactory(limitedOut), null)
        val reference = EngineAudioSink(FakeAudioOutputFactory(referenceOut), null)
        val fmt = format(48000, 2, PcmEncoding.PCM_16BIT)
        limited.configure(fmt, 0, null)
        reference.configure(fmt, 0, null)
        limited.play()
        reference.play()

        val input = makeConstantStereoPcm16(1024, 0.25)
        val refInput = makeConstantStereoPcm16(1024, 0.25)
        assertTrue(reference.handleBuffer(refInput, 0L, 1))

        var calls = 0
        var done = false
        while (!done && calls < 200) {
            done = limited.handleBuffer(input, 0L, 1)
            calls++
        }
        assertTrue("should finish within reasonable calls, calls=$calls", done)
        assertTrue("backpressure must return false at least once", calls > 1)
        assertFalse(input.hasRemaining())
        // 重投同一输入包只续写 pending，不重跑 DSP；dither RNG 确定性使输出逐字节可对比。
        assertArrayEquals(referenceOut.bytes(), limitedOut.bytes())
        assertEquals(1024 * 4, limitedOut.bytes().size)
        assertFalse(limited.hasPendingData())
    }

    @Test
    fun handleBufferRejectsNewBufferWhilePending() {
        val out = FakeAudioOutput(maxWritePerCall = 32)
        val sink = EngineAudioSink(FakeAudioOutputFactory(out), null)
        sink.configure(format(48000, 2, PcmEncoding.PCM_16BIT), 0, null)
        sink.play()
        val first = makeConstantStereoPcm16(512, 0.2)
        assertFalse(sink.handleBuffer(first, 0L, 1))
        val second = makeConstantStereoPcm16(512, 0.2)
        try {
            sink.handleBuffer(second, 0L, 1)
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun flushResetsPositionAndNextBufferAnchorsNewPresentationTime() {
        val out = FakeAudioOutput()
        val sink = EngineAudioSink(FakeAudioOutputFactory(out), null)
        val fmt = format(48000, 2, PcmEncoding.PCM_16BIT)
        sink.configure(fmt, 0, null)
        sink.play()

        val first = makeConstantStereoPcm16(4800, 0.25) // 100 ms
        assertTrue(sink.handleBuffer(first, 0L, 1))
        assertEquals(100_000L, sink.getCurrentPositionUs(false))

        sink.flush()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))

        val second = makeConstantStereoPcm16(4800, 0.25)
        assertTrue(sink.handleBuffer(second, 5_000_000L, 1))
        assertEquals(5_100_000L, sink.getCurrentPositionUs(false))
    }

    @Test
    fun setVolumeGoesThroughEngineDigitalAttenuation() {
        val fmt = format(48000, 2, PcmEncoding.PCM_16BIT)
        val fullOut = FakeAudioOutput()
        val halfOut = FakeAudioOutput()
        val full = EngineAudioSink(FakeAudioOutputFactory(fullOut), null)
        val half = EngineAudioSink(FakeAudioOutputFactory(halfOut), null)
        full.configure(fmt, 0, null)
        half.configure(fmt, 0, null)
        full.play()
        half.play()
        full.setVolume(1.0f)
        half.setVolume(0.5f)

        assertTrue(full.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        assertTrue(half.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        val fullRms = rmsDbOfPcm16(fullOut.bytes())
        val halfRms = rmsDbOfPcm16(halfOut.bytes())
        assertTrue("halfRms=$halfRms fullRms=$fullRms", abs((fullRms - halfRms) - 6.0206) < 0.3)
    }

    @Test
    fun configureRejectsUnsupportedFormat() {
        val sink = EngineAudioSink(FakeAudioOutputFactory(FakeAudioOutput()), null)
        try {
            sink.configure(format(48000, 16, PcmEncoding.PCM_16BIT), 0, null)
            fail("expected ConfigurationException")
        } catch (_: AudioSink.ConfigurationException) {
            // expected
        }
    }

    @Test
    fun floatMonoInputIsRenderedToStereo() {
        val out = FakeAudioOutput()
        val sink = EngineAudioSink(FakeAudioOutputFactory(out), null)
        sink.configure(format(48000, 1, PcmEncoding.PCM_FLOAT), 0, null)
        sink.play()
        val frames = 256
        val input = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { input.putFloat(0.25f) }
        input.flip()
        assertTrue(sink.handleBuffer(input, 0L, 1))
        val shorts = pcm16BytesToShorts(out.bytes())
        assertEquals(frames * 2, shorts.size)
        for (i in shorts.indices step 2) {
            assertTrue(abs(shorts[i].toInt() - 8192) <= 2)
            assertTrue(abs(shorts[i].toInt() - shorts[i + 1].toInt()) <= 2) // 左右独立 TPDF dither
        }
    }
}
