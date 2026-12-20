package com.xiaota.engine.bus16

import com.xiaota.engine.bus16.Bus16TestSupport.leCopy
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** 第 5 节 #2：16ch 隔离（ch12–15 注入信号，默认矩阵下 12ch 输出全零）。 */
class Bus16IsolationTest {

    @Test
    fun ch12to15InjectedSignalProducesAllZero12chOutputUnderDefaultMatrix() {
        val pipeline = Bus16Pipeline(Bus16Config.passthrough())
        val block = AudioBlock16(256)
        var packets = 0
        for (b in 0 until 4) { // 4 × 256 = 1024 帧 = 1 包
            for (i in 0 until 256) {
                val n = b * 256 + i
                for (c in 0 until 12) block.planes[c][i] = 0f
                block.planes[12][i] = (0.5 * kotlin.math.sin(2.0 * Math.PI * 440.0 * n / 48000.0)).toFloat()
                block.planes[13][i] = (0.4 * kotlin.math.sin(2.0 * Math.PI * 660.0 * n / 48000.0)).toFloat()
                block.planes[14][i] = (0.3 * kotlin.math.sin(2.0 * Math.PI * 880.0 * n / 48000.0)).toFloat()
                block.planes[15][i] = 0.25f
            }
            block.setFrames(256)
            pipeline.processBus16Block(block)
        }
        assertTrue(pipeline.hasPendingPacket())
        val packet = pipeline.drainPacketToArray()!!
        packets++
        assertEquals(1, packets)
        assertEquals(ThreeDaProtocol.PACKET_BYTES, packet.size)
        val shorts = Bus16TestSupport.packetPayloadShorts(packet)
        for (s in shorts) assertEquals("ch12–15 must not leak into 12ch output", 0, s.toInt())
    }

    @Test
    fun mainChannelsStillPassWhileCh12to15StayIsolated() {
        val pipeline = Bus16Pipeline(Bus16Config.passthrough())
        val block = AudioBlock16(256)
        for (b in 0 until 4) {
            for (i in 0 until 256) {
                block.planes[0][i] = 0.5f // FL
                block.planes[5][i] = -0.25f // BR
                for (c in 1 until 5) block.planes[c][i] = 0f
                for (c in 6 until 12) block.planes[c][i] = 0f
                block.planes[12][i] = 0.9f
                block.planes[13][i] = -0.9f
                block.planes[14][i] = 0.7f
                block.planes[15][i] = -0.7f
            }
            block.setFrames(256)
            pipeline.processBus16Block(block)
        }
        val shorts = Bus16TestSupport.packetPayloadShorts(pipeline.drainPacketToArray()!!)
        for (f in 0 until 1024) {
            val base = f * 12
            assertEquals(16384, shorts[base + 0].toInt())
            assertEquals(0, shorts[base + 1].toInt())
            assertEquals(-8192, shorts[base + 5].toInt())
            for (c in listOf(1, 2, 3, 4, 6, 7, 8, 9, 10, 11)) {
                assertEquals(0, shorts[base + c].toInt())
            }
        }
    }

    @Test
    fun inputRouterDefaultMapsAndZerosUnmappedBuses() {
        val router = InputRouter()
        val dst = AudioBlock16(16)
        // 2ch -> FL/FR
        val s2 = arrayOf(FloatArray(4) { 0.1f }, FloatArray(4) { -0.2f })
        router.route(s2, 2, 4, dst)
        assertEquals(0.1f, dst.planes[0][0], 0f)
        assertEquals(-0.2f, dst.planes[1][0], 0f)
        for (c in 2 until 16) assertEquals(0f, dst.planes[c][0], 0f)

        // 6ch -> FL FR FC LFE BL BR
        val s6 = Array(6) { c -> FloatArray(4) { (c + 1) * 0.05f } }
        router.route(s6, 6, 4, dst)
        for (c in 0 until 6) assertEquals((c + 1) * 0.05f, dst.planes[c][0], 0f)
        for (c in 6 until 16) assertEquals(0f, dst.planes[c][0], 0f)

        // 8ch -> FL..SR (0..7)
        val s8 = Array(8) { c -> FloatArray(4) { (c + 1) * 0.03f } }
        router.route(s8, 8, 4, dst)
        for (c in 0 until 8) assertEquals((c + 1) * 0.03f, dst.planes[c][0], 0f)
        for (c in 8 until 16) assertEquals(0f, dst.planes[c][0], 0f)

        // 12ch -> 0..11
        val s12 = Array(12) { c -> FloatArray(4) { (c + 1) * 0.01f } }
        router.route(s12, 12, 4, dst)
        for (c in 0 until 12) assertEquals((c + 1) * 0.01f, dst.planes[c][0], 0f)
        for (c in 12 until 16) assertEquals(0f, dst.planes[c][0], 0f)

        // 其他通道数 → 全零
        val s4 = Array(4) { FloatArray(4) { 0.5f } }
        router.route(s4, 4, 4, dst)
        for (c in 0 until 16) assertEquals(0f, dst.planes[c][0], 0f)
    }

    @Test
    fun customInputRouteCanInjectCh12to15ButDefaultMatrixStillKeepsOutputZero() {
        val routes = listOf(InputRouteRule(2, listOf(12, 13)))
        val config = Bus16Config.passthrough().copy(inputRoutes = routes)
        val input = Bus16TestSupport.sinePcm16(1024, 2, 1000.0, 0.8)
        val packets = Bus16Pipeline.renderPcm(config, input, 48000, 2, PcmEncoding.PCM_16BIT)
        val shorts = Bus16TestSupport.packetPayloadShorts(packets)
        assertTrue(shorts.all { it.toInt() == 0 })
        assertEquals(ThreeDaProtocol.PACKET_BYTES, packets.size)
    }

    @Test
    fun twoChannelDefaultRouteMatchesReference12chWithZerosElsewhere() {
        val frames = 1024
        val input = Bus16TestSupport.sinePcm16(frames, 2, 440.0, 0.5)
        val ref = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 2, PcmEncoding.PCM_16BIT, dither = false,
        )
        val out = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 48000, 2, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(ref, out)
    }
}
