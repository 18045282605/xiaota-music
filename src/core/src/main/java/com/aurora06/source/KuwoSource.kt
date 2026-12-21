package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * 酷我音源（公开 Web/移动接口，无第三方库）：
 *  - 搜索：`search.kuwo.cn/r.s`（返回单引号 JSON，做严格转义后解析）；
 *  - 取流：`antiserver.kuwo.cn/anti.s` 返回直链，Range 实探确认可播；
 *  - 档位：接口对游客可能只给 128k，标签按「实探文件大小 / 时长」反推实际码率，不照抄请求档位；
 *  - 歌词：`m.kuwo.cn/newh5/singles/songinfoandlrc`。
 */
class KuwoSource(
    private val client: OkHttpClient = defaultSourceHttp(),
) {
    val isLoggedIn: Boolean get() = false
    fun logout() = Unit

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val url = "https://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", keyword)
            .addQueryParameter("ft", "music")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", limit.toString())
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
        val text = executeText(url.toString(), "酷我搜索")
        val o = parseSingleQuotedObject(text, "酷我搜索")
        val list = o.arr("abslist").orEmpty().mapNotNull { (it as? JsonObject)?.toTrack() }
        if (list.isEmpty()) throw SourceException(FailureReason.NOT_FOUND, "酷我未搜索到“$keyword”")
        list
    }

    private fun JsonObject.toTrack(): Track? {
        val rid = (str("MUSICRID") ?: str("DC_TARGETID"))?.substringAfter("MUSIC_")?.trim()
            ?.takeIf { it.isNotEmpty() && it != "0" } ?: return null
        val title = decodeEntities(str("NAME") ?: return null).trim().ifEmpty { return null }
        val artistRaw = decodeEntities(str("ARTIST").orEmpty())
        val artists = artistRaw.split("&", "、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }
        val durationSec = long("DURATION") ?: 0L
        val cover = str("web_albumpic_short").orEmpty().let {
            when {
                it.startsWith("http") -> it
                it.startsWith("//") -> "https:$it"
                it.isNotBlank() -> "https://img4.kuwo.cn/star/albumcover/$it"
                else -> ""
            }
        }.ifBlank { null }
        return Track(
            source = Source.KUWO,
            id = rid,
            title = title,
            artists = artists.ifEmpty { listOf("未知歌手") },
            album = decodeEntities(str("ALBUM").orEmpty()),
            coverUrl = cover,
            durationMs = durationSec * 1000L,
            mediaId = rid,
            extra = mapOf("kw.rid" to rid),
        )
    }

    private fun qualityChain(quality: AudioQuality): List<String> = when (quality) {
        AudioQuality.HIRES, AudioQuality.SPATIAL, AudioQuality.LOSSLESS -> listOf("flac", "320kmp3", "192kmp3", "128kmp3")
        AudioQuality.EXHIGH -> listOf("320kmp3", "192kmp3", "128kmp3")
        AudioQuality.HIGHER -> listOf("192kmp3", "128kmp3")
        AudioQuality.STANDARD -> listOf("128kmp3")
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.KUWO) throw SourceException(FailureReason.NOT_FOUND, "KuwoSource 只能解析酷我曲目")
        val rid = track.extra["kw.rid"] ?: track.mediaId ?: track.id
        val notes = ArrayList<String>()
        var lastHttp: Int? = null
        for (br in qualityChain(quality)) {
            try {
                val api = "https://antiserver.kuwo.cn/anti.s".toHttpUrl().newBuilder()
                    .addQueryParameter("type", "convert_url")
                    .addQueryParameter("format", "mp3")
                    .addQueryParameter("response", "url")
                    .addQueryParameter("rid", "MUSIC_$rid")
                    .addQueryParameter("br", br)
                    .build()
                val url = executeText(api.toString(), "酷我取流").trim().trim('"')
                if (!url.startsWith("http")) {
                    notes += "$br:empty(${url.take(30)})"
                    continue
                }
                val pr = probeStream(client, url, referer = "https://www.kuwo.cn/")
                lastHttp = pr.httpCode
                if (pr.ok) {
                    val total = pr.totalBytes
                    val kbps = bitrateOf(total, track.durationMs)
                    // 酷我对游客有时把高码率请求降级成 128k 甚至截断片段：高码率请求若实探码率明显不够，继续往下试
                    if (br != "128kmp3" && kbps in 1..159) {
                        notes += "$br:fallback-or-truncated(${kbps}kbps total=$total)"
                        continue
                    }
                    val label = actualQualityLabel(br, total, track.durationMs)
                    return@withContext ResolvedStream(
                        url = url,
                        quality = label,
                        bitrate = if (kbps > 0) kbps * 1000 else 128_000,
                        contentType = pr.contentType,
                        contentLength = total,
                        note = "kuwo br=$br actual=${if (kbps > 0) "${kbps}kbps" else "?"} rid=$rid ${pr.summary()}" +
                            if (notes.isNotEmpty()) " | ${notes.joinToString(",").take(160)}" else "",
                    )
                }
                notes += "$br:probe-fail(${pr.summary()})"
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastHttp = (e as? SourceException)?.httpCode
                notes += "$br:${diagError(e).take(80)}"
            }
        }
        val reason = when (lastHttp) {
            403 -> FailureReason.REGION_BLOCKED
            429 -> FailureReason.RATE_LIMITED
            else -> FailureReason.NO_STREAM
        }
        throw SourceException(reason, "酷我没有可用播放地址（可能版权受限）", httpCode = lastHttp, detail = notes.joinToString("; ").take(400))
    }

    suspend fun lyrics(track: Track): LyricResult? = withContext(Dispatchers.IO) {
        runCatching {
            val rid = track.extra["kw.rid"] ?: track.mediaId ?: track.id
            val url = "https://m.kuwo.cn/newh5/singles/songinfoandlrc".toHttpUrl().newBuilder()
                .addQueryParameter("musicId", rid)
                .build()
            val o = SourceJson.parseToJsonElement(executeText(url.toString(), "酷我歌词")).obj()
            val lines = o?.obj("data")?.arr("lrclist").orEmpty().mapNotNull { el ->
                val row = el as? JsonObject ?: return@mapNotNull null
                val sec = row.str("time")?.toDoubleOrNull() ?: return@mapNotNull null
                val text = decodeEntities(row.str("lineLyric").orEmpty()).trim()
                if (text.isEmpty()) return@mapNotNull null
                val totalMs = (sec * 1000).toLong()
                val min = totalMs / 60000
                val s = (totalMs % 60000) / 1000
                val cs = (totalMs % 1000) / 10
                "[%02d:%02d.%02d]%s".format(min, s, cs, text)
            }.orEmpty()
            if (lines.isEmpty()) null else LyricResult(lrc = lines.joinToString("\n"))
        }.getOrNull()
    }

    private fun actualQualityLabel(requested: String, contentLength: Long, durationMs: Long): String {
        val kbps = bitrateOf(contentLength, durationMs)
        if (kbps > 0) {
            return when {
                kbps >= 900 -> AudioQuality.LOSSLESS.label
                kbps >= 256 -> AudioQuality.EXHIGH.label
                kbps >= 160 -> AudioQuality.HIGHER.label
                else -> AudioQuality.STANDARD.label
            }
        }
        return when (requested) {
            "flac" -> AudioQuality.LOSSLESS.label
            "320kmp3" -> AudioQuality.EXHIGH.label
            "192kmp3" -> AudioQuality.HIGHER.label
            else -> AudioQuality.STANDARD.label
        }
    }

    private fun bitrateOf(contentLength: Long, durationMs: Long): Int {
        if (contentLength <= 0 || durationMs <= 0) return 0
        return (contentLength * 8.0 / (durationMs / 1000.0) / 1000.0).toInt()
    }

    private fun executeText(url: String, tag: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://www.kuwo.cn/")
            .get().build()
        try {
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw SourceException(
                    when (res.code) {
                        403 -> FailureReason.REGION_BLOCKED
                        429 -> FailureReason.RATE_LIMITED
                        else -> FailureReason.INVALID_RESPONSE
                    },
                    "$tag HTTP ${res.code}",
                    httpCode = res.code,
                    detail = text.take(120),
                )
                if (text.isBlank()) throw SourceException(FailureReason.INVALID_RESPONSE, "$tag 返回空响应", httpCode = res.code)
                return text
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

/** 酷我 `r.s` 返回单引号包裹的类 JSON：逐字符转成标准 JSON（转义值里的双引号与反斜杠）。 */
internal fun parseSingleQuotedObject(text: String, context: String): JsonObject {
    val sb = StringBuilder(text.length + 64)
    var inString = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            inString -> when (c) {
                '\\' -> {
                    val next = text.getOrNull(i + 1)
                    if (next == '\'') {
                        sb.append('\''); i++
                    } else if (next != null) {
                        sb.append('\\').append(next); i++
                    } else {
                        sb.append("\\\\")
                    }
                }

                '\'' -> {
                    sb.append('"'); inString = false
                }

                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> Unit
                else -> sb.append(c)
            }

            c == '\'' -> {
                sb.append('"'); inString = true
            }

            c == '/' && text.getOrNull(i + 1) == '/' -> {
                // 行注释：跳到行尾
                while (i < text.length && text[i] != '\n') i++
            }

            else -> sb.append(c)
        }
        i++
    }
    val parsed = runCatching { SourceJson.parseToJsonElement(sb.toString()).obj() }.getOrNull()
        ?: throw SourceException(FailureReason.INVALID_RESPONSE, "$context 返回无法解析：${text.take(100)}")
    return parsed
}

internal fun decodeEntities(s: String): String = decodeUnicodeEscapes(s)
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&apos;", "'")
    .replace("&#39;", "'")
    .replace("&quot;", "\"")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace(Regex("<[^>]+>"), "")
