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
    /** 结构化失败原因（超时/网络错误时可为 null）；用于登录态失效判定等。 */
    val failureReason: FailureReason? = null,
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
    /** QQ 网页扫码协议客户端（独立于音源 OkHttpClient，需手动跟随 302）。 */
    val qqPtlogin: QqPtloginClient = QqPtloginClient(),
) {
    val netease = NeteaseSource(store, client)
    val qq = QqSource(store, client)
    val kugou = KugouSource(store, client)
    val kuwo = KuwoSource(client)
    val migu = MiguSource(client)
    val bilibili = BilibiliSource(client)
    val taihe = TaiheSource(client)

    suspend fun search(source: Source, keyword: String, limit: Int = 20): List<Track> = when (source) {
        Source.NETEASE -> netease.search(keyword, limit)
        Source.QQ -> qq.search(keyword, limit)
        Source.KUGOU -> kugou.search(keyword, limit)
        Source.KUWO -> kuwo.search(keyword, limit)
        Source.MIGU -> migu.search(keyword, limit)
        Source.BILIBILI -> bilibili.search(keyword, limit)
        Source.TAIHE -> taihe.search(keyword, limit)
        Source.LOCAL -> emptyList()
    }

    /** 统一并发搜索；每个源单独限时（默认 2 秒），超时/失败原因写进 outcome.error，不静默吞。 */
    suspend fun searchAll(
        keyword: String,
        limit: Int = 10,
        sources: List<Source> = Source.online,
        perSourceTimeoutMs: Long = SOURCE_BUDGET_MS,
    ): SearchReport = coroutineScope {
        val jobs = sources.map { source ->
            async {
                val t0 = System.currentTimeMillis()
                val r = withTimeoutOrNull(perSourceTimeoutMs) { runCatching { search(source, keyword, limit) } }
                val elapsed = System.currentTimeMillis() - t0
                if (r == null) {
                    SearchOutcome(source, emptyList(), "超时 ${perSourceTimeoutMs}ms", elapsed)
                } else {
                    val err = r.exceptionOrNull()
                    SearchOutcome(
                        source = source,
                        tracks = r.getOrDefault(emptyList()),
                        error = err?.let { diagError(it) },
                        elapsedMs = elapsed,
                        failureReason = (err as? SourceException)?.reason,
                    )
                }
            }
        }
        SearchReport(keyword, jobs.awaitAll())
    }

    /**
     * 统一取流入口：所有源的失败都经过 [withUnifiedStreamFailure]，
     * 把 VIP / DRM / 地区 / 版权等原因归一后再交给播放器与 UI。
     */
    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = try {
        when (track.source) {
            Source.NETEASE -> netease.resolve(track, quality)
            Source.QQ -> qq.resolve(track, quality)
            Source.KUGOU -> kugou.resolve(track, quality)
            Source.KUWO -> kuwo.resolve(track, quality)
            Source.MIGU -> migu.resolve(track, quality)
            Source.BILIBILI -> bilibili.resolve(track, quality)
            Source.TAIHE -> taihe.resolve(track, quality)
            Source.LOCAL -> ResolvedStream(
                url = track.id,
                quality = "本地文件",
                contentType = "audio/*",
                note = "local content uri",
            )
        }
    } catch (e: SourceException) {
        throw e.withUnifiedStreamFailure()
    }

    suspend fun lyrics(track: Track): LyricResult? = when (track.source) {
        Source.NETEASE -> netease.lyrics(track.id)
        Source.QQ -> qq.lyrics(track)
        Source.KUGOU -> kugou.lyrics(track)
        Source.KUWO -> kuwo.lyrics(track)
        Source.MIGU -> migu.lyrics(track)
        Source.BILIBILI -> bilibili.lyrics(track)
        Source.TAIHE -> taihe.lyrics(track)
        Source.LOCAL -> null
    }

    fun isLoggedIn(source: Source): Boolean = when (source) {
        Source.NETEASE -> netease.isLoggedIn
        Source.QQ -> qq.isLoggedIn
        Source.KUGOU -> kugou.isLoggedIn
        else -> false
    }

    /**
     * 主源 -> 同曲跨源兜底（统一策略）：
     * - 本地文件（LOCAL）直出，不走网络；
     * - 主源解析限时 2 秒：成功且非试听直接返回；失败/超时/仅试听则进入兜底；
     * - 兜底：每个其它在线源各自在 2 秒总预算内完成「搜索 → 同曲匹配 → 取流」，所有源并发；
     *   任一源先拿到非试听可播地址即胜出（usedFallback=true），音质标签/presence 以实际生效流为准；
     * - 其它源也只有试听：返回试听结果但 stream.trial=true，UI 必须显式标注；
     * - 全部失败：抛主源异常（带各源失败/超时原因），notes 保留完整尝试记录。
     */
    suspend fun play(
        track: Track,
        quality: AudioQuality = AudioQuality.EXHIGH,
        allowFallback: Boolean = true,
        alternativeTimeoutMs: Long = SOURCE_BUDGET_MS,
    ): PlayResolution {
        val notes = ArrayList<String>()
        var trialPrimary: PlayResolution? = null
        var primaryError: Throwable? = null

        if (track.source == Source.LOCAL) {
            val s = resolve(track, quality)
            return PlayResolution(track, track, s, usedFallback = false, notes = listOf("本地文件直出"))
        }

        try {
            val s = withTimeoutOrNull(alternativeTimeoutMs) { resolve(track, quality) }
            if (s == null) {
                primaryError = SourceException(FailureReason.NETWORK, "主源 ${track.source.label} 取流超时 ${alternativeTimeoutMs}ms")
                notes += "${track.source.label} 失败: 取流超时 ${alternativeTimeoutMs}ms"
            } else if (!s.trial) {
                return PlayResolution(track, track, s, usedFallback = false, notes = listOf("主源 ${track.source.label} 命中 ${s.quality}"))
            } else {
                trialPrimary = PlayResolution(track, track, s, usedFallback = false, notes = listOf("主源 ${track.source.label} 仅试听(${s.trialSeconds}s)"))
                notes += "${track.source.label}: 仅返回试听 ${s.trialSeconds}s"
            }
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
        val altSources = Source.online.filter { it != track.source }
        data class AltAttempt(
            val source: Source,
            val candidate: Track?,
            val score: Double,
            val stream: ResolvedStream?,
            val error: String?,
            val elapsedMs: Long,
        )

        // 每个备用源：在同一个 2 秒预算内串行完成「搜索 → 选最佳同曲 → 取流」，各源并发
        val attempts = coroutineScope {
            altSources.map { source ->
                async {
                    val t0 = System.currentTimeMillis()
                    var cand: Track? = null
                    var score = 0.0
                    try {
                        val outcome = withTimeoutOrNull(alternativeTimeoutMs) {
                            val list = search(source, query, limit = 6)
                            val best = list.map { t -> t to TrackMatcher.score(track, t) }
                                .filter { it.second >= MATCH_THRESHOLD }
                                .maxByOrNull { it.second }
                            if (best == null) {
                                AltAttempt(source, null, 0.0, null, "兜底搜索无匹配(候选${list.size}首)", System.currentTimeMillis() - t0)
                            } else {
                                cand = best.first
                                score = best.second
                                // 同一源最多试 2 个候选（优先最高分），仍在该源 2 秒预算内
                                val ordered = list.map { t -> t to TrackMatcher.score(track, t) }
                                    .filter { it.second >= MATCH_THRESHOLD }
                                    .sortedByDescending { it.second }
                                    .map { it.first }
                                    .distinctBy { it.key }
                                    .take(2)
                                var trial: ResolvedStream? = null
                                var lastErr: String? = null
                                for (c in ordered) {
                                    try {
                                        val r = resolve(c, quality)
                                        if (!r.trial) {
                                            cand = c
                                            return@withTimeoutOrNull AltAttempt(source, c, TrackMatcher.score(track, c), r, null, System.currentTimeMillis() - t0)
                                        }
                                        if (trial == null) {
                                            trial = r
                                            cand = c
                                        }
                                    } catch (e: Throwable) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        lastErr = diagError(e)
                                    }
                                }
                                AltAttempt(
                                    source = source,
                                    candidate = cand,
                                    score = score,
                                    stream = trial,
                                    error = if (trial == null) (lastErr ?: "无可用播放地址") else null,
                                    elapsedMs = System.currentTimeMillis() - t0,
                                )
                            }
                        }
                        if (outcome != null) return@async outcome
                        AltAttempt(source, cand, score, null, "2 秒预算内未完成/超时", System.currentTimeMillis() - t0)
                    } catch (e: Throwable) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        AltAttempt(source, cand, score, null, diagError(e), System.currentTimeMillis() - t0)
                    }
                }
            }.awaitAll()
        }

        attempts.forEach { a ->
            notes += when {
                a.stream != null && !a.stream.trial ->
                    "${a.source.label} 换源成功「${a.candidate?.title}」→ ${a.stream.quality} (${a.elapsedMs}ms)"
                a.stream != null ->
                    "${a.source.label} 仅试听 ${a.stream.trialSeconds}s (${a.elapsedMs}ms)"
                a.error != null -> "${a.source.label} 兜底失败: ${a.error} (${a.elapsedMs}ms)"
                else -> "${a.source.label} 无结果 (${a.elapsedMs}ms)"
            }
        }

        val winner = attempts.filter { it.stream != null && !it.stream.trial }
            .maxByOrNull { it.score }
        if (winner != null && winner.candidate != null && winner.stream != null) {
            return PlayResolution(track, winner.candidate!!, winner.stream!!, usedFallback = true, notes = notes.toList())
        }
        val altTrial = attempts.filter { it.stream?.trial == true }.maxByOrNull { it.score }
        if (altTrial != null && altTrial.candidate != null && altTrial.stream != null) {
            return PlayResolution(track, altTrial.candidate!!, altTrial.stream!!, usedFallback = true, notes = notes.toList())
        }
        trialPrimary?.let { return it.copy(notes = notes.toList()) }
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
        SourceHealth(Source.KUWO, kuwo.isLoggedIn, ""),
        SourceHealth(Source.MIGU, migu.isLoggedIn, ""),
        SourceHealth(Source.BILIBILI, bilibili.isLoggedIn, ""),
        SourceHealth(Source.TAIHE, taihe.isLoggedIn, ""),
    )

    suspend fun diagnose(keyword: String, quality: AudioQuality = AudioQuality.EXHIGH): List<DiagnosticItem> = coroutineScope {
        Source.online.map { source ->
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
            appendLine("账号: " + Source.online.joinToString(" ") { "${it.label}=${if (isLoggedIn(it)) "已登录" else "游客"}" })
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

/** 单源失败判定/换源预算：主源或任一备用源 2 秒内未出可播直链即判失败并切下一源。 */
internal const val SOURCE_BUDGET_MS = 2_000L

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
