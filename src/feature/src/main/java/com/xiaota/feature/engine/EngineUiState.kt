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
}
