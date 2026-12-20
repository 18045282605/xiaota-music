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
    /** 车机是否处于通话态（蓝牙通话 / MODE_IN_CALL）：此态下 3DA 被系统拒绝，瞬态回退 2ch。 */
    val inCall: Boolean = false,
) {
    val ready: Boolean get() = status.opened

    val activePresetName: String
        get() = when {
            activePresetId == "workbench-draft" -> "工作台草稿"
            else -> presets.firstOrNull { it.id == activePresetId }?.meta?.name ?: "—"
        }

    /** 12ch 输出总线按 3DA 标注；不写 7.1.4（Q003 不是真 7.1.4，避免把输出或音源误标成全景声）。 */
    val routeLabel: String
        get() = when (status.route) {
            OutputRoute.THREE_DA_12CH -> "12CH · 48K · 3DA"
            OutputRoute.STEREO_2CH -> if (status.fallbackReason != null || inCall) "STEREO FALLBACK" else "STEREO · 48K"
            null -> "引擎未就绪"
        }

    /**
     * 降级态：自检报告标记 degraded、当前路由为 2ch 且带有回退原因，或通话态瞬态回退 2ch。
     * 2ch 正常回退/通话瞬态回退都不算失败，但必须在界面上说明降级与原因。
     */
    val degraded: Boolean
        get() = selfTest?.degraded == true ||
            (status.route == OutputRoute.STEREO_2CH && (status.fallbackReason != null || inCall))

    val degradedReason: String?
        get() = when {
            inCall && status.route != OutputRoute.THREE_DA_12CH ->
                "通话态 3DA 被系统拒绝，已瞬态回退 2ch；挂断后自动重试 3DA（不锁死）"

            selfTest?.degradedReason?.isNotBlank() == true -> selfTest?.degradedReason
            else -> status.fallbackReason?.takeIf { it.isNotBlank() }
        }

    val degradedLabel: String
        get() = when {
            inCall -> "通话回退 2ch"
            status.route == OutputRoute.THREE_DA_12CH -> "降级运行"
            else -> "2ch 降级"
        }
}
