package com.xiaota.core.source

import com.aurora06.source.FailureReason
import com.aurora06.source.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SourceHealthState(val label: String) {
    HEALTHY("健康"),
    DEGRADED("降级"),
    COOLING_DOWN("冷却中"),
    HALF_OPEN("半开"),
}

/** 静态能力声明：管理页/诊断只读展示，不参与运行时决策。 */
data class SourceCapabilities(
    val search: Boolean = true,
    val stream: Boolean = true,
    val lyrics: Boolean = true,
    val login: Boolean = false,
    val spatial: Boolean = false,
    val note: String = "",
) {
    fun summary(): String = buildList {
        if (search) add("搜索")
        if (stream) add("取流")
        if (lyrics) add("歌词")
        add(if (login) "扫码登录" else "无需登录")
        if (spatial) add("多声道")
    }.joinToString(" · ")
}

fun sourceCapabilities(source: Source): SourceCapabilities = when (source) {
    Source.NETEASE -> SourceCapabilities(login = true, spatial = true, note = "扫码登录；VIP/黑胶多档")
    Source.QQ -> SourceCapabilities(login = true, spatial = true, note = "扫码登录；臻品/全景声")
    Source.KUGOU -> SourceCapabilities(login = true, spatial = true, note = "扫码登录；多档音质")
    Source.KUWO -> SourceCapabilities(note = "游客接口")
    Source.MIGU -> SourceCapabilities(note = "游客接口")
    Source.BILIBILI -> SourceCapabilities(lyrics = false, note = "游客接口")
    Source.TAIHE -> SourceCapabilities(lyrics = false, note = "游客接口")
    Source.LOCAL -> SourceCapabilities(search = false, stream = true, lyrics = false, note = "本地文件直出")
}

/**
 * 是否计入熔断的源级失败：
 * VIP / DRM / 地区 / 版权 / 未找到 / 无直链属于单曲级限制，不触发整源冷却；
 * 网络 / 超时 / 返回异常 / 限流 / 风控拒绝属于源级问题，连续失败达到阈值触发熔断。
 */
fun isSourceHealthFailure(reason: FailureReason?): Boolean = when (reason) {
    FailureReason.VIP_REQUIRED,
    FailureReason.DRM_BLOCKED,
    FailureReason.REGION_BLOCKED,
    FailureReason.COPYRIGHT_RESTRICTED,
    FailureReason.LOGIN_REQUIRED,
    FailureReason.NOT_FOUND,
    FailureReason.NO_STREAM -> false

    else -> true
}

data class SourceHealthRecord(
    val source: Source,
    val consecutiveFailures: Int = 0,
    val totalFailures: Int = 0,
    val totalSuccesses: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val activeCooldownMs: Long = 0L,
    val lastError: String? = null,
    val lastFailureReason: FailureReason? = null,
    val lastFailureAtMs: Long = 0L,
    val lastSuccessAtMs: Long = 0L,
)

enum class SourceLogLevel(val label: String) {
    INFO("信息"),
    WARN("警告"),
    ERROR("错误"),
}

data class SourceLogEntry(
    val atMs: Long,
    val source: Source?,
    val level: SourceLogLevel,
    val message: String,
)

/**
 * 音源健康中心：失败计数、冷却/熔断、半开恢复与最近日志（最多 20 条）。
 * 纯 JVM 可测：时钟、阈值、冷却时长与日志上限均可注入。
 */
class SourceHealthCenter(
    private val clock: () -> Long = { System.currentTimeMillis() },
    val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    val baseCooldownMs: Long = DEFAULT_BASE_COOLDOWN_MS,
    val maxCooldownMs: Long = DEFAULT_MAX_COOLDOWN_MS,
    val logLimit: Int = MAX_LOGS,
) {
    private val lock = Any()

    private val _records = MutableStateFlow<Map<Source, SourceHealthRecord>>(emptyMap())
    val records: StateFlow<Map<Source, SourceHealthRecord>> = _records.asStateFlow()

    private val _logs = MutableStateFlow<List<SourceLogEntry>>(emptyList())
    val logs: StateFlow<List<SourceLogEntry>> = _logs.asStateFlow()

    fun now(): Long = clock()

    fun record(source: Source): SourceHealthRecord = _records.value[source] ?: SourceHealthRecord(source)

    fun stateOf(source: Source, atMs: Long = clock()): SourceHealthState =
        computeState(record(source), atMs)

    fun stateOf(record: SourceHealthRecord, atMs: Long): SourceHealthState = computeState(record, atMs)

    fun isCircuitOpen(source: Source, atMs: Long = clock()): Boolean =
        stateOf(source, atMs) == SourceHealthState.COOLING_DOWN

    fun cooldownRemainingMs(source: Source, atMs: Long = clock()): Long {
        val rec = record(source)
        if (computeState(rec, atMs) != SourceHealthState.COOLING_DOWN) return 0L
        return (rec.cooldownUntilMs - atMs).coerceAtLeast(0L)
    }

    fun coolingDownSources(atMs: Long = clock()): Set<Source> =
        Source.online.filter { isCircuitOpen(it, atMs) }.toSet()

    fun recordSuccess(source: Source, message: String? = null, log: Boolean = false) {
        synchronized(lock) {
            val at = clock()
            val old = record(source)
            val before = computeState(old, at)
            val updated = old.copy(
                consecutiveFailures = 0,
                totalSuccesses = old.totalSuccesses + 1,
                cooldownUntilMs = 0L,
                activeCooldownMs = 0L,
                lastSuccessAtMs = at,
            )
            _records.value = _records.value + (source to updated)
            when {
                before == SourceHealthState.HALF_OPEN ->
                    appendLogLocked(source, SourceLogLevel.INFO, "半开恢复成功：${source.label} 已恢复健康")
                before == SourceHealthState.COOLING_DOWN ->
                    appendLogLocked(source, SourceLogLevel.INFO, "请求成功：${source.label} 熔断已解除")
                before == SourceHealthState.DEGRADED ->
                    appendLogLocked(source, SourceLogLevel.INFO, "恢复正常：${source.label}（连续失败已清零）")
                log -> appendLogLocked(source, SourceLogLevel.INFO, message ?: "${source.label} 请求成功")
            }
        }
    }

    fun recordFailure(
        source: Source,
        reason: FailureReason?,
        message: String,
        sourceLevel: Boolean = isSourceHealthFailure(reason),
    ) {
        synchronized(lock) {
            val at = clock()
            val old = record(source)
            val before = computeState(old, at)
            val errorText = message.trim().take(200).ifBlank { reason?.name ?: "未知错误" }
            if (!sourceLevel) {
                val updated = old.copy(
                    totalFailures = old.totalFailures + 1,
                    lastError = errorText,
                    lastFailureReason = reason,
                    lastFailureAtMs = at,
                )
                _records.value = _records.value + (source to updated)
                appendLogLocked(
                    source,
                    SourceLogLevel.WARN,
                    "曲目级失败（${reason?.name ?: "UNKNOWN"}）：${source.label} · $errorText",
                )
                return
            }
            val failures = old.consecutiveFailures + 1
            val base = old.copy(
                consecutiveFailures = failures,
                totalFailures = old.totalFailures + 1,
                lastError = errorText,
                lastFailureReason = reason,
                lastFailureAtMs = at,
            )
            val opened = failures >= failureThreshold
            val updated = if (opened) {
                val cooldown = when {
                    before == SourceHealthState.HALF_OPEN ->
                        minOf(maxOf(old.activeCooldownMs, baseCooldownMs) * 2L, maxCooldownMs)
                    before == SourceHealthState.COOLING_DOWN ->
                        old.activeCooldownMs.coerceAtLeast(baseCooldownMs)
                    else -> baseCooldownMs
                }
                base.copy(activeCooldownMs = cooldown, cooldownUntilMs = at + cooldown)
            } else {
                base
            }
            _records.value = _records.value + (source to updated)
            if (opened) {
                if (before == SourceHealthState.HALF_OPEN) {
                    appendLogLocked(
                        source,
                        SourceLogLevel.ERROR,
                        "半开恢复失败（${reason?.name ?: "UNKNOWN"}）：${source.label} 继续冷却 ${updated.activeCooldownMs / 1000}s · $errorText",
                    )
                } else {
                    appendLogLocked(
                        source,
                        SourceLogLevel.ERROR,
                        "熔断触发（连续失败 $failures 次，${reason?.name ?: "UNKNOWN"}）：${source.label} 冷却 ${updated.activeCooldownMs / 1000}s · $errorText",
                    )
                }
            } else {
                appendLogLocked(
                    source,
                    SourceLogLevel.WARN,
                    "请求失败（$failures/$failureThreshold，${reason?.name ?: "UNKNOWN"}）：${source.label} · $errorText",
                )
            }
        }
    }

    fun recordSkip(source: Source, context: String = "回退") {
        synchronized(lock) {
            val at = clock()
            val remainSec = ((record(source).cooldownUntilMs - at).coerceAtLeast(0L) + 999L) / 1000L
            appendLogLocked(
                source,
                SourceLogLevel.WARN,
                "${source.label} 熔断冷却中，${context}已跳过（剩余 ${remainSec}s）",
            )
        }
    }

    fun recentLogs(limit: Int = logLimit): List<SourceLogEntry> = _logs.value.takeLast(limit)

    fun diagnosticsText(atMs: Long = clock()): String = buildString {
        appendLine("【音源健康与熔断】")
        Source.online.forEach { source ->
            val rec = record(source)
            val state = computeState(rec, atMs)
            val remainingSec = if (state == SourceHealthState.COOLING_DOWN) {
                ((rec.cooldownUntilMs - atMs).coerceAtLeast(0L) + 999L) / 1000L
            } else {
                0L
            }
            val caps = sourceCapabilities(source)
            append("- ${source.label}：${state.label}")
            if (remainingSec > 0) append("（剩 ${remainingSec}s）")
            append(" · 连续失败 ${rec.consecutiveFailures}/$failureThreshold · 累计失败 ${rec.totalFailures}")
            rec.lastError?.let { err ->
                append(" · 最近错误[${rec.lastFailureReason?.name ?: "-"}] ${err.take(80)}")
            }
            appendLine()
            appendLine("  能力：${caps.summary()}" + if (caps.note.isNotBlank()) "（${caps.note}）" else "")
        }
        val logs = _logs.value
        appendLine("最近日志（${logs.size}/$logLimit）：")
        if (logs.isEmpty()) {
            appendLine("  （无）")
        } else {
            logs.asReversed().forEach { entry ->
                appendLine("  [${formatClock(entry.atMs)}] ${entry.level.label} ${entry.source?.label ?: "系统"}：${entry.message}")
            }
        }
    }

    private fun appendLogLocked(source: Source?, level: SourceLogLevel, message: String) {
        val entry = SourceLogEntry(clock(), source, level, message)
        _logs.value = (_logs.value + entry).takeLast(logLimit)
    }

    private fun computeState(record: SourceHealthRecord, atMs: Long): SourceHealthState = when {
        record.consecutiveFailures >= failureThreshold && atMs < record.cooldownUntilMs ->
            SourceHealthState.COOLING_DOWN
        record.consecutiveFailures >= failureThreshold -> SourceHealthState.HALF_OPEN
        record.consecutiveFailures > 0 -> SourceHealthState.DEGRADED
        else -> SourceHealthState.HEALTHY
    }

    private fun formatClock(atMs: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(atMs))

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 3
        const val DEFAULT_BASE_COOLDOWN_MS = 30_000L
        const val DEFAULT_MAX_COOLDOWN_MS = 300_000L
        const val MAX_LOGS = 20
    }
}
