package com.aurora06.source

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

data class SearchOutcome(
    val source: Source,
    val tracks: List<Track>,
    val error: String?,
    val elapsedMs: Long,
)

data class SearchReport(
    val query: String,
    val outcomes: List<SearchOutcome>,
) {
    val allTracks: List<Track> get() = outcomes.flatMap { it.tracks }
    fun tracksOf(source: Source): List<Track> = outcomes.firstOrNull { it.source == source }?.tracks.orEmpty()
    fun summary(): String = outcomes.joinToString("\n") { o ->
        val head = if (o.error == null) "${o.tracks.size} 首" else "失败: ${o.error}"
        "${o.source.label}（${o.elapsedMs}ms） $head"
    }
}

data class PlayResolution(
    val original: Track,
    val track: Track,
    val stream: ResolvedStream,
    val usedFallback: Boolean,
    val notes: List<String>,
)

data class SourceHealth(
    val source: Source,
    val loggedIn: Boolean,
    val account: String,
)

data class DiagnosticItem(
    val source: Source,
    val query: String,
    val searchCount: Int,
    val firstTrack: Track?,
    val resolved: ResolvedStream?,
    val resolveError: String?,
    val fallback: PlayResolution?,
    val elapsedMs: Long,
)

/**
 * 统一入口。云屿/播放器只需依赖：
 *  - searchAll() 并发搜三源，保留 alternatives 与失败原因；
 *  - resolve() 解析某一首歌的直链；
 *  - play() 主源失败或只拿到试听片段时，自动同曲搜索其它源并解析（换源兜底）；
 *  - diagnose() 给账号页/调试页用的可读报告。
 *
 * 注意：AudioTrack/Media3 直接播放 ResolvedStream.url；无权限、需登录、试听曲等全部以
 * SourceException(reason,...) 或 stream.trial=true 明确暴露，不再静默返回空地址。
 */
class SourceKit(
    val store: SourceSessionStore = MemorySessionStore(),
    client: okhttp3.OkHttpClient = defaultSourceHttp(),
) {
    val netease = NeteaseSource(store, client)
    val qq = QqSource(store, client)
    val kugou = KugouSource(store, client)

    suspend fun search(source: Source, keyword: String, limit: Int = 20): List<Track> = when (source) {
        Source.NETEASE -> netease.search(keyword, limit)
        Source.QQ -> qq.search(keyword, limit)
        Source.KUGOU -> kugou.search(keyword, limit)
    }

    suspend fun searchAll(
        keyword: String,
        limit: Int = 10,
        sources: List<Source> = listOf(Source.NETEASE, Source.QQ, Source.KUGOU),
    ): SearchReport = coroutineScope {
        val jobs = sources.map { source ->
            async {
                val t0 = System.currentTimeMillis()
                val r = runCatching { search(source, keyword, limit) }
                val elapsed = System.currentTimeMillis() - t0
                val e = r.exceptionOrNull()
                SearchOutcome(
                    source = source,
                    tracks = r.getOrDefault(emptyList()),
                    error = e?.let { diagError(it) },
                    elapsedMs = elapsed,
                )
            }
        }
        SearchReport(keyword, jobs.awaitAll())
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = when (track.source) {
        Source.NETEASE -> netease.resolve(track, quality)
        Source.QQ -> qq.resolve(track, quality)
        Source.KUGOU -> kugou.resolve(track, quality)
    }

    suspend fun lyrics(track: Track): LyricResult? = when (track.source) {
        Source.NETEASE -> netease.lyrics(track.id)
        Source.QQ -> qq.lyrics(track)
        Source.KUGOU -> kugou.lyrics(track)
    }

    /**
     * 主源 -> 同曲跨源兜底。
     * - 主源成功且非试听：直接返回（usedFallback=false）；
     * - 主源失败/只给试听：用“歌名 + 第一歌手”在其它两源搜索，按标题/歌手/时长匹配，
     *   取优先级最高的可播非试听结果；
     * - 其它源也只有试听：返回试听结果但 stream.trial=true，UI 必须显式标注；
     * - 全部失败：抛主源异常（若主源是试听则抛 NO_STREAM），notes 带完整尝试记录。
     */
    suspend fun play(
        track: Track,
        quality: AudioQuality = AudioQuality.EXHIGH,
        allowFallback: Boolean = true,
        alternativeTimeoutMs: Long = 8_000L,
    ): PlayResolution {
        val notes = ArrayList<String>()
        var trialPrimary: PlayResolution? = null
        var primaryError: Throwable? = null

        try {
            val s = resolve(track, quality)
            if (!s.trial) {
                return PlayResolution(track, track, s, usedFallback = false, notes = listOf("主源 ${track.source.label} 命中 ${s.quality}"))
            }
            trialPrimary = PlayResolution(track, track, s, usedFallback = false, notes = listOf("主源 ${track.source.label} 仅试听(${s.trialSeconds}s)"))
            notes += "${track.source.label}: 仅返回试听 ${s.trialSeconds}s"
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            primaryError = e
            notes += "${track.source.label} 失败: ${diagError(e)}"
        }

        if (!allowFallback) {
            trialPrimary?.let { return it }
            throw (primaryError ?: SourceException(FailureReason.NO_STREAM, "无可用播放地址"))
        }

        val query = listOf(track.title, track.artists.firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
        val altSources = Source.values().filter { it != track.source }
        val searchReport = searchAll(query, limit = 8, sources = altSources)
        searchReport.outcomes.forEach { o ->
            if (o.error != null) notes += "${o.source.label} 兜底搜索失败: ${o.error}"
            else notes += "${o.source.label} 兜底候选 ${o.tracks.size} 首"
        }
        val candidates = searchReport.allTracks
            .map { t -> t to TrackMatcher.score(track, t) }
            .filter { (_, score) -> score >= MATCH_THRESHOLD }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.key }
            .take(5)

        var altTrial: PlayResolution? = null
        for (cand in candidates) {
            val r = try {
                withTimeoutOrNull(alternativeTimeoutMs) { resolve(cand, quality) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                notes += "${cand.source.label}「${cand.title}」取流失败: ${diagError(e)}"
                null
            }
            if (r == null) {
                notes += "${cand.source.label}「${cand.title}」超时/无地址"
                continue
            }
            if (!r.trial) {
                notes += "换源成功: ${cand.source.label}「${cand.title}」→ ${r.quality}"
                return PlayResolution(track, cand, r, usedFallback = true, notes = notes)
            }
            notes += "${cand.source.label}「${cand.title}」也是试听 ${r.trialSeconds}s"
            if (altTrial == null) altTrial = PlayResolution(track, cand, r, usedFallback = true, notes = notes.toList())
        }

        altTrial?.let { return it.copy(notes = notes) }
        trialPrimary?.let { return it.copy(notes = notes) }
        if (primaryError is SourceException) {
            val e = primaryError as SourceException
            throw SourceException(e.reason, e.message.orEmpty(), e.httpCode, listOf(e.detail, notes.joinToString("; ")).filter { it.isNotBlank() }.joinToString(" || ").take(900), e)
        }
        throw SourceException(FailureReason.NO_STREAM, "全部音源均无可播地址", detail = notes.joinToString("; ").take(900), cause = primaryError)
    }

    suspend fun health(): List<SourceHealth> = listOf(
        SourceHealth(Source.NETEASE, netease.isLoggedIn, netease.profile()?.nickname?.take(20).orEmpty()),
        SourceHealth(Source.QQ, qq.isLoggedIn, qq.profile()?.let { "QQ ${maskSecret(it.userId)}" }.orEmpty()),
        SourceHealth(Source.KUGOU, kugou.isLoggedIn, kugou.profile()?.nickname?.take(20).orEmpty()),
    )

    suspend fun diagnose(keyword: String, quality: AudioQuality = AudioQuality.EXHIGH): List<DiagnosticItem> = coroutineScope {
        Source.values().map { source ->
            async {
                val t0 = System.currentTimeMillis()
                var first: Track? = null
                var resolved: ResolvedStream? = null
                var resolveError: String? = null
                var fallback: PlayResolution? = null
                var count = 0
                try {
                    val list = search(source, keyword, 3)
                    count = list.size
                    first = list.firstOrNull()
                    if (first != null) {
                        try {
                            resolved = resolve(first, quality)
                        } catch (e: Throwable) {
                            resolveError = diagError(e)
                            fallback = runCatching { play(first, quality, allowFallback = true) }.getOrNull()
                        }
                    }
                } catch (e: Throwable) {
                    resolveError = "搜索失败: ${diagError(e)}"
                }
                DiagnosticItem(source, keyword, count, first, resolved, resolveError, fallback, System.currentTimeMillis() - t0)
            }
        }.awaitAll()
    }

    suspend fun diagnoseText(keyword: String, quality: AudioQuality = AudioQuality.EXHIGH): String {
        val items = diagnose(keyword, quality)
        return buildString {
            appendLine("【AURORA-06 音源诊断】关键词=“$keyword” 目标音质=${quality.label}")
            appendLine("账号: 网易云=${if (netease.isLoggedIn) "已登录" else "游客"} QQ=${if (qq.isLoggedIn) "已登录" else "游客"} 酷狗=${if (kugou.isLoggedIn) "已登录" else "游客"}")
            items.forEach { it ->
                appendLine("")
                appendLine("== ${it.source.label} (${it.elapsedMs}ms) ==")
                appendLine("搜索命中: ${it.searchCount}")
                it.firstTrack?.let { t ->
                    appendLine("首曲: ${t.title} — ${t.artistText} [id=${t.id}${t.mediaId?.let { m -> ", media=$m" }.orEmpty()}]")
                }
                it.resolved?.let { s ->
                    appendLine("直链成功: quality=${s.quality} trial=${s.trial} bitrate=${s.bitrate} len=${s.contentLength}")
                    appendLine("  host=${safeHost(s.url)} | ${s.note.take(200)}")
                }
                it.resolveError?.let { e -> appendLine("直链失败: $e") }
                it.fallback?.let { f ->
                    appendLine("跨源兜底: ${f.track.source.label}「${f.track.title}」 usedFallback=${f.usedFallback} quality=${f.stream.quality} trial=${f.stream.trial}")
                    appendLine("  host=${safeHost(f.stream.url)}")
                    f.notes.takeLast(4).forEach { n -> appendLine("  · $n") }
                }
            }
        }
    }

    fun safeHost(url: String): String = runCatching {
        val u = URI(url)
        "${u.host ?: "?"}${u.path.orEmpty().take(40)}"
    }.getOrElse { url.take(50) }
}

internal fun diagError(e: Throwable): String = when (e) {
    is SourceException -> "${e.reason}: ${e.message}"
    else -> "${e.javaClass.simpleName}: ${e.message?.take(120)}"
}

private const val MATCH_THRESHOLD = 0.72

/** 同曲匹配：标题为主，歌手/时长做约束，避免兜底换到同名翻唱/伴奏。 */
object TrackMatcher {
    private val BRACKETS = Regex("[（(\\[【].*?[）)\\]】]")
    private val EXTRA = Regex("\\b(live|伴奏|instrumental|remix|dj版|dj)\\b", RegexOption.IGNORE_CASE)

    fun normalizeTitle(s: String): String =
        s.lowercase()
            .replace(BRACKETS, " ")
            .replace(EXTRA, " ")
            .replace(Regex("[\\s\\-_·•/\\\\，,。.！!？?'\"“”‘’]+"), "")
            .trim()

    private fun normalizeArtist(s: String): String =
        s.lowercase().replace(Regex("[\\s&\\-/,，、]+"), "").trim()

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        return (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()
    }

    private fun dice(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a.contains(b) || b.contains(a)) return 0.9
        val A = bigrams(a); val B = bigrams(b)
        val inter = A.intersect(B).size
        if (inter == 0) return 0.0
        return 2.0 * inter / (A.size + B.size)
    }

    private fun hasAltVersion(title: String): Boolean =
        Regex("(?i)\\b(live|伴奏|instrumental|remix|dj版|dj|翻唱|cover)\\b|现场|演唱会").containsMatchIn(title)

    fun score(a: Track, b: Track): Double {
        val ta = normalizeTitle(a.title)
        val tb = normalizeTitle(b.title)
        val titleScore = dice(ta, tb)
        if (titleScore < 0.55) return 0.0
        val artistA = a.artists.map { normalizeArtist(it) }.filter { it.isNotBlank() }
        val artistB = b.artists.map { normalizeArtist(it) }.filter { it.isNotBlank() }
        val artistOverlap = artistA.any { aa ->
            artistB.any { bb -> aa == bb || aa.contains(bb) || bb.contains(aa) }
        }
        val artistScore = if (artistOverlap) 1.0 else 0.0
        // 歌手不同会显著降权；标题完全一致但歌手不同仍可能误匹配翻唱
        var total = titleScore * 0.72 + artistScore * 0.28
        val altA = hasAltVersion(a.title)
        val altB = hasAltVersion(b.title)
        // 录音室版不自动兜底到 Live/伴奏/Remix：宁可提示换不了源，也不要静默播错版本
        if (altA != altB) total -= 0.40
        if (a.durationMs > 10_000 && b.durationMs > 10_000) {
            val delta = kotlin.math.abs(a.durationMs - b.durationMs)
            if (delta > 25_000) total -= 0.15
            else if (delta < 5_000) total += 0.05
        }
        // 歌手不一致：即使歌名完全相同（翻唱/伴奏/同名曲）也降权到阈值以下，除非原曲没有歌手信息
        if (!artistOverlap) total -= if (artistA.isEmpty() || artistB.isEmpty()) 0.05 else 0.20
        return total.coerceIn(0.0, 1.0)
    }
}
