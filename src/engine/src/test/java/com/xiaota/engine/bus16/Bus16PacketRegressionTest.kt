package com.xiaota.engine.bus16

import com.xiaota.engine.bus16.Bus16TestSupport.leCopy
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 第 5 节 #1：包格式回归（默认直通 16ch 输出 vs 仓库现有 12ch 参考路径，逐字节一致）。 */
class Bus16PacketRegressionTest {

    @Test
    fun defaultPassthroughMatchesExisting12chReferenceByteForByte() {
        val frames = 2048 // 2 个完整 3DA 包
        val input = Bus16TestSupport.deterministicPcm16(frames, 12)
        val reference = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = false,
        )
        val produced = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertEquals(2 * ThreeDaProtocol.PACKET_BYTES, reference.size)
        assertEquals(2 * ThreeDaProtocol.PACKET_BYTES, produced.size)
        assertEquals(44472, ThreeDaProtocol.PACKET_BYTES)
        assertArrayEquals(reference, produced)

        // 每个包 header 字段仍为现有 12ch 协议：magic / META / payload 计数 / totalChans=12
        for (packet in Bus16TestSupport.splitPackets(produced)) {
            assertEquals(44472, packet.size)
            val bb = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(ThreeDaProtocol.MAGIC, bb.getInt(0))
            assertEquals(ThreeDaProtocol.META_BYTES, bb.getInt(ThreeDaProtocol.META_SIZE_OFFSET))
            assertEquals(1024, bb.getInt(ThreeDaProtocol.PAYLOAD_COUNT_OFFSET))
            val metaBase = ThreeDaProtocol.META_FRAME_INDEX * ThreeDaProtocol.FRAME_BYTES
            assertEquals(12, bb.getShort(metaBase + ThreeDaProtocol.META_OFF_TOTAL_CHANS).toInt())
            // payload 始终 1024 帧 × 12ch × int16，不是 16ch
            assertEquals(24576, ThreeDaProtocol.PAYLOAD_BYTES)
            assertEquals(ThreeDaProtocol.PAYLOAD_BYTES, packet.size - ThreeDaProtocol.PAYLOAD_OFFSET)
        }
    }

    @Test
    fun ditherPathAlsoMatchesReferenceWithSameSeed() {
        val frames = 1024
        val input = Bus16TestSupport.deterministicPcm16(frames, 12)
        val config = Bus16Config.passthrough().copy(dither = true, ditherSeed = 0x12345678)
        val reference = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = true, seed = 0x12345678,
        )
        val produced = Bus16Pipeline.renderPcm(
            config, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(reference, produced)
    }

    @Test
    fun defaultConfigWithSubCeilingSignalIsAlsoBitExact() {
        // 默认配置（软限幅开启）在 -1 dBFS 拐点以下逐位直通
        val frames = 1024
        val input = Bus16TestSupport.makePcm16(frames, 12) { f, c ->
            val q = ((f * 37 + c * 211) % 2001) - 1000 // 峰值约 -10 dBFS，远低于拐点
            q / 32768.0
        }
        val reference = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = false,
        )
        val produced = Bus16Pipeline.renderPcm(
            Bus16Config.default(), input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(reference, produced)
    }

    @Test
    fun tailPartialPacketIsPaddedToFull44472Bytes() {
        val frames = 100
        val input = Bus16TestSupport.deterministicPcm16(frames, 12)
        val produced = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input, 48000, 12, PcmEncoding.PCM_16BIT, padTail = true,
        )
        assertEquals(ThreeDaProtocol.PACKET_BYTES, produced.size)
        val shorts = Bus16TestSupport.packetPayloadShorts(produced)
        // 前 100 帧有效，之后静音
        for (i in 100 * 12 until 1024 * 12) {
            assertEquals(0, shorts[i].toInt())
        }
        assertTrue(Bus16TestSupport.maxAbs(shorts.copyOfRange(0, 100 * 12)) > 0)
    }
}
