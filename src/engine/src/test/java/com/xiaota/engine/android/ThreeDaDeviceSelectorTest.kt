package com.xiaota.engine.android

import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ThreeDaDeviceSelectorTest {

    @Test
    fun silencePacketIsValid3daPacketWithZeroPayload() {
        val bytes = ThreeDaSilence.buildPacket()
        assertEquals(ThreeDaProtocol.PACKET_BYTES, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(ThreeDaProtocol.META_BYTES, b.getInt(ThreeDaProtocol.META_SIZE_OFFSET))
        assertEquals(ThreeDaProtocol.PAYLOAD_FRAMES, b.getInt(ThreeDaProtocol.PAYLOAD_COUNT_OFFSET))
        assertEquals(
            ThreeDaProtocol.CHANNELS,
            b.getShort(ThreeDaProtocol.META_FRAME_INDEX * ThreeDaProtocol.FRAME_BYTES + 0xa3a).toInt(),
        )
        for (i in 0 until ThreeDaProtocol.PAYLOAD_BYTES) {
            assertEquals(0, bytes[ThreeDaProtocol.PAYLOAD_OFFSET + i].toInt())
        }
        assertTrue(ThreeDaSilence.PREFILL_PACKETS >= 2)
    }

    @Test
    fun selectsDeviceByAddressHintNotByDevId() {
        val addresses = listOf(
            "bus0_media_out",
            "bus10_3da_out",
            "bus1_navigation",
        )
        assertEquals(1, ThreeDaDeviceSelector.selectIndex(addresses))
    }

    @Test
    fun selectsWhenDevIdIsNot29() {
        // 真车 dev id 随开机变化，只有 address 含 bus10_3da_out 才算命中
        val addresses = listOf("bus0_media_out", "bus10_3da_out")
        assertEquals(1, ThreeDaDeviceSelector.selectIndex(addresses))
    }

    @Test
    fun returnsMinusOneWhenNoThreeDaDevice() {
        val addresses = listOf("bus0_media_out", "bus1_navigation", "bus2_bt_out")
        assertEquals(-1, ThreeDaDeviceSelector.selectIndex(addresses))
    }
}
