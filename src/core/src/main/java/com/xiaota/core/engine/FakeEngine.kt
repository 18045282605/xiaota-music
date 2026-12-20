package com.xiaota.core.engine

import com.xiaota.engine.api.AudioEngine
import com.xiaota.engine.api.EngineMode
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.MeterSnapshot
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.SelfTestReport
import com.xiaota.engine.api.TuningPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 预览用途的假引擎：实现 src/engine/api 的 [AudioEngine] 契约，但不产生任何音频。
 * M1b 接线后正式壳层已改用真实 `EngineImpl`；本类只保留给 Compose 预览与离线联调
 * （`EngineGateway(FakeEngine())`），不要再在正式运行路径里 new。
 *
 * 约定：`open(THREE_DA_12CH)` 恒返回 false，用来验证「3DA 不可用 → 回退 STEREO_2CH」的兜底路径。
 */
class FakeEngine : AudioEngine {

    private val _status = MutableStateFlow(EngineStatus())
    val statusFlow: StateFlow<EngineStatus> = _status.asStateFlow()

    private var masterVolume: Float = 1f

    override fun open(route: OutputRoute, sampleRate: Int): Boolean {
        val ready = route == OutputRoute.STEREO_2CH
        _status.value = _status.value.copy(
            opened = ready,
            route = if (ready) OutputRoute.STEREO_2CH else null,
            sampleRate = sampleRate,
            outChannels = if (ready) 2 else EngineSpec.OUT_CHANNELS,
            fallbackReason = if (ready) null else "未检测到 3DA 设备（FakeEngine 占位）",
            lastError = null,
            factorySdkAvailable = false,
        )
        return ready
    }

    override fun close() {
        _status.value = _status.value.copy(opened = false, route = null)
    }

    override fun setRoutingMode(mode: RoutingMode) {
        _status.value = _status.value.copy(routingMode = mode)
    }

    override fun applyPreset(preset: TuningPreset): GuardReport {
        _status.value = _status.value.copy(activePresetId = preset.id)
        // 假引擎不做曲线计算：守卫直接回报通过，真引擎接入后这里换成实际报告
        return GuardReport(ok = true, maxPeakDb = 0.0, modalMaxDb = 0.0, sideWorstDb = 0.0)
    }

    override fun setMasterVolume(volume: Float) {
        masterVolume = volume.coerceIn(0f, 1f)
    }

    override fun setEngineMode(mode: EngineMode) {
        _status.value = _status.value.copy(engineMode = mode)
    }

    override fun status(): EngineStatus = _status.value

    override fun meter(): MeterSnapshot = MeterSnapshot()

    override fun selfTest(): SelfTestReport = SelfTestReport(
        passed = false,
        route = _status.value.route,
        packetsWritten = 0,
        underrunCount = 0,
        durationMs = 0,
        details = listOf("FakeEngine 不写音频包，自检恒不通过"),
    )

    override fun diagnosticsJson(): String {
        val s = _status.value
        return buildString {
            append("{")
            append("\"fake\":true,")
            append("\"api_version\":${EngineSpec.API_VERSION},")
            append("\"opened\":${s.opened},")
            append("\"route\":\"${s.route ?: "none"}\",")
            append("\"routing_mode\":\"${s.routingMode}\",")
            append("\"engine_mode\":\"${s.engineMode}\",")
            append("\"active_preset_id\":\"${s.activePresetId ?: ""}\",")
            append("\"master_volume\":$masterVolume,")
            append("\"fallback_reason\":\"${s.fallbackReason ?: ""}\"")
            append("}")
        }
    }
}
