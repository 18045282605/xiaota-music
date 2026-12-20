package com.xiaota.engine.android

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class EngineImpl2chTest {

    @Test
    fun openStereoOpens48kOutputAndFiresRouteCallbacks() {
        val out = FakeAudioOutput()
        val factory = FakeAudioOutputFactory(out)
        val engine = EngineImpl(null, factory)
        val routes = ArrayList<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routes.add(status)
            }
        })

        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        assertEquals(EngineSpec.SAMPLE_RATE, factory.openedSampleRate)
        assertEquals(1, factory.openCalls)
        assertTrue(out.isPlaying)
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.STEREO_2CH, s.route)
        assertEquals(48_000, s.sampleRate)
        assertEquals(2, s.outChannels)
        assertEquals(1, routes.size)
        assertEquals(OutputRoute.STEREO_2CH, routes[0].route)

        engine.close()
        assertFalse(engine.status().opened)
        assertEquals(null, engine.status().route)
        assertEquals(1, out.releaseCalls)
        assertEquals(2, routes.size)
        assertEquals(null, routes[1].route)
    }

    @Test
    fun submitPcmRendersThroughDspAndUpdatesMeterAndCounters() {
        val out = FakeAudioOutput()
        val engine = EngineImpl(null, FakeAudioOutputFactory(out))
        assertTrue(engine.open(OutputRoute.STEREO_2CH))

        val frames = 160 * 1024 // ~3.41 s @ 48k，满足 LUFS/truePeak 刷新
        val input = makeStereoPcm16(frames, 48000, 1000.0, 0.1)
        val inputBytes = input.remaining()
        val consumed = engine.submitPcm(input, 48000, 2, PcmEncoding.PCM_16BIT, endOfStream = true)
        assertEquals(inputBytes, consumed)

        val produced = out.bytes()
        assertEquals(frames * 4, produced.size)
        // -20 dBFS 1 kHz 正弦：RMS ≈ -23.01 dBFS，LUFS ≈ -20
        val outRmsDb = rmsDbOfPcm16(produced)
        assertTrue("outRmsDb=$outRmsDb", abs(outRmsDb - (-23.01)) < 0.8)

        val m = engine.meter()
        assertTrue("rmsL=${m.rmsDb[0]}", abs(m.rmsDb[0] - (-23.01)) < 0.8)
        assertTrue("rmsR=${m.rmsDb[1]}", abs(m.rmsDb[1] - (-23.01)) < 0.8)
        assertTrue("lufsM=${m.lufsM}", abs(m.lufsM - (-20.0)) < 1.2)
        assertTrue("truePeak=${m.truePeakDb}", m.truePeakDb > -21.5 && m.truePeakDb < -18.0)
        for (i in 2 until EngineSpec.OUT_CHANNELS) {
            assertEquals(-120.0, m.rmsDb[i], 0.0)
            assertEquals(-120.0, m.peakDb[i], 0.0)
        }
        assertTrue(m.packetsWritten > 0)
        val s = engine.status()
        assertTrue(s.packetsWritten > 0)
        assertTrue(s.packetsDrained > 0)
        val json = engine.diagnosticsJson()
        assertTrue(json.contains("\"route\":\"STEREO_2CH\""))
        assertTrue(json.contains("\"lufs\":"))
    }

    @Test
    fun submitPcmResamples44kLocalAudioAndMasterVolumeIsDigitalAttenuation() {
        val out = FakeAudioOutput()
        val engine = EngineImpl(null, FakeAudioOutputFactory(out))
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        engine.setMasterVolume(0.5f)

        val frames44 = 44100
        val input = makeStereoPcm16(frames44, 44100, 1000.0, 0.5)
        val consumed = engine.submitPcm(input, 44100, 2, PcmEncoding.PCM_16BIT, endOfStream = true)
        assertEquals(frames44 * 4, consumed)

        val produced = out.bytes()
        // 1 s @ 44.1k -> 1 s @ 48k，且末级数字衰减 0.5（-6.02 dB）
        assertEquals(48000 * 4, produced.size)
        val rmsDb = rmsDbOfPcm16(produced)
        val expected = 20.0 * kotlin.math.log10(0.5 * 0.5 / kotlin.math.sqrt(2.0))
        assertTrue("rmsDb=$rmsDb expected=$expected", abs(rmsDb - expected) < 0.8)
    }

    @Test
    fun applyPresetRunsCurveGuardAndRecordsActivePreset() {
        val engine = EngineImpl(null, FakeAudioOutputFactory(FakeAudioOutput()))
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(
            peq = listOf(PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)),
        )
        val preset = TuningPreset(id = "hot-preset", channels = channels)
        val report = engine.applyPreset(preset)
        assertTrue(report.ok)
        assertTrue(report.maxPeakDb <= 8.0 + 1e-6)
        assertTrue(report.modalMaxDb <= 7.0 + 1e-6)
        assertEquals("hot-preset", engine.status().activePresetId)

        val flat = engine.applyPreset(TuningPreset(id = "flat"))
        assertTrue(flat.ok)
        assertEquals("flat", engine.status().activePresetId)
    }

    @Test
    fun routingModeChangeFiresRouteChangedOnlyWhenStatusChanges() {
        val engine = EngineImpl(null, FakeAudioOutputFactory(FakeAudioOutput()))
        val routes = ArrayList<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routes.add(status)
            }
        })
        engine.setRoutingMode(RoutingMode.STEREO_2CH)
        assertEquals(1, routes.size)
        assertEquals(RoutingMode.STEREO_2CH, routes[0].routingMode)
        engine.setRoutingMode(RoutingMode.STEREO_2CH)
        assertEquals(1, routes.size) // 无状态变化不重复触发
        engine.setRoutingMode(RoutingMode.AUTO)
        assertEquals(2, routes.size)
        assertEquals(RoutingMode.AUTO, routes[1].routingMode)
    }

    @Test
    fun submitPcmBeforeOpenReturnsZero() {
        val engine = EngineImpl(null, FakeAudioOutputFactory(FakeAudioOutput()))
        val buf = makeConstantStereoPcm16(16, 0.1)
        assertEquals(0, engine.submitPcm(buf))
    }

    @Test
    fun openFailureReportsReasonAndDoesNotOpen() {
        val factory = object : AudioOutputFactory {
            override fun open(sampleRate: Int, attributes: android.media.AudioAttributes?, sessionId: Int): AudioOutput? = null
        }
        val engine = EngineImpl(null, factory)
        assertFalse(engine.open(OutputRoute.STEREO_2CH))
        val s = engine.status()
        assertFalse(s.opened)
        assertEquals(null, s.route)
        assertNotNull(s.fallbackReason)
        assertEquals(s.fallbackReason, s.lastError)
    }

    @Test
    fun submitPcmAcceptsFloatMonoInput() {
        val out = FakeAudioOutput()
        val engine = EngineImpl(null, FakeAudioOutputFactory(out))
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        val input = ByteBuffer.allocate(4 * 16).order(ByteOrder.LITTLE_ENDIAN)
        repeat(16) { input.putFloat(0.25f) }
        input.flip()
        val consumed = engine.submitPcm(input, 48000, 1, PcmEncoding.PCM_FLOAT, endOfStream = true)
        assertEquals(64, consumed)
        val shorts = pcm16BytesToShorts(out.bytes())
        assertEquals(16 * 2, shorts.size)
        for (s in shorts) {
            assertTrue("sample=$s", abs(s.toInt() - 8192) <= 2)
        }
    }
}
