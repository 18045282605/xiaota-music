package com.xiaota.engine.android

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.CrossoverCfg
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.api.UpmixCfg
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class EngineImpl3daTest {

    private fun threeDaOut(): FakeAudioOutput =
        FakeAudioOutput(bufferSizeBytes = ThreeDaProtocol.PACKET_BYTES * 6, deviceAddress = "bus10_3da_out")

    private fun stereoOut(): FakeAudioOutput = FakeAudioOutput(bufferSizeBytes = 16384)

    @Test
    fun openThreeDaUsesReal12chPathAndSubmitPcmWritesPacket() {
        val tOut = threeDaOut()
        val factory = FakeAudioOutputFactory(output = stereoOut(), threeDaOutput = tOut)
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })
        val routes = ArrayList<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routes.add(status)
            }
        })

        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(0, factory.openCalls)
        assertTrue(tOut.isPlaying)
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.THREE_DA_12CH, s.route)
        assertEquals(EngineSpec.SAMPLE_RATE, s.sampleRate)
        assertEquals(EngineSpec.OUT_CHANNELS, s.outChannels)
        assertNull(s.fallbackReason)
        assertEquals(1, routes.size)
        assertEquals(OutputRoute.THREE_DA_12CH, routes[0].route)

        val consumed = engine.submitPcm(
            makeConstantStereoPcm16(1024, 0.25),
            48000,
            2,
            PcmEncoding.PCM_16BIT,
            endOfStream = true,
        )
        assertEquals(1024 * 4, consumed)
        val bytes = tOut.bytes()
        assertEquals(ThreeDaProtocol.PACKET_BYTES, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(ThreeDaProtocol.MAGIC, b.getInt(0))
        assertEquals(19824, b.getInt(24))
        assertEquals(1024, b.getInt(19872))
        assertEquals(8192, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET).toInt())
        assertEquals(8192, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + 2).toInt())
        assertEquals(0, b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + 4).toInt())

        val st = engine.status()
        assertEquals(1L, st.packetsWritten)
        assertEquals(1L, st.packetsDrained)
        val m = engine.meter()
        assertTrue("rmsL=${m.rmsDb[0]}", abs(m.rmsDb[0] - (-12.04)) < 0.8)
        assertTrue("rmsR=${m.rmsDb[1]}", abs(m.rmsDb[1] - (-12.04)) < 0.8)
        for (i in 2 until EngineSpec.OUT_CHANNELS) assertEquals(-120.0, m.rmsDb[i], 0.0)

        val report = engine.selfTest()
        assertTrue(report.passed)
        assertEquals(OutputRoute.THREE_DA_12CH, report.route)
        assertTrue(report.details.any { it.contains("THREE_DA_12CH") })
        assertTrue(report.details.any { it.contains("packet=44472") })
        assertTrue(report.details.any { it.contains("probe18") })

        engine.close()
        assertFalse(engine.status().opened)
        assertNull(engine.status().route)
        assertEquals(1, tOut.releaseCalls)
        assertEquals(2, routes.size)
    }

    @Test
    fun packetizerParametersStayConfigurableThroughEngine() {
        val tOut = threeDaOut()
        val factory = FakeAudioOutputFactory(output = stereoOut(), threeDaOutput = tOut)
        val engine = EngineImpl(null, factory, {
            ThreeDaPacketizer(dither = false, metaFrames = 826, payloadFrames = 8)
        })
        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        val consumed = engine.submitPcm(
            makeConstantStereoPcm16(8, 0.5),
            48000,
            2,
            PcmEncoding.PCM_16BIT,
            endOfStream = true,
        )
        assertEquals(8 * 4, consumed)
        val bytes = tOut.bytes()
        assertEquals(19896 + 8 * 24, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(8, b.getInt(19872))
        assertEquals(16384, b.getShort(19896).toInt())
        assertEquals(1L, engine.status().packetsWritten)
    }

    @Test
    fun applyPresetStillRunsGuardsAndAppliesFlFrOnThreeDa() {
        val tOut = threeDaOut()
        val factory = FakeAudioOutputFactory(output = stereoOut(), threeDaOutput = tOut)
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })
        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))

        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(
            peq = listOf(PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)),
        )
        val report = engine.applyPreset(TuningPreset(id = "hot-preset", channels = channels))
        assertTrue(report.ok)
        assertTrue(report.maxPeakDb <= 8.0 + 1e-6)
        assertTrue(report.modalMaxDb <= 7.0 + 1e-6)
        assertEquals("hot-preset", engine.status().activePresetId)

        val flatChannels = TuningPreset.defaultChannels().toMutableList()
        flatChannels[0] = ChannelParams(index = 0, gainDb = -6.0206)
        flatChannels[1] = ChannelParams(index = 1, polarity = -1)
        val flatReport = engine.applyPreset(TuningPreset(id = "flat", channels = flatChannels))
        assertTrue(flatReport.ok)
        assertEquals("flat", engine.status().activePresetId)

        engine.submitPcm(makeConstantStereoPcm16(1024, 0.25), 48000, 2, PcmEncoding.PCM_16BIT, true)
        val b = ByteBuffer.wrap(tOut.bytes()).order(ByteOrder.LITTLE_ENDIAN)
        val fl = b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET).toInt()
        val fr = b.getShort(ThreeDaProtocol.PAYLOAD_OFFSET + 2).toInt()
        assertTrue("fl=$fl", abs(fl - 4096) <= 4)
        assertTrue("fr=$fr", abs(fr + 8192) <= 4)
    }

    @Test
    fun applyPresetUpmixSafeFillsAllTwelveChannelsAndMeterReportsThem() {
        val tOut = threeDaOut()
        val factory = FakeAudioOutputFactory(output = stereoOut(), threeDaOutput = tOut)
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })
        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))

        val preset = TuningPreset(
            id = "upmix-safe",
            upmix = UpmixCfg(mode = "safe", widthDb = 0.0, heightMode = "decorrelated"),
            crossover = CrossoverCfg(type = "none"),
        )
        assertTrue(engine.applyPreset(preset).ok)

        val frames = 1024
        val input = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val t = 2.0 * kotlin.math.PI * 3000.0 * i / 48000.0
            input.putShort((0.1 * kotlin.math.sin(t) * 32767.0).toInt().toShort())
            input.putShort((0.05 * kotlin.math.sin(t) * 32767.0).toInt().toShort())
        }
        input.flip()
        assertEquals(frames * 4, engine.submitPcm(input, 48000, 2, PcmEncoding.PCM_16BIT, endOfStream = true))

        val m = engine.meter()
        for (c in 0 until EngineSpec.OUT_CHANNELS) {
            assertTrue("ch$c rms=${m.rmsDb[c]}", m.rmsDb[c] > -120.0)
        }
        val b = ByteBuffer.wrap(tOut.bytes()).order(ByteOrder.LITTLE_ENDIAN)
        // 上混 safe 后 FC/LFE/SL/SR 等通道在包内应有非零样本
        var nonZero = 0
        for (i in 0 until frames) {
            val base = ThreeDaProtocol.PAYLOAD_OFFSET + i * 24
            if (b.getShort(base + 4).toInt() != 0) nonZero++
        }
        assertTrue("FC payload should be non-zero", nonZero > 0)
    }

    @Test
    fun openFailureKeepsFallbackAndLockSemantics() {
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = null)
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })
        val routes = ArrayList<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routes.add(status)
            }
        })

        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val failed = engine.status()
        assertFalse(failed.opened)
        assertNull(failed.route)
        val reason1 = failed.fallbackReason
        assertNotNull(reason1)
        assertTrue(reason1!!.contains("bus10_3da_out"))
        assertEquals(1, factory.openThreeDaCalls)

        // AUTO 下本次进程锁 2ch
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        assertTrue(engine.status().fallbackReason!!.contains("locked"))
        assertEquals(1, factory.openThreeDaCalls)

        // 显式切 THREE_DA 清锁并重试
        engine.setRoutingMode(RoutingMode.THREE_DA)
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val reason2 = engine.status().fallbackReason!!
        assertFalse(reason2.contains("locked"))
        assertEquals(2, factory.openThreeDaCalls)

        // 调用方回退 open(STEREO_2CH)：保留 degradedReason，自检通过并标 degraded
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        val s = engine.status()
        assertEquals(OutputRoute.STEREO_2CH, s.route)
        assertEquals(reason2, s.fallbackReason)
        assertTrue(routes.last().route == OutputRoute.STEREO_2CH)
        assertEquals(reason2, routes.last().fallbackReason)
        val report = engine.selfTest()
        assertTrue(report.passed)
        assertTrue(report.degraded)
        assertEquals(reason2, report.degradedReason)
    }

    private class SequencedThreeDaFactory(
        private val stereo: AudioOutput,
        private val threeDaOutputs: List<AudioOutput?>,
    ) : AudioOutputFactory {
        var openCalls = 0
        var openThreeDaCalls = 0

        override fun open(
            sampleRate: Int,
            attributes: android.media.AudioAttributes?,
            sessionId: Int,
        ): AudioOutput? {
            openCalls++
            return stereo
        }

        override fun openThreeDa(
            sampleRate: Int,
            attributes: android.media.AudioAttributes?,
            sessionId: Int,
        ): AudioOutput? {
            val index = openThreeDaCalls
            openThreeDaCalls++
            return if (index < threeDaOutputs.size) threeDaOutputs[index] else threeDaOutputs.lastOrNull()
        }
    }

    @Test
    fun selfTestFailureRebuildsThreeDaTrackAndRetriesOnce() {
        val dead = threeDaOut()
        dead.failWriteCode = -6 // 模拟冷启轨道被摘除（dead IAudioTrack）
        val healthy = threeDaOut()
        val factory = SequencedThreeDaFactory(stereoOut(), listOf(dead, healthy, healthy))
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })

        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        assertEquals(1, factory.openThreeDaCalls)

        val report = engine.selfTest()
        assertTrue("report=$report", report.passed)
        assertEquals(OutputRoute.THREE_DA_12CH, report.route)
        assertEquals(150, report.packetsWritten)
        assertEquals(2, factory.openThreeDaCalls)
        assertEquals(1, dead.releaseCalls)
        assertEquals(150L * ThreeDaProtocol.PACKET_BYTES, healthy.bytes().size.toLong())
        assertTrue(report.details.any { it.contains("rebuilt 3DA track and retried once: passed") })
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.THREE_DA_12CH, s.route)
        assertNull(s.fallbackReason)
        assertNull(s.lastError)
    }

    @Test
    fun selfTestRebuildFailureDoesNotLockFailedThisBoot() {
        val dead = threeDaOut()
        dead.failWriteCode = -6
        val healthy = threeDaOut()
        val factory = SequencedThreeDaFactory(stereoOut(), listOf(dead, null, healthy))
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })

        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        val report = engine.selfTest()
        assertFalse(report.passed)
        assertTrue(report.details.any { it.contains("3DA track rebuild failed") })
        assertTrue(engine.status().lastError?.contains("rebuild failed") == true)
        assertEquals(2, factory.openThreeDaCalls)

        // 未锁 failedThisBoot：AUTO 下再次 open(THREE_DA) 仍真正尝试建轨并可恢复，而不是 locked 短路。
        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        assertEquals(3, factory.openThreeDaCalls)
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.THREE_DA_12CH, s.route)
        assertNull(s.fallbackReason)
    }

    @Test
    fun runtimeThreeDaWriteFailureLocksStereoAndFiresCallbacks() {
        val tOut = threeDaOut()
        tOut.failWriteCode = -101
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val engine = EngineImpl(null, factory, { ThreeDaPacketizer(dither = false) })
        val events = ArrayList<String>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                events.add("route:${status.route}:${status.fallbackReason}")
            }

            override fun onFallbackResync(positionUs: Long) {
                events.add("resync:$positionUs")
            }
        })
        assertTrue(engine.open(OutputRoute.THREE_DA_12CH))
        events.clear()

        engine.submitPcm(makeConstantStereoPcm16(1024, 0.25), 48000, 2, PcmEncoding.PCM_16BIT, true)
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.STEREO_2CH, s.route)
        assertTrue(s.fallbackReason!!.contains("3DA write failed (-101)"))
        assertEquals(2, events.size)
        assertTrue(events[0].startsWith("route:STEREO_2CH:3DA write failed (-101)"))
        assertTrue(events[1].startsWith("resync:"))
        assertEquals(1, tOut.releaseCalls)
        assertEquals(1, factory.openCalls)

        // 回退后 2ch 直推可用
        engine.submitPcm(makeConstantStereoPcm16(1024, 0.25), 48000, 2, PcmEncoding.PCM_16BIT, true)
        assertEquals(1024 * 4, sOut.bytes().size)

        // 本次进程锁 2ch：AUTO 下再试 3DA 仍失败且不重开设备
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        assertTrue(engine.status().fallbackReason!!.contains("locked"))
        assertEquals(1, factory.openThreeDaCalls)
    }
}
