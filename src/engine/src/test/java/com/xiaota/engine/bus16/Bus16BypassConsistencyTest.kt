package com.xiaota.engine.bus16

import com.xiaota.engine.bus16.Bus16TestSupport.leCopy
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** 第 5 节 #5：旁路一致性（16ch 默认直通 vs 12ch 参考路径，误差 0 LSB）。 */
class Bus16BypassConsistencyTest {

    @Test
    fun fullRangePcm16PassthroughIsZeroLsbError() {
        val frames = 3072 // 3 packets
        val input = Bus16TestSupport.deterministicPcm16(frames, 12)
        val ref = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = false,
        )
        val out = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(ref, out)
        val refShorts = Bus16TestSupport.packetsToShorts(ref)
        val outShorts = Bus16TestSupport.packetsToShorts(out)
        var maxErr = 0
        for (i in refShorts.indices) {
            val d = kotlin.math.abs(refShorts[i].toInt() - outShorts[i].toInt())
            if (d > maxErr) maxErr = d
        }
        assertEquals(0, maxErr)
    }

    @Test
    fun floatInputPassthroughIsZeroLsbError() {
        val frames = 1024
        val input = Bus16TestSupport.makePcmFloat(frames, 12) { f, c ->
            (0.4 * sin(2.0 * PI * (200.0 + c * 50.0) * f / 48000.0)).toFloat()
        }
        val ref = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_FLOAT, dither = false,
        )
        val out = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 48000, 12, PcmEncoding.PCM_FLOAT,
        )
        assertArrayEquals(ref, out)
    }

    @Test
    fun sixAndEightChannelSourcesMatchReferenceMappings() {
        for (ch in listOf(2, 6, 8)) {
            val frames = 1024
            val input = Bus16TestSupport.makePcm16(frames, ch) { f, c ->
                val q = ((f * 53 + c * 311) % 3001) - 1500
                q / 32768.0
            }
            val ref = Bus16TestSupport.reference12chPackets(
                input.leCopy(), 48000, ch, PcmEncoding.PCM_16BIT, dither = false,
            )
            val out = Bus16Pipeline.renderPcm(
                Bus16Config.passthrough(), input.leCopy(), 48000, ch, PcmEncoding.PCM_16BIT,
            )
            assertArrayEquals("sourceChannels=$ch", ref, out)
        }
    }

    @Test
    fun resamplingInputLayerWorksFor44kTo48kAndIsDeterministic() {
        val frames44 = 44100
        val input = Bus16TestSupport.sinePcm16(frames44, 2, 1000.0, 0.25, sampleRate = 44100)
        val out1 = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 44100, 2, PcmEncoding.PCM_16BIT,
        )
        val out2 = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 44100, 2, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(out1, out2)
        // 1 s @44.1k → 48000 帧 → 47 包（46×1024=47104，尾包 896 帧补满）
        val packets = Bus16TestSupport.splitPackets(out1)
        assertEquals(47, packets.size)
        val shorts = Bus16TestSupport.packetsToShorts(out1)
        val rms = Bus16TestSupport.rms(shorts, 0, 12, 1000, 46000)
        val expected = 0.25 / kotlin.math.sqrt(2.0)
        org.junit.Assert.assertTrue("rms=$rms expected=$expected", kotlin.math.abs(rms - expected) < 0.01)
    }
}
