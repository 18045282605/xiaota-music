package com.xiaota.engine.android

import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class Avtr3daAudioSinkTest {

    private fun format(sampleRate: Int = 48000, channels: Int = 2, encoding: Int = PcmEncoding.PCM_16BIT): Format =
        Format.Builder()
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .setPcmEncoding(encoding)
            .build()

    private fun output(bufferBytes: Int = ThreeDaProtocol.PACKET_BYTES * 6): FakeAudioOutput =
        FakeAudioOutput(bufferSizeBytes = bufferBytes, deviceAddress = "bus10_3da_out")

    @Test
    fun configureOpensThreeDaOutputAndWritesVerifiedPacket() {
        val out = output()
        val factory = FakeAudioOutputFactory(threeDaOutput = out)
        val sink = Avtr3daAudioSink(factory, { 0L }, dither = false)
        sink.configure(format(), 0, null)
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(0, factory.openCalls)
        assertEquals(48000, factory.openedThreeDaSampleRate)
        sink.play()

        val input = makeConstantStereoPcm16(1024, 0.25)
        assertTrue(sink.handleBuffer(input, 0L, 1))
        assertFalse(input.hasRemaining())
        val bytes = out.bytes()
        assertEquals(ThreeDaProtocol.PACKET_BYTES, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(19824, b.getInt(24))
        assertEquals(1024, b.getInt(19872))
        assertEquals(12, b.getShort(2 * 24 + 0xa3a).toInt())
        assertEquals(8192, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET).toInt())
        assertEquals(8192, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + 2).toInt())
        assertEquals(0, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + 4).toInt())
        assertEquals(1L, sink.packetsWritten)
        assertEquals(1L, sink.packetsDrained)
        assertFalse(sink.hasPendingData())
    }

    @Test
    fun handleBufferBackpressureResumesWithoutReprocessingDsp() {
        val limitedOut = output()
        limitedOut.maxWritePerCall = 64
        val referenceOut = output()
        val limited = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = limitedOut), { 0L }, dither = false)
        val reference = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = referenceOut), { 0L }, dither = false)
        val fmt = format()
        limited.configure(fmt, 0, null)
        reference.configure(fmt, 0, null)
        limited.play()
        reference.play()

        val refInput = makeConstantStereoPcm16(1024, 0.25)
        assertTrue(reference.handleBuffer(refInput, 0L, 1))

        val input = makeConstantStereoPcm16(1024, 0.25)
        var calls = 0
        var done = false
        while (!done && calls < 2000) {
            done = limited.handleBuffer(input, 0L, 1)
            calls++
        }
        assertTrue("should finish, calls=$calls", done)
        assertTrue("backpressure should return false at least once", calls > 1)
        assertFalse(input.hasRemaining())
        assertArrayEquals(referenceOut.bytes(), limitedOut.bytes())
        assertEquals(ThreeDaProtocol.PACKET_BYTES, limitedOut.bytes().size)
        assertFalse(limited.hasPendingData())
    }

    @Test
    fun watchdogOnlyCountsWhilePlayingAndTimesOutAfterSixSeconds() {
        var now = 0L
        val out = output()
        out.maxWritePerCall = 0 // 模拟 AudioTrack 写不进去
        val sink = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = out), { now }, dither = false)
        sink.configure(format(), 0, null)

        // 未 playing：冷启预缓冲灌静音占位，不得 6 s 误杀（CON-AUDIO-006）
        val notPlaying = makeConstantStereoPcm16(1024, 0.0)
        assertFalse(sink.handleBuffer(notPlaying, 0L, 1))
        now = 10_000_000_000L
        assertFalse(sink.handleBuffer(notPlaying, 0L, 1))

        // playing 后计时，超过 6 s 抛 -101
        sink.flush()
        sink.play()
        now = 20_000_000_000L
        val playing = makeConstantStereoPcm16(1024, 0.0)
        assertFalse(sink.handleBuffer(playing, 0L, 1))
        now = 20_000_000_000L + 5_000_000_000L
        assertFalse(sink.handleBuffer(playing, 0L, 1))
        now = 20_000_000_000L + 6_001_000_000L
        try {
            sink.handleBuffer(playing, 0L, 1)
            fail("expected watchdog WriteException")
        } catch (e: AudioSink.WriteException) {
            assertEquals(Avtr3daAudioSink.ERROR_STALL, e.errorCode)
            assertTrue(sink.lastFailReason!!.contains("playing=true"))
        }
    }

    @Test
    fun playAndPauseResetWatchdogTimer() {
        var now = 0L
        val out = output()
        out.maxWritePerCall = 0
        val sink = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = out), { now }, dither = false)
        sink.configure(format(), 0, null)
        sink.play()
        val input = makeConstantStereoPcm16(1024, 0.0)
        assertFalse(sink.handleBuffer(input, 0L, 1))
        now = 5_000_000_000L
        assertFalse(sink.handleBuffer(input, 0L, 1))
        sink.pause()
        now = 20_000_000_000L
        sink.play()
        // play() 清零计时：重新从 now 起算，不应立即超时
        assertFalse(sink.handleBuffer(input, 0L, 1))
        now = 26_000_000_000L
        assertFalse(sink.handleBuffer(input, 0L, 1))
        now = 26_001_000_000L
        try {
            sink.handleBuffer(input, 0L, 1)
            fail("expected watchdog WriteException")
        } catch (e: AudioSink.WriteException) {
            assertEquals(Avtr3daAudioSink.ERROR_STALL, e.errorCode)
        }
    }

    @Test
    fun writeFailurePropagatesNegativeErrorCode() {
        val out = output()
        out.failWriteCode = -101
        val sink = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = out), { 0L }, dither = false)
        sink.configure(format(), 0, null)
        sink.play()
        val input = makeConstantStereoPcm16(1024, 0.25)
        try {
            sink.handleBuffer(input, 0L, 1)
            fail("expected WriteException")
        } catch (e: AudioSink.WriteException) {
            assertEquals(-101, e.errorCode)
        }
    }

    @Test
    fun volumeUsesDigitalAttenuationNotAudioTrackVolume() {
        val fullOut = output()
        val halfOut = output()
        val full = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = fullOut), { 0L }, dither = false)
        val half = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = halfOut), { 0L }, dither = false)
        full.configure(format(), 0, null)
        half.configure(format(), 0, null)
        full.play()
        half.play()
        full.setVolume(1.0f)
        half.setVolume(0.5f)
        assertTrue(full.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        assertTrue(half.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        val fullFl = ByteBuffer.wrap(fullOut.bytes()).order(ByteOrder.LITTLE_ENDIAN)
            .getShort(ThreeDaProtocol.PAYLOAD_OFFSET).toInt()
        val halfFl = ByteBuffer.wrap(halfOut.bytes()).order(ByteOrder.LITTLE_ENDIAN)
            .getShort(ThreeDaProtocol.PAYLOAD_OFFSET).toInt()
        assertEquals(8192, fullFl)
        assertTrue("halfFl=$halfFl", abs(halfFl - 4096) <= 2)
    }

    @Test
    fun playToEndOfStreamPadsTailToFullPacket() {
        val out = output()
        val sink = Avtr3daAudioSink(FakeAudioOutputFactory(threeDaOutput = out), { 0L }, dither = false)
        sink.configure(format(), 0, null)
        sink.play()
        val input = makeConstantStereoPcm16(10, 0.5)
        assertTrue(sink.handleBuffer(input, 0L, 1))
        sink.playToEndOfStream()
        assertTrue(sink.isEnded())
        val bytes = out.bytes()
        assertEquals(ThreeDaProtocol.PACKET_BYTES, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until 10) {
            assertEquals(16384, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + f * 24).toInt())
            assertEquals(16384, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + f * 24 + 2).toInt())
        }
        for (f in 10 until 1024) {
            assertEquals(0, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + f * 24).toInt())
        }
        assertEquals(1L, sink.packetsWritten)
        assertEquals(1L, sink.packetsDrained)
    }
}
