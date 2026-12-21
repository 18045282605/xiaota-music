package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * QQ 音乐音源（免登免费曲 + Cookie 登录态 + web/legacy 双通道 vkey）。
 *
 * 取流顺序：
 *  1) 已登录：music.vkey.GetVkey / UrlGetVkey（网页播放器身份，qm_keyst + g_tk）；
 *  2) 无论是否登录：vkey.GetVkeyServer / CgiGetVkey（免费曲 128k 兜底，已登录时带 Cookie）；
 *  3) 每个候选 purl 用 Range 0-127 实探并要求可换 CDN 主机重试。
 *
 * 104009 invalidq 表示登录态失效/风控：进入 2 分钟熔断，并抛 CRISIS_BLOCKED，让上层换源或重登；
 * 104003 表示该档位没有权益（未登录时通常是会员/数字专辑曲），按登录态归类为 LOGIN_REQUIRED/VIP_REQUIRED。
 */
class QqSource(
    private val store: SourceSessionStore,
    private val client: OkHttpClient = defaultSourceHttp(12L),
) {
    private val json = SourceJson
    private val mediaMidCache = ConcurrentHashMap<String, String>()
    private val urlCache = ConcurrentHashMap<String, CachedUrl>()
    private val inflight = ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<ResolvedStream>>()

    @Volatile private var riskBlockedUntil = 0L
    @Volatile var lastError: String = ""
        private set

    init {
        store.keys("qq.mediaMid.").forEach { k ->
            store.get(k)?.let { mediaMidCache[k.removePrefix("qq.mediaMid.")] = it }
        }
    }

    val isLoggedIn: Boolean get() = !uin.isNullOrBlank() && !musicKey.isNullOrBlank()
    private val uin: String? get() = store.get(KEY_UIN)?.takeIf { it.isNotBlank() }
    private val musicKey: String? get() = store.get(KEY_MUSIC_KEY)?.takeIf { it.isNotBlank() }
    private val cookie: String? get() = store.get(KEY_COOKIE)?.takeIf { it.isNotBlank() }
    private val musicId: String get() = store.get(KEY_MUSIC_ID)?.takeIf { it.isNotBlank() } ?: uin.orEmpty()
    private val loginType: Int get() = store.get(KEY_LOGIN_TYPE)?.toIntOrNull() ?: 2
    private val guid: String get() = store.get(KEY_GUID) ?: (1_000_000_000L + (Math.random() * 8_999_999_999.0).toLong())
        .toString().also { store.put(KEY_GUID, it) }

    fun isRiskBlocked(): Boolean = System.currentTimeMillis() < riskBlockedUntil

    /**
     * 内部登录态落盘入口（不接任何手输 UI）：解析扫码换票生成的 Cookie 串，
     * 或 WebView 兜底扫码后由 CookieManager 捕获的整段 Cookie。
     * 必须含 uin / qqmusic_uin / musicid 之一与 qm_keyst（或 qqmusic_key）。
     */
    fun loginWithCookie(raw: String): Boolean {
        val text = raw.replace("\uFEFF", "").trim()
        if (text.isEmpty()) return false
        val map = text.split(';', '\n', '&').mapNotNull { seg ->
            val i = seg.indexOf('=')
            if (i <= 0) null else seg.substring(0, i).trim() to seg.substring(i + 1).trim()
        }.toMap()
        val u = (map["uin"] ?: map["p_uin"] ?: map["wxuin"] ?: map["qqmusic_uin"] ?: map["musicid"] ?: "").trim()
        val key = (map["qm_keyst"] ?: map["qqmusic_key"] ?: map["psrf_qqaccess_token"] ?: "").trim()
        if (u.isBlank() || key.isBlank()) {
            lastError = "Cookie 里没找到 uin / qm_keyst"
            return false
        }
        val cleanUin = u.removePrefix("o").trimStart('0').ifBlank { u.removePrefix("o") }
        val mid = (map["musicid"] ?: map["str_musicid"] ?: cleanUin).trim().removePrefix("o").ifBlank { cleanUin }
        store.put(KEY_UIN, cleanUin)
        store.put(KEY_MUSIC_ID, mid)
        store.put(KEY_MUSIC_KEY, key)
        store.put(KEY_LOGIN_TYPE, (map["tmeLoginType"] ?: map["loginType"])?.toIntOrNull()?.toString() ?: "2")
        store.put(KEY_COOKIE, "uin=$cleanUin; qqmusic_uin=$cleanUin; qm_keyst=$key; qqmusic_key=$key")
        riskBlockedUntil = 0L
        lastError = ""
        return true
    }

    fun logout() {
        listOf(KEY_UIN, KEY_MUSIC_ID, KEY_MUSIC_KEY, KEY_LOGIN_TYPE, KEY_COOKIE).forEach { store.remove(it) }
        riskBlockedUntil = 0L
        urlCache.clear()
    }

    fun profile(): AccountProfile? {
        val u = uin ?: return null
        return AccountProfile(Source.QQ, u, "QQ $u")
    }

    // ---------------------------------------------------------------- search

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        runCatching { searchWeb(keyword, limit) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: runCatching { searchMusicu(keyword, limit) }.getOrElse {
                throw SourceException(FailureReason.NOT_FOUND, "QQ 音乐未搜索到“$keyword”：${it.message?.take(120)}")
            }
    }

    private fun searchWeb(keyword: String, limit: Int): List<Track> {
        val url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp".toHttpUrl().newBuilder()
            .addQueryParameter("w", keyword)
            .addQueryParameter("format", "json")
            .addQueryParameter("p", "1")
            .addQueryParameter("n", limit.toString())
            .addQueryParameter("new_json", "1")
            .addQueryParameter("cr", "1")
            .build()
        val req = Request.Builder().url(url).header("User-Agent", WEB_UA).header("Referer", "https://y.qq.com/").get().build()
        val root = execute(client, req, "QQ 搜索")
        val list = root.obj("data")?.obj("song")?.arr("list").orEmpty()
        return list.mapNotNull { el -> (el as? JsonObject)?.toWebTrack() }
    }

    private fun searchMusicu(keyword: String, limit: Int): List<Track> {
        val payload = buildJsonObject {
            putJsonObject("comm") { put("ct", "19"); put("cv", "1859"); put("uin", "0") }
            putJsonObject("req") {
                put("method", "DoSearchForQQMusicDesktop")
                put("module", "music.search.SearchCgiService")
                putJsonObject("param") {
                    put("grp", 1); put("num_per_page", limit); put("page_num", 1)
                    put("query", keyword); put("search_type", 1)
                }
            }
        }
        val root = postMusicu(payload, withCookie = true)
        val list = root.obj("req")?.obj("data")?.obj("body")?.obj("song")?.arr("list").orEmpty()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val mid = o.str("mid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o.str("title") ?: o.str("name") ?: return@mapNotNull null
            val singers = o.arr("singer").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }
            val album = o.obj("album")
            val albumMid = album?.str("mid")?.takeIf { it.isNotBlank() }
            val mediaMid = o.str("media_mid") ?: mid
            rememberMediaMid(mid, mediaMid)
            Track(
                source = Source.QQ,
                id = mid,
                title = title,
                artists = singers.ifEmpty { listOf("未知歌手") },
                album = album?.str("name").orEmpty(),
                coverUrl = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" },
                durationMs = ((o.long("interval") ?: 0L) * 1000L),
                mediaId = mediaMid,
                extra = mapOf("qq.mediaMid" to mediaMid),
            )
        }
    }

    private fun JsonObject.toWebTrack(): Track? {
        val mid = str("mid")?.takeIf { it.isNotBlank() } ?: return null
        val title = str("name") ?: str("title") ?: return null
        val file = obj("file")
        val mediaMid = file?.str("media_mid")?.takeIf { it.isNotBlank() } ?: mid
        rememberMediaMid(mid, mediaMid)
        val singers = arr("singer").orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }
        val albumObj = obj("album")
        val albumMid = albumObj?.str("mid")?.takeIf { it.isNotBlank() }
        val interval = long("interval") ?: 0L
        return Track(
            source = Source.QQ,
            id = mid,
            title = title,
            artists = singers.ifEmpty { listOf("未知歌手") },
            album = albumObj?.str("name").orEmpty(),
            coverUrl = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" },
            durationMs = if (interval > 10_000) interval else interval * 1000L,
            mediaId = mediaMid,
            extra = mapOf("qq.mediaMid" to mediaMid),
        )
    }

    private fun rememberMediaMid(mid: String, mediaMid: String) {
        if (mediaMid.isNotBlank()) {
            mediaMidCache[mid] = mediaMid
            store.put("qq.mediaMid.$mid", mediaMid)
        }
    }

    private fun mediaMidOf(track: Track): String =
        track.extra["qq.mediaMid"]?.takeIf { it.isNotBlank() }
            ?: track.mediaId?.takeIf { it.isNotBlank() }
            ?: mediaMidCache[track.id]?.takeIf { it.isNotBlank() }
            ?: store.get("qq.mediaMid.${track.id}")?.takeIf { it.isNotBlank() }
            ?: track.id

    // ---------------------------------------------------------------- resolve

    private data class Tier(val prefix: String, val exts: List<String>, val label: String, val rank: Int)

    private val allTiers = listOf(
        // Q003 实测为 5.1 核心 + 三对重复/派生通道（秩 9），不是真 7.1.4：标签不得再写 7.1.4/全景声
        Tier("Q003", listOf(".ogg", ".mgg"), "5.1 核心/扩展", 12),
        Tier("Q005", listOf(".ogg", ".mgg"), "全景声 4.0", 11),
        Tier("Q001", listOf(".flac"), "全景声 5.1", 10),
        Tier("AI00", listOf(".flac"), "母带", 9),
        Tier("DT03", listOf(".m4a", ".mp4"), "DTS:X", 8),
        Tier("D101", listOf(".mp4", ".m4a"), "杜比全景声", 7),
        Tier("Q000", listOf(".flac"), "全景声", 6),
        Tier("F000", listOf(".flac"), "无损 SQ", 5),
        Tier("M800", listOf(".mp3"), "HQ 320k", 4),
        Tier("M500", listOf(".mp3"), "标准 128k", 2),
        Tier("C400", listOf(".m4a"), "标准 64k", 1),
    )

    private fun tiersFor(quality: AudioQuality): List<Tier> {
        val ordered = when (quality) {
            AudioQuality.SPATIAL -> listOf("Q003", "Q005", "Q001", "F000", "M800", "M500", "C400")
            AudioQuality.HIRES -> listOf("AI00", "F000", "M800", "M500", "C400")
            AudioQuality.LOSSLESS -> listOf("F000", "M800", "M500", "C400")
            AudioQuality.EXHIGH -> listOf("M800", "M500", "C400")
            AudioQuality.HIGHER, AudioQuality.STANDARD -> listOf("M500", "C400")
        }
        return ordered.mapNotNull { p -> allTiers.firstOrNull { it.prefix == p } }
    }

    private data class CachedUrl(val stream: ResolvedStream, val quality: AudioQuality, val at: Long)

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream {
        if (track.source != Source.QQ) throw SourceException(FailureReason.NOT_FOUND, "QqSource 只能解析 QQ 音乐曲目")
        val cacheKey = "${track.id}|${mediaMidOf(track)}"
        urlCache[cacheKey]?.takeIf {
            it.quality == quality && System.currentTimeMillis() - it.at < 90_000L
        }?.let { return it.stream }
        inflight[cacheKey]?.let { return it.await() }
        val deferred = kotlinx.coroutines.CompletableDeferred<ResolvedStream>()
        val existing = inflight.putIfAbsent(cacheKey, deferred)
        if (existing != null) return existing.await()
        return try {
            // 游客态 QQ 多档同请求时，高码率前缀（M800）常让整批文件名都判无权限（101404）；
            // 高码率失败后单独再试一次标准档（M500 128k），返回的标签以实际生效档位为准。
            val r = try {
                resolveImpl(track, quality)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val downgradable = quality != AudioQuality.STANDARD && e is SourceException &&
                    e.reason in setOf(
                        FailureReason.LOGIN_REQUIRED,
                        FailureReason.VIP_REQUIRED,
                        FailureReason.NO_STREAM,
                        FailureReason.INVALID_RESPONSE,
                        FailureReason.CRISIS_BLOCKED,
                    )
                if (!downgradable) throw e
                try {
                    resolveImpl(track, AudioQuality.STANDARD)
                } catch (e2: Throwable) {
                    if (e2 is kotlinx.coroutines.CancellationException) throw e2
                    // 降档也失败：抛原始错误，并附上降档尝试原因
                    if (e is SourceException) {
                        val extra = "降档 STANDARD 也失败: ${e2.message?.take(100)}"
                        throw SourceException(e.reason, e.message.orEmpty(), e.httpCode, listOf(e.detail, extra).filter { it.isNotBlank() }.joinToString(" || "), e)
                    }
                    throw e
                }
            }
            urlCache[cacheKey] = CachedUrl(r, quality, System.currentTimeMillis())
            deferred.complete(r)
            r
        } catch (e: Throwable) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            inflight.remove(cacheKey, deferred)
        }
    }

    private suspend fun resolveImpl(track: Track, quality: AudioQuality): ResolvedStream = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now < riskBlockedUntil) {
            throw SourceException(FailureReason.CRISIS_BLOCKED, "QQ 登录态被拒（104009）熔断中，请重登或换源")
        }
        val mid = track.id
        val mediaMid = mediaMidOf(track)
        val tiers = tiersFor(quality)
        // 一次请求带全候选文件名；每个档位只取第一个扩展名，避免响应过大
        val candidates = ArrayList<Triple<Tier, String, String>>()  // tier, filename, displayFile
        tiers.forEach { tier ->
            val ext = tier.exts.first()
            // 线上云屿 486 实测：两段文件名（前缀 + songmid + media_mid + 扩展名）可被 QQ 接受并归一化
            val fn = tier.prefix + mid + mediaMid + ext
            candidates += Triple(tier, fn, "$mid$mediaMid$ext")
        }
        val notes = ArrayList<String>()
        val allUrls = ArrayList<Pair<Tier, String>>()
        var saw104009 = false
        var saw104003 = false

        suspend fun probeUrls(label: String, urls: List<Pair<Tier, String>>): ResolvedStream? {
            for (tier in tiers) {
                val tierUrls = urls.filter { it.first.prefix == tier.prefix }.map { it.second }
                for (raw in tierUrls) {
                    for (u in hostVariants(raw)) {
                        val pr = probeStream(client, u, referer = "https://y.qq.com/")
                        if (pr.ok) {
                            lastError = ""
                            return ResolvedStream(
                                url = u,
                                quality = tier.label,
                                contentType = pr.contentType,
                                contentLength = pr.contentLength,
                                note = "prefix=${tier.prefix} $label " + pr.summary() + " | " + notes.joinToString("; ").take(180),
                            )
                        }
                        notes += "${tier.prefix}-probe:${pr.httpCode}/${pr.error.ifBlank { pr.contentType }}"
                    }
                }
            }
            return null
        }

        if (isLoggedIn) {
            runCatching {
                val r = requestVkeyFor(mid, candidates.map { it.second }, web = true)
                notes += "web:${r.summary}"
                if (r.retcode == 104009) saw104009 = true
                if (r.resultCodes.contains(104003)) saw104003 = true
                r.urls.forEach { (file, purl) ->
                    val tier = candidates.firstOrNull { it.second == file }?.first
                    if (tier != null && purl.isNotBlank()) allUrls += tier to purl
                }
            }.onFailure { notes += "web:${it.message?.take(80)}" }
            // web 拿到 purl 也可能 CDN 404/空壳：先实探，全部不可用再走 legacy
            probeUrls("web", allUrls)?.let { return@withContext it }
        } else {
            notes += "web:skip(未登录)"
        }

        runCatching {
            val r = requestVkeyFor(mid, candidates.map { it.second }, web = false)
            notes += "legacy:${r.summary}"
            if (r.retcode == 104009) saw104009 = true
            if (r.resultCodes.contains(104003)) saw104003 = true
            r.urls.forEach { (file, purl) ->
                val tier = candidates.firstOrNull { it.second == file }?.first
                if (tier != null && purl.isNotBlank()) allUrls += tier to purl
            }
        }.onFailure { notes += "legacy:${it.message?.take(80)}" }
        probeUrls("legacy", allUrls)?.let { return@withContext it }

        val joined = notes.joinToString(" || ")
        lastError = when {
            saw104009 || joined.contains("104009") -> {
                riskBlockedUntil = System.currentTimeMillis() + 120_000L
                "QQ 登录态被拒（104009 invalidq），请重新贴 Cookie 或换源"
            }
            saw104003 || joined.contains("104003") ->
                if (isLoggedIn) "当前账号没有该档权益（104003），通常是会员/数字专辑曲" else "该曲需要登录会员/购买权益（104003），可换源"
            else -> "QQ 没有拿到可播放的直链"
        }
        val reason = when {
            saw104009 || joined.contains("104009") -> FailureReason.CRISIS_BLOCKED
            saw104003 || joined.contains("104003") -> if (isLoggedIn) FailureReason.VIP_REQUIRED else FailureReason.LOGIN_REQUIRED
            else -> FailureReason.NO_STREAM
        }
        throw SourceException(reason, lastError, detail = joined.take(600))
    }

    private data class VkeyResult(
        val urls: List<Pair<String, String>>,
        val retcode: Int,
        val resultCodes: List<Int>,
        val summary: String,
    )

    private suspend fun requestVkey(filenames: List<String>, web: Boolean): VkeyResult = withContext(Dispatchers.IO) {
        val mid = currentSongMid
        // 由调用方通过线程上下文传入；改用参数版本的 requestVkeyInternal
        throw IllegalStateException("unused")
    }

    private var currentSongMid: String = ""

    private suspend fun requestVkeyFor(mid: String, filenames: List<String>, web: Boolean): VkeyResult = withContext(Dispatchers.IO) {
        val uinValue = if (isLoggedIn) musicId.ifBlank { uin.orEmpty() } else "0"
        val payload = buildJsonObject {
            if (web) {
                val key = musicKey.orEmpty()
                val gtk = webGtk(key)
                putJsonObject("comm") {
                    put("ct", 24); put("cv", 4747474); put("platform", "yqq.json"); put("format", "json")
                    put("inCharset", "utf-8"); put("outCharset", "utf-8"); put("notice", 0); put("needNewCode", 1)
                    put("uin", uinValue); put("g_tk", gtk); put("g_tk_new_20200303", gtk)
                }
                putJsonObject("req_0") {
                    put("module", "music.vkey.GetVkey"); put("method", "UrlGetVkey")
                    putJsonObject("param") {
                        put("guid", guid)
                        putJsonArray("songmid") { add(JsonPrimitive(mid)) }
                        putJsonArray("songtype") { add(JsonPrimitive(0)) }
                        put("uin", uinValue); put("loginflag", 1); put("platform", "20")
                        putJsonArray("filename") { filenames.forEach { add(JsonPrimitive(it)) } }
                    }
                }
            } else {
                putJsonObject("comm") { put("uin", uinValue); put("format", "json"); put("ct", 24); put("cv", 0) }
                putJsonObject("req") {
                    put("module", "vkey.GetVkeyServer"); put("method", "CgiGetVkey")
                    putJsonObject("param") {
                        put("guid", guid)
                        putJsonArray("songmid") { add(JsonPrimitive(mid)) }
                        putJsonArray("filename") { filenames.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("songtype") { add(JsonPrimitive(0)) }
                        put("uin", uinValue); put("loginflag", if (isLoggedIn) 1 else 0); put("platform", "20")
                    }
                }
            }
        }
        val headers = mutableMapOf(
            "Referer" to "https://y.qq.com/",
            "User-Agent" to if (web) WEB_UA else DESKTOP_UA,
        )
        if (isLoggedIn) cookie?.let { headers["Cookie"] = it }
        val req = Request.Builder().url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val root = execute(client, req, "QQ vkey")
        val payloadObj = root.obj("req_0") ?: root.obj("req")
        val data = payloadObj?.obj("data")
            ?: throw SourceException(FailureReason.INVALID_RESPONSE, "QQ vkey 响应缺 data", detail = root.toString().take(200))
        val retcode = data.int("retcode") ?: 0
        val infos = data.arr("midurlinfo").orEmpty()
        val sipArr = data.arr("sip").orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .filter { it.isNotBlank() }
        var sip = sipArr.firstOrNull { !it.startsWith("http://ws") } ?: sipArr.firstOrNull().orEmpty()
        if (sip.isBlank()) sip = "https://sjy6.stream.qqmusic.qq.com/"
        if (sip.startsWith("http://")) sip = "https://" + sip.removePrefix("http://")
        if (!sip.endsWith("/")) sip += "/"
        val resultCodes = ArrayList<Int>()
        val urls = ArrayList<Pair<String, String>>()
        val sb = StringBuilder()
        infos.forEachIndexed { i, el ->
            val info = el as? JsonObject ?: return@forEachIndexed
            val fn = filenames.getOrNull(i) ?: return@forEachIndexed
            val purl = info.str("purl").orEmpty()
            val res = info.int("result") ?: -1
            resultCodes += res
            val tag = fn.substringBefore(mid).ifBlank { fn.take(4) }
            if (purl.isNotBlank()) {
                val full = (if (purl.startsWith("http")) purl else sip + purl).replace("http://", "https://")
                urls += fn to full
                sb.append("$tag=ok ")
            } else {
                sb.append("$tag=-($res) ")
            }
        }
        if (retcode == 104009) sb.append("104009 ")
        if (root.int("code") != null && root.int("code") != 0) sb.append("top=${root.int("code")} ")
        sb.append("ret=$retcode")
        VkeyResult(urls, retcode, resultCodes, sb.toString().trim())
    }

    private fun webGtk(key: String): Int {
        var h = 5381
        for (c in key) h += (h shl 5) + c.code
        return h and 0x7fffffff
    }

    private fun hostVariants(u: String): List<String> {
        if (!u.startsWith("http")) return listOf(u)
        val after = u.substringAfter("://")
        val slash = after.indexOf('/')
        if (slash < 0) return listOf(u)
        val host = after.substring(0, slash).substringBefore(':')
        val path = after.substring(slash)
        val out = LinkedHashSet<String>()
        out.add(u)
        for (h in listOf("sjy6.stream.qqmusic.qq.com", "dl.stream.qqmusic.qq.com", "isure.stream.qqmusic.qq.com")) {
            if (!host.equals(h, true)) out.add("https://$h$path")
        }
        return out.toList()
    }

    private fun postMusicu(payload: JsonObject, withCookie: Boolean): JsonObject =
        postMusicuInternal(payload, withCookie)

    private fun postMusicuInternal(payload: JsonObject, withCookie: Boolean): JsonObject {
        val builder = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", WEB_UA)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
        if (withCookie) cookie?.let { builder.header("Cookie", it) }
        val req = builder.build()
        return execute(client, req, "QQ musicu")
    }

    private fun execute(http: OkHttpClient, request: Request, tag: String): JsonObject {
        try {
            http.newCall(request).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(text).obj() }.getOrNull()
                if (obj == null) throw SourceException(
                    FailureReason.INVALID_RESPONSE, "$tag 返回非 JSON (${res.code}): ${text.take(100)}", httpCode = res.code,
                )
                if (!res.isSuccessful) throw SourceException(
                    when (res.code) {
                        401 -> FailureReason.LOGIN_REQUIRED
                        403 -> FailureReason.CRISIS_BLOCKED
                        429 -> FailureReason.RATE_LIMITED
                        in 500..599 -> FailureReason.INVALID_RESPONSE
                        else -> FailureReason.NO_STREAM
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

    suspend fun lyrics(track: Track): LyricResult? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg".toHttpUrl().newBuilder()
                .addQueryParameter("songmid", track.id)
                .addQueryParameter("format", "json")
                .addQueryParameter("nobase64", "0")
                .build()
            val req = Request.Builder().url(url).header("Referer", "https://y.qq.com/").header("User-Agent", WEB_UA).get().build()
            val o = execute(client, req, "QQ 歌词")
            fun dec(key: String): String? = o.str(key)?.takeIf { it.isNotBlank() }?.let {
                runCatching { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }.getOrNull()
            }
            LyricResult(lrc = dec("lyric"), translation = dec("trans"))
        }.getOrNull()
    }

    suspend fun diagnose(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("loggedIn=$isLoggedIn uin=${maskSecret(uin)} key=${maskSecret(musicKey)} ")
        sb.append("mid=${track.id} mediaMid=${mediaMidOf(track)} riskBlocked=${isRiskBlocked()} ")
        val tiers = tiersFor(quality)
        sb.append("tiers=${tiers.joinToString(",") { it.prefix }} ")
        try {
            val mid = track.id
            val mm = mediaMidOf(track)
            val fns = tiers.map { it.prefix + mid + mm + it.exts.first() }
            if (isLoggedIn) {
                val wr = runCatching { requestVkeyFor(mid, fns, true) }
                sb.append("web=[${wr.getOrNull()?.summary ?: wr.exceptionOrNull()?.message?.take(120)}] ")
            }
            val lr = runCatching { requestVkeyFor(mid, fns, false) }
            sb.append("legacy=[${lr.getOrNull()?.summary ?: lr.exceptionOrNull()?.message?.take(120)}] ")
            val r = resolve(track, quality)
            sb.append("OK quality=${r.quality} trial=${r.trial} note=${r.note.take(200)}")
        } catch (e: Throwable) {
            sb.append("FAIL ${e.message} detail=${(e as? SourceException)?.detail?.take(300)}")
        }
        sb.toString()
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.164 Safari/537.36"
        private const val KEY_UIN = "qq.uin"
        private const val KEY_MUSIC_ID = "qq.musicid"
        private const val KEY_MUSIC_KEY = "qq.musicKey"
        private const val KEY_LOGIN_TYPE = "qq.loginType"
        private const val KEY_COOKIE = "qq.cookie"
        private const val KEY_GUID = "qq.guid"
    }
}
