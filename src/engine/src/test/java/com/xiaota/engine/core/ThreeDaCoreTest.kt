package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class ThreeDaCoreTest {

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

    @Test
    fun packetizerMetaAndPayloadFramesAreConfigurable() {
        val pk = ThreeDaPacketizer(
            dither = false,
            metaFrames = 826,
            payloadFrames = 8,
            channels = 12,
        )
        assertEquals(19896, pk.headerBytes)
        assertEquals(19896 + 8 * 12 * 2, pk.packetBytes)
        val frame = DoubleArray(12) { 0.25 }
        repeat(8) { i ->
            val done = pk.pushFrame(frame)
            if (i < 7) assertFalse(done) else assertTrue(done)
        }
        assertTrue(pk.hasPending())
        assertEquals(pk.packetBytes, pk.pendingRemaining())
        val out = ByteArray(pk.packetBytes)
        assertEquals(pk.packetBytes, pk.drainTo(out))
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(19824, b.getInt(24))
        assertEquals(8, b.getInt(19872)) // payload count = configurable payloadFrames
        assertEquals(0x2000, b.getShort(19896).toInt()) // 0.25 * 32768
    }

    @Test
    fun packetizerSupportsSmallMetaFramesWithoutOutOfBounds() {
        val pk = ThreeDaPacketizer(dither = false, metaFrames = 4, payloadFrames = 2, channels = 12)
        assertEquals(3 * 24 + 4 * 24, pk.headerBytes)
        assertEquals(pk.headerBytes + 2 * 12 * 2, pk.packetBytes)
        val frame = DoubleArray(12) { 0.5 }
        assertFalse(pk.pushFrame(frame))
        assertTrue(pk.pushFrame(frame))
        val out = ByteArray(pk.packetBytes)
        assertEquals(pk.packetBytes, pk.drainTo(out))
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(4 * 24, b.getInt(24))
        assertEquals(2, b.getInt((2 + 4) * 24))
    }

    @Test
    fun renderPipelineMapsStereoToFlFrAndZerosOtherChannels() {
        val pipe = ThreeDaRenderPipeline(48000)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        val input = pcm16(8) { _, ch -> if (ch == 0) 0.5 else -0.25 }
        val n = pipe.processNext(input)
        assertEquals(8, n)
        assertEquals(8L, pipe.framesProcessed)
        for (f in 0 until 8) {
            val base = f * 12
            assertEquals(0.5, pipe.outFrames[base], 1e-4)
            assertEquals(-0.25, pipe.outFrames[base + 1], 1e-4)
            for (c in 2 until 12) assertEquals(0.0, pipe.outFrames[base + c], 0.0)
        }
    }

    @Test
    fun renderPipelineAppliesPresetAndMasterVolume() {
        val pipe = ThreeDaRenderPipeline(48000)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        pipe.setPreset(
            ChannelParams(index = 0, gainDb = -6.0206),
            ChannelParams(index = 1, polarity = -1),
        )
        pipe.setMasterVolume(0.5f)
        val input = pcm16(4) { _, _ -> 0.25 }
        assertEquals(4, pipe.processNext(input))
        assertEquals(0.0625, pipe.outFrames[0], 1e-3) // 0.25 * 0.5 gain * 0.5 volume
        assertEquals(-0.125, pipe.outFrames[1], 1e-3) // inverted right * 0.5 volume
        assertTrue(pipe.rmsDbLeft > -120.0)
    }

    @Test
    fun renderPipelineResamples44kTo48k() {
        val pipe = ThreeDaRenderPipeline(48000)
        pipe.configureInput(44100, 2, PcmEncoding.PCM_16BIT)
        val frames = 44100
        val input = pcm16(frames) { i, _ -> 0.5 * sin(2.0 * PI * 1000.0 * i / 44100.0) }
        var sum = 0.0
        var count = 0L
        fun accumulate(n: Int) {
            for (i in 0 until n) {
                val v = pipe.outFrames[i * 12]
                sum += v * v
                count++
            }
        }
        while (input.hasRemaining()) {
            val n = pipe.processNext(input)
            if (n > 0) accumulate(n)
        }
        while (true) {
            val n = pipe.drainTail()
            if (n <= 0) break
            accumulate(n)
        }
        assertEquals(48000L, pipe.framesProcessed)
        assertEquals(48000L, count)
        // FL 应为 1 kHz 正弦，幅值约 0.5（RMS ≈ 0.3535）
        val rms = kotlin.math.sqrt(sum / count)
        assertTrue("rms=$rms", abs(rms - 0.35355) < 0.03)
    }
}
