package com.xiaota.engine.android

import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer

/** 验证 16ch 内核到 M1c 12ch 输出路径的适配器：复用 M1c sink、只写 44,472 B 12ch 包。 */
class M1cThreeDaOutputPortTest {

    private class FakeAudioOutput(
        override val deviceAddress: String? = "bus10_3da_out",
        var maxWrite: Int = Int.MAX_VALUE,
    ) : AudioOutput {
        override val sampleRate: Int = 48000
        override val bufferSizeBytes: Int = 44472 * 6
        override val playbackHeadPosition: Int = 0
        override val underrunCount: Int = 0
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        var releaseCalls = 0
        var bytesWritten = 0L
        var playing = false

        override fun play(): Boolean {
            playCalls++
            playing = true
            return true
        }

        override fun pause() {
            pauseCalls++
            playing = false
        }

        override fun flush() { playing = false }
        override fun stop() {
            stopCalls++
            playing = false
        }

        override fun release() {
            releaseCalls++
            playing = false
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

    private class FakeFactory(val out: FakeAudioOutput) : AudioOutputFactory {
        var openThreeDaCalls = 0
        var openCalls = 0
        var lastSampleRate = -1
        override fun open(sampleRate: Int, attributes: android.media.AudioAttributes?, sessionId: Int): AudioOutput? {
            openCalls++
            return null
        }

        override fun openThreeDa(sampleRate: Int, attributes: android.media.AudioAttributes?, sessionId: Int): AudioOutput? {
            openThreeDaCalls++
            lastSampleRate = sampleRate
            return out
        }
    }

    @Test
    fun reusesM1cThreeDaOpenPathAndLogsVerifiedProtocol() {
        val out = FakeAudioOutput()
        val factory = FakeFactory(out)
        val logs = ArrayList<String>()
        val port = M1cThreeDaOutputPort(factory, logger = { logs.add(it) })
        assertTrue(port.open(OutputRoute.THREE_DA_12CH))
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(0, factory.openCalls) // 不重复实现 2ch/3DA AudioTrack
        assertEquals(48000, factory.lastSampleRate)
        // 复用 M1c 常量：ENC=1001 / MASK=0x000B58FC / CH=12 / 44472 B / bus10_3da_out
        assertEquals(1001, ThreeDaAudioTrackConfig.ENCODING)
        assertEquals(0x000B58FC, ThreeDaAudioTrackConfig.CHANNEL_MASK)
        assertEquals(12, ThreeDaAudioTrackConfig.CHANNELS)
        assertEquals(48000, ThreeDaAudioTrackConfig.SAMPLE_RATE)
        assertEquals(44472, ThreeDaAudioTrackConfig.PACKET_BYTES)
        assertEquals("bus10_3da_out", ThreeDaAudioTrackConfig.DEVICE_ADDRESS_HINT)
        assertEquals(44472, ThreeDaProtocol.PACKET_BYTES)
        assertEquals("bus10_3da_out", port.lastDeviceAddress)
        assertTrue(logs.any { it.contains("enc=1001") && it.contains("mask=0xB58FC") && it.contains("ch=12") })
        assertTrue(logs.any { it.contains("device=bus10_3da_out") })
        assertTrue(port.isReady)
        assertFalse(port.open(OutputRoute.STEREO_2CH))
        assertTrue(port.start())
        assertEquals(1, out.playCalls)
        port.pause()
        assertEquals(1, out.pauseCalls)
        port.release()
        assertEquals(1, out.releaseCalls)
    }

    @Test
    fun rejectsNon44472BytePacketsIncluding16chCarProtocolPacket() {
        val out = FakeAudioOutput()
        val port = M1cThreeDaOutputPort(FakeFactory(out), logger = {})
        assertTrue(port.open(OutputRoute.THREE_DA_12CH))
        // 实车 16ch 协议是 52,704 B / 1647 帧 / frame1=19840，禁止发到 bus10_3da_out
        for (size in listOf(52704, 1024 * 16 * 2, 44471, 44473)) {
            try {
                port.writePacket(ByteBuffer.allocate(size))
                fail("expected IllegalArgumentException for size=$size")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
        assertEquals(0L, out.bytesWritten)
    }

    @Test
    fun writes12ch44472BytePacketWithBackpressure() {
        val out = FakeAudioOutput(maxWrite = 5000)
        val port = M1cThreeDaOutputPort(FakeFactory(out), logger = {})
        assertTrue(port.open(OutputRoute.THREE_DA_12CH))
        val packet = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES)
        packet.putInt(0, ThreeDaProtocol.MAGIC)
        var calls = 0
        while (packet.hasRemaining() && calls < 50) {
            val n = port.writePacket(packet)
            assertTrue(n >= 0)
            calls++
        }
        assertFalse(packet.hasRemaining())
        assertTrue(calls > 1)
        assertEquals(44472L, out.bytesWritten)
    }
}
