package com.xiaota.feature.sources

import com.aurora06.source.FailureReason
import com.aurora06.source.Source
import com.xiaota.core.source.SourceCapabilities
import com.xiaota.core.source.SourceHealthState
import com.xiaota.core.source.SourceLogEntry
import com.xiaota.core.source.sourceCapabilities

/**
 * 单个音源在管理页里的一行：
 * - 顺序 / 启停 / 置顶来自持久化优先级配置；
 * - 登录态 / 账号来自会话健康检查；
 * - 健康状态 / 冷却 / 最近错误 / 日志来自核心健康中心。
 */
data class SourceManageItem(
    val source: Source,
    val enabled: Boolean = true,
    val loggedIn: Boolean = false,
    val account: String = "",
    val failure: String? = null,
    /** 本地收藏数（按曲目所属音源统计；持久化在资料库）。 */
    val bookmarkCount: Int = 0,
    /** 在线歌单入口状态：源 API 尚未接入，只展示交互占位；本地自建歌单在资料库「我的歌单」。 */
    val playlistNote: String = "在线歌单：源 API 未接入（本地歌单见资料库）",
    val pinned: Boolean = false,
    val priority: Int = 0,
    val healthState: SourceHealthState = SourceHealthState.HEALTHY,
    val consecutiveFailures: Int = 0,
    val totalFailures: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val lastError: String? = null,
    val lastErrorReason: FailureReason? = null,
    val capabilities: SourceCapabilities = sourceCapabilities(source),
) {
    /** 冷却到点后自动视为半开（等待下一次请求验证恢复）。 */
    fun effectiveHealthState(nowMs: Long): SourceHealthState = when {
        healthState == SourceHealthState.COOLING_DOWN && nowMs >= cooldownUntilMs ->
            SourceHealthState.HALF_OPEN
        else -> healthState
    }

    fun healthLabel(nowMs: Long): String = when (effectiveHealthState(nowMs)) {
        SourceHealthState.HEALTHY -> "健康"
        SourceHealthState.DEGRADED -> "降级 ${consecutiveFailures}连败"
        SourceHealthState.HALF_OPEN -> "半开"
        SourceHealthState.COOLING_DOWN -> {
            val remainSec = ((cooldownUntilMs - nowMs).coerceAtLeast(0L) + 999L) / 1000L
            "冷却 ${remainSec}s"
        }
    }
}

/** 音源管理页快照：优先级顺序、健康/冷却、最近 20 条日志与探活状态。 */
data class SourceManageUiState(
    val items: List<SourceManageItem> = Source.online.map { SourceManageItem(it) },
    val lastAction: String? = null,
    val healthChecked: Boolean = false,
    val healthError: String? = null,
    val logs: List<SourceLogEntry> = emptyList(),
    val probing: Boolean = false,
) {
    val enabledSources: List<Source> get() = items.filter { it.enabled }.map { it.source }

    val orderedSources: List<Source> get() = items.map { it.source }

    fun item(source: Source): SourceManageItem =
        items.firstOrNull { it.source == source } ?: SourceManageItem(source)
}
