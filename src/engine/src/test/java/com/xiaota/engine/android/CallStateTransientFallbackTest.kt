package com.xiaota.engine.android

import androidx.media3.common.Format
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 486/487 通话态口径：蓝牙通话冷启 3DA 被拒（status -38）瞬态回退 2ch，不锁 failedThisBoot；挂断 onRouteReallowed。 */
class CallStateTransientFallbackTest {

    private fun format(): Format = Format.Builder()
        .setSampleRate(48000)
        .setChannelCount(2)
        .setPcmEncoding(PcmEncoding.PCM_16BIT)
        .build()

    @Test
    fun routingAudioSinkCallStateFallbackIsTransientAndHangupTriggersRouteReallowed() {
        val stereo = FakeAudioOutput(bufferSizeBytes = 16384)
        // 通话态 3DA 被拒：openThreeDa 返回 null
        val factory = FakeAudioOutputFactory(output = stereo, threeDaOutput = null)
        var reallowed = 0
        val sink = RoutingAudioSink(
            outputFactory = factory,
            fallbackResync = null,
            initialMode = RoutingMode.AUTO,
            onRouteChanged = { _, _ -> },
            nanoTime = { 0L },
            dither = false,
            onRouteReallowed = { reallowed++ },
        )
        sink.setInCall(true)
        sink.configure(format(), 0, null)
        assertEquals(OutputRoute.STEREO_2CH, sink.route)
        assertTrue("in-call fallback must be transient", sink.transientCallFallback)
        assertFalse("in-call fallback must not lock failedThisBoot", sink.failedThisBoot)
        assertNotNull(sink.fallbackReason)
        assertTrue(sink.fallbackReason!!.contains("in call", ignoreCase = true))

        // 挂断：触发 onRouteReallowed 重载当前曲，且仍不锁 failedThisBoot
        sink.setInCall(false)
        assertEquals(1, reallowed)
        assertFalse(sink.transientCallFallback)
        assertFalse(sink.failedThisBoot)

        // 挂断后 3DA 恢复可用：重新 configure 可重试 3DA（没有失败锁）
        val threeDa = FakeAudioOutput(
            bufferSizeBytes = com.xiaota.engine.core.ThreeDaProtocol.PACKET_BYTES * 6,
            deviceAddress = "bus10_3da_out",
        )
        val factory2 = FakeAudioOutputFactory(output = FakeAudioOutput(), threeDaOutput = threeDa)
        val sink2 = RoutingAudioSink(
            outputFactory = factory2,
            fallbackResync = null,
            initialMode = RoutingMode.AUTO,
            nanoTime = { 0L },
            dither = false,
        )
        sink2.setInCall(true)
        sink2.configure(format(), 0, null) // factory2 此时 threeDaOutput 可用 → 正常走 3DA
        assertEquals(OutputRoute.THREE_DA_12CH, sink2.route)
        assertFalse(sink2.failedThisBoot)
    }

    @Test
    fun engineImplCallStateTransientFallbackAndOnRouteReallowedReloadHook() {
        val stereo = FakeAudioOutput(bufferSizeBytes = 16384)
        val factory = FakeAudioOutputFactory(output = stereo, threeDaOutput = null)
        val engine = EngineImpl(null, factory)
        var reallowed = 0
        var lastStatus: EngineStatus? = null
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                lastStatus = status
            }

            override fun onRouteReallowed() {
                reallowed++
            }
        })
        engine.onCallStateChanged(true)
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        assertTrue("in-call 3DA failure must be transient", engine.status().fallbackReason?.contains("in call") == true)
        // 2ch 合法回退
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        assertEquals(OutputRoute.STEREO_2CH, engine.status().route)
        assertNotNull(lastStatus)
        engine.close()
        // 挂断：onRouteReallowed 通知上层重载当前曲
        engine.onCallStateChanged(false)
        assertEquals(1, reallowed)
    }
}
