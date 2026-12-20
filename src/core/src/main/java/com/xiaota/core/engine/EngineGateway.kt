package com.xiaota.core.engine

import com.xiaota.engine.api.AudioEngine
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.PresetMeta
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.SelfTestReport
import com.xiaota.engine.api.TuningPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 联调用预设：只带 id / 名称，通道参数全默认，真预设由调音求解器产出后替换。 */
object FakePresets {
    val flat: TuningPreset = TuningPreset(
        id = "flat",
        meta = PresetMeta(name = "直通（无处理）", source = "fake"),
    )

    val all: List<TuningPreset> = listOf(
        TuningPreset(id = "driver-balance", meta = PresetMeta(name = "主驾均衡", source = "fake", seat = "driver")),
        TuningPreset(id = "sport", meta = PresetMeta(name = "运动", source = "fake")),
        TuningPreset(id = "night", meta = PresetMeta(name = "夜间", source = "fake")),
    )
}

/**
 * UI 侧引擎门面：把「音效开关 / 预设选择 / 自检」三个入口翻译成 [AudioEngine] 调用。
 * 音效开关的语义是调音链总开关：关掉时应用 flat 预设，开回来时恢复所选预设。
 *
 * [engine] 由调用方显式注入：正式壳层传 `EngineImpl`，预览/联调场景才传 [FakeEngine]。
 */
class EngineGateway(private val engine: AudioEngine) {

    val presets: List<TuningPreset> = FakePresets.all

    private val _status = MutableStateFlow(engine.status())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _soundEffectEnabled = MutableStateFlow(true)
    val soundEffectEnabled: StateFlow<Boolean> = _soundEffectEnabled.asStateFlow()

    private val _activePresetId = MutableStateFlow(presets.first().id)
    val activePresetId: StateFlow<String> = _activePresetId.asStateFlow()

    private val _lastGuard = MutableStateFlow<GuardReport?>(null)
    val lastGuard: StateFlow<GuardReport?> = _lastGuard.asStateFlow()

    private val _selfTest = MutableStateFlow<SelfTestReport?>(null)
    val selfTest: StateFlow<SelfTestReport?> = _selfTest.asStateFlow()

    init {
        // 启动回退 / 运行期 3DA→2ch 回退由引擎回调推送最新快照，UI 的 routeLabel 随之刷新。
        engine.setCallbacks(object : EngineCallbacks {
            override fun onRouteChanged(status: EngineStatus) {
                _status.value = status
            }

            override fun onFallbackResync(positionUs: Long) {
                _status.value = engine.status()
            }
        })
    }

    private var callFallbackApplied = false

    /** AUTO：先试 3DA，失败回退 2ch（假引擎恒回退，用来验证兜底路径）。 */
    fun start(): Boolean {
        engine.setRoutingMode(RoutingMode.AUTO)
        var ready = engine.open(OutputRoute.THREE_DA_12CH)
        if (!ready) ready = engine.open(OutputRoute.STEREO_2CH)
        applyCurrentPreset()
        return ready
    }

    /**
     * 通话态瞬态回退（对齐云屿 487）：通话中 3DA 被系统拒绝，立即显式切 2ch 且不锁死本次进程；
     * 挂断后由 [exitCallFallback] 重新尝试 3DA。
     */
    fun enterCallFallback() {
        if (callFallbackApplied) return
        callFallbackApplied = true
        engine.setRoutingMode(RoutingMode.STEREO_2CH)
        engine.open(OutputRoute.STEREO_2CH)
        applyCurrentPreset()
        _status.value = engine.status()
    }

    /** 通话结束：显式 THREE_DA 清失败锁并重试 3DA；仍不可用则回到 2ch，最后恢复 AUTO 偏好。 */
    fun exitCallFallback() {
        if (!callFallbackApplied) return
        callFallbackApplied = false
        engine.setRoutingMode(RoutingMode.THREE_DA)
        val ready = engine.open(OutputRoute.THREE_DA_12CH)
        if (!ready) engine.open(OutputRoute.STEREO_2CH)
        engine.setRoutingMode(RoutingMode.AUTO)
        applyCurrentPreset()
        _status.value = engine.status()
    }

    fun setSoundEffectEnabled(enabled: Boolean) {
        _soundEffectEnabled.value = enabled
        applyCurrentPreset()
    }

    fun selectPreset(id: String) {
        if (presets.none { it.id == id }) return
        _activePresetId.value = id
        applyCurrentPreset()
    }

    fun selectNextPreset() {
        val index = presets.indexOfFirst { it.id == _activePresetId.value }
        selectPreset(presets[(index + 1).mod(presets.size)].id)
    }

    /** 启动自检只在驻车时由 UI 放开，行车态入口置灰。 */
    fun runSelfTest(): SelfTestReport {
        val report = engine.selfTest()
        _selfTest.value = report
        _status.value = engine.status()
        return report
    }

    fun diagnosticsJson(): String = engine.diagnosticsJson()

    private fun applyCurrentPreset() {
        val preset = if (_soundEffectEnabled.value) {
            presets.firstOrNull { it.id == _activePresetId.value } ?: FakePresets.flat
        } else {
            FakePresets.flat
        }
        _lastGuard.value = engine.applyPreset(preset)
        _status.value = engine.status()
    }
}
