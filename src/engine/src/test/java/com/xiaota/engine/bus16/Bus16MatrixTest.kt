package com.xiaota.engine.bus16

import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 第 5 节 #3：16→12 矩阵（显式系数、叠加、ch12–15 仅在给系数时进入输出、块边界热更新）。 */
class Bus16MatrixTest {

    @Test
    fun matrixComputesWeightedSumAndCh12to15OnlyEnterWhenExplicit() {
        val matrix = DownmixMatrix16to12()
        val m = MutableList(12) { MutableList(16) { 0.0 } }
        // 默认单位阵先检查
        matrix.configure(m.map { it.toList() }) // 全 0 矩阵
        matrix.beginBlock()

        // 构造：out0 = 0.5*ch2 + 0.25*ch12 + (-0.5)*ch13
        //      out5 = 0.75*ch11 + 1.5*ch15
        //      out11 = -0.25*ch12 + 1.0*ch4
        m[0][2] = 0.5; m[0][12] = 0.25; m[0][13] = -0.5
        m[5][11] = 0.75; m[5][15] = 1.5
        m[11][12] = -0.25; m[11][4] = 1.0
        matrix.configure(m.map { it.toList() })
        matrix.beginBlock()

        val block = AudioBlock16(8)
        for (c in 0 until 16) block.planes[c].fill(0f)
        val values = floatArrayOf(0.1f, -0.2f, 0.4f, 0.3f, -0.8f, 0.6f, 0.2f, -0.1f,
            0.9f, -0.7f, 0.5f, 0.25f, 0.8f, -0.4f, 0.15f, -0.6f)
        for (c in 0 until 16) {
            for (i in 0 until 8) block.planes[c][i] = values[c]
        }
        val out = Array(12) { FloatArray(8) }
        matrix.process(block, 8, out)

        val expected0 = 0.5f * values[2] + 0.25f * values[12] - 0.5f * values[13]
        val expected5 = 0.75f * values[11] + 1.5f * values[15]
        val expected11 = -0.25f * values[12] + 1.0f * values[4]
        for (i in 0 until 8) {
            assertEquals(expected0, out[0][i], 1e-6f)
            assertEquals(expected5, out[5][i], 1e-6f)
            assertEquals(expected11, out[11][i], 1e-6f)
            for (j in listOf(1, 2, 3, 4, 6, 7, 8, 9, 10)) {
                assertEquals(0f, out[j][i], 0f)
            }
        }
    }

    @Test
    fun defaultMatrixIsIdentityAndColumns12to15AreZero() {
        val cfg = Bus16Config.default()
        assertEquals(12, cfg.matrix.size)
        for (j in 0 until 12) {
            assertEquals(16, cfg.matrix[j].size)
            for (i in 0 until 16) {
                val expected = if (j == i) 1.0 else 0.0
                assertEquals("G[$j][$i]", expected, cfg.matrix[j][i], 0.0)
            }
        }
    }

    @Test
    fun pipelineMatrixMixingIsAppliedBeforeQuantizationAndAccumulates() {
        // out0 = 0.5*ch0 + 0.25*ch1 + 0.25*ch12；out1 = 0.75*ch0 - 0.25*ch1
        val m = MutableList(12) { j -> MutableList(16) { i -> if (j == i) 1.0 else 0.0 } }
        m[0] = MutableList(16) { 0.0 }.also { it[0] = 0.5; it[1] = 0.25; it[12] = 0.25 }
        m[1] = MutableList(16) { 0.0 }.also { it[0] = 0.75; it[1] = -0.25 }
        val cfg = Bus16Config.passthrough().copy(matrix = m.map { it.toList() })
        val pipeline = Bus16Pipeline(cfg)
        val block = AudioBlock16(256)
        for (b in 0 until 4) {
            for (i in 0 until 256) {
                block.planes[0][i] = 0.25f
                block.planes[1][i] = 0.5f
                block.planes[12][i] = -0.25f
                for (c in 2 until 12) block.planes[c][i] = 0f
                block.planes[13][i] = 0f; block.planes[14][i] = 0f; block.planes[15][i] = 0f
            }
            block.setFrames(256)
            pipeline.processBus16Block(block)
        }
        val shorts = Bus16TestSupport.packetPayloadShorts(pipeline.drainPacketToArray()!!)
        val expected0 = (0.5 * 0.25 + 0.25 * 0.5 + 0.25 * -0.25) * 32768.0 // 0.1875*32768 = 6144
        val expected1 = (0.75 * 0.25 - 0.25 * 0.5) * 32768.0 // 0.0625*32768 = 2048
        for (f in 0 until 1024) {
            assertEquals(expected0.toInt(), shorts[f * 12 + 0].toInt())
            assertEquals(expected1.toInt(), shorts[f * 12 + 1].toInt())
            for (c in 2 until 12) assertEquals(0, shorts[f * 12 + c].toInt())
        }
    }

    @Test
    fun hotMatrixUpdateTakesEffectAtBlockBoundary() {
        val pipeline = Bus16Pipeline(Bus16Config.passthrough())
        val block = AudioBlock16(256)
        for (i in 0 until 256) {
            block.planes[0][i] = 0.25f
            block.planes[1][i] = 0.5f
        }
        block.setFrames(256)
        pipeline.processBus16Block(block) // block 0: identity -> out0=0.25, out1=0.5

        val m = MutableList(12) { j -> MutableList(16) { i -> if (j == i) 1.0 else 0.0 } }
        m[0][0] = 0.0; m[0][1] = 0.5 // out0 = 0.5 * ch1
        pipeline.setConfig(Bus16Config.passthrough().copy(matrix = m.map { it.toList() }))
        pipeline.processBus16Block(block) // block 1: new matrix
        pipeline.processBus16Block(block)
        pipeline.processBus16Block(block)
        val shorts = Bus16TestSupport.packetPayloadShorts(pipeline.drainPacketToArray()!!)
        // 第一块仍是旧矩阵
        assertEquals(8192, shorts[0].toInt()) // 0.25*32768
        assertEquals(16384, shorts[1].toInt()) // 0.5*32768
        // 第二块开始是新矩阵：out0 = 0.5*0.5 = 0.25 -> 8192；out1 仍直通 16384
        assertEquals(8192, shorts[256 * 12 + 0].toInt())
        assertEquals(16384, shorts[256 * 12 + 1].toInt())
        assertEquals(8192, shorts[1023 * 12 + 0].toInt())
    }

    @Test
    fun zeroMatrixMutesOutput() {
        val zero = List(12) { List(16) { 0.0 } }
        val cfg = Bus16Config.passthrough().copy(matrix = zero)
        val input = Bus16TestSupport.deterministicPcm16(1024, 12)
        val packets = Bus16Pipeline.renderPcm(cfg, input, 48000, 12, PcmEncoding.PCM_16BIT)
        assertEquals(ThreeDaProtocol.PACKET_BYTES, packets.size)
        val shorts = Bus16TestSupport.packetPayloadShorts(packets)
        assertTrue(shorts.all { it.toInt() == 0 })
    }
}
