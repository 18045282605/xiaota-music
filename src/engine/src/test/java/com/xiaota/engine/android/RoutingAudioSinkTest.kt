package com.xiaota.engine.android

import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RoutingAudioSinkTest {

    private fun format(): Format = Format.Builder()
        .setSampleRate(48000)
        .setChannelCount(2)
        .setPcmEncoding(PcmEncoding.PCM_16BIT)
        .build()

    private fun threeDaOut(): FakeAudioOutput =
        FakeAudioOutput(bufferSizeBytes = ThreeDaProtocol.PACKET_BYTES * 6, deviceAddress = "bus10_3da_out")

    private fun stereoOut(): FakeAudioOutput = FakeAudioOutput(bufferSizeBytes = 16384)

    @Test
    fun autoConfigurePrefersThreeDaWhenDeviceAvailable() {
        val tOut = threeDaOut()
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val events = ArrayList<String>()
        val sink = RoutingAudioSink(
            outputFactory = factory,
            fallbackResync = { events.add("resync:$it") },
            initialMode = RoutingMode.AUTO,
            onRouteChanged = { r, reason -> events.add("route:$r:$reason") },
            nanoTime = { 0L },
            dither = false,
        )
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.THREE_DA_12CH, sink.route)
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(0, factory.openCalls)
        assertFalse(sink.failedThisBoot)
        assertTrue(events.any { it.startsWith("route:THREE_DA_12CH") })
        sink.play()
        assertTrue(sink.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        assertEquals(ThreeDaProtocol.PACKET_BYTES, tOut.bytes().size)
        assertEquals(0, sOut.bytes().size)
    }

    @Test
    fun threeDaOpenFailureFallsBackToStereoAndLocksUntilExplicitModeChange() {
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = null)
        val sink = RoutingAudioSink(factory, fallbackResync = null, initialMode = RoutingMode.AUTO, nanoTime = { 0L })
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertTrue(sink.failedThisBoot)
        assertNotNull(sink.fallbackReason)
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(1, factory.openCalls)

        sink.play()
        assertTrue(sink.handleBuffer(makeConstantStereoPcm16(1024, 0.25), 0L, 1))
        assertEquals(1024 * 4, sOut.bytes().size)

        // AUTO 锁本次进程：再次 configure 不再尝试 3DA
        sink.reset()
        assertTrue(sink.failedThisBoot)
        sink.configure(format(), 0, null)
        assertEquals(1, factory.openThreeDaCalls)
        assertEquals(2, factory.openCalls)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)

        // 显式切 THREE_DA 清锁，下次 configure 重试 3DA
        sink.setRoutingMode(RoutingMode.THREE_DA)
        assertFalse(sink.failedThisBoot)
        sink.configure(format(), 0, null)
        assertEquals(2, factory.openThreeDaCalls)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertTrue(sink.failedThisBoot)
    }

    @Test
    fun stereoModeNeverAttemptsThreeDa() {
        val sOut = stereoOut()
        val tOut = threeDaOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val sink = RoutingAudioSink(factory, null, RoutingMode.STEREO_2CH, nanoTime = { 0L })
        sink.configure(format(), 0, null)
        assertEquals(0, factory.openThreeDaCalls)
        assertEquals(1, factory.openCalls)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertFalse(sink.failedThisBoot)
    }

    @Test
    fun runtimeThreeDaWriteFailureSwitchesToStereoAndFiresCallbacksInOrder() {
        val tOut = threeDaOut()
        tOut.failWriteCode = -101
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val events = ArrayList<String>()
        val sink = RoutingAudioSink(
            outputFactory = factory,
            fallbackResync = { events.add("resync:$it") },
            initialMode = RoutingMode.AUTO,
            onRouteChanged = { r, _ -> events.add("route:$r") },
            nanoTime = { 0L },
            dither = false,
        )
        sink.configure(format(), 0, null)
        sink.play()
        events.clear()

        val input = makeConstantStereoPcm16(1024, 0.25)
        assertTrue(sink.handleBuffer(input, 1_000_000L, 1))
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertTrue(sink.failedThisBoot)
        assertNotNull(sink.fallbackReason)
        assertTrue(sink.fallbackReason!!.contains("-101"))
        assertEquals(2, events.size)
        assertTrue(events[0].startsWith("route:STEREO_2CH"))
        assertTrue(events[1].startsWith("resync:"))
        val posUs = events[1].substringAfter("resync:").toLong()
        assertTrue("posUs=$posUs", posUs in 900_000L..1_100_000L)
        // 回退后当前输入包继续由 2ch sink 输出
        assertEquals(1024 * 4, sOut.bytes().size)
        assertEquals(1, factory.openCalls)

        // 运行期回退也锁本次进程
        sink.reset()
        sink.configure(format(), 0, null)
        assertEquals(1, factory.openThreeDaCalls)
    }

    @Test
    fun runtimeWatchdogTimeoutFallsBackButNotPlayingBlockDoesNot() {
        var now = 0L
        val tOut = threeDaOut()
        tOut.maxWritePerCall = 0
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val events = ArrayList<String>()
        val sink = RoutingAudioSink(
            outputFactory = factory,
            fallbackResync = { events.add("resync:$it") },
            initialMode = RoutingMode.AUTO,
            onRouteChanged = { r, _ -> events.add("route:$r") },
            nanoTime = { now },
            dither = false,
        )
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.THREE_DA_12CH, sink.route)
        events.clear()

        // 未 playing 阻塞 > 6 s 不得误判（冷启预缓冲场景）
        val input = makeConstantStereoPcm16(1024, 0.0)
        assertFalse(sink.handleBuffer(input, 0L, 1))
        now = 10_000_000_000L
        assertFalse(sink.handleBuffer(input, 0L, 1))
        assertEquals(OutputRoute.THREE_DA_12CH, sink.route)
        assertTrue(events.isEmpty())

        // playing 后阻塞 > 6 s 触发看门狗回退
        sink.flush()
        sink.play()
        now = 20_000_000_000L
        val playing = makeConstantStereoPcm16(1024, 0.0)
        assertFalse(sink.handleBuffer(playing, 0L, 1))
        now = 26_001_000_000L
        val result = sink.handleBuffer(playing, 0L, 1)
        // 回退到 2ch 并继续处理当前输入包
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertTrue(sink.failedThisBoot)
        assertTrue(events.any { it.startsWith("route:STEREO_2CH") })
        assertTrue(events.any { it.startsWith("resync:") })
        assertTrue(result)
        assertEquals(1024 * 4, sOut.bytes().size)
    }

    @Test
    fun setRoutingModeOnlyTakesEffectOnNextConfigure() {
        val tOut = threeDaOut()
        val sOut = stereoOut()
        val factory = FakeAudioOutputFactory(output = sOut, threeDaOutput = tOut)
        val sink = RoutingAudioSink(factory, null, RoutingMode.STEREO_2CH, nanoTime = { 0L })
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertEquals(0, factory.openThreeDaCalls)

        sink.setRoutingMode(RoutingMode.THREE_DA)
        // 只写偏好，播放中的当前 sink 不立即切换
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertEquals(0, factory.openThreeDaCalls)

        // reconfigure 后才选新路由
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.THREE_DA_12CH, sink.route)
        assertEquals(1, factory.openThreeDaCalls)
    }
}
