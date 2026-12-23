package com.xiaota.core.source

import android.content.Context
import com.aurora06.source.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 单个音源的优先级配置：顺序由列表位置决定，启停与置顶独立持久化。 */
data class SourcePriorityItem(
    val source: Source,
    val enabled: Boolean = true,
    val pinned: Boolean = false,
)

/**
 * 音源优先级配置（纯逻辑，便于单测）：
 * - 默认顺序 = 内置在线音源顺序 [Source.online]；
 * - [normalized] 会把存储里没有的新源追加到末尾，并过滤未知/重复项；
 * - 置顶 = 移到队首并标记 pinned；手动拖拽后清除置顶标记（位置即用户新顺序）。
 */
data class SourcePriorityConfig(
    val items: List<SourcePriorityItem> = defaultItems(),
) {
    val orderedSources: List<Source> get() = items.map { it.source }
    val enabledSources: List<Source> get() = items.filter { it.enabled }.map { it.source }

    fun item(source: Source): SourcePriorityItem? = items.firstOrNull { it.source == source }

    fun isEnabled(source: Source): Boolean = item(source)?.enabled ?: false

    fun isPinned(source: Source): Boolean = item(source)?.pinned ?: false

    fun indexOf(source: Source): Int = items.indexOfFirst { it.source == source }

    fun normalized(): SourcePriorityConfig {
        val seen = LinkedHashMap<Source, SourcePriorityItem>()
        var pinnedSeen = false
        items.forEach { item ->
            if (item.source in Source.online && item.source !in seen) {
                val pinned = if (item.pinned && !pinnedSeen) {
                    pinnedSeen = true
                    true
                } else {
                    false
                }
                seen[item.source] = item.copy(pinned = pinned)
            }
        }
        // 新源 / 缺失源统一追加到内置顺序的末尾
        Source.online.forEach { source ->
            if (source !in seen) seen[source] = SourcePriorityItem(source)
        }
        return SourcePriorityConfig(seen.values.toList())
    }

    fun move(fromIndex: Int, toIndex: Int): SourcePriorityConfig {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return this
        val mutable = items.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return SourcePriorityConfig(mutable.map { it.copy(pinned = false) }).normalized()
    }

    fun pinToTop(source: Source): SourcePriorityConfig {
        val current = item(source) ?: return this
        val rest = items.filterNot { it.source == source }
        return SourcePriorityConfig(
            listOf(current.copy(pinned = true)) + rest.map { it.copy(pinned = false) },
        ).normalized()
    }

    fun setEnabled(source: Source, enabled: Boolean): SourcePriorityConfig {
        if (items.none { it.source == source }) return this
        return SourcePriorityConfig(
            items.map { if (it.source == source) it.copy(enabled = enabled) else it },
        ).normalized()
    }

    fun restoreDefault(): SourcePriorityConfig = SourcePriorityConfig(defaultItems())

    companion object {
        val DEFAULT_ORDER: List<Source> = Source.online

        fun defaultItems(): List<SourcePriorityItem> = DEFAULT_ORDER.map { SourcePriorityItem(it) }

        fun default(): SourcePriorityConfig = SourcePriorityConfig(defaultItems())
    }
}

/** 优先级持久化接口；生产用 SharedPreferences，测试用内存实现。 */
interface SourcePriorityStore {
    fun load(): SourcePriorityConfig
    fun save(config: SourcePriorityConfig)
}

class MemorySourcePriorityStore(
    initial: SourcePriorityConfig = SourcePriorityConfig.default(),
) : SourcePriorityStore {
    private var saved: SourcePriorityConfig = initial.normalized()

    override fun load(): SourcePriorityConfig = saved

    override fun save(config: SourcePriorityConfig) {
        saved = config.normalized()
    }
}

class PrefSourcePriorityStore(
    context: Context,
    name: String = "aurora_source_priority",
) : SourcePriorityStore {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun load(): SourcePriorityConfig {
        val orderRaw = prefs.getString(KEY_ORDER, null)
        val enabledRaw = prefs.getString(KEY_ENABLED, null)
        val pinnedRaw = prefs.getString(KEY_PINNED, null)
        if (orderRaw == null && enabledRaw == null && pinnedRaw == null) {
            return SourcePriorityConfig.default()
        }
        val enabledSet = enabledRaw?.split(',')
            ?.mapNotNull { runCatching { Source.valueOf(it.trim()) }.getOrNull() }
            ?.toSet()
            ?: Source.online.toSet()
        val order = orderRaw.orEmpty()
            .split(',')
            .mapNotNull { raw -> Source.entries.firstOrNull { it.name == raw.trim() } }
        val items = order.map { source ->
            SourcePriorityItem(
                source = source,
                enabled = source in enabledSet,
                pinned = source.name == pinnedRaw,
            )
        }
        return SourcePriorityConfig(items).normalized()
    }

    override fun save(config: SourcePriorityConfig) {
        val normalized = config.normalized()
        prefs.edit()
            .putString(KEY_ORDER, normalized.orderedSources.joinToString(",") { it.name })
            .putString(KEY_ENABLED, normalized.items.filter { it.enabled }.joinToString(",") { it.source.name })
            .putString(KEY_PINNED, normalized.items.firstOrNull { it.pinned }?.source?.name.orEmpty())
            .apply()
    }

    private companion object {
        const val KEY_ORDER = "order"
        const val KEY_ENABLED = "enabled"
        const val KEY_PINNED = "pinned"
    }
}

/** 优先级控制器：每次修改先规范化再落盘，同时通过 StateFlow 通知界面。 */
class SourcePriorityController(private val store: SourcePriorityStore) {
    private val _config = MutableStateFlow(store.load().normalized())
    val config: StateFlow<SourcePriorityConfig> = _config.asStateFlow()

    val current: SourcePriorityConfig get() = _config.value

    private fun update(transform: (SourcePriorityConfig) -> SourcePriorityConfig): SourcePriorityConfig {
        val next = transform(_config.value).normalized()
        if (next != _config.value) {
            _config.value = next
            store.save(next)
        }
        return next
    }

    fun setEnabled(source: Source, enabled: Boolean) {
        update { it.setEnabled(source, enabled) }
    }

    fun move(fromIndex: Int, toIndex: Int) {
        update { it.move(fromIndex, toIndex) }
    }

    fun pinToTop(source: Source) {
        update { it.pinToTop(source) }
    }

    fun restoreDefault() {
        update { it.restoreDefault() }
    }

    fun orderedOnline(): List<Source> = _config.value.orderedSources

    fun enabledOrdered(): List<Source> = _config.value.enabledSources
}
