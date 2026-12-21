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

/*
 * 移植自 Listen 1（https://github.com/listen1/listen1_chrome_extension）js/provider/taihe.js
 * 实现参考其千千音乐（太合）公开 Web 接口的搜索 / 取流 / 歌词协议与签名方式。
 *
 * The MIT License (MIT)
 *
 * Copyright (c) 2016 Listen 1
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to
 * use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
 * the Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
 * IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
 * CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

/**
 * 千千音乐（太合）签名协议：
 *  - 参数含 appid=16073360 与秒级 timestamp，按 key 升序拼成 `k=v&...`（值用原始文本、不做 URL 编码），
 *    末尾拼接固定 secret 后取 MD5（小写）作为 sign；
 *  - 注意：Listen1 旧实现用 URLSearchParams + decodeURIComponent，遇到空格会变成 `+` 导致签名不一致；
 *    当前官方 Web 端与 2026-12 沙箱实测均为“原始值 + 含 timestamp 参与排序”。
 */
object TaiheProtocol {
    const val APPID = "16073360"
    const val SECRET = "0b50b02fd0d73a9c4c8c3a781c30845f"
    const val PATH_SEARCH = "/v1/search"
    const val PATH_TRACKLINK = "/v1/song/tracklink"
    const val ERR_OK = 22000
    const val ERR_NOT_FOUND = 23001

    val hosts: List<String> = listOf("https://music.taihe.com", "https://api-qianqian.91q.com")

    fun signedQuery(params: Map<String, String>, timestampSec: Long): Map<String, String> {
        val full = LinkedHashMap<String, String>()
        full.putAll(params)
        full["appid"] = APPID
        full["timestamp"] = timestampSec.toString()
        val signInput = full.keys.sorted().joinToString("&") { key -> "$key=${full.getValue(key)}" } + SECRET
        full["sign"] = md5Hex(signInput)
        return full
    }

    fun signedUrl(host: String, path: String, params: Map<String, String>, timestampSec: Long): String {
        val query = signedQuery(params, timestampSec)
        val builder = (host.trimEnd('/') + path).toHttpUrl().newBuilder()
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }
}

/**
 * 千千音乐（太合）音源适配：游客可用、无需登录。
 *  - 搜索：`/v1/search?word=&pageNo=1&type=1`
 *  - 取流：`/v1/song/tracklink?TSID=` → `data.path`（128k mp3，支持 Range 206）；Range 实探后才算可播
 *  - 歌词：`data.lyric` / 搜索项 `lyric` 返回的 LRC 文本
 *  - 失败：VIP 曲目（isVip=1 且无 path）→ VIP_REQUIRED；其余按文本统一细化 VIP/DRM/地区/版权
 */
class TaiheSource(
    private val client: OkHttpClient = defaultSourceHttp(),
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
    private val hosts: List<String> = TaiheProtocol.hosts,
) {
    val isLoggedIn: Boolean get() = false
    fun logout() = Unit

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val kw = keyword.trim()
        if (kw.isEmpty()) throw SourceException(FailureReason.NOT_FOUND, "千千音乐搜索关键词为空")
        val root = requestJson(
            TaiheProtocol.PATH_SEARCH,
            mapOf("word" to kw, "pageNo" to "1", "type" to "1"),
            "千千音乐搜索",
        )
        val tracks = parseTaiheSearch(root, kw)
        tracks.take(limit)
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.TAIHE) {
            throw SourceException(FailureReason.NOT_FOUND, "TaiheSource 只能解析千千音乐曲目")
        }
        val tsid = track.extra["th.tsid"]?.takeIf { it.isNotBlank() } ?: track.id
        val root = requestJson(TaiheProtocol.PATH_TRACKLINK, mapOf("TSID" to tsid), "千千音乐取流")
        buildTaiheStream(track, root, tsid) { url ->
            probeStream(client, url, referer = REFERER, userAgent = UA)
        }
    }

    suspend fun lyrics(track: Track): LyricResult? = withContext(Dispatchers.IO) {
        runCatching {
            var lyricUrl = track.extra["th.lyric"].orEmpty().trim()
            if (lyricUrl.isBlank()) {
                val tsid = track.extra["th.tsid"]?.takeIf { it.isNotBlank() } ?: track.id
                val root = requestJson(TaiheProtocol.PATH_TRACKLINK, mapOf("TSID" to tsid), "千千音乐歌词")
                lyricUrl = root.obj("data")?.str("lyric").orEmpty().trim()
            }
            if (!lyricUrl.startsWith("http")) return@runCatching null
            val text = fetchText(lyricUrl, "千千音乐歌词")
            val clean = text.replace("\uFEFF", "").trim()
            if (clean.isEmpty() || !clean.contains('[')) null else LyricResult(lrc = clean)
        }.getOrNull()
    }

    private fun requestJson(path: String, params: Map<String, String>, tag: String): JsonObject {
        var last: SourceException? = null
        for (host in hosts) {
            val url = TaiheProtocol.signedUrl(host, path, params, nowSec())
            try {
                val text = fetchText(url, tag)
                return parseJsonOrThrow(text, tag)
            } catch (e: SourceException) {
                val retriable = e.reason == FailureReason.NETWORK || (e.httpCode ?: 0) in 500..599
                if (!retriable) throw e
                last = e
            }
        }
        throw last ?: SourceException(FailureReason.NETWORK, "$tag 网络失败：无可用域名")
    }

    private fun fetchText(url: String, tag: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .header("Accept", "application/json, text/plain, */*")
            .get()
            .build()
        try {
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw SourceException(
                        when (res.code) {
                            403 -> FailureReason.REGION_BLOCKED
                            404 -> FailureReason.NOT_FOUND
                            429 -> FailureReason.RATE_LIMITED
                            else -> FailureReason.INVALID_RESPONSE
                        },
                        "$tag HTTP ${res.code}",
                        httpCode = res.code,
                        detail = text.take(160),
                    )
                }
                if (text.isBlank()) {
                    throw SourceException(FailureReason.INVALID_RESPONSE, "$tag 返回空响应", httpCode = res.code)
                }
                return text
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException(FailureReason.NETWORK, "$tag 网络失败: ${e.message?.take(100)}", cause = e)
        }
    }

    private companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val REFERER = "https://music.taihe.com/"
    }
}

/** 解析 `/v1/search`：state=true && errno=22000 时取 data.typeTrack；否则抛结构化 SourceException。 */
internal fun parseTaiheSearch(root: JsonObject, keyword: String): List<Track> {
    val state = root.bool("state") ?: false
    val errno = root.long("errno")?.toInt() ?: root.int("errno")
    val errmsg = root.str("errmsg").orEmpty()
    if (!state || errno != TaiheProtocol.ERR_OK) {
        val detail = "state=$state errno=$errno errmsg=$errmsg"
        val reason = when (errno) {
            TaiheProtocol.ERR_NOT_FOUND -> FailureReason.NOT_FOUND
            429 -> FailureReason.RATE_LIMITED
            else -> refineStreamFailure(FailureReason.INVALID_RESPONSE, errmsg, detail)
        }
        throw SourceException(
            reason,
            "千千音乐搜索失败：${errmsg.ifBlank { "errno=$errno" }}",
            detail = detail,
        )
    }
    val list = root.obj("data")?.arr("typeTrack").orEmpty().mapNotNull { el ->
        (el as? JsonObject)?.let { taiheTrackOf(it) }
    }
    if (list.isEmpty()) throw SourceException(FailureReason.NOT_FOUND, "千千音乐未搜索到“$keyword”")
    return list
}

private fun taiheTrackOf(o: JsonObject): Track? {
    val id = o.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val title = decodeEntities(o.str("title").orEmpty()).trim().ifEmpty { return null }
    val artists = o.arr("artist").orEmpty().mapNotNull { el ->
        (el as? JsonObject)?.str("name")?.trim()?.takeIf { it.isNotEmpty() }
    }.ifEmpty { listOf("未知歌手") }
    val durationSec = o.long("duration") ?: o.int("duration")?.toLong() ?: 0L
    val cover = normalizeTaiheCover(o.str("pic"))
    val album = decodeEntities(o.str("albumTitle").orEmpty())
    val assetId = o.str("assetId")?.trim().orEmpty()
    val lyricUrl = o.str("lyric")?.trim().orEmpty()
    val extra = LinkedHashMap<String, String>()
    extra["th.tsid"] = id
    if (assetId.isNotBlank()) extra["th.assetId"] = assetId
    if (lyricUrl.startsWith("http")) extra["th.lyric"] = lyricUrl
    return Track(
        source = Source.TAIHE,
        id = id,
        title = title,
        artists = artists,
        album = album,
        coverUrl = cover,
        durationMs = durationSec * 1000L,
        mediaId = assetId.ifBlank { id },
        extra = extra,
    )
}

private fun normalizeTaiheCover(raw: String?): String? {
    val value = raw?.trim().orEmpty()
    return when {
        value.isEmpty() -> null
        value.startsWith("http://") -> "https://" + value.removePrefix("http://")
        value.startsWith("https://") -> value
        value.startsWith("//") -> "https:$value"
        else -> null
    }
}

/**
 * 解析 `/v1/song/tracklink` 并结合 Range 实探结果生成 ResolvedStream。
 * 失败分类：VIP 曲目（isVip=1 且无 path）→ VIP_REQUIRED；源站报错文本 → 统一细化 VIP/DRM/地区/版权；
 * 直链探测 HTTP 403 → 地区/风控、429 → 限流、404 → 未找到。
 */
internal fun buildTaiheStream(
    track: Track,
    root: JsonObject,
    tsid: String,
    probe: (String) -> ProbeResult,
): ResolvedStream {
    val state = root.bool("state") ?: false
    val errno = root.long("errno")?.toInt() ?: root.int("errno")
    val errmsg = root.str("errmsg").orEmpty()
    if (!state || errno != TaiheProtocol.ERR_OK) {
        val detail = "TSID=$tsid state=$state errno=$errno errmsg=$errmsg"
        val reason = when (errno) {
            TaiheProtocol.ERR_NOT_FOUND -> FailureReason.NOT_FOUND
            429 -> FailureReason.RATE_LIMITED
            else -> refineStreamFailure(FailureReason.INVALID_RESPONSE, errmsg, detail)
        }
        throw SourceException(
            reason,
            "千千音乐取流失败：${errmsg.ifBlank { "errno=$errno" }}",
            detail = detail,
        )
    }
    val data = root.obj("data")
        ?: throw SourceException(FailureReason.INVALID_RESPONSE, "千千音乐取流响应缺少 data")
    val rawPath = data.str("path").orEmpty().trim()
    val isVip = data.bool("isVip") == true || data.str("isVip") == "1" || data.int("isVip") == 1
    val payModel = data.str("pay_model") ?: data.int("pay_model")?.toString().orEmpty()
    val biz = data.arr("bizList").orEmpty().joinToString(",") { el ->
        when (el) {
            is JsonObject -> el.str("bizType").orEmpty()
            is JsonPrimitive -> el.contentOrNull.orEmpty()
            else -> ""
        }
    }.trim(',')
    if (rawPath.isBlank() || !rawPath.startsWith("http")) {
        val detail = "TSID=$tsid isVip=$isVip pay_model=$payModel biz=$biz errmsg=$errmsg"
        if (isVip) {
            throw SourceException(
                FailureReason.VIP_REQUIRED,
                "千千音乐该曲为 VIP 曲目（游客只能试听/无直链）",
                detail = detail,
            )
        }
        val msg = "千千音乐未返回播放地址 ${data.str("title").orEmpty()}"
        val reason = refineStreamFailure(FailureReason.NO_STREAM, msg, detail)
        throw SourceException(reason, "千千音乐没有可用播放地址（$msg）", detail = detail)
    }
    val url = rawPath.https()
    val pr = probe(url)
    if (!pr.ok) {
        val reason = when (pr.httpCode) {
            403 -> FailureReason.REGION_BLOCKED
            404, 410 -> FailureReason.NOT_FOUND
            429 -> FailureReason.RATE_LIMITED
            else -> refineStreamFailure(FailureReason.NO_STREAM, "千千音乐直链探测失败 ${pr.error}", "TSID=$tsid")
        }
        throw SourceException(
            reason,
            "千千音乐直链不可播：${pr.summary()}",
            httpCode = pr.httpCode.takeIf { it > 0 },
            detail = "TSID=$tsid ${pr.summary()} ${pr.error}".take(300),
        )
    }
    val rateKbps = data.long("rate")?.toInt() ?: data.int("rate") ?: 0
    val estimatedKbps = bitrateOf(pr.totalBytes, track.durationMs)
    val kbps = when {
        rateKbps > 0 -> rateKbps
        estimatedKbps > 0 -> estimatedKbps
        else -> 128
    }
    val label = when {
        kbps >= 900 -> AudioQuality.LOSSLESS.label
        kbps >= 256 -> AudioQuality.EXHIGH.label
        kbps >= 160 -> AudioQuality.HIGHER.label
        else -> AudioQuality.STANDARD.label
    }
    return ResolvedStream(
        url = url,
        quality = label,
        bitrate = kbps * 1000,
        contentType = pr.contentType.ifBlank { "audio/mpeg" },
        contentLength = pr.totalBytes,
        note = "taihe TSID=$tsid rate=${rateKbps}kbps ${pr.summary()}",
    )
}

private fun bitrateOf(contentLength: Long, durationMs: Long): Int {
    if (contentLength <= 0 || durationMs <= 0) return 0
    return (contentLength * 8.0 / (durationMs / 1000.0) / 1000.0).toInt()
}
