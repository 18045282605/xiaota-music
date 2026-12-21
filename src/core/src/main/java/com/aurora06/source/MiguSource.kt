package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 咪咕音源（咪咕音乐 App 公开接口，无第三方库）：
 *  - 搜索：`app.c.nf.migu.cn/MIGUM2.0/v1.0/content/search_all.do`；
 *  - 取流：`/v1.0/content/sub/listen.do` → `songListens[0].url`（游客可用 LQ/PQ/HQ/SQ 逐档回退）；
 *  - 标签按实际返回的 formatType 标注（LQ=64k / PQ=128k / HQ=320k / SQ=无损），不照抄请求档位；
 *  - 歌词：搜索项自带 `lyricUrl`，直接拉 LRC 文本。
 */
/** 解析咪咕 `length` 字段（"00:03:02" / "03:02"）为毫秒；缺失/非法返回 0。 */
internal fun parseMiguDurationMs(raw: String?): Long {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return 0L
    val parts = text.split(':').map { it.trim().toLongOrNull() ?: return 0L }
    val seconds = when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        else -> return 0L
    }
    return if (seconds > 0L) seconds * 1000L else 0L
}

class MiguSource(
    private val client: OkHttpClient = defaultSourceHttp(),
) {
    val isLoggedIn: Boolean get() = false
    fun logout() = Unit

    /** 时长补查用短超时客户端：搜索接口本身不带时长，逐曲查 resourceinfo.do 有界并发，失败不影响搜索。 */
    private val metaClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(2500L, TimeUnit.MILLISECONDS).build()
    }

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/search_all.do".toHttpUrl().newBuilder()
            .addQueryParameter("text", keyword)
            .addQueryParameter("pageNo", "1")
            .addQueryParameter("pageSize", limit.coerceIn(1, 50).toString())
            .addQueryParameter("isCorrect", "1")
            .addQueryParameter("isSparse", "0")
            .addQueryParameter("sort", "0")
            .addQueryParameter(
                "searchSwitch",
                """{"song":1,"album":0,"singer":0,"tagSong":0,"mvSong":0,"bestShow":1,"songlist":0}""",
            )
            .build()
        val o = execute(url.toString(), "咪咕搜索")
        val code = o.str("code")
        if (code != null && code != "000000") {
            throw SourceException(FailureReason.INVALID_RESPONSE, "咪咕搜索失败 code=$code ${o.str("info").orEmpty()}")
        }
        val groups = o.obj("songResultData")?.arr("resultList").orEmpty()
        val tracks = groups.flatMap { it.arr().orEmpty() }
            .mapNotNull { (it as? JsonObject)?.toTrack() }
            .distinctBy { it.key }
        if (tracks.isEmpty()) throw SourceException(FailureReason.NOT_FOUND, "咪咕未搜索到“$keyword”")
        // search_all.do 不返回时长：能取就补（resourceinfo.do → resource[0].length），取不到保持 0，UI 显示 --:--
        enrichDurations(tracks)
    }

    private suspend fun enrichDurations(tracks: List<Track>): List<Track> = coroutineScope {
        val semaphore = Semaphore(6)
        tracks.map { track ->
            if (track.durationMs > 0L) {
                async { track }
            } else {
                async {
                    val ms = semaphore.withPermit {
                        runCatching { fetchDurationMs(track.id) }.getOrDefault(0L)
                    }
                    if (ms > 0L) track.copy(durationMs = ms) else track
                }
            }
        }.awaitAll()
    }

    private fun fetchDurationMs(contentId: String): Long {
        val url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do".toHttpUrl().newBuilder()
            .addQueryParameter("needSimple", "00")
            .addQueryParameter("resourceType", "2")
            .addQueryParameter("resourceId", contentId)
            .build()
        val o = execute(url.toString(), "咪咕时长", metaClient)
        val resource = o.arr("resource")?.firstOrNull() as? JsonObject
        return parseMiguDurationMs(resource?.str("length"))
    }

    private fun JsonObject.toTrack(): Track? {
        val contentId = str("contentId")?.takeIf { it.isNotBlank() } ?: return null
        val copyrightId = str("copyrightId").orEmpty()
        val title = decodeEntities(str("name") ?: return null).trim().ifEmpty { return null }
        val artists = arr("singers").orEmpty().mapNotNull { (it as? JsonObject)?.str("name")?.trim() }.filter { it.isNotEmpty() }
        val album = (arr("albums")?.firstOrNull() as? JsonObject)?.str("name").orEmpty()
        val cover = (arr("imgItems")?.firstOrNull() as? JsonObject)?.str("img")?.takeIf { it.startsWith("http") }
        val lyricUrl = str("lyricUrl").orEmpty()
        return Track(
            source = Source.MIGU,
            id = contentId,
            title = title,
            artists = artists.ifEmpty { listOf("未知歌手") },
            album = album,
            coverUrl = cover,
            durationMs = 0L,
            mediaId = contentId,
            extra = buildMap {
                put("mg.contentId", contentId)
                if (copyrightId.isNotBlank()) put("mg.copyrightId", copyrightId)
                str("id")?.let { put("mg.songId", it) }
                if (lyricUrl.isNotBlank()) put("mg.lyricUrl", lyricUrl)
            },
        )
    }

    private fun toneChain(quality: AudioQuality): List<String> = when (quality) {
        AudioQuality.HIRES, AudioQuality.SPATIAL, AudioQuality.LOSSLESS -> listOf("SQ", "HQ", "PQ", "LQ")
        AudioQuality.EXHIGH -> listOf("HQ", "PQ", "LQ")
        AudioQuality.HIGHER -> listOf("HQ", "PQ", "LQ")
        AudioQuality.STANDARD -> listOf("PQ", "LQ")
    }

    private fun labelOf(tone: String): String = when (tone) {
        "SQ" -> AudioQuality.LOSSLESS.label
        "HQ" -> AudioQuality.EXHIGH.label
        "PQ" -> AudioQuality.STANDARD.label
        else -> "标准 64k"
    }

    private fun bitrateOf(tone: String): Int = when (tone) {
        "SQ" -> 900_000
        "HQ" -> 320_000
        "PQ" -> 128_000
        else -> 64_000
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.MIGU) throw SourceException(FailureReason.NOT_FOUND, "MiguSource 只能解析咪咕曲目")
        val contentId = track.extra["mg.contentId"] ?: track.id
        val copyrightId = track.extra["mg.copyrightId"].orEmpty()
        val notes = ArrayList<String>()
        var lastCode = ""
        for (tone in toneChain(quality)) {
            try {
                val url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/sub/listen.do".toHttpUrl().newBuilder()
                    .addQueryParameter("contentId", contentId)
                    .apply { if (copyrightId.isNotBlank()) addQueryParameter("copyrightId", copyrightId) }
                    .addQueryParameter("cmsId", "000001")
                    .addQueryParameter("resourceType", "2")
                    .addQueryParameter("channel", "0146921")
                    .addQueryParameter("toneFlag", tone)
                    .addQueryParameter("netType", "01")
                    .build()
                val o = execute(url.toString(), "咪咕取流")
                val code = o.str("code").orEmpty()
                if (code != "000000") {
                    lastCode = code
                    notes += "$tone:code=$code(${o.str("info").orEmpty().take(40)})"
                    continue
                }
                val listen = o.arr("songListens")?.firstOrNull() as? JsonObject
                val streamUrl = listen?.str("url").orEmpty()
                if (!streamUrl.startsWith("http")) {
                    notes += "$tone:empty-url"
                    continue
                }
                val actualTone = listen?.str("formatType")?.takeIf { it.isNotBlank() } ?: tone
                val pr = probeStream(client, streamUrl, referer = "https://music.migu.cn/")
                if (pr.ok) {
                    return@withContext ResolvedStream(
                        url = streamUrl,
                        quality = labelOf(actualTone),
                        bitrate = bitrateOf(actualTone),
                        contentType = pr.contentType,
                        contentLength = pr.contentLength,
                        note = "migu tone=$tone actual=$actualTone cid=$contentId ${pr.summary()}" +
                            if (notes.isNotEmpty()) " | ${notes.joinToString(",")}" else "",
                    )
                }
                notes += "$tone:probe-fail(${pr.summary()})"
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                notes += "$tone:${diagError(e).take(70)}"
            }
        }
        val reason = when (lastCode) {
            "400001", "400002" -> FailureReason.VIP_REQUIRED
            else -> FailureReason.NO_STREAM
        }
        // 不在 message 里写死「版权/VIP」：具体原因由 SourceKit.resolve 统一按详情文本细化
        throw SourceException(reason, "咪咕没有可用播放地址", detail = notes.joinToString("; ").take(400))
    }

    suspend fun lyrics(track: Track): LyricResult? = withContext(Dispatchers.IO) {
        val url = track.extra["mg.lyricUrl"]?.takeIf { it.startsWith("http") } ?: return@withContext null
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@runCatching null
                val text = res.body?.string().orEmpty()
                if (text.isBlank()) null else LyricResult(lrc = text)
            }
        }.getOrNull()
    }

    private fun execute(url: String, tag: String, http: OkHttpClient = client): JsonObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://music.migu.cn/")
            .header("channel", "0146921")
            .header("uiVersion", "A_music_9.6.5")
            .header("deviceId", "aurora06-pad")
            .get().build()
        try {
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val obj = runCatching { SourceJson.parseToJsonElement(text).obj() }.getOrNull()
                if (obj == null) throw SourceException(
                    FailureReason.INVALID_RESPONSE, "$tag 返回非 JSON (${res.code}): ${text.take(100)}", httpCode = res.code,
                )
                if (!res.isSuccessful) throw SourceException(
                    when (res.code) {
                        403 -> FailureReason.REGION_BLOCKED
                        429 -> FailureReason.RATE_LIMITED
                        else -> FailureReason.INVALID_RESPONSE
                    },
                    "$tag HTTP ${res.code}", httpCode = res.code,
                )
                return obj
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException(FailureReason.NETWORK, "$tag 网络失败: ${e.message?.take(100)}", cause = e)
        }
    }

    private companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }
}
