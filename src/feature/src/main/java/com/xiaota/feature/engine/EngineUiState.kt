package com.xiaota.feature.engine

import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.SelfTestReport
import com.xiaota.engine.api.TuningPreset

/**
 * 引擎入口的 UI 快照：播放主页的「音效开关 / 预设选择」与调音工作台共用。
 * 兜底口径：引擎没开起来时 [ready] 为 false，入口置灰并在页面顶栏显示回退原因。
 */
data class EngineUiState(
    val status: EngineStatus = EngineStatus(),
    val soundEffectEnabled: Boolean = true,
    val activePresetId: String = "",
    val presets: List<TuningPreset> = emptyList(),
    val lastGuard: GuardReport? = null,
    val selfTest: SelfTestReport? = null,
    val driving: Boolean = false,
) {
    val ready: Boolean get() = status.opened

    val activePresetName: String
        get() = presets.firstOrNull { it.id == activePresetId }?.meta?.name ?: "—"

    val routeLabel: String
        get() = when (status.route) {
            OutputRoute.THREE_DA_12CH -> "12CH · 48K · 7.1.4"
            OutputRoute.STEREO_2CH -> if (status.fallbackReason != null) "STEREO FALLBACK" else "STEREO · 48K"
            null -> "引擎未就绪"
        }

    /**
     * 降级态：自检报告标记 degraded，或当前路由为 2ch 且带有回退原因（3DA 不可用 → 2ch 合法降级）。
     * 2ch 正常回退不算失败，但必须在界面上说明降级与原因。
     */
    val degraded: Boolean
        get() = selfTest?.degraded == true ||
            (status.route == OutputRoute.STEREO_2CH && status.fallbackReason != null)

    val degradedReason: String?
        get() = selfTest?.degradedReason?.takeIf { it.isNotBlank() }
            ?: status.fallbackReason?.takeIf { it.isNotBlank() }

    val degradedLabel: String
        get() = if (status.route == OutputRoute.THREE_DA_12CH) {
            "降级运行"
        } else {
            "2ch 降级"
        }
}
