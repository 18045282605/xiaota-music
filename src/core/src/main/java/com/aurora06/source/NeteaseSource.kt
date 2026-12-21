package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

class NeteaseException(val code: Int, message: String) : IOException(message)

/**
 * 网易云音源（weapi/eapi 自实现，参考 QsMusic MIT 实现）。
 *
 * 关键点：
 *  - 游客也先尝试匿名会话（MUSIC_A），失败不阻断（实测匿名接口 400 时搜索/取流仍可能正常）；
 *  - 搜索走 eapi /api/cloudsearch/pc，失败回退 weapi cloudsearch/pc；
 *  - 取流走 song/enhance/player/url/v1，按 level 逐档降级；
 *  - freeTrialInfo 非空即试听片段，必须标记 trial=true 供上层跨源兜底。
 */
class NeteaseSource(
    private val store: SourceSessionStore,
    private val client: OkHttpClient = defaultSourceHttp(),
) {
    private val json = SourceJson
    private val cookieJar = PersistentCookieJar(store, "ne.cookie.")

    // eapi 自己拼 Cookie 头，但响应 Set-Cookie（MUSIC_U 等）仍要落盘
    private val eapiClient = client.newBuilder().cookieJar(object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = cookieJar.saveFromResponse(url, cookies)
        override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }).build()

    private val sessionLock = Mutex()

    val isLoggedIn: Boolean get() = !cookieJar.valueOf("MUSIC_U").isNullOrBlank()

    fun loginWithCookie(raw: String) {
        cookieJar.importRaw(raw)
    }

    fun logout() = cookieJar.clear()

    private suspend fun ensureSession() {
        if (cookieJar.valueOf("MUSIC_U") != null || cookieJar.valueOf("MUSIC_A") != null) return
        sessionLock.withLock {
            if (cookieJar.valueOf("MUSIC_U") != null || cookieJar.valueOf("MUSIC_A") != null) return
            runCatching {
                rawWeapi(ANONYMOUS_PATH, buildJsonObject { put("username", NeteaseCrypto.anonymousUsername()) })
            }
        }
    }

    // ---------------------------------------------------------------- transport

    private suspend fun weapi(path: String, body: JsonObject): JsonObject {
        if (path != ANONYMOUS_PATH) ensureSession()
        return rawWeapi(path, body)
    }

    private suspend fun rawWeapi(path: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val csrf = cookieJar.valueOf("__csrf").orEmpty()
        val payload = JsonObject(body + ("csrf_token" to JsonPrimitive(csrf)))
        val form = NeteaseCrypto.weapi(payload.toString())
        val request = Request.Builder()
            .url("https://music.163.com/weapi/$path?csrf_token=$csrf")
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "https://music.163.com/")
            .header("Origin", "https://music.163.com")
            .post(FormBody.Builder().add("params", form.params).add("encSecKey", form.encSecKey).build())
            .build()
        executeJson(client, request, "NetEase weapi")
    }

    private val deviceId: String = buildString(32) { repeat(32) { append("0123456789abcdef"[(0..15).random()]) } }.uppercase()
    private val ntesNuid: String = buildString(32) { repeat(32) { append("0123456789abcdef"[(0..15).random()]) } }
    private val wnmcid: String = buildString {
        repeat(6) { append("abcdefghijklmnopqrstuvwxyz"[(0..25).random()]) }
        append(".${System.currentTimeMillis()}.01.0")
    }

    private suspend fun eapi(apiPath: String, body: JsonObject): JsonObject {
        ensureSession()
        return rawEapi(apiPath, body)
    }

    private suspend fun rawEapi(apiPath: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val jar = cookieJar.loadForRequest("https://interface.music.163.com/".toHttpUrl()).associate { it.name to it.value }
        val header = buildMap {
            put("osver", "Microsoft-Windows-10-Professional-build-19045-64bit")
            put("deviceId", deviceId)
            put("os", "pc")
            put("appver", PC_APP_VERSION)
            put("versioncode", "140")
            put("mobilename", "")
            put("buildver", (System.currentTimeMillis() / 1000).toString())
            put("resolution", "1920x1080")
            put("__csrf", jar["__csrf"].orEmpty())
            put("channel", "netease")
            put("requestId", "${System.currentTimeMillis()}_${(0..999).random().toString().padStart(4, '0')}")
            jar["MUSIC_U"]?.let { put("MUSIC_U", it) }
            if (jar["MUSIC_U"] == null) jar["MUSIC_A"]?.let { put("MUSIC_A", it) }
            jar["NMTID"]?.let { put("NMTID", it) }
        }
        val payload = JsonObject(
            body + ("header" to JsonObject(header.mapValues { JsonPrimitive(it.value) })) + ("e_r" to JsonPrimitive(false)),
        )
        val params = NeteaseCrypto.eapi(apiPath, payload.toString())
        val cookies = header + mapOf(
            "__remember_me" to "true",
            "ntes_kaola_ad" to "1",
            "_ntes_nuid" to ntesNuid,
            "_ntes_nnid" to "$ntesNuid,${System.currentTimeMillis()}",
            "WNMCID" to wnmcid,
            "WEVNSM" to "1.0.0",
        )
        val cookieHeader = cookies.entries.joinToString("; ") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val failures = ArrayList<String>()
        var lastError: Throwable? = null
        for (base in EAPI_BASES) {
            val request = Request.Builder()
                .url("$base/eapi/${apiPath.removePrefix("/api/")}")
                .header("User-Agent", PC_CLIENT_UA)
                .header("Cookie", cookieHeader)
                .post(FormBody.Builder().add("params", params).build())
                .build()
            try {
                return@withContext executeJson(eapiClient, request, "NetEase eapi")
            } catch (e: IOException) {
                failures += "${base.substringAfter("://")}:${e.javaClass.simpleName}"
                lastError = e
            }
        }
        throw NeteaseException(-1, "NetEase 连接失败: ${failures.joinToString("；")}")
            .also { it.initCause(lastError) }
    }

    private fun executeJson(http: OkHttpClient, request: Request, tag: String): JsonObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(text).obj() }.getOrNull()
            if (obj == null) {
                throw SourceException(
                    if (response.code in 500..599) FailureReason.INVALID_RESPONSE else FailureReason.INVALID_RESPONSE,
                    "$tag 返回非 JSON (${response.code}): ${text.take(100)}",
                    httpCode = response.code,
                )
            }
            val code = obj.int("code") ?: response.code
            if (code != 200 && code !in QR_CODES) {
                // 风控/登录类错误保留 code，供上层判断是否要换源或重登
                val reason = when (code) {
                    301, 302, 400, 10004 -> FailureReason.LOGIN_REQUIRED
                    403, -460, 50000005 -> FailureReason.CRISIS_BLOCKED
                    429, -447 -> FailureReason.RATE_LIMITED
                    else -> FailureReason.NO_STREAM
                }
                throw NeteaseException(code, obj.str("message") ?: obj.str("msg") ?: "$tag 请求失败 ($code)")
            }
            return obj
        }
    }

    private fun wrapNeteaseError(e: Throwable, action: String): SourceException {
        if (e is SourceException) return e
        val code = (e as? NeteaseException)?.code
        val reason = when (code) {
            301, 302, 400, 10004 -> FailureReason.LOGIN_REQUIRED
            403, -460, 50000005 -> FailureReason.CRISIS_BLOCKED
            429, -447 -> FailureReason.RATE_LIMITED
            -1 -> FailureReason.NETWORK
            else -> FailureReason.NO_STREAM
        }
        return SourceException(reason, "网易云 $action 失败: ${e.message ?: e.javaClass.simpleName}", detail = "code=${code ?: "?"}", cause = e)
    }

    // ---------------------------------------------------------------- login

    suspend fun createQrLogin(): QrLoginKey = withContext(Dispatchers.IO) {
        val res = eapi("/api/login/qrcode/unikey", buildJsonObject { put("type", 3) })
        val key = res.str("unikey") ?: throw SourceException(FailureReason.INVALID_RESPONSE, "网易云未返回二维码 key")
        QrLoginKey(key, "https://music.163.com/login?codekey=$key")
    }

    suspend fun checkQrLogin(key: String): QrLoginState = withContext(Dispatchers.IO) {
        try {
            val res = eapi("/api/login/qrcode/client/login", buildJsonObject { put("key", key); put("type", 3) })
            when (res.int("code")) {
                801 -> QrLoginState.Waiting
                802 -> QrLoginState.Scanned
                803 -> {
                    // 803 = 确认登录成功；eapiClient 已把响应 Set-Cookie（MUSIC_U 等）落到持久化 CookieJar。
                    val p = profile()
                    QrLoginState.Success(
                        nickname = p?.nickname?.takeIf { it.isNotBlank() } ?: "网易云用户",
                        userId = p?.userId.orEmpty(),
                        avatarUrl = p?.avatarUrl,
                    )
                }
                800 -> QrLoginState.Expired
                else -> QrLoginState.Waiting
            }
        } catch (e: Throwable) {
            QrLoginState.Failed(e.message ?: "网易云扫码状态查询失败")
        }
    }

    suspend fun profile(): AccountProfile? = withContext(Dispatchers.IO) {
        runCatching {
            val res = weapi("w/nuser/account/get", JsonObject(emptyMap()))
            val p = res.obj("profile") ?: return@runCatching null
            val account = res.obj("account")
            AccountProfile(
                source = Source.NETEASE,
                userId = p.long("userId")?.toString() ?: return@runCatching null,
                nickname = p.str("nickname").orEmpty(),
                avatarUrl = p.str("avatarUrl")?.https(),
                isVip = (account?.int("vipType") ?: 0) > 0,
            )
        }.getOrNull()
    }

    // ---------------------------------------------------------------- content

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("s", keyword); put("type", 1); put("limit", limit); put("offset", 0); put("total", true)
        }
        val res = try {
            eapi("/api/cloudsearch/pc", body)
        } catch (e: Throwable) {
            try {
                weapi("cloudsearch/pc", body)
            } catch (e2: Throwable) {
                throw wrapNeteaseError(e2, "搜索")
            }
        }
        res.obj("result")?.arr("songs")?.mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val id = s.numStr("id") ?: return@mapNotNull null
            val artists = (s["ar"] ?: s["artists"])?.arr()?.mapNotNull { a ->
                (a as? JsonObject)?.str("name")
            }.orEmpty()
            val albumObj = (s["al"] ?: s["album"])?.obj()
            Track(
                source = Source.NETEASE,
                id = id,
                title = s.str("name") ?: return@mapNotNull null,
                artists = artists.ifEmpty { listOf("未知歌手") },
                album = albumObj?.str("name").orEmpty(),
                coverUrl = albumObj?.str("picUrl")?.https(),
                durationMs = s.long("dt") ?: s.long("duration") ?: 0L,
            )
        }.orEmpty().ifEmpty { throw SourceException(FailureReason.NOT_FOUND, "网易云未搜索到“$keyword”") }
    }

    private fun levelChain(quality: AudioQuality): List<String> = when (quality) {
        AudioQuality.HIRES -> listOf("hires", "lossless", "exhigh", "higher", "standard")
        AudioQuality.LOSSLESS -> listOf("lossless", "exhigh", "higher", "standard")
        AudioQuality.EXHIGH -> listOf("exhigh", "higher", "standard")
        AudioQuality.HIGHER -> listOf("higher", "standard")
        AudioQuality.STANDARD -> listOf("standard")
        AudioQuality.SPATIAL -> listOf("vivid", "dolby", "sky", "lossless", "exhigh", "standard")
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.NETEASE) {
            throw SourceException(FailureReason.NOT_FOUND, "NeteaseSource 只能解析网易云曲目")
        }
        val notes = ArrayList<String>()
        var lastError: Throwable? = null
        for (level in levelChain(quality)) {
            try {
                val info = requestSongUrl(track.id, level)
                if (info.url.isNotBlank()) {
                    val probed = probeStream(client, info.url)
                    if (probed.ok) {
                        return@withContext info.copy(
                            url = info.url,
                            note = "level=$level " + probed.summary() + if (notes.isNotEmpty()) " | fallback:${notes.joinToString(",")}" else "",
                        )
                    } else {
                        notes += "$level:probe-fail(${probed.error.ifBlank { "http=${probed.httpCode}" }})"
                    }
                } else {
                    notes += "$level:${info.note.ifBlank { "empty" }}"
                }
            } catch (e: Throwable) {
                lastError = e
                notes += "$level:${e.message?.take(60)}"
            }
        }
        val trialStream = runCatching {
            val info = requestSongUrl(track.id, "standard")
            if (info.url.isNotBlank() && info.trial) info else null
        }.getOrNull()
        if (trialStream != null) return@withContext trialStream
        val reason = when {
            notes.any { it.contains("403") || it.contains("-460") } -> FailureReason.CRISIS_BLOCKED
            notes.any { it.contains("429") } -> FailureReason.RATE_LIMITED
            else -> FailureReason.NO_STREAM
        }
        throw SourceException(
            reason,
            if (isLoggedIn) "网易云没有可用的非试听播放地址（可能需要会员/数字专辑）"
            else "网易云没有可用的非试听播放地址（可扫码登录会员账号或换源）",
            detail = notes.joinToString("; ").take(500),
            cause = lastError,
        )
    }

    private fun requestSongUrl(id: String, level: String): ResolvedStream {
        val body = buildJsonObject {
            put("ids", "[$id]")
            put("level", level)
            put("encodeType", if (level == "lossless" || level == "hires") "flac" else "mp3")
        }
        val res = try {
            runBlockingWeapi("song/enhance/player/url/v1", body)
        } catch (e: Throwable) {
            runBlockingEapi("/api/song/enhance/player/url/v1", body)
        }
        val row = res.arr("data")?.filterIsInstance<JsonObject>()?.firstOrNull {
            it.str("id") == null || it.str("id") == id
        } ?: throw SourceException(FailureReason.INVALID_RESPONSE, "网易云取流返回空 data", detail = res.toString().take(200))
        row.streamStatus()?.let { code ->
            throw NeteaseException(code, "网易云取流失败 ($code)")
        }
        var url = listOf("url", "backup_url", "backupUrl").firstNotNullOfOrNull { key ->
            when (val v = row[key]) {
                is JsonPrimitive -> v.contentOrNull?.takeIf { it.startsWith("http") }
                is JsonArray -> v.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("http") } }
                else -> null
            }
        }
        if (url != null) url = url.https()
        val trialRaw = row["freeTrialInfo"]
        val trial = trialRaw != null && trialRaw !is JsonNull
        val trialStart = (trialRaw as? JsonObject)?.long("start") ?: 0L
        val trialEnd = (trialRaw as? JsonObject)?.long("end") ?: 0L
        val trialSec = if (trial && trialEnd > trialStart) ((trialEnd - trialStart) / 1000L).toInt() else 0
        val code = row.int("code")
        val note = buildString {
            append("code=").append(code ?: "?")
            row.str("type")?.let { append(" type=").append(it) }
            row.str("level")?.let { append(" level=").append(it) }
            row.str("md5")?.let { append(" md5=").append(it.take(8)) }
            if (trial) append(" trial=true")
        }
        return ResolvedStream(
            url = url.orEmpty(),
            quality = row.str("level") ?: level,
            bitrate = row.int("br") ?: 0,
            contentType = row.str("type"),
            contentLength = row.long("size") ?: 0L,
            trial = trial,
            trialSeconds = trialSec,
            expiresInSec = row.int("expi") ?: 0,
            note = if (url == null) note + " empty-url" else note,
        )
    }

    /**
     * 诊断取流：返回原始 row 的关键字段，不做 probe、不抛异常（给诊断页/日志用）。
     */
    suspend fun diagnose(trackId: String, level: String = "standard"): String = withContext(Dispatchers.IO) {
        runCatching {
            val r = requestSongUrl(trackId, level)
            "level=$level url=${r.url.take(90)} trial=${r.trial} ${r.note}"
        }.getOrElse { "level=$level ERR=${it.javaClass.simpleName}:${it.message?.take(160)}" }
    }

    suspend fun lyrics(trackId: String): LyricResult? = withContext(Dispatchers.IO) {
        runCatching {
            val res = eapi("/api/song/lyric/v1", buildJsonObject {
                put("id", trackId); put("cp", false); put("tv", 0); put("lv", 0); put("rv", 0)
                put("kv", 0); put("yv", 0); put("ytv", 0); put("yrv", 0)
            })
            LyricResult(
                lrc = res.obj("lrc")?.str("lyric")?.takeIf { it.isNotBlank() },
                translation = res.obj("tlyric")?.str("lyric")?.takeIf { it.isNotBlank() },
                wordByWord = res.obj("yrc")?.str("lyric")?.takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    // 同步辅助：在 IO 线程内调用，不额外嵌套 withContext 调度
    private fun runBlockingWeapi(path: String, body: JsonObject): JsonObject {
        val csrf = cookieJar.valueOf("__csrf").orEmpty()
        val payload = JsonObject(body + ("csrf_token" to JsonPrimitive(csrf)))
        val form = NeteaseCrypto.weapi(payload.toString())
        val request = Request.Builder()
            .url("https://music.163.com/weapi/$path?csrf_token=$csrf")
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "https://music.163.com/")
            .header("Origin", "https://music.163.com")
            .post(FormBody.Builder().add("params", form.params).add("encSecKey", form.encSecKey).build())
            .build()
        return executeJson(client, request, "NetEase weapi")
    }

    private fun runBlockingEapi(apiPath: String, body: JsonObject): JsonObject {
        val jar = cookieJar.loadForRequest("https://interface.music.163.com/".toHttpUrl()).associate { it.name to it.value }
        val header = buildMap {
            put("osver", "Microsoft-Windows-10-Professional-build-19045-64bit")
            put("deviceId", deviceId)
            put("os", "pc")
            put("appver", PC_APP_VERSION)
            put("versioncode", "140")
            put("mobilename", "")
            put("buildver", (System.currentTimeMillis() / 1000).toString())
            put("resolution", "1920x1080")
            put("__csrf", jar["__csrf"].orEmpty())
            put("channel", "netease")
            put("requestId", "${System.currentTimeMillis()}_${(0..999).random().toString().padStart(4, '0')}")
            jar["MUSIC_U"]?.let { put("MUSIC_U", it) }
            if (jar["MUSIC_U"] == null) jar["MUSIC_A"]?.let { put("MUSIC_A", it) }
            jar["NMTID"]?.let { put("NMTID", it) }
        }
        val payload = JsonObject(
            body + ("header" to JsonObject(header.mapValues { JsonPrimitive(it.value) })) + ("e_r" to JsonPrimitive(false)),
        )
        val params = NeteaseCrypto.eapi(apiPath, payload.toString())
        val cookies = header + mapOf(
            "__remember_me" to "true", "ntes_kaola_ad" to "1", "_ntes_nuid" to ntesNuid,
            "_ntes_nnid" to "$ntesNuid,${System.currentTimeMillis()}", "WNMCID" to wnmcid, "WEVNSM" to "1.0.0",
        )
        val cookieHeader = cookies.entries.joinToString("; ") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        var lastError: Throwable? = null
        for (base in EAPI_BASES) {
            val request = Request.Builder()
                .url("$base/eapi/${apiPath.removePrefix("/api/")}")
                .header("User-Agent", PC_CLIENT_UA)
                .header("Cookie", cookieHeader)
                .post(FormBody.Builder().add("params", params).build())
                .build()
            try {
                return executeJson(eapiClient, request, "NetEase eapi")
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw SourceException(FailureReason.NETWORK, "NetEase eapi 连接失败", cause = lastError)
    }

    private class PersistentCookieJar(
        private val store: SourceSessionStore,
        private val prefix: String,
    ) : CookieJar {
        private val cookies = LinkedHashMap<String, Cookie>()

        init {
            store.keys(prefix).forEach { key ->
                val raw = store.get(key) ?: return@forEach
                Cookie.parse("https://music.163.com/".toHttpUrl(), raw)?.let {
                    cookies[it.name + "|" + it.domain + "|" + it.path] = it
                }
            }
        }

        private fun storageKey(c: Cookie) = "$prefix${c.name}|${c.domain}|${c.path}"

        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { c ->
                val key = storageKey(c)
                if (c.expiresAt < System.currentTimeMillis()) {
                    this.cookies.remove(key); store.remove(key)
                } else {
                    this.cookies[key] = c; store.put(key, c.toString())
                }
            }
        }

        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            cookies.entries.removeAll { it.value.expiresAt < now }
            val https = url.newBuilder().scheme("https").build()
            return cookies.values.filter { it.matches(https) }
        }

        @Synchronized
        fun valueOf(name: String): String? = cookies.values.firstOrNull { it.name == name }?.value

        @Synchronized
        fun importRaw(raw: String) {
            raw.split(';').forEach { seg ->
                val i = seg.indexOf('=')
                if (i <= 0) return@forEach
                val name = seg.substring(0, i).trim()
                val value = seg.substring(i + 1).trim()
                if (name.isBlank() || value.isBlank()) return@forEach
                if (name in setOf("Path", "Domain", "Expires", "Max-Age", "SameSite", "HttpOnly", "Secure")) return@forEach
                val c = Cookie.Builder().domain("music.163.com").path("/").name(name).value(value).build()
                val key = storageKey(c)
                cookies[key] = c; store.put(key, c.toString())
            }
        }

        @Synchronized
        fun clear() {
            store.keys(prefix).forEach { store.remove(it) }
            cookies.clear()
        }
    }

    private fun JsonObject.streamStatus(): Int? =
        sequenceOf("code", "errcode", "error_code").mapNotNull { (this[it] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            .firstOrNull { it == 401 || it == 403 || it == 429 || it in 500..599 }

    companion object {
        private const val ANONYMOUS_PATH = "register/anonimous"
        private const val PC_APP_VERSION = "3.1.17.204416"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val PC_CLIENT_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.164 NeteaseMusicDesktop/3.1.17.204416 Safari/537.36"
        private val QR_CODES = setOf(800, 801, 802, 803)
        private val EAPI_BASES = listOf(
            "https://interfacepc.music.163.com",
            "https://interface.music.163.com",
            "https://interface3.music.163.com",
        )
    }
}
