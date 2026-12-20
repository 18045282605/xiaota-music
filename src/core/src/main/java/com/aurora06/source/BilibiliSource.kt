package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * 哔哩哔哩音源（Web 公开接口，无第三方库）：
 *  - 搜索：`x/web-interface/search/type?search_type=video`，需先取 buvid3/buvid4 访客指纹 + 搜索页 Referer；
 *  - 取流：`x/web-interface/view` 取 cid → `x/player/playurl?fnval=16` 取 DASH 纯音频流（m4s），带视频页 Referer 实探；
 *  - 标签按实际返回的音频流 id 标注（30216=64k / 30232=132k / 30280=192k / 30250=杜比 / 30251=Hi-Res）；
 *  - 无歌词接口。
 */
class BilibiliSource(
    private val client: OkHttpClient = defaultSourceHttp(),
) {
    val isLoggedIn: Boolean get() = false
    fun logout() = Unit

    private val fingerprintLock = Mutex()
    @Volatile
    private var buvid: Pair<String, String>? = null

    private suspend fun buvid(): Pair<String, String> {
        buvid?.let { return it }
        return fingerprintLock.withLock {
            buvid?.let { return@withLock it }
            val o = executeJson("https://api.bilibili.com/x/frontend/finger/spi", referer = "https://www.bilibili.com/", tag = "哔哩哔哩指纹")
            val data = o.obj("data")
            val b3 = data?.str("b_3").orEmpty()
            val b4 = data?.str("b_4").orEmpty()
            if (b3.isBlank()) {
                throw SourceException(FailureReason.INVALID_RESPONSE, "哔哩哔哩未返回访客指纹 buvid3")
            }
            (b3 to b4).also { buvid = it }
        }
    }

    private suspend fun cookie(): String = buvid().let { (b3, b4) -> "buvid3=$b3; buvid4=$b4" }

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val cookie = cookie()
        val url = "https://api.bilibili.com/x/web-interface/search/type".toHttpUrl().newBuilder()
            .addQueryParameter("search_type", "video")
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("page", "1")
            .build()
        var o = executeJson(url.toString(), referer = "https://search.bilibili.com/", cookie = cookie, tag = "哔哩哔哩搜索")
        var code = o.int("code") ?: -1
        if (code == -412) {
            // 风控命中：丢弃指纹重取一次
            buvid = null
            o = executeJson(url.toString(), referer = "https://search.bilibili.com/", cookie = cookie(), tag = "哔哩哔哩搜索")
            code = o.int("code") ?: -1
        }
        if (code != 0) {
            val reason = when (code) {
                -412 -> FailureReason.CRISIS_BLOCKED
                -509 -> FailureReason.RATE_LIMITED
                -799 -> FailureReason.RATE_LIMITED
                else -> FailureReason.INVALID_RESPONSE
            }
            throw SourceException(reason, "哔哩哔哩搜索失败 code=$code ${o.str("message").orEmpty()}")
        }
        val tracks = o.obj("data")?.arr("result").orEmpty()
            .mapNotNull { (it as? JsonObject)?.toTrack() }
            .distinctBy { it.id }
            .take(limit)
        if (tracks.isEmpty()) throw SourceException(FailureReason.NOT_FOUND, "哔哩哔哩未搜索到“$keyword”")
        tracks
    }

    private fun JsonObject.toTrack(): Track? {
        val bvid = str("bvid")?.takeIf { it.isNotBlank() } ?: return null
        val rawTitle = str("title").orEmpty()
        val title = decodeEntities(rawTitle).trim().ifEmpty { return null }
        val author = str("author")?.trim().orEmpty()
        val pic = str("pic").orEmpty().let {
            when {
                it.startsWith("http") -> it
                it.startsWith("//") -> "https:$it"
                else -> ""
            }
        }.ifBlank { null }
        return Track(
            source = Source.BILIBILI,
            id = bvid,
            title = title,
            artists = listOf(author.ifEmpty { "哔哩哔哩 UP" }),
            album = "哔哩哔哩",
            coverUrl = pic,
            durationMs = parseDurationMs(str("duration").orEmpty()),
            mediaId = str("aid").orEmpty(),
            extra = buildMap {
                put("bili.bvid", bvid)
                str("aid")?.let { put("bili.aid", it) }
                str("cid")?.takeIf { it.isNotBlank() && it != "0" }?.let { put("bili.cid", it) }
            },
        )
    }

    /** 播放地址档位链：从请求档位往下降；返回的音频流 id 决定实际标签。 */
    private fun audioIdChain(quality: AudioQuality): List<Int> = when (quality) {
        AudioQuality.HIRES, AudioQuality.SPATIAL -> listOf(30251, 30250, 30280, 30232, 30216)
        AudioQuality.LOSSLESS -> listOf(30280, 30232, 30216)
        AudioQuality.EXHIGH -> listOf(30280, 30232, 30216)
        AudioQuality.HIGHER -> listOf(30232, 30216)
        AudioQuality.STANDARD -> listOf(30216, 30232)
    }

    private fun labelOf(audioId: Int): String = when (audioId) {
        30251 -> "Hi-Res AAC"
        30250 -> "杜比 AAC"
        30280 -> AudioQuality.HIGHER.label
        30232 -> "标准 132k"
        else -> "标准 64k"
    }

    private fun bitrateOf(audioId: Int, bandwidth: Int): Int = when {
        bandwidth > 0 -> bandwidth
        audioId == 30251 -> 192_000
        audioId == 30250 -> 256_000
        audioId == 30280 -> 192_000
        audioId == 30232 -> 132_000
        else -> 64_000
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.BILIBILI) throw SourceException(FailureReason.NOT_FOUND, "BilibiliSource 只能解析哔哩哔哩曲目")
        val bvid = track.extra["bili.bvid"] ?: track.id
        val cookie = cookie()
        var cid = track.extra["bili.cid"]
        if (cid.isNullOrBlank()) {
            val viewUrl = "https://api.bilibili.com/x/web-interface/view".toHttpUrl().newBuilder()
                .addQueryParameter("bvid", bvid)
                .build()
            val view = executeJson(viewUrl.toString(), referer = "https://www.bilibili.com/video/$bvid", cookie = cookie, tag = "哔哩哔哩取 cid")
            val vcode = view.int("code") ?: -1
            if (vcode != 0) {
                throw SourceException(
                    when (vcode) {
                        -404, 62002 -> FailureReason.NOT_FOUND
                        -403, -412 -> FailureReason.REGION_BLOCKED
                        else -> FailureReason.INVALID_RESPONSE
                    },
                    "哔哩哔哩 view 失败 code=$vcode ${view.str("message").orEmpty()}",
                )
            }
            cid = view.obj("data")?.str("cid") ?: (view.obj("data")?.arr("pages")?.firstOrNull() as? JsonObject)?.str("cid")
        }
        if (cid.isNullOrBlank()) throw SourceException(FailureReason.NOT_FOUND, "哔哩哔哩视频没有可用分 P（cid 为空）")

        val referer = "https://www.bilibili.com/video/$bvid"
        val playUrl = "https://api.bilibili.com/x/player/playurl".toHttpUrl().newBuilder()
            .addQueryParameter("bvid", bvid)
            .addQueryParameter("cid", cid)
            .addQueryParameter("fnval", "16")
            .addQueryParameter("qn", "64")
            .addQueryParameter("fourk", "0")
            .build()
        val play = executeJson(playUrl.toString(), referer = referer, cookie = cookie, tag = "哔哩哔哩取流")
        val pcode = play.int("code") ?: -1
        if (pcode != 0) {
            throw SourceException(
                when (pcode) {
                    -404 -> FailureReason.NOT_FOUND
                    -403, -412 -> FailureReason.REGION_BLOCKED
                    -509, -799 -> FailureReason.RATE_LIMITED
                    else -> FailureReason.INVALID_RESPONSE
                },
                "哔哩哔哩 playurl 失败 code=$pcode ${play.str("message").orEmpty()}",
            )
        }
        val data = play.obj("data")
        val audios = data?.obj("dash")?.arr("audio").orEmpty().mapNotNull { it as? JsonObject }
            .ifEmpty {
                // 老视频可能只给 durl（整轨 mp4），退化为该地址；标签按 durl 记「标准」
                data?.arr("durl").orEmpty().mapNotNull { it as? JsonObject }.map { d ->
                    JsonObject(mapOf("id" to kotlinx.serialization.json.JsonPrimitive(0), "baseUrl" to (d["url"] ?: kotlinx.serialization.json.JsonPrimitive("")), "bandwidth" to (d["size"] ?: kotlinx.serialization.json.JsonPrimitive(0))))
                }
            }
        if (audios.isEmpty()) {
            throw SourceException(FailureReason.VIP_REQUIRED, "哔哩哔哩该视频没有可取音频流（可能需要大会员/登录）")
        }
        val notes = ArrayList<String>()
        for (wanted in audioIdChain(quality)) {
            val match = audios.firstOrNull { it.int("id") == wanted } ?: continue
            val streamUrl = match.str("baseUrl") ?: match.str("base_url") ?: (match.arr("backupUrl")?.firstOrNull() as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()
            if (streamUrl.isNullOrBlank()) {
                notes += "$wanted:empty-url"
                continue
            }
            val pr = probeStream(client, streamUrl, referer = referer, userAgent = DESKTOP_UA)
            if (pr.ok) {
                val actualId = match.int("id") ?: 0
                return@withContext ResolvedStream(
                    url = streamUrl,
                    quality = if (actualId == 0) AudioQuality.STANDARD.label else labelOf(actualId),
                    bitrate = bitrateOf(actualId, match.int("bandwidth") ?: 0),
                    contentType = pr.contentType,
                    contentLength = pr.contentLength,
                    note = "bilibili bvid=$bvid cid=$cid audioId=$actualId ${pr.summary()}",
                )
            }
            notes += "$wanted:probe-fail(${pr.summary()})"
        }
        throw SourceException(FailureReason.NO_STREAM, "哔哩哔哩音频流全部不可播", detail = notes.joinToString("; ").take(300))
    }

    suspend fun lyrics(track: Track): LyricResult? = null

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
        runCatching { this.content }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun executeJson(url: String, referer: String, cookie: String? = null, tag: String): JsonObject {
        val builder = Request.Builder().url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", referer)
            .header("Origin", "https://www.bilibili.com")
            .get()
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        try {
            client.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val obj = runCatching { SourceJson.parseToJsonElement(text).obj() }.getOrNull()
                if (obj == null) {
                    throw SourceException(FailureReason.INVALID_RESPONSE, "$tag 返回非 JSON (${res.code}): ${text.take(80)}", httpCode = res.code)
                }
                if (res.code == 403) throw SourceException(FailureReason.REGION_BLOCKED, "$tag HTTP 403", httpCode = 403, detail = text.take(100))
                if (res.code == 412) throw SourceException(FailureReason.CRISIS_BLOCKED, "$tag HTTP 412 风控", httpCode = 412, detail = text.take(100))
                return obj
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException(FailureReason.NETWORK, "$tag 网络失败: ${e.message?.take(100)}", cause = e)
        }
    }

    private fun parseDurationMs(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            2 -> (parts[0] * 60 + parts[1]) * 1000
            1 -> parts[0] * 1000
            else -> 0L
        }
    }

    private companion object {
        const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }
}
