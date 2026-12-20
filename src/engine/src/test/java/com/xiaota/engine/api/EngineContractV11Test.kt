package com.xiaota.engine.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineContractV11Test {

    @Test
    fun hybridModeIsPresentAndDefault() {
        assertEquals(EngineMode.HYBRID, EngineMode.DEFAULT)
        assertEquals(EngineMode.HYBRID, EngineStatus().engineMode)
        assertTrue(EngineMode.values().contains(EngineMode.HYBRID))
    }

    @Test
    fun apiVersionIsBumpedForV11AndV12Additions() {
        assertEquals(3, EngineSpec.API_VERSION)
    }

    @Test
    fun apiVersionAndPresetSchemaVersionAreIndependentLayers() {
        // API_VERSION：编译/运行时公开契约版本；PRESET_SCHEMA_VERSION：预设 JSON 结构版本
        assertEquals(3, EngineSpec.API_VERSION)
        assertEquals(1, EngineSpec.PRESET_SCHEMA_VERSION)
        assertEquals(AutoEqStrategy.NATURAL, AutoEqCfg().strategy)
        assertEquals(false, VocalRiderCfg().enabled)
    }

    @Test
    fun selfTestReportDegradedFieldsAreBackwardCompatibleDefaults() {
        // 旧 5 参构造（如 LegacyV1Engine / FakeEngine）仍可编译，默认非降级。
        val legacy = SelfTestReport(true, OutputRoute.STEREO_2CH, 0, 0, 0)
        assertFalse(legacy.degraded)
        assertNull(legacy.degradedReason)
        val degraded = legacy.copy(degraded = true, degradedReason = "3DA failed")
        assertTrue(degraded.degraded)
        assertEquals("3DA failed", degraded.degradedReason)
    }

    @Test
    fun v1StyleImplementationStillCompilesAndIgnoresUnusedCallbacks() {
        // 不覆盖 setCallbacks 的旧实现（v1 形态）仍应可实例化并通过接口调用。
        val engine: AudioEngine = LegacyV1Engine()
        assertEquals(EngineSpec.API_VERSION, engine.apiVersion)
        engine.setCallbacks(object : EngineCallbacks {}) // 默认空实现，不抛异常
        engine.setCallbacks(null)
        assertEquals(EngineMode.HYBRID, engine.status().engineMode)
    }

    @Test
    fun callbackInterfaceMethodsHaveNoOpDefaults() {
        val received = mutableListOf<String>()
        val cb = object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                received.add("route:${status.route}")
            }
        }
        cb.onFallbackResync(1234L) // 未覆写的方法应为空实现
        cb.onRouteChanged(EngineStatus(route = OutputRoute.STEREO_2CH))
        assertEquals(listOf("route:STEREO_2CH"), received)
    }

    /** 模拟 UI 线按 v1 契约写的 FakeEngine：不实现 setCallbacks 也能编译。 */
    private class LegacyV1Engine : AudioEngine {
        private var mode = EngineMode.HYBRID
        override fun open(route: OutputRoute, sampleRate: Int): Boolean = route == OutputRoute.STEREO_2CH
        override fun close() {}
        override fun setRoutingMode(mode: RoutingMode) {}
        override fun applyPreset(preset: TuningPreset) = GuardReport(true, 0.0, 0.0, 0.0)
        override fun setMasterVolume(volume: Float) {}
        override fun setEngineMode(mode: EngineMode) {
            this.mode = mode
        }
        override fun status() = EngineStatus(engineMode = mode)
        override fun meter() = MeterSnapshot()
        override fun selfTest() = SelfTestReport(false, null, 0, 0, 0)
        override fun diagnosticsJson() = "{}"
    }
}
