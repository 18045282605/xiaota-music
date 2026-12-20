package com.xiaota.engine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 3DA16 包金标准：44,472 B / 1853 帧 / magic / metadata 偏移 / 12 通道交错顺序 / 反压。 */
class ThreeDaPacketizerTest {

    @Test
    fun headerTemplateMatchesVerifiedProtocol() {
        val h = ThreeDaProtocol.buildHeaderTemplate()
        assertEquals(19896, h.size)
        assertEquals(44472, ThreeDaProtocol.PACKET_BYTES)
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(0xFFFFAF3D.toInt(), b.getInt(0))
        assertEquals(19824, b.getInt(24))
        val m = 2 * 24
        assertEquals(0, b.getShort(m + 0x0).toInt())
        assertEquals(0, b.getShort(m + 0x2).toInt())
        assertEquals(1, b.getShort(m + 0x814).toInt())
        assertEquals(1, b.getShort(m + 0x820).toInt())
        assertEquals(0x3f, b.getShort(m + 0x822).toInt())
        assertEquals(12, b.getShort(m + 0xa3a).toInt())
        assertEquals(0, b.getShort(m + 0x406e).toInt())
        assertEquals(1024, b.getInt(19872))
        // 头部之后仍是 0（模板只写必填字段）
        assertEquals(0.toByte(), h[19895])
        assertEquals(19896, ThreeDaProtocol.PAYLOAD_OFFSET)
    }

    @Test
    fun packetIsBitExactWithKnownPayload() {
        val pk = ThreeDaPacketizer(dither = false)
        val frame = DoubleArray(12)
        var completed = false
        for (f in 0 until 1024) {
            for (c in 0 until 12) {
                val q = ((f * 12 + c) % 2001) - 1000 // -1000..1000 LSB
                frame[c] = q / 32768.0
            }
            val done = pk.pushFrame(frame)
            if (f < 1023) assertFalse("packet completed early at $f", done)
            if (f == 1023) completed = true && done
        }
        assertTrue(completed)
        assertTrue(pk.hasPending())
        assertEquals(1L, pk.packetsBuilt)
        assertEquals(44472, pk.pendingRemaining())

        val out = ByteArray(44472)
        assertEquals(44472, pk.drainTo(out))
        assertFalse(pk.hasPending())
        assertEquals(1L, pk.packetsDrained)

        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(19824, b.getInt(24))
        assertEquals(1024, b.getInt(19872))
        for (f in 0 until 1024) {
            for (c in 0 until 12) {
                val q = ((f * 12 + c) % 2001) - 1000
                assertEquals("frame $f ch $c", q.toShort(), b.getShort(19896 + (f * 12 + c) * 2))
            }
        }
    }

    @Test
    fun pushWhilePendingThrows() {
        val pk = ThreeDaPacketizer(dither = false)
        val frame = DoubleArray(12)
        repeat(1024) { pk.pushFrame(frame) }
        assertTrue(pk.hasPending())
        try {
            pk.pushFrame(frame)
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            // expected
        }
        pk.drainTo(ByteArray(44472))
        // pending 消费后可继续出包
        var done = false
        repeat(1024) { i -> done = pk.pushFrame(frame) && i == 1023 }
        assertTrue(done)
        assertEquals(2L, pk.packetsBuilt)
        assertNotNull(pk.pendingBuffer())
    }

    @Test
    fun ditherStaysWithinOneLsbAndTailPaddingWorks() {
        val pk = ThreeDaPacketizer(dither = true)
        val frame = DoubleArray(12) // 静音 → 只剩 TPDF ±1 LSB
        repeat(7) { pk.pushFrame(frame) }
        assertTrue(pk.hasPartial())
        assertTrue(pk.padTailToPacket())
        val out = ByteArray(44472)
        pk.drainTo(out)
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        var nonzero = 0
        var first = 0
        for (i in 0 until 1024 * 12) {
            val s = b.getShort(19896 + i * 2).toInt()
            assertTrue("dither sample out of ±1: $s", s in -1..1)
            if (s != 0) { nonzero++; if (first == 0) first = s }
        }
        assertTrue("TPDF should produce non-zero LSBs", nonzero > 100)
        // 前 7 帧同样有抖动（不是补零），之后是静音补满（也有抖动）；这里只验证长度与范围
        assertEquals(44472, out.size)
    }

    @Test
    fun tailPaddingWithDitherOffWritesZerosAfterPartial() {
        val pk = ThreeDaPacketizer(dither = false)
        val frame = DoubleArray(12) { 1234 / 32768.0 }
        repeat(10) { pk.pushFrame(frame) }
        assertTrue(pk.padTailToPacket())
        val out = ByteArray(44472)
        pk.drainTo(out)
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 10 * 12) assertEquals(1234.toShort(), b.getShort(19896 + i * 2))
        for (i in 10 * 12 until 1024 * 12) assertEquals(0.toShort(), b.getShort(19896 + i * 2))
    }

    @Test
    fun resetClearsPartialAndCounters() {
        val pk = ThreeDaPacketizer(dither = false)
        val frame = DoubleArray(12)
        repeat(100) { pk.pushFrame(frame) }
        assertTrue(pk.hasPartial())
        pk.reset()
        assertFalse(pk.hasPartial())
        assertFalse(pk.hasPending())
        assertNull(pk.pendingBuffer())
    }
}
