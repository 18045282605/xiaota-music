package com.xiaota.core.source

import android.content.Context
import com.aurora06.source.AudioQuality
import com.aurora06.source.FallbackMode
import com.aurora06.source.FallbackOptions
import com.aurora06.source.PlayResolution
import com.aurora06.source.SearchOutcome
import com.aurora06.source.SearchReport
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.SourceHealth
import com.aurora06.source.SourceKit
import com.aurora06.source.Track
import com.aurora06.source.TrackMatcher
import com.aurora06.source.userHint
import com.xiaota.core.player.LrcParser
import com.xiaota.core.player.TimedLyricLine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

data class SourceProbeResult(
    val source: Source,
    val ok: Boolean,
    val skipped: Boolean = false,
    val message: String,
    val elapsedMs: Long = 0L,
)

/**
 * 音源门面：UI/播放器只依赖这里，不直接碰各音源实现。
 * 搜索/取流按用户优先级排序，统一走 2 秒预算与跨源兜底；熔断冷却中的源会被跳过，
 * 健康计数与最近 20 条源日志由 [health] 统一维护。
 */
class SourceRepository(context: Context) {

    private val appContext = context.applicationContext

    val kit: SourceKit = SourceKit(PrefSourceSessionStore(appContext))

    /** 登录执行层（扫码 / Cookie 导入 / 退出 / 失效判定），复用套件已有能力。 */
    val auth: SourceAuthManager = SourceAuthManager(kit)

    /** 音源优先级（拖拽排序 / 置顶 / 启停 / 恢复默认），持久化在 SharedPreferences。 */
    val priority: SourcePriorityController = SourcePriorityController(PrefSourcePriorityStore(appContext))

    /** 健康中心：连续失败计数、冷却/熔断、半开恢复、最近 20 条日志。 */
    val health: SourceHealthCenter = SourceHealthCenter()

    fun orderedSources(): List<Source> = priority.orderedOnline()

    fun enabledSources(): List<Source> = priority.enabledOrdered()

    suspend fun searchAll(
        keyword: String,
        limit: Int = 10,
        sources: List<Source>? = null,
        respectBreaker: Boolean = true,
    ): SearchReport {
        val requested = (sources ?: priority.enabledOrdered())
            .filter { it != Source.LOCAL }
            .distinct()
        if (requested.isEmpty()) return SearchReport(keyword, emptyList())
        val now = health.now()
        val skipped = if (respectBreaker) {
            requested.filter { health.isCircuitOpen(it, now) }
        } else {
            emptyList()
        }
        val attempted = requested.filterNot { it in skipped }
        skipped.forEach { health.recordSkip(it, "搜索") }
        val report = if (attempted.isEmpty()) {
            SearchReport(keyword, emptyList())
        } else {
            kit.searchAll(keyword, limit, attempted)
        }
        val outcomeBySource = report.outcomes.associateBy { it.source }
        val merged = requested.map { source ->
            if (source in skipped) {
                val remainSec = ((health.cooldownRemainingMs(source, now) + 999L) / 1000L).coerceAtLeast(1L)
                SearchOutcome(
                    source = source,
                    tracks = emptyList(),
                    error = "熔断冷却中（剩 ${remainSec}s），已跳过",
                    elapsedMs = 0L,
                    failureReason = null,
                    skipped = true,
                )
            } else {
                outcomeBySource[source] ?: SearchOutcome(source, emptyList(), null, 0L)
            }
        }
        merged.forEach { outcome ->
            if (outcome.skipped) return@forEach
            if (outcome.error == null) {
                health.recordSuccess(outcome.source)
            } else {
                health.recordFailure(
                    source = outcome.source,
                    reason = outcome.failureReason ?: com.aurora06.source.FailureReason.NETWORK,
                    message = outcome.error,
                )
            }
        }
        return SearchReport(keyword, merged)
    }

    suspend fun play(
        track: Track,
        quality: AudioQuality = AudioQuality.EXHIGH,
        allowFallback: Boolean = true,
        fallbackMode: FallbackMode = FallbackMode.PARALLEL,
    ): PlayResolution {
        val now = health.now()
        val skip = health.coolingDownSources(now)
        val options = FallbackOptions(
            priority = priority.enabledOrdered(),
            skipSources = skip,
            mode = fallbackMode,
            onAttempt = { event ->
                when {
                    event.skipped -> health.recordSkip(event.source, "取流")
                    event.success -> health.recordSuccess(event.source, event.message, log = false)
                    else -> health.recordFailure(
                        source = event.source,
                        reason = event.failureReason,
                        message = event.message ?: "取流失败",
                    )
                }
            },
        )
        return kit.play(
            track = track,
            quality = quality,
            allowFallback = allowFallback,
            fallback = options,
        )
    }

    suspend fun health(): List<SourceHealth> = kit.health()

    /** 取当前曲目 LRC 并解析成行级歌词；没有歌词或解析失败返回空列表（不抛错）。 */
    suspend fun lyrics(track: Track): List<TimedLyricLine> {
        val result = kit.lyrics(track) ?: return emptyList()
        val main = LrcParser.parse(result.lrc)
        if (main.isNotEmpty()) return main
        return LrcParser.parse(result.translation)
    }

    /**
     * 切源保进度用：只在启用且未熔断的音源里找同曲（标题/歌手/时长匹配，阈值与跨源兜底一致），
     * 候选按用户优先级排序。只做搜索匹配，不解析直链；解析仍走 [play]（含跨源兜底）。
     */
    suspend fun findOnOtherSources(track: Track, sources: List<Source>): Track? {
        val priorityOrder = priority.orderedOnline()
        val candidates = priorityOrder.filter { it in sources && it != track.source && it != Source.LOCAL }
        if (candidates.isEmpty()) return null
        val now = health.now()
        val available = candidates.filterNot { health.isCircuitOpen(it, now) }
        if (available.isEmpty()) return null
        val keyword = listOf(track.title, track.artists.firstOrNull().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (keyword.isBlank()) return null
        val report = searchAll(keyword, limit = 8, sources = available)
        val rank = priorityOrder.withIndex().associate { (index, source) -> source to index }
        return report.allTracks
            .filter { it.source in available }
            .map { it to TrackMatcher.score(track, it) }
            .filter { (_, score) -> score >= 0.72 }
            .sortedWith(compareBy({ rank[it.first.source] ?: Int.MAX_VALUE }, { -it.second }))
            .firstOrNull()
            ?.first
    }

    /**
     * 轻量探活（启动/按需）：每个源并发做一次 limit=1 的搜索，2 秒预算，不阻塞 UI 线程调用方；
     * 冷却中的源默认跳过，force=true（手动「探活」）可强制尝试并借半开恢复。
     */
    suspend fun probeAll(
        force: Boolean = false,
        sources: List<Source>? = null,
    ): List<SourceProbeResult> {
        val targets = (sources ?: priority.enabledOrdered())
            .filter { it != Source.LOCAL }
            .distinct()
        if (targets.isEmpty()) return emptyList()
        val now = health.now()
        return coroutineScope {
            targets.map { source ->
                async {
                    if (!force && health.isCircuitOpen(source, now)) {
                        val remainSec = ((health.cooldownRemainingMs(source, now) + 999L) / 1000L).coerceAtLeast(1L)
                        SourceProbeResult(
                            source = source,
                            ok = false,
                            skipped = true,
                            message = "熔断冷却中（剩 ${remainSec}s），已跳过探活",
                        )
                    } else {
                        val start = System.currentTimeMillis()
                        val result = runCatching {
                            withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                                kit.search(source, PROBE_KEYWORD, limit = 1)
                            }
                        }
                        val elapsed = System.currentTimeMillis() - start
                        if (result.isSuccess) {
                            val tracks = result.getOrNull()
                            if (tracks == null) {
                                val msg = "探活超时 ${PROBE_TIMEOUT_MS}ms"
                                health.recordFailure(source, com.aurora06.source.FailureReason.NETWORK, msg)
                                SourceProbeResult(source, ok = false, skipped = false, message = msg, elapsedMs = elapsed)
                            } else {
                                health.recordSuccess(source, "${source.label} 探活成功（${elapsed}ms）", log = true)
                                SourceProbeResult(
                                    source,
                                    ok = true,
                                    skipped = false,
                                    message = "探活可达（${tracks.size} 条，${elapsed}ms）",
                                    elapsedMs = elapsed,
                                )
                            }
                        } else {
                            val error = result.exceptionOrNull()
                            val reason = (error as? SourceException)?.reason ?: com.aurora06.source.FailureReason.NETWORK
                            val msg = "探活失败：${probeError(error)}"
                            health.recordFailure(source, reason, msg)
                            SourceProbeResult(source, ok = false, skipped = false, message = msg, elapsedMs = elapsed)
                        }
                    }
                }
            }.awaitAll()
        }
    }

    /**
     * 一键清除本机保存的三源登录会话（Cookie / token / 昵称缓存）。
     * 只调用各音源自己的 logout()，不动播放队列、历史与其它偏好；设备标识（kg.mid 等）保留。
     */
    fun clearAllSessions() {
        auth.logoutAll()
    }

    suspend fun diagnoseText(keyword: String): String {
        val base = kit.diagnoseText(keyword, AudioQuality.STANDARD)
        return base.trimEnd() + "\n\n" + health.diagnosticsText()
    }

    /** 诊断用：健康状态/冷却/最近错误 + 最近 20 条源日志。 */
    fun healthReportText(): String = health.diagnosticsText()

    fun recentLogs(limit: Int = SourceHealthCenter.MAX_LOGS): List<SourceLogEntry> = health.recentLogs(limit)

    /** 取流探测时各源用的 Referer，播放时必须带上，否则 CDN 可能返回 HTML/403。 */
    fun playbackHeaders(source: Source): Map<String, String> = when (source) {
        Source.QQ -> mapOf(
            "Referer" to "https://y.qq.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.KUGOU -> mapOf(
            "Referer" to "https://www.kugou.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.KUWO -> mapOf(
            "Referer" to "https://www.kuwo.cn/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.MIGU -> mapOf(
            "Referer" to "https://music.migu.cn/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.BILIBILI -> mapOf(
            "Referer" to "https://www.bilibili.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.TAIHE -> mapOf(
            "Referer" to "https://music.taihe.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.NETEASE -> mapOf("User-Agent" to DESKTOP_UA)

        Source.LOCAL -> emptyMap()
    }

    /** 给 UI 的一句话原因；登录/会员/风控/限流等由套件分类，这里不重造。 */
    fun hint(t: Throwable): String = when (t) {
        is SourceException -> "${t.userHint()}（${t.reason}）"
        else -> "网络或解析失败：${t.javaClass.simpleName}"
    }

    private fun probeError(error: Throwable?): String = when (error) {
        null -> "未知错误"
        is SourceException -> "${error.reason}: ${error.message}"
        else -> "${error.javaClass.simpleName}: ${error.message.orEmpty().take(100)}"
    }

    private companion object {
        const val PROBE_TIMEOUT_MS = 2_000L
        const val PROBE_KEYWORD = "热门"

        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
    }
}
