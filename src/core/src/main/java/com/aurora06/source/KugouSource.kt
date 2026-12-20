package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 酷狗音源（参考 QsMusic MIT 实现，整合 2026-12-19 的取流链路）。
 *
 * 关键点：
 *  - 搜索：complexsearch.kugou.com/v2/search/song（AndroidFilter + signature），失败回退 mobilecdn；
 *  - 解析：登录后先走 gateway.kugou.com/v5/url（concept，支持 128/320/flac/hires），
 *          失败再走 m.kugou.com/app/i/getSongInfo.php 免登 128k；免登只对无版权限制的曲目返回 url；
 *  - 风控：fail_process=12 / 空 url 通常代表需要会员/版权，不应无限重试，应交给上层换源；
 *  - 登录：login-user.kugou.com 两步二维码，拿 uid + token 持久化。
 */
class KugouSource(
    private val store: SourceSessionStore,
    private val client: OkHttpClient = defaultSourceHttp(),
) {
    private val json = SourceJson
    private val conceptHttp = client.newBuilder().followRedirects(false).build()
    private val mid: String = store.get(KEY_MID) ?: md5Hex(UUID.randomUUID().toString().toByteArray()).also {
        store.put(KEY_MID, it)
    }
    private val dfid: String get() = store.get(KEY_DFID) ?: "-"

    private val variants = ConcurrentHashMap<String, KugouFiles>()

    val isLoggedIn: Boolean get() = !store.get(KEY_TOKEN).isNullOrBlank() && !store.get(KEY_UID).isNullOrBlank()
    val userId: String get() = store.get(KEY_UID).orEmpty()
    val token: String get() = store.get(KEY_TOKEN).orEmpty()

    fun saveSession(userId: String, token: String, nickname: String = "酷狗用户", avatarUrl: String? = null) {
        store.put(KEY_UID, userId)
        store.put(KEY_TOKEN, token)
        store.put(KEY_NAME, nickname)
        if (avatarUrl != null) store.put(KEY_AVATAR, avatarUrl)
    }

    fun logout() {
        listOf(KEY_UID, KEY_TOKEN, KEY_NAME, KEY_AVATAR).forEach { store.remove(it) }
    }

    fun profile(): AccountProfile? {
        val uid = store.get(KEY_UID) ?: return null
        val name = store.get(KEY_NAME) ?: return null
        return AccountProfile(Source.KUGOU, uid, name, store.get(KEY_AVATAR), isVip = false)
    }

    // ---------------------------------------------------------------- QR login

    suspend fun createQrLogin(): QrLoginKey = withContext(Dispatchers.IO) {
        val params = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "mid" to mid, "uuid" to mid, "dfid" to dfid, "plat" to "4", "type" to "1",
            "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=$APPID&",
        )
        val o = getJson(signedUrl("https://login-user.kugou.com/v2/qrcode", params), "酷狗二维码")
        val data = o.obj("data") ?: throw SourceException(FailureReason.INVALID_RESPONSE, "酷狗未返回二维码数据")
        val key = data.str("qrcode") ?: throw SourceException(FailureReason.INVALID_RESPONSE, "酷狗未返回二维码 key")
        QrLoginKey(key, "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=$key")
    }

    suspend fun checkQrLogin(key: String): QrLoginState = withContext(Dispatchers.IO) {
        val params = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "mid" to mid, "uuid" to mid, "dfid" to dfid, "plat" to "4", "qrcode" to key,
        )
        val o = runCatching { getJson(signedUrl("https://login-user.kugou.com/v2/get_userinfo_qrcode", params), "酷狗扫码状态") }
            .getOrElse { return@withContext QrLoginState.Failed(it.message ?: "酷狗扫码状态查询失败") }
        val data = o.obj("data") ?: return@withContext QrLoginState.Waiting
        when (data.int("status") ?: 1) {
            0 -> QrLoginState.Expired
            1 -> QrLoginState.Waiting
            2 -> QrLoginState.Scanned
            4 -> {
                val uid = data.str("userid").orEmpty()
                val token = data.str("token").orEmpty()
                val nick = data.str("nickname") ?: "酷狗用户"
                val pic = data.str("pic")?.replace("{size}", "240")?.https()
                if (uid.isBlank() || token.isBlank()) return@withContext QrLoginState.Failed("酷狗登录未返回 uid/token")
                saveSession(uid, token, nick, pic)
                QrLoginState.Success(nick, uid, pic)
            }
            else -> QrLoginState.Waiting
        }
    }

    // ---------------------------------------------------------------- search

    suspend fun search(keyword: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val notes = ArrayList<String>()
        var primaryError: SourceException? = null
        val primary = try {
            val params = mutableMapOf(
                "appid" to APPID, "clientver" to CLIENTVER,
                "clienttime" to (System.currentTimeMillis() / 1000).toString(),
                "mid" to mid, "uuid" to mid, "dfid" to dfid,
                "keyword" to keyword, "page" to "1", "pagesize" to limit.toString(),
                "platform" to "AndroidFilter", "userid" to store.get(KEY_UID).orEmpty().ifBlank { "0" },
            )
            val o = getJson(signedUrl("https://complexsearch.kugou.com/v2/search/song", params), "酷狗搜索")
            val lists = o.obj("data")?.arr("lists").orEmpty()
            lists.mapNotNull { (it as? JsonObject)?.toComplexTrack() }.also {
                if (it.isEmpty()) notes += "complexsearch:0首(total=${o.obj("data")?.int("total") ?: "?"})"
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            primaryError = e as? SourceException
            notes += "complexsearch:${diagError(e).take(100)}"
            emptyList()
        }
        if (primary.isNotEmpty()) return@withContext primary

        // 回退：mobilecdn（部分网络下证书主机名不匹配，再试 http；失败原因全部保留不吞）
        for (base in listOf("https://mobilecdn.kugou.com", "http://mobilecdn.kugou.com")) {
            try {
                val url = "$base/api/v3/search/song".toHttpUrl().newBuilder()
                    .addQueryParameter("format", "json")
                    .addQueryParameter("keyword", keyword)
                    .addQueryParameter("page", "1")
                    .addQueryParameter("pagesize", limit.toString())
                    .build()
                val o = getJson(url.toString(), "酷狗搜索回退")
                val info = o.obj("data")?.arr("info").orEmpty()
                val tracks = info.mapNotNull { (it as? JsonObject)?.toMobileTrack() }
                if (tracks.isNotEmpty()) return@withContext tracks
                notes += "${base.substringAfter("://")}:0首"
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                notes += "${base.substringAfter("://")}:${diagError(e).take(80)}"
            }
        }
        val reason = primaryError?.reason ?: FailureReason.NOT_FOUND
        throw SourceException(
            reason,
            "酷狗未搜索到“$keyword”",
            httpCode = primaryError?.httpCode,
            detail = notes.joinToString("; ").take(400),
        )
    }

    private fun catalogHash(row: JsonObject): String? {
        val files = KugouFiles.parse(row)
        val id = files.base ?: files.lossless ?: files.high ?: return null
        remember(files)
        return id
    }

    private fun remember(files: KugouFiles) {
        listOfNotNull(files.base, files.high, files.lossless, files.hires).forEach { h ->
            variants[h.lowercase()] = files
        }
    }

    private fun JsonObject.toComplexTrack(): Track? {
        val hash = catalogHash(this) ?: return null
        val title = str("SongName") ?: str("FileName") ?: return null
        val singer = str("SingerName").orEmpty()
        val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }
        val cover = str("Image")?.replace("{size}", "400")?.https()
        val files = KugouFiles.parse(this)
        return Track(
            source = Source.KUGOU,
            id = hash.lowercase(),
            title = title,
            artists = artists.ifEmpty { listOf("未知歌手") },
            album = str("AlbumName").orEmpty(),
            coverUrl = cover,
            durationMs = (long("Duration") ?: 0L) * 1000L,
            mediaId = hash.lowercase(),
            extra = files.toExtra(),
        )
    }

    private fun JsonObject.toMobileTrack(): Track? {
        val files = KugouFiles.parse(this)
        val hash = files.lossless ?: files.high ?: files.base ?: return null
        remember(files)
        val title = str("songname") ?: str("filename") ?: return null
        val singer = str("singername").orEmpty()
        val artists = singer.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }
        return Track(
            source = Source.KUGOU,
            id = hash.lowercase(),
            title = title,
            artists = artists.ifEmpty { listOf("未知歌手") },
            album = str("album_name").orEmpty(),
            coverUrl = null,
            durationMs = (long("duration") ?: 0L) * 1000L,
            mediaId = hash.lowercase(),
            extra = files.toExtra(),
        )
    }

    // ---------------------------------------------------------------- resolve

    private fun qualityChain(quality: AudioQuality): List<AudioQuality> = when (quality) {
        AudioQuality.HIRES, AudioQuality.SPATIAL -> listOf(AudioQuality.HIRES, AudioQuality.LOSSLESS, AudioQuality.EXHIGH, AudioQuality.STANDARD)
        AudioQuality.LOSSLESS -> listOf(AudioQuality.LOSSLESS, AudioQuality.EXHIGH, AudioQuality.STANDARD)
        AudioQuality.EXHIGH -> listOf(AudioQuality.EXHIGH, AudioQuality.STANDARD)
        AudioQuality.HIGHER -> listOf(AudioQuality.HIGHER, AudioQuality.STANDARD)
        AudioQuality.STANDARD -> listOf(AudioQuality.STANDARD)
    }

    private fun conceptTier(q: AudioQuality): String = when (q) {
        AudioQuality.HIRES -> "high"
        AudioQuality.LOSSLESS -> "flac"
        AudioQuality.EXHIGH -> "320"
        AudioQuality.HIGHER -> "192"
        else -> "128"
    }

    suspend fun resolve(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): ResolvedStream = withContext(Dispatchers.IO) {
        if (track.source != Source.KUGOU) {
            throw SourceException(FailureReason.NOT_FOUND, "KugouSource 只能解析酷狗曲目")
        }
        val files = filesFor(track)
        remember(files)
        val notes = ArrayList<String>()
        var lastFailCode = 0

        // 1) 登录态 concept 多档
        if (isLoggedIn) {
            val uid = userId
            val tok = token
            for (q in qualityChain(quality)) {
                val hash = files.fileFor(q)?.lowercase() ?: continue
                try {
                    val url = requestConceptUrl(uid, tok, hash, conceptTier(q), files)
                    if (!url.isNullOrBlank()) {
                        val pr = probeStream(client, url, referer = "https://www.kugou.com/")
                        if (pr.ok) {
                            return@withContext ResolvedStream(
                                url = url,
                                quality = q.label,
                                contentType = pr.contentType,
                                contentLength = pr.contentLength,
                                note = "concept hash=${hash.take(12)}… " + pr.summary(),
                            )
                        }
                        notes += "concept-${q.name}:probe-fail(${pr.summary()})"
                    } else {
                        notes += "concept-${q.name}:empty"
                    }
                } catch (e: Throwable) {
                    lastFailCode = (e as? SourceException)?.httpCode ?: 0
                    notes += "concept-${q.name}:${e.message?.take(70)}"
                }
            }
        } else {
            notes += "未登录(仅尝试免登 128k)"
        }

        // 2) 免登 128k 兜底（base hash）；失败细节（403 / fail_process / errcode）带进 notes，不静默吞
        val baseHash = (files.base ?: track.id).lowercase()
        var mobileFailReason: FailureReason? = null
        try {
            val url = mobilePlayUrl(baseHash)
            if (!url.isNullOrBlank()) {
                val pr = probeStream(client, url, referer = "https://www.kugou.com/", userAgent = UA)
                if (pr.ok) {
                    lastFailCode = pr.httpCode.takeIf { it == 403 } ?: lastFailCode
                    val kbps = if (track.durationMs > 0 && pr.totalBytes > 0) {
                        (pr.totalBytes * 8.0 / (track.durationMs / 1000.0) / 1000.0).toInt().coerceAtLeast(1)
                    } else {
                        128
                    }
                    val actualLabel = when {
                        kbps >= 256 -> AudioQuality.EXHIGH.label
                        kbps >= 160 -> AudioQuality.HIGHER.label
                        else -> AudioQuality.STANDARD.label
                    }
                    return@withContext ResolvedStream(
                        url = url,
                        quality = actualLabel,
                        bitrate = kbps * 1000,
                        contentType = pr.contentType,
                        contentLength = pr.contentLength,
                        note = "mobile-kbps=$kbps hash=${baseHash.take(12)}… ${pr.summary()}" +
                            if (notes.isNotEmpty()) " | ${notes.joinToString(",").take(200)}" else "",
                    )
                }
                notes += "mobile:probe-fail(http=${pr.httpCode} ${pr.error.take(50)})"
                if (pr.httpCode == 403) lastFailCode = 403
            } else {
                notes += "mobile:empty-url"
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val se = e as? SourceException
            mobileFailReason = se?.reason
            if (se?.httpCode != null) lastFailCode = se.httpCode
            if (se?.reason == FailureReason.REGION_BLOCKED) lastFailCode = 403
            notes += "mobile:${diagError(e).take(120)}"
        }

        val reason = when {
            lastFailCode == 403 -> FailureReason.REGION_BLOCKED
            lastFailCode == 429 -> FailureReason.RATE_LIMITED
            lastFailCode == 401 -> FailureReason.LOGIN_REQUIRED
            mobileFailReason == FailureReason.VIP_REQUIRED -> FailureReason.VIP_REQUIRED
            mobileFailReason == FailureReason.NO_STREAM -> FailureReason.NO_STREAM
            !isLoggedIn -> FailureReason.LOGIN_REQUIRED
            else -> FailureReason.VIP_REQUIRED
        }
        throw SourceException(
            reason,
            when {
                lastFailCode == 403 -> "酷狗 CDN 拒绝访问（HTTP 403，可能地区/防盗链受限）"
                isLoggedIn -> "酷狗没有可用播放地址（可能需要 VIP/数字专辑，或当前网络被限制）"
                else -> "酷狗免登只返回 VIP/版权受限曲（fail_process=12/空直链）；需登录或换源"
            },
            httpCode = lastFailCode.takeIf { it != 0 },
            detail = notes.joinToString("; ").take(600),
        )
    }

    private fun filesFor(track: Track): KugouFiles {
        synchronized(variants) { variants[track.id.lowercase()] }?.let { return it }
        val e = track.extra
        return KugouFiles(
            base = e["kg.base"] ?: track.mediaId ?: track.id,
            high = e["kg.hq"],
            lossless = e["kg.sq"],
            hires = e["kg.res"],
            album = e["kg.album"],
            albumAudio = e["kg.albumAudio"],
        ).also { if (it.base != null) remember(it) }
    }

    private fun mobilePlayUrl(hash: String): String? {
        val url = "https://m.kugou.com/app/i/getSongInfo.php".toHttpUrl().newBuilder()
            .addQueryParameter("cmd", "playInfo")
            .addQueryParameter("hash", hash)
            .build()
        val o = getJson(url.toString(), "酷狗免登取流")
        // status=1 才是有播放地址；status=0/fail_process=12/errcode=104009 表示需要会员/版权
        val fail = o.numStr("fail_process") ?: "0"
        val errCode = listOf("errcode", "error_code", "err_code").firstNotNullOfOrNull { o.numStr(it) } ?: "0"
        val u = extractUrl(o)
        if (!u.isNullOrBlank()) return u.https()
        if (o.int("status") == 0 || fail != "0" || errCode != "0") {
            val reason = when (errCode) {
                "403", "104009" -> if (errCode == "403") FailureReason.REGION_BLOCKED else FailureReason.VIP_REQUIRED
                else -> FailureReason.VIP_REQUIRED
            }
            throw SourceException(
                reason,
                "酷狗免登返回空直链（fail_process=$fail errcode=$errCode status=${o.int("status") ?: -1}）",
                httpCode = errCode.toIntOrNull()?.takeIf { it == 403 },
                detail = o.toString().take(200),
            )
        }
        return null
    }

    private fun extractUrl(o: JsonObject): String? {
        sequenceOf("url", "play_url", "backup_url", "backupUrl").forEach { key ->
            when (val v = o[key]) {
                is JsonPrimitive -> v.contentOrNull?.takeIf { it.startsWith("http") }?.let { return it }
                is JsonArray -> v.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("http") } }?.let { return it }
                is JsonObject -> v.values.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("http") } }?.let { return it }
                else -> Unit
            }
        }
        return null
    }

    // ---------------------------------------------------------------- concept (login token)

    private fun conceptKey(hash: String, uid: String): String =
        md5Hex(hash + "185672dd44712f60bb1736df5a377e82" + APPID + mid + uid)

    private data class ConceptMembership(
        val type: Int,
        val ticket: String?,
        val active: Boolean,
    )

    private data class ConceptReply(val url: String?, val code: Int, val message: String)

    private fun membershipOf(o: JsonObject): ConceptMembership? {
        if (o.int("status") == 0 || o.streamStatus() != null) return null
        val data = o.obj("data") ?: o
        val products = data.arr("busi_vip")?.filterIsInstance<JsonObject>().orEmpty()
        val active = products.any {
            (it.int("is_vip") ?: 0) > 0 || (it.int("vip_type") ?: 0) > 0
        }
        val first = products.firstOrNull { (it.int("vip_type") ?: 0) > 0 || !it.str("vip_token").isNullOrBlank() }
        val type = (first?.int("vip_type") ?: data.int("vip_type") ?: if (active) 1 else 0).coerceAtLeast(0)
        val ticket = (first?.str("vip_token") ?: data.str("vip_token"))
            ?.takeIf { it.isNotBlank() && it.all { c -> c in '!'..'~' && c != ';' } }
        return ConceptMembership(type, ticket, active || type > 0)
    }

    private fun requestConceptUrl(uid: String, token: String, hash: String, tier: String, files: KugouFiles): String? {
        val time = (System.currentTimeMillis() / 1000).toString()
        val params = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER, "clienttime" to time, "uuid" to "-",
            "mid" to mid, "dfid" to dfid, "userid" to uid, "token" to token,
            "hash" to hash, "quality" to tier, "behavior" to "play",
            "album_audio_id" to (files.albumAudio ?: "0"), "album_id" to (files.album ?: "0"),
            "pid" to "411", "cmd" to "26", "pidversion" to "3001", "version" to CLIENTVER,
            "cdnBackup" to "1", "key" to conceptKey(hash, uid),
        )
        val endpoint = "https://gateway.kugou.com/v5/url"
        val req = Request.Builder()
            .url(signedUrl(endpoint, params))
            .header("User-Agent", UA)
            .header("mid", mid)
            .header("dfid", dfid)
            .header("clienttime", time)
            .header("x-router", "trackercdn.kugou.com")
        val o = execute(conceptHttp, req.build(), "酷狗 concept")
        val reply = conceptReply(o, tier)
        if (reply.url != null) return reply.url

        // 会员曲：先查会员票，再用 priv_url 领播放地址
        val vip = runCatching { queryMembership(uid, token) }.getOrNull() ?: return null
        if (vip.type <= 0 || vip.ticket.isNullOrBlank()) return null
        val body = buildJsonObject {
            put("behavior", "play"); put("userid", uid); put("token", token); put("vip", vip.type.toString())
            put("qualities", JsonArray(listOf(JsonPrimitive(tier))))
            putJsonObject("resource") {
                put("type", "audio"); put("album_audio_id", files.albumAudio ?: "0")
                put("hash", hash); put("id", 0)
            }
            putJsonObject("tracker_param") {
                put("priv_vip_type", vip.type.toString()); put("viptoken", vip.ticket)
                put("key", conceptKey(hash, uid)); put("pid", "411"); put("pidversion", "3001"); put("need_xcdn", 1)
            }
        }.toString()
        val p2 = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER, "clienttime" to time, "uuid" to "-",
            "mid" to mid, "dfid" to dfid, "userid" to uid, "token" to token,
        )
        val req2 = Request.Builder()
            .url(signedUrl("https://tracker.kugou.com/v6/priv_url", p2, body))
            .header("User-Agent", UA).header("mid", mid).header("dfid", dfid).header("clienttime", time)
            .header("Cookie", "vip_type=${vip.type}; vip_token=${vip.ticket}")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return conceptReply(execute(conceptHttp, req2, "酷狗 priv_url"), tier).url
    }

    private fun queryMembership(uid: String, token: String): ConceptMembership? {
        val time = (System.currentTimeMillis() / 1000).toString()
        val params = mutableMapOf(
            "appid" to APPID, "clientver" to CLIENTVER, "clienttime" to time, "uuid" to "-",
            "mid" to mid, "dfid" to dfid, "userid" to uid, "token" to token, "busi_type" to "concept",
        )
        val req = Request.Builder()
            .url(signedUrl("https://kugouvip.kugou.com/v1/get_union_vip", params))
            .header("User-Agent", UA).header("mid", mid).header("dfid", dfid).header("clienttime", time)
            .build()
        return membershipOf(execute(conceptHttp, req, "酷狗会员票"))
    }

    private fun conceptReply(o: JsonObject, tier: String): ConceptReply {
        val data = o.obj("data")
        for (part in listOfNotNull(o, data, data?.obj(tier))) {
            val err = part.streamStatus() ?: listOf("errcode", "error_code", "fail_process")
                .firstNotNullOfOrNull { key -> part.int(key)?.takeIf { it != 0 } } ?: 0
            val msg = (part.str("error") ?: "") + (part.str("error_msg") ?: "") + (part.str("message") ?: "")
            if (err != 0) return ConceptReply(null, err, msg.ifBlank { "code=$err" })
            val u = extractUrl(part)
            if (!u.isNullOrBlank()) return ConceptReply(u.https(), 0, "ok")
        }
        return ConceptReply(null, 0, "empty")
    }

    private fun JsonObject.streamStatus(): Int? =
        sequenceOf("code", "errcode", "error_code").mapNotNull { (this[it] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            .firstOrNull { it == 401 || it == 403 || it == 429 || it in 500..599 }

    // ---------------------------------------------------------------- lyrics / diagnostics

    suspend fun lyrics(track: Track): LyricResult? = withContext(Dispatchers.IO) {
        runCatching {
            val searchUrl = "https://krcs.kugou.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("man", "yes")
                .addQueryParameter("client", "mobi")
                .addQueryParameter("hash", track.id)
                .addQueryParameter("keyword", track.title)
                .apply { if (track.durationMs > 0) addQueryParameter("duration", track.durationMs.toString()) }
                .build()
            val sObj = getJson(searchUrl.toString(), "酷狗歌词搜索")
            val cand = sObj.arr("candidates")?.firstOrNull() as? JsonObject ?: return@runCatching null
            val id = cand.str("id") ?: return@runCatching null
            val accesskey = cand.str("accesskey") ?: return@runCatching null
            val dlUrl = "https://krcs.kugou.com/download".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("client", "android")
                .addQueryParameter("id", id)
                .addQueryParameter("accesskey", accesskey)
                .addQueryParameter("fmt", "lrc")
                .addQueryParameter("charset", "utf8")
                .build()
            val dObj = getJson(dlUrl.toString(), "酷狗歌词下载")
            val content = dObj.str("content") ?: return@runCatching null
            LyricResult(lrc = String(Base64.getDecoder().decode(content), Charsets.UTF_8))
        }.getOrNull()
    }

    suspend fun diagnose(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("loggedIn=$isLoggedIn uid=${maskSecret(store.get(KEY_UID))} token=${maskSecret(store.get(KEY_TOKEN))} ")
        val files = filesFor(track)
        sb.append("hashes[base=${files.base?.take(8)},hq=${files.high?.take(8)},sq=${files.lossless?.take(8)},res=${files.hires?.take(8)}] ")
        try {
            val r = resolve(track, quality)
            sb.append("OK quality=${r.quality} trial=${r.trial} ${r.note}")
        } catch (e: Throwable) {
            sb.append("FAIL ${e.message} detail=${(e as? SourceException)?.detail?.take(260)}")
        }
        sb.toString()
    }

    // ---------------------------------------------------------------- transport helpers

    private fun signedUrl(base: String, params: Map<String, String>, body: String = ""): String {
        val sorted = params.toSortedMap()
        val raw = sorted.entries.joinToString("") { "${it.key}=${it.value}" }
        val sig = md5Hex("$AND_SALT$raw$body$AND_SALT")
        val builder = base.toHttpUrl().newBuilder()
        sorted.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        builder.addQueryParameter("signature", sig)
        return builder.build().toString()
    }

    private fun getJson(url: String, tag: String): JsonObject {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("dfid", dfid).header("mid", mid).get().build()
        return execute(client, req, tag)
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
                        403 -> FailureReason.VIP_REQUIRED
                        429 -> FailureReason.RATE_LIMITED
                        in 500..599 -> FailureReason.INVALID_RESPONSE
                        else -> FailureReason.NO_STREAM
                    },
                    "$tag HTTP ${res.code}", httpCode = res.code,
                )
                // 酷狗常见：error_code != 0 或 status == 0 且业务字段为空；在调用方按响应判断
                return obj
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException(FailureReason.NETWORK, "$tag 网络失败: ${e.message?.take(100)}", cause = e)
        }
    }

    companion object {
        private const val APPID = "3116"
        private const val CLIENTVER = "11440"
        private const val AND_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
        private const val UA = "Android12-1070-11440-130-0-NetMusic-wifi"
        private const val KEY_MID = "kg.mid"
        private const val KEY_DFID = "kg.dfid"
        private const val KEY_UID = "kg.uid"
        private const val KEY_TOKEN = "kg.token"
        private const val KEY_NAME = "kg.name"
        private const val KEY_AVATAR = "kg.avatar"
    }
}

/** 酷狗同一首歌的多档 hash（Super/320/无损/Hi-Res）与专辑号，随 Track.extra 一起持久化。 */
internal data class KugouFiles(
    val base: String?,
    val high: String?,
    val lossless: String?,
    val hires: String?,
    val album: String? = null,
    val albumAudio: String? = null,
) {
    fun fileFor(quality: AudioQuality): String? = when (quality) {
        AudioQuality.HIRES, AudioQuality.SPATIAL -> hires ?: lossless ?: high ?: base
        AudioQuality.LOSSLESS -> lossless ?: high ?: base
        AudioQuality.EXHIGH -> high ?: lossless ?: base
        AudioQuality.STANDARD, AudioQuality.HIGHER -> base ?: high ?: lossless
    }

    fun toExtra(): Map<String, String> = buildMap {
        base?.let { put("kg.base", it) }
        high?.let { put("kg.hq", it) }
        lossless?.let { put("kg.sq", it) }
        hires?.let { put("kg.res", it) }
        album?.let { put("kg.album", it) }
        albumAudio?.let { put("kg.albumAudio", it) }
    }

    companion object {
        fun parse(row: JsonObject): KugouFiles {
            fun field(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
                (row[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { v ->
                    v.isNotEmpty() && v != "0" && !v.equals("null", true)
                }
            }
            return KugouFiles(
                base = field("FileHash", "hash"),
                high = field("HQFileHash", "320hash"),
                lossless = field("SQFileHash", "sqhash"),
                hires = field("ResFileHash", "hash_high"),
                album = field("AlbumID", "album_id", "albumid")?.let { it.toLongOrNull()?.takeIf { n -> n > 0 }?.toString() ?: it },
                albumAudio = field("MixSongID", "album_audio_id")?.let { it.toLongOrNull()?.takeIf { n -> n > 0 }?.toString() ?: it },
            )
        }
    }
}
