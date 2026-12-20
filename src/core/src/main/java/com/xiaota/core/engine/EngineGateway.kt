package com.xiaota.core.engine

import com.xiaota.core.tuning.EnginePresets
import com.xiaota.core.tuning.GuardPreview
import com.xiaota.core.tuning.GuardUiInfo
import com.xiaota.core.tuning.TuningDraft
import com.xiaota.engine.api.AudioEngine
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.SelfTestReport
import com.xiaota.engine.api.TuningPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UI 侧引擎门面：把「音效开关 / 预设选择 / 工作台草稿 / 自检 / 诊断」翻译成 [AudioEngine] 调用。
 * 预设全部是 [EnginePresets] 里的真实 10 段 cabin10 预设（不再有 FakePresets / FakeEngine）。
 * 音效开关的语义是调音链总开关：关掉时应用 flat 预设，开回来时恢复所选预设或工作台草稿。
 */
class EngineGateway(private val engine: AudioEngine) {

    val presets: List<TuningPreset> = EnginePresets.all

    private val _status = MutableStateFlow(engine.status())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _soundEffectEnabled = MutableStateFlow(true)
    val soundEffectEnabled: StateFlow<Boolean> = _soundEffectEnabled.asStateFlow()

    private val _activePresetId = MutableStateFlow(presets.first().id)
    val activePresetId: StateFlow<String> = _activePresetId.asStateFlow()

    private val _lastGuard = MutableStateFlow<GuardReport?>(null)
    val lastGuard: StateFlow<GuardReport?> = _lastGuard.asStateFlow()

    /** 守卫回缩明细（原始命中 + 回缩前后增益），工作台用它展示守卫结果。 */
    private val _guardInfo = MutableStateFlow<GuardUiInfo?>(null)
    val guardInfo: StateFlow<GuardUiInfo?> = _guardInfo.asStateFlow()

    private val _selfTest = MutableStateFlow<SelfTestReport?>(null)
    val selfTest: StateFlow<SelfTestReport?> = _selfTest.asStateFlow()

    /** 最近一次工作台下发的草稿预设；音效开关切回时用它恢复，而不是丢失草稿。 */
    private var draftPreset: TuningPreset? = null

    private var callFallbackApplied = false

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

    /** AUTO：先试 3DA，失败回退 2ch（平板无 3DA 设备时走 2ch 合法降级）。 */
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

    /** 选预设：应用真实预设并更新守卫结果；工作台草稿由调用方按 [presetDraft] 回填。 */
    fun selectPreset(id: String) {
        if (presets.none { it.id == id }) return
        draftPreset = null
        _activePresetId.value = id
        applyCurrentPreset()
    }

    fun selectNextPreset() {
        val list = presets
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == _activePresetId.value }
        selectPreset(list[(index + 1).mod(list.size)].id)
    }

    /** 预设 → 可编辑草稿（10 段 EQ 回填）。 */
    fun presetDraft(id: String): TuningDraft? = EnginePresets.byId(id)?.let { EnginePresets.draftOf(it) }

    /** 工作台「应用到引擎」：草稿 → 12 通道 10 段预设，经守卫回缩后下发，返回回缩明细。 */
    fun applyDraft(draft: TuningDraft): GuardUiInfo {
        val raw = EnginePresets.toPreset(draft)
        draftPreset = raw
        _activePresetId.value = EnginePresets.DRAFT_ID
        return submitPreset(raw)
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
        val preset = when {
            !_soundEffectEnabled.value -> EnginePresets.FLAT
            _activePresetId.value == EnginePresets.DRAFT_ID -> draftPreset ?: EnginePresets.FLAT
            else -> presets.firstOrNull { it.id == _activePresetId.value } ?: EnginePresets.FLAT
        }
        submitPreset(preset)
    }

    /** 先本地跑同一份 PresetGuard 生成回缩明细，再把原始预设交给引擎（引擎内部同样 enforce）。 */
    private fun submitPreset(preset: TuningPreset): GuardUiInfo {
        val info = GuardPreview.guard(preset)
        _guardInfo.value = info
        _lastGuard.value = engine.applyPreset(preset)
        _status.value = engine.status()
        return info
    }
}
