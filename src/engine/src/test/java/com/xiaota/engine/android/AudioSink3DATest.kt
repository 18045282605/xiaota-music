package com.xiaota.engine.android

import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer

class AudioSink3DATest {

    private class FakeThreeDaOutput(
        override val channelConfiguration: Int = 0x000B58FC,
        var maxWrite: Int = Int.MAX_VALUE,
    ) : ThreeDaAudioOutput {
        override val sampleRate: Int = 48000
        override val channelCount: Int = 12
        override val encoding: Int = 1001
        override val channelMask: Int = 0x000B58FC
        override val bufferSizeBytes: Int = 44472 * 4
        override val playbackHeadPosition: Int = 0
        override val underrunCount: Int = 0
        override var isPlaying: Boolean = false
        var playCalls = 0
        var pauseCalls = 0
        var releaseCalls = 0
        var bytesWritten = 0L

        override fun play(): Boolean {
            playCalls++
            isPlaying = true
            return true
        }

        override fun pause() {
            pauseCalls++
            isPlaying = false
        }

        override fun flush() {}
        override fun stop() { isPlaying = false }
        override fun release() {
            releaseCalls++
            isPlaying = false
        }

        override fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int {
            val n = minOf(size, buffer.remaining(), maxWrite)
            if (n <= 0) return 0
            buffer.position(buffer.position() + n)
            bytesWritten += n
            return n
        }

        override fun writeBlocking(buffer: ByteBuffer, size: Int): Int = writeNonBlocking(buffer, size)
    }

    @Test
    fun openUsesVerified3daProtocolConstantsAndLogsActualMask() {
        val out = FakeThreeDaOutput(channelConfiguration = 0x000B58FC)
        var captured: ThreeDaSinkConfig? = null
        val logs = ArrayList<String>()
        val sink = AudioSink3DA(
            outputFactory = { cfg, log ->
                captured = cfg
                log("factory-open")
                out
            },
            logger = { logs.add(it) },
        )
        assertTrue(sink.open(OutputRoute.THREE_DA_12CH))
        val cfg = captured!!
        assertEquals(48000, cfg.sampleRate)
        assertEquals(12, cfg.channelCount)
        assertEquals(1001, cfg.encoding)
        assertEquals(0x000B58FC, cfg.channelMask)
        assertEquals("bus10_3da_out", cfg.deviceAddressHint)
        assertEquals(44472, cfg.packetBytes)
        assertEquals(ThreeDaProtocol.SAMPLE_RATE, cfg.sampleRate)
        assertEquals(ThreeDaProtocol.CHANNELS, cfg.channelCount)
        assertEquals(ThreeDaProtocol.ENCODING_3DA_16BIT, cfg.encoding)
        assertEquals(ThreeDaProtocol.CHANNEL_MASK, cfg.channelMask)
        assertEquals(ThreeDaProtocol.PACKET_BYTES, cfg.packetBytes)
        // 建轨日志包含 getChannelConfiguration()/实际 mask 便于 485 复核
        assertTrue(logs.any { it.contains("actualMask=0xB58FC") })
        assertTrue(logs.any { it.contains("mask=0xB58FC") })
        assertTrue(logs.any { it.contains("bus10_3da_out") })
        assertEquals(0x000B58FC, sink.lastActualChannelConfiguration)
        assertTrue(sink.isReady)

        // 3DA sink 不接受 2ch 路由
        assertFalse(sink.open(OutputRoute.STEREO_2CH))
        assertTrue(sink.start())
        assertEquals(1, out.playCalls)
        sink.pause()
        assertEquals(1, out.pauseCalls)
        sink.stop()
        sink.release()
        assertEquals(1, out.releaseCalls)
    }

    @Test
    fun rejectsAnyNon44472BytePacketIncluding16chPackets() {
        val out = FakeThreeDaOutput()
        val sink = AudioSink3DA(outputFactory = { _, _ -> out }, logger = {})
        assertTrue(sink.open(OutputRoute.THREE_DA_12CH))
        // 16ch 实验包 52,704 B 或 16ch payload 都必须拒绝
        for (size in listOf(52704, 1024 * 16 * 2, 44471, 44473)) {
            val bad = ByteBuffer.allocate(size)
            try {
                sink.writePacket(bad)
                fail("expected IllegalArgumentException for size=$size")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
        assertEquals(0L, out.bytesWritten)
    }

    @Test
    fun writes44472BytePacketWithBackpressureContinuation() {
        val out = FakeThreeDaOutput(maxWrite = 5000)
        val sink = AudioSink3DA(outputFactory = { _, _ -> out }, logger = {})
        assertTrue(sink.open(OutputRoute.THREE_DA_12CH))
        val packet = ByteBuffer.allocate(44472)
        packet.putInt(0, ThreeDaProtocol.MAGIC)
        var calls = 0
        var done = false
        while (!done && calls < 50) {
            val n = sink.writePacket(packet)
            assertTrue(n >= 0)
            done = !packet.hasRemaining()
            calls++
        }
        assertTrue("backpressure should finish in multiple calls", calls > 1)
        assertTrue(done)
        assertEquals(44472L, out.bytesWritten)
        assertNotNull(sink.lastConfig)
    }
}
