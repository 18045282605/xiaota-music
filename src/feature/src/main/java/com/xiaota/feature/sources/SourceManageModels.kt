package com.xiaota.feature.sources

import com.aurora06.source.Source

/** 单个音源在管理页里的本地工作态（启用/禁用、登录态、最近一次失败原因）。 */
data class SourceManageItem(
    val source: Source,
    val enabled: Boolean = true,
    val loggedIn: Boolean = false,
    val account: String = "",
    val failure: String? = null,
)

/** 音源管理页快照：执行层（导入/清除）未接的部分走 :core 的 stub 接口。 */
data class SourceManageUiState(
    val items: List<SourceManageItem> = Source.values().map { SourceManageItem(it) },
    val lastAction: String? = null,
    val healthChecked: Boolean = false,
    val healthError: String? = null,
) {
    val enabledSources: List<Source> get() = items.filter { it.enabled }.map { it.source }

    fun item(source: Source): SourceManageItem =
        items.firstOrNull { it.source == source } ?: SourceManageItem(source)
}
