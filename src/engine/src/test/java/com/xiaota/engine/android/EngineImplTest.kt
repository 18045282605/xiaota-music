package com.xiaota.engine.android

import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineMode
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.TuningPreset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineImplTest {

    @Test
    fun initialStatusFollowsContractDefaults() {
        val engine = EngineImpl()
        val s = engine.status()
        assertFalse(s.opened)
        assertNull(s.route)
        assertEquals(RoutingMode.AUTO, s.routingMode)
        assertEquals(EngineMode.HYBRID, s.engineMode)
        assertEquals(EngineSpec.SAMPLE_RATE, s.sampleRate)
        assertEquals(EngineSpec.OUT_CHANNELS, s.outChannels)
        assertEquals(false, s.factorySdkAvailable)
        assertEquals(EngineSpec.API_VERSION, engine.apiVersion)
    }

    @Test
    fun openStereoCloseLifecycleAndCallbacks() {
        val engine = EngineImpl()
        val routeEvents = mutableListOf<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routeEvents.add(status)
            }
        })

        assertTrue(engine.open(OutputRoute.STEREO_2CH, 48000))
        val opened = engine.status()
        assertTrue(opened.opened)
        assertEquals(OutputRoute.STEREO_2CH, opened.route)
        assertNull(opened.fallbackReason)
        assertEquals(1, routeEvents.size)
        assertEquals(OutputRoute.STEREO_2CH, routeEvents.last().route)

        engine.close()
        val closed = engine.status()
        assertFalse(closed.opened)
        assertNull(closed.route)
        assertEquals(2, routeEvents.size)
        assertNull(routeEvents.last().route)

        // 注销回调后不再收到事件
        engine.setCallbacks(null)
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        assertEquals(2, routeEvents.size)
    }

    @Test
    fun openThreeDaFailsExplicitlyAndLatchesStereoForAuto() {
        val engine = EngineImpl()
        val events = mutableListOf<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                events.add(status)
            }
        })

        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val failed = engine.status()
        assertFalse(failed.opened)
        assertNull(failed.route)
        assertNotNull(failed.fallbackReason)
        assertTrue(failed.fallbackReason!!.isNotEmpty())
        assertEquals(1, events.size)

        // AUTO 下本次进程锁 2ch，再试 3DA 仍失败并给出锁定原因
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        assertTrue(engine.status().fallbackReason!!.contains("locked"))

        // 显式切到 THREE_DA 清锁；再回到骨架失败原因（非锁定）
        engine.setRoutingMode(RoutingMode.THREE_DA)
        assertEquals(RoutingMode.THREE_DA, engine.status().routingMode)
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val reason = engine.status().fallbackReason!!
        assertFalse(reason.contains("locked"))
        assertTrue(reason.contains("3DA"))
        assertTrue(reason.contains("bus10_3da_out"))
    }

    @Test
    fun presetEngineModeAndVolumeAreStored() {
        val engine = EngineImpl()
        val preset = TuningPreset(id = "cabin-test")
        val report = engine.applyPreset(preset)
        assertTrue(report.ok)
        assertEquals("cabin-test", engine.status().activePresetId)

        engine.setEngineMode(EngineMode.FACTORY_BASE)
        assertEquals(EngineMode.FACTORY_BASE, engine.status().engineMode)
        engine.setRoutingMode(RoutingMode.STEREO_2CH)
        assertEquals(RoutingMode.STEREO_2CH, engine.status().routingMode)

        engine.setMasterVolume(2.0f)
        engine.setMasterVolume(-1.0f)
        engine.setMasterVolume(0.5f)
    }

    @Test
    fun runtimeFallbackNotifiesRouteAndResyncPosition() {
        val engine = EngineImpl()
        val events = mutableListOf<String>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                events.add("route:${status.route}")
            }

            override fun onFallbackResync(positionUs: Long) {
                events.add("resync:$positionUs")
            }
        })
        engine.open(OutputRoute.STEREO_2CH)
        events.clear()

        engine.fallbackToStereo("write failed (-101)", 42_000_000L)
        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.STEREO_2CH, s.route)
        assertEquals("write failed (-101)", s.fallbackReason)
        assertEquals(listOf("route:STEREO_2CH", "resync:42000000"), events)

        // 运行期回退到 2ch 是合法降级态：自检通过，但用 degradedReason 标注原因。
        val report = engine.selfTest()
        assertTrue(report.passed)
        assertEquals(OutputRoute.STEREO_2CH, report.route)
        assertTrue(report.degraded)
        assertEquals("write failed (-101)", report.degradedReason)
        assertTrue(report.details.any { it.contains("write failed (-101)") })
    }

    @Test
    fun callbackExceptionsDoNotBreakEngine() {
        val engine = EngineImpl()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) = throw IllegalStateException("boom")
            override fun onFallbackResync(positionUs: Long) = throw IllegalStateException("boom")
        })
        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        assertEquals(OutputRoute.STEREO_2CH, engine.status().route)
        engine.fallbackToStereo("x", 1L)
        assertEquals(OutputRoute.STEREO_2CH, engine.status().route)
        val report = engine.selfTest()
        assertTrue(report.passed)
        assertTrue(report.degraded)
        assertEquals("x", report.degradedReason)
        assertTrue(report.details.isNotEmpty())
    }

    @Test
    fun selfTestPassesOnOpenStereoAndFailsBeforeOpen() {
        val engine = EngineImpl()
        val before = engine.selfTest()
        assertFalse(before.passed)
        assertFalse(before.degraded)
        assertNull(before.degradedReason)
        assertTrue(before.details.any { it.contains("not opened") })

        assertTrue(engine.open(OutputRoute.STEREO_2CH))
        val report = engine.selfTest()
        assertTrue(report.passed)
        assertEquals(OutputRoute.STEREO_2CH, report.route)
        assertFalse(report.degraded)
        assertNull(report.degradedReason)
        assertTrue(report.details.any { it.contains("2ch PCM16 output is ready") })
        assertTrue(report.details.any { it.contains("legal") })
    }

    @Test
    fun selfTestFailsWhen3daOpenFails() {
        val engine = EngineImpl()
        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val failedReason = engine.status().fallbackReason!!
        val report = engine.selfTest()
        assertFalse(report.passed)
        assertNull(report.route)
        assertFalse(report.degraded)
        assertNull(report.degradedReason)
        assertTrue(report.details.any { it.contains("3DA") })
        assertTrue(report.details.any { it.contains(failedReason) })
    }

    @Test
    fun threeDaFailureThenStereoOpenKeepsDegradedReasonAndPassesSelfTest() {
        val engine = EngineImpl()
        val routes = ArrayList<EngineStatus>()
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                routes.add(status)
            }
        })

        assertFalse(engine.open(OutputRoute.THREE_DA_12CH))
        val failedReason = engine.status().fallbackReason!!
        assertTrue(engine.open(OutputRoute.STEREO_2CH))

        val s = engine.status()
        assertTrue(s.opened)
        assertEquals(OutputRoute.STEREO_2CH, s.route)
        assertEquals(failedReason, s.fallbackReason)
        assertTrue(routes.isNotEmpty())
        assertEquals(OutputRoute.STEREO_2CH, routes.last().route)
        assertEquals(failedReason, routes.last().fallbackReason)

        val report = engine.selfTest()
        assertTrue(report.passed)
        assertEquals(OutputRoute.STEREO_2CH, report.route)
        assertTrue(report.degraded)
        assertEquals(failedReason, report.degradedReason)
        assertTrue(report.details.any { it.contains(failedReason) })
    }

    @Test
    fun selfTestFailsWhenStereoOpenFails() {
        val factory = object : AudioOutputFactory {
            override fun open(
                sampleRate: Int,
                attributes: android.media.AudioAttributes?,
                sessionId: Int,
            ): AudioOutput? = null
        }
        val engine = EngineImpl(null, factory)
        assertFalse(engine.open(OutputRoute.STEREO_2CH))
        val report = engine.selfTest()
        assertFalse(report.passed)
        assertNull(report.route)
        assertFalse(report.degraded)
        assertTrue(report.details.any { it.contains("2ch AudioTrack open failed") })
    }

    @Test
    fun diagnosticsJsonIsSanitizedAndComplete() {
        val engine = EngineImpl()
        engine.open(OutputRoute.STEREO_2CH)
        engine.applyPreset(TuningPreset(id = "p1"))
        val text = engine.diagnosticsJson()
        val obj = Json.parseToJsonElement(text).jsonObject
        assertEquals(EngineSpec.API_VERSION.toString(), obj.getValue("apiVersion").jsonPrimitive.content)
        assertEquals("STEREO_2CH", obj.getValue("route").jsonPrimitive.content)
        assertEquals("AUTO", obj.getValue("routingMode").jsonPrimitive.content)
        assertEquals("HYBRID", obj.getValue("engineMode").jsonPrimitive.content)
        assertEquals("p1", obj.getValue("activePresetId").jsonPrimitive.content)
        for (key in listOf(
            "sampleRate", "packetsWritten", "underruns", "shortWrites",
            "lufs", "truePeakDb", "factorySdkAvailable", "lastError",
        )) {
            assertTrue("missing $key in $text", obj.containsKey(key))
        }
        assertFalse(text.contains("/home/"))
        assertFalse(text.contains("token"))
    }
}
