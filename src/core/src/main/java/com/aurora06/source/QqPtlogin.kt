package com.aurora06.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * QQ 音乐网页扫码登录（QQ 互联 ptlogin2）协议。
 *
 * 协议对齐依据（MIT 参考实现 yakult-green-tea/qq-music-api 与沙箱实测）：
 *  - 出码：GET https://xui.ptlogin2.qq.com/ssl/ptqrshow
 *      appid=716027609&e=2&l=M&s=3&d=72&v=4&t=<nonce>&daid=383&pt_3rd_aid=100497308
 *      &u1=https://graph.qq.com/oauth2.0/login_jump  → PNG + Set-Cookie: qrsig=...
 *  - 轮询：GET https://xui.ptlogin2.qq.com/ssl/ptqrlogin
 *      u1=login_jump&from_ui=1&aid=716027609&daid=383&pt_3rd_aid=100497308&ptqrtoken=hash33(qrsig, 0)
 *      Header Cookie: qrsig=<qrsig>
 *      → ptuiCB('66' 未扫 / '67' 已扫 / '65' 已过期 / '0' 已确认 + check_sig URL)
 *  - 换票：check_sig(302, graph.qq.com p_uin/p_skey/pt_oauth_token) → login_jump(200)
 *      → POST graph.qq.com/oauth2.0/authorize(302 → y.qq.com/portal/wx_redirect.html?code=&state=)
 *      → POST u.y.qq.com/cgi-bin/musicu.fcg QQConnectLogin.LoginServer/QQLogin → musickey/musicid
 *  - 落盘：qm_keyst / qqmusic_key = musickey；uin / qqmusic_uin = musicid
 *
 * 沙箱实测注意：u1 必须是 login_jump（用 y.qq.com 跳转地址会 403）；轮询缺 qrsig Cookie、错 ptqrtoken 也会 403；
 * 403 不是云端 IP 封禁（多组 UA/Referer/Origin/域名对照均同样触发/同样可用）。login_sig 可选，不强制。
 */
object QqPtlogin {
    const val APPID = "716027609"
    const val DAID = "383"
    const val PT_3RD_AID = "100497308"
    const val LOGIN_JUMP = "https://graph.qq.com/oauth2.0/login_jump"
    const val YQQ_REDIRECT = "https://y.qq.com/portal/wx_redirect.html"
    const val YQQ_HOME = "https://y.qq.com/"
    const val SHOW_URL = "https://xui.ptlogin2.qq.com/ssl/ptqrshow"
    const val POLL_URL = "https://xui.ptlogin2.qq.com/ssl/ptqrlogin"
    const val XLOGIN_URL = "https://xui.ptlogin2.qq.com/cgi-bin/xlogin"
    const val CHECK_SIG_HOST = "ssl.ptlogin2.graph.qq.com"
    const val GRAPH_HOST = "graph.qq.com"
    const val AUTHORIZE_URL = "https://graph.qq.com/oauth2.0/authorize"
    const val AUTHORIZE_REDIRECT_HOST = "y.qq.com"
    const val AUTHORIZE_REDIRECT_PATH = "/portal/wx_redirect.html"
    const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    const val QR_TTL_SECONDS = 120

    /** 桌面 Chrome UA：与参考实现/实测一致；show/poll 实测 UA 不敏感，但统一带上更稳。 */
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val SCOPE = "get_user_info,get_app_friends"

    internal val COOKIE_VALUE = Regex("^[A-Za-z0-9_%+./=-]{4,512}$")
    internal val AUTH_CODE = Regex("^[A-Fa-f0-9]{32}$")

    /**
     * QQ 登录 JS 的 hash33：`for (...) e += (e << 5) + charCode; return e & 0x7fffffff`。
     * ptqrtoken 用初值 0，authorize 的 g_tk 用初值 5381。
     */
    fun hash33(value: String, initial: Int = 0): Int {
        var result = initial
        for (ch in value) {
            result += (result shl 5) + ch.code
        }
        return result and 0x7fffffff
    }

    /** WebView 兜底登录页：官方 QQ 互联 xlogin（style=33 显示二维码），成功后跳 y.qq.com 写 Cookie。 */
    fun webLoginUrl(): String {
        val sUrl = YQQ_REDIRECT.toHttpUrl().newBuilder()
            .addQueryParameter("login_type", "1")
            .addQueryParameter("surl", YQQ_HOME)
            .build()
            .toString()
        return XLOGIN_URL.toHttpUrl().newBuilder()
            .addQueryParameter("appid", APPID)
            .addQueryParameter("daid", DAID)
            .addQueryParameter("style", "33")
            .addQueryParameter("login_text", "登录")
            .addQueryParameter("hide_title_bar", "1")
            .addQueryParameter("hide_border", "1")
            .addQueryParameter("target", "self")
            .addQueryParameter("s_url", sUrl)
            .addQueryParameter("pt_3rd_aid", PT_3RD_AID)
            .addQueryParameter("pt_feedback_link", "https://support.qq.com/")
            .build()
            .toString()
    }

    internal fun parsePtuiCb(body: String): List<String>? {
        val trimmed = body.trim()
        if (!trimmed.startsWith("ptuiCB(") || !trimmed.endsWith(")")) return null
        val innerStart = trimmed.indexOf('(') + 1
        val innerEnd = trimmed.lastIndexOf(')')
        if (innerEnd <= innerStart) return null
        var rest = trimmed.substring(innerStart, innerEnd).trim()
        val values = ArrayList<String>()
        while (rest.isNotEmpty()) {
            if (rest[0] != '\'') return null
            val sb = StringBuilder()
            var i = 1
            var closed = false
            while (i < rest.length) {
                val c = rest[i]
                if (c == '\\' && i + 1 < rest.length) {
                    val n = rest[i + 1]
                    when (n) {
                        'n' -> { sb.append('\n'); i += 2 }
                        'r' -> { sb.append('\r'); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        '\'' -> { sb.append('\''); i += 2 }
                        '\\' -> { sb.append('\\'); i += 2 }
                        'x' -> {
                            if (i + 3 < rest.length) {
                                val code = rest.substring(i + 2, i + 4).toIntOrNull(16)
                                if (code != null) {
                                    sb.append(code.toChar())
                                    i += 4
                                } else {
                                    sb.append(n); i += 2
                                }
                            } else {
                                sb.append(n); i += 2
                            }
                        }
                        'u' -> {
                            if (i + 5 < rest.length) {
                                val code = rest.substring(i + 2, i + 6).toIntOrNull(16)
                                if (code != null) {
                                    sb.append(code.toChar())
                                    i += 6
                                } else {
                                    sb.append(n); i += 2
                                }
                            } else {
                                sb.append(n); i += 2
                            }
                        }
                        else -> { sb.append(n); i += 2 }
                    }
                } else if (c == '\'') {
                    closed = true
                    i++
                    break
                } else {
                    sb.append(c)
                    i++
                }
            }
            if (!closed) return null
            values.add(sb.toString())
            rest = rest.substring(i).trim()
            if (rest.isEmpty()) break
            if (rest[0] != ',') return null
            rest = rest.substring(1).trim()
            if (rest.isEmpty()) return null
            if (values.size >= 7) return null
        }
        if (values.size !in 6..7) return null
        if (!Regex("^\\d{1,9}$").matches(values[0])) return null
        return values
    }

    private fun trustedUrl(raw: String, host: String, path: String): HttpUrl? {
        val url = runCatching { raw.toHttpUrl() }.getOrNull() ?: return null
        if (url.scheme != "https" || url.host != host || url.port != 443 ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.encodedPath != path || url.fragment != null
        ) return null
        return url
    }
}

data class PtloginRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val contentType: String? = null,
)

class PtloginResponse(
    val status: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
) {
    fun headerValues(name: String): List<String> =
        headers[name.lowercase(Locale.ROOT)]
            ?: headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            ?: emptyList()
    fun header(name: String): String? = headerValues(name).firstOrNull()
    fun bodyText(): String = body.toString(Charsets.UTF_8)
}

interface PtloginTransport {
    fun execute(request: PtloginRequest): PtloginResponse
}

class OkHttpPtloginTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
) : PtloginTransport {

    override fun execute(request: PtloginRequest): PtloginResponse {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        // ptlogin 报文都是小体积 PNG/文本：显式 identity，避免 OkHttp 透明 gzip 解包在空体 302 上抛 EOFException
        if (request.headers.keys.none { it.equals("Accept-Encoding", ignoreCase = true) }) {
            builder.header("Accept-Encoding", "identity")
        }
        if (request.method.equals("POST", ignoreCase = true)) {
            val media = (request.contentType ?: "application/x-www-form-urlencoded").toMediaType()
            builder.post((request.body ?: "").toRequestBody(media))
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { res ->
            val headers = LinkedHashMap<String, MutableList<String>>()
            for (i in 0 until res.headers.size) {
                headers.getOrPut(res.headers.name(i).lowercase(Locale.ROOT)) { ArrayList() }
                    .add(res.headers.value(i))
            }
            val noBody = res.code in 300..399 ||
                res.code == 204 || res.code == 205 ||
                res.header("Content-Length")?.trim() == "0"
            val responseBody = res.body
            val bytes: ByteArray = if (noBody || responseBody == null) {
                ByteArray(0)
            } else {
                try {
                    responseBody.bytes()
                } catch (e: EOFException) {
                    // 服务端空体却标了 Content-Encoding: gzip 时，GzipSource 读头会抛 EOFException：按空体处理
                    if (res.header("Content-Encoding")?.contains("gzip", ignoreCase = true) == true) {
                        ByteArray(0)
                    } else {
                        throw e
                    }
                }
            }
            return PtloginResponse(res.code, headers, bytes)
        }
    }
}

/** 诊断事件：只记录状态码/errCode/域名/时间与脱敏后的 Cookie 名（值一律不落日志）。 */
data class QqDiagEvent(
    val timeMs: Long,
    val step: String,
    val method: String,
    val host: String,
    val path: String,
    val httpStatus: Int? = null,
    val errCode: String? = null,
    val elapsedMs: Long = 0,
    val cookieNames: List<String> = emptyList(),
    val note: String = "",
) {
    fun line(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(timeMs))
        return buildString {
            append(time).append(" [").append(step).append("] ")
            append(method).append(' ').append(host).append(path)
            append(" → ").append(if (httpStatus != null) "HTTP $httpStatus" else "网络失败")
            if (!errCode.isNullOrBlank()) append(" errcode=").append(errCode)
            if (elapsedMs > 0) append(' ').append(elapsedMs).append("ms")
            if (cookieNames.isNotEmpty()) {
                append(" cookies=[")
                append(cookieNames.distinct().joinToString(",") { "$it=***" })
                append(']')
            }
            if (note.isNotBlank()) append(" · ").append(note)
        }
    }
}

data class QqQrTicket(
    val qrsig: String,
    val pngBytes: ByteArray,
    val issuedAtMs: Long,
    val expiresInSeconds: Int = QqPtlogin.QR_TTL_SECONDS,
)

sealed interface QqQrPoll {
    data object Waiting : QqQrPoll
    data object Scanned : QqQrPoll
    data object Expired : QqQrPoll
    data class Confirmed(val checkSigUrl: String) : QqQrPoll
}

data class QqCredential(
    val musicid: String,
    val musickey: String,
    val loginType: Int,
    val nickname: String? = null,
) {
    /** 与参考实现一致的 Cookie 串；后续交给 QqSource.loginWithCookie 做内部登录态持久化。 */
    val cookieHeader: String
        get() = "uin=$musicid; qqmusic_uin=$musicid; qm_keyst=$musickey; qqmusic_key=$musickey"
}

class QqPtloginException(
    val step: String,
    override val message: String,
    val httpStatus: Int? = null,
    val upstreamCode: Int? = null,
    /** 显式失败归类（如传输层非业务异常归 INVALID_RESPONSE）；为空时按 httpStatus/消息推断。 */
    val reason: FailureReason? = null,
) : Exception(message) {
    val userMessage: String
        get() = when {
            httpStatus == 403 ->
                "QQ 登录接口 HTTP 403：请求被拒绝（可能触发风控或登录参数失效），可刷新二维码重试或使用网页扫码兜底"
            httpStatus == 429 -> "QQ 登录接口 HTTP 429：请求过于频繁，请稍后重试"
            httpStatus != null && httpStatus >= 500 -> "QQ 登录服务暂时不可用（HTTP $httpStatus），请稍后重试"
            upstreamCode == 65 -> "二维码已过期，请点「刷新二维码」"
            upstreamCode == 67 -> "已扫码，请在手机上确认登录"
            else -> message
        }

    fun failureReason(): FailureReason = reason ?: when {
        httpStatus == 403 || httpStatus == 429 -> FailureReason.REGION_BLOCKED
        httpStatus != null && httpStatus >= 500 -> FailureReason.NETWORK
        httpStatus != null -> FailureReason.INVALID_RESPONSE
        message.contains("网络") -> FailureReason.NETWORK
        else -> FailureReason.INVALID_RESPONSE
    }
}

/**
 * QQ ptlogin2 扫码客户端：纯协议层，网络访问经 [PtloginTransport] 注入，单测用假 transport 覆盖。
 */
class QqPtloginClient(
    private val transport: PtloginTransport = OkHttpPtloginTransport(),
    private val now: () -> Long = System::currentTimeMillis,
    private val state: () -> String = { UUID.randomUUID().toString().replace("-", "") },
    private val nonce: () -> String = { System.nanoTime().toString() },
) {
    private val diagLock = Any()
    private val diag = ArrayList<QqDiagEvent>()

    fun diagnostics(): List<QqDiagEvent> = synchronized(diagLock) { diag.toList() }

    fun clearDiagnostics() {
        synchronized(diagLock) { diag.clear() }
    }

    private fun log(event: QqDiagEvent) {
        synchronized(diagLock) {
            diag.add(event)
            while (diag.size > 80) diag.removeAt(0)
        }
    }

    private class CallResult(
        val response: PtloginResponse,
        val startedAt: Long,
        val elapsedMs: Long,
    )

    private fun send(step: String, request: PtloginRequest): CallResult {
        val startedAt = now()
        val url = runCatching { request.url.toHttpUrl() }.getOrNull()
        val host = url?.host ?: "?"
        val path = url?.encodedPath ?: "?"
        try {
            val response = transport.execute(request)
            val elapsed = now() - startedAt
            return CallResult(response, startedAt, elapsed)
        } catch (e: IOException) {
            val elapsed = now() - startedAt
            val network = isNetworkException(e)
            val className = e.javaClass.name
            val rawMessage = e.message?.trim()?.take(120)
            // 诊断保留完整异常类名 + 消息；不再只把类名当「网络失败」
            val detail = if (rawMessage.isNullOrEmpty()) "$className（无消息）" else "$className: $rawMessage"
            log(
                QqDiagEvent(
                    timeMs = startedAt, step = step, method = request.method, host = host, path = path,
                    httpStatus = null, elapsedMs = elapsed, note = "异常 $detail",
                ),
            )
            val reason = if (network) FailureReason.NETWORK else FailureReason.INVALID_RESPONSE
            val prefix = if (network) "网络失败" else "响应异常"
            throw QqPtloginException(step, "$prefix（$step）：$detail", reason = reason)
        }
    }

    /** 明确的网络可达性/连接类异常归 NETWORK；EOFException/SSLException/ProtocolException 等非业务异常归 INVALID_RESPONSE。 */
    private fun isNetworkException(e: IOException): Boolean = when (e) {
        is ConnectException,
        is SocketTimeoutException,
        is UnknownHostException,
        is NoRouteToHostException,
        is PortUnreachableException,
        is SocketException,
        is InterruptedIOException -> true
        else -> false
    }

    private fun logResponse(
        step: String,
        request: PtloginRequest,
        call: CallResult,
        errCode: String? = null,
        requestCookieNames: List<String> = emptyList(),
        responseCookieNames: List<String> = emptyList(),
        note: String = "",
    ) {
        val url = runCatching { request.url.toHttpUrl() }.getOrNull()
        val setCookieNames = call.response.headerValues("set-cookie").mapNotNull { cookieNameOf(it) } +
            responseCookieNames
        log(
            QqDiagEvent(
                timeMs = call.startedAt, step = step, method = request.method,
                host = url?.host ?: "?", path = url?.encodedPath ?: "?",
                httpStatus = call.response.status, errCode = errCode, elapsedMs = call.elapsedMs,
                cookieNames = (requestCookieNames + setCookieNames).distinct(), note = note,
            ),
        )
    }

    private fun cookieNameOf(setCookie: String): String? {
        val first = setCookie.substringBefore(';').trim()
        val idx = first.indexOf('=')
        if (idx <= 0) return null
        return first.substring(0, idx).trim().takeIf { it.isNotEmpty() }
    }

    private fun cookieValue(response: PtloginResponse, name: String, expectedDomain: String): String? {
        for (raw in response.headerValues("set-cookie")) {
            val parts = raw.split(';').map { it.trim() }
            val first = parts.firstOrNull() ?: continue
            val idx = first.indexOf('=')
            if (idx <= 0) continue
            val key = first.substring(0, idx).trim()
            if (key != name) continue
            var value = first.substring(idx + 1).trim()
            if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
                value = value.substring(1, value.length - 1)
            }
            val attrs = parts.drop(1)
            val domainAttr = attrs.firstOrNull { it.startsWith("Domain=", ignoreCase = true) }
            val declared = domainAttr?.substringAfter('=')?.trim()?.lowercase(Locale.ROOT)?.removePrefix(".")
            val expires = attrs.any { it.equals("Max-Age=0", ignoreCase = true) }
            if (declared == null || declared != expectedDomain || expires) continue
            return value
        }
        return null
    }

    suspend fun createQr(): QqQrTicket = withContext(Dispatchers.IO) { createQrBlocking() }

    internal fun createQrBlocking(): QqQrTicket {
        clearDiagnostics()
        val url = QqPtlogin.SHOW_URL.toHttpUrl().newBuilder()
            .addQueryParameter("appid", QqPtlogin.APPID)
            .addQueryParameter("e", "2")
            .addQueryParameter("l", "M")
            .addQueryParameter("s", "3")
            .addQueryParameter("d", "72")
            .addQueryParameter("v", "4")
            .addQueryParameter("t", nonce())
            .addQueryParameter("daid", QqPtlogin.DAID)
            .addQueryParameter("pt_3rd_aid", QqPtlogin.PT_3RD_AID)
            .addQueryParameter("u1", QqPtlogin.LOGIN_JUMP)
            .build()
            .toString()
        val request = PtloginRequest(
            method = "GET",
            url = url,
            headers = mapOf(
                "User-Agent" to QqPtlogin.UA,
                "Referer" to "https://xui.ptlogin2.qq.com/",
                "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
            ),
        )
        val call = send("qr-show", request)
        logResponse("qr-show", request, call)
        if (call.response.status != 200) {
            throw QqPtloginException(
                "qr-show", "获取二维码失败：HTTP ${call.response.status}",
                httpStatus = call.response.status,
            )
        }
        val qrsig = cookieValue(call.response, "qrsig", "ptlogin2.qq.com")
            ?: throw QqPtloginException("qr-show", "二维码响应缺少 qrsig Cookie")
        if (!QqPtlogin.COOKIE_VALUE.matches(qrsig)) {
            throw QqPtloginException("qr-show", "二维码 qrsig 格式异常")
        }
        if (!isValidQrPng(call.response.body)) {
            throw QqPtloginException("qr-show", "二维码响应不是有效 PNG（size=${call.response.body.size}）")
        }
        return QqQrTicket(qrsig = qrsig, pngBytes = call.response.body, issuedAtMs = now())
    }

    private fun isValidQrPng(bytes: ByteArray): Boolean {
        if (bytes.size < 33 || bytes.size > 16 * 1024) return false
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) {
            if (bytes[i] != sig[i]) return false
        }
        // IHDR chunk: width/height big-endian at offset 16..23
        val w = ((bytes[16].toInt() and 0xFF) shl 24) or ((bytes[17].toInt() and 0xFF) shl 16) or
            ((bytes[18].toInt() and 0xFF) shl 8) or (bytes[19].toInt() and 0xFF)
        val h = ((bytes[20].toInt() and 0xFF) shl 24) or ((bytes[21].toInt() and 0xFF) shl 16) or
            ((bytes[22].toInt() and 0xFF) shl 8) or (bytes[23].toInt() and 0xFF)
        return w in 1..2048 && h in 1..2048
    }

    suspend fun poll(qrsig: String): QqQrPoll = withContext(Dispatchers.IO) { pollBlocking(qrsig) }

    internal fun pollBlocking(qrsig: String): QqQrPoll {
        if (qrsig.length !in 4..512 || qrsig.any { it.isWhitespace() || it == ';' }) {
            throw QqPtloginException("qr-poll", "二维码参数 qrsig 无效，请刷新二维码")
        }
        val url = QqPtlogin.POLL_URL.toHttpUrl().newBuilder()
            .addQueryParameter("u1", QqPtlogin.LOGIN_JUMP)
            .addQueryParameter("from_ui", "1")
            .addQueryParameter("aid", QqPtlogin.APPID)
            .addQueryParameter("daid", QqPtlogin.DAID)
            .addQueryParameter("pt_3rd_aid", QqPtlogin.PT_3RD_AID)
            .addQueryParameter("ptqrtoken", QqPtlogin.hash33(qrsig, 0).toString())
            .build()
            .toString()
        val request = PtloginRequest(
            method = "GET",
            url = url,
            headers = mapOf(
                "User-Agent" to QqPtlogin.UA,
                "Referer" to "https://xui.ptlogin2.qq.com/",
                "Cookie" to "qrsig=$qrsig",
            ),
        )
        val call = send("qr-poll", request)
        if (call.response.status != 200) {
            logResponse("qr-poll", request, call, requestCookieNames = listOf("qrsig"))
            throw QqPtloginException(
                "qr-poll", "二维码状态查询失败：HTTP ${call.response.status}",
                httpStatus = call.response.status,
            )
        }
        val args = QqPtlogin.parsePtuiCb(call.response.bodyText())
        if (args == null) {
            logResponse("qr-poll", request, call, requestCookieNames = listOf("qrsig"))
            throw QqPtloginException("qr-poll", "二维码状态响应格式异常（非 ptuiCB）")
        }
        val code = args[0].toIntOrNull()
        logResponse("qr-poll", request, call, errCode = args[0], requestCookieNames = listOf("qrsig"))
        return when (code) {
            66 -> QqQrPoll.Waiting
            67 -> QqQrPoll.Scanned
            65 -> QqQrPoll.Expired
            0 -> {
                val sig = args.getOrNull(2).orEmpty().trim()
                trustedQqUrl(sig, QqPtlogin.CHECK_SIG_HOST, "/check_sig")
                    ?: throw QqPtloginException("qr-poll", "扫码确认但 check_sig 地址不可信：${sig.take(100)}")
                QqQrPoll.Confirmed(sig)
            }
            else -> throw QqPtloginException(
                "qr-poll", "二维码登录返回未知状态：${args.getOrNull(4).orEmpty().take(60)}（code=${args[0]}）",
                upstreamCode = code,
            )
        }
    }

    suspend fun exchange(checkSigUrl: String): QqCredential = withContext(Dispatchers.IO) { exchangeBlocking(checkSigUrl) }

    internal fun exchangeBlocking(checkSigUrl: String): QqCredential {
        val sigUrl = trustedQqUrl(checkSigUrl, QqPtlogin.CHECK_SIG_HOST, "/check_sig")
            ?: throw QqPtloginException("check-sig", "check_sig 地址不可信，已拒绝跳转")

        // 1) check_sig：手工跟随 302，拿 graph.qq.com 下的 p_uin / p_skey / pt_oauth_token
        val sigReq = PtloginRequest(
            method = "GET",
            url = sigUrl.toString(),
            headers = mapOf("User-Agent" to QqPtlogin.UA, "Referer" to "https://xui.ptlogin2.qq.com/"),
        )
        val sigCall = send("check-sig", sigReq)
        val sigCookies = listOf("p_uin", "p_skey", "pt_oauth_token")
        if (sigCall.response.status != 302 && sigCall.response.status != 200) {
            logResponse("check-sig", sigReq, sigCall)
            throw QqPtloginException("check-sig", "换取登录票据失败：HTTP ${sigCall.response.status}", httpStatus = sigCall.response.status)
        }
        val sigHeaderNames = sigCall.response.headerValues("set-cookie").mapNotNull { cookieNameOf(it) }
        logResponse("check-sig", sigReq, sigCall, responseCookieNames = listOf(), note = "set-cookie=${sigHeaderNames.joinToString(",")}")
        val pUin = cookieValue(sigCall.response, "p_uin", QqPtlogin.GRAPH_HOST)
            ?: throw QqPtloginException("check-sig", "check_sig 未下发 p_uin Cookie")
        val pSkey = cookieValue(sigCall.response, "p_skey", QqPtlogin.GRAPH_HOST)
            ?: throw QqPtloginException("check-sig", "check_sig 未下发 p_skey Cookie")
        val ptOauthToken = cookieValue(sigCall.response, "pt_oauth_token", QqPtlogin.GRAPH_HOST)
            ?: throw QqPtloginException("check-sig", "check_sig 未下发 pt_oauth_token Cookie")
        val jumpUrl = sigCall.response.header("location")?.let {
            trustedQqUrl(it, QqPtlogin.GRAPH_HOST, "/oauth2.0/login_jump")
        } ?: throw QqPtloginException("check-sig", "check_sig 跳转地址不是 graph.qq.com/oauth2.0/login_jump")

        // 2) login_jump：参考实现直取 200（无 Cookie）
        val jumpReq = PtloginRequest(
            method = "GET",
            url = jumpUrl.toString(),
            headers = mapOf("User-Agent" to QqPtlogin.UA, "Referer" to "https://xui.ptlogin2.qq.com/"),
        )
        val jumpCall = send("login-jump", jumpReq)
        logResponse("login-jump", jumpReq, jumpCall)
        if (jumpCall.response.status != 200) {
            throw QqPtloginException("login-jump", "login_jump 失败：HTTP ${jumpCall.response.status}", httpStatus = jumpCall.response.status)
        }

        // 3) authorize：带 graph Cookie 表单 POST，期望 302 到 y.qq.com/portal/wx_redirect.html?code=&state=
        val stateValue = state()
        val redirectUri = QqPtlogin.YQQ_REDIRECT.toHttpUrl().newBuilder()
            .addQueryParameter("login_type", "1")
            .addQueryParameter("surl", QqPtlogin.YQQ_HOME)
            .build()
            .toString()
        val form = listOf(
            "response_type" to "code",
            "client_id" to QqPtlogin.PT_3RD_AID,
            "redirect_uri" to redirectUri,
            "scope" to QqPtlogin.SCOPE,
            "state" to stateValue,
            "switch" to "",
            "from_ptlogin" to "1",
            "src" to "1",
            "update_auth" to "1",
            "openapi" to "1010_1030",
            "g_tk" to QqPtlogin.hash33(pSkey, 5381).toString(),
            "auth_time" to now().toString(),
            "ui" to UUID.randomUUID().toString(),
        ).joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
        val authReq = PtloginRequest(
            method = "POST",
            url = QqPtlogin.AUTHORIZE_URL,
            headers = mapOf(
                "User-Agent" to QqPtlogin.UA,
                "Referer" to QqPtlogin.LOGIN_JUMP,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Cookie" to "p_uin=$pUin; p_skey=$pSkey; pt_oauth_token=$ptOauthToken",
            ),
            body = form,
            contentType = "application/x-www-form-urlencoded",
        )
        val authCall = send("authorize", authReq)
        logResponse("authorize", authReq, authCall, requestCookieNames = sigCookies)
        if (authCall.response.status != 302) {
            throw QqPtloginException("authorize", "QQ 授权失败：HTTP ${authCall.response.status}", httpStatus = authCall.response.status)
        }
        val callback = authCall.response.header("location")?.let {
            runCatching { it.toHttpUrl() }.getOrNull()
        } ?: throw QqPtloginException("authorize", "QQ 授权未返回跳转地址")
        if (callback.scheme != "https" || callback.host != QqPtlogin.AUTHORIZE_REDIRECT_HOST ||
            callback.encodedPath != QqPtlogin.AUTHORIZE_REDIRECT_PATH
        ) {
            throw QqPtloginException("authorize", "QQ 授权跳转地址不可信：${callback.host}${callback.encodedPath}")
        }
        val code = callback.queryParameterValues("code").singleOrNull()
        if (code == null || !QqPtlogin.AUTH_CODE.matches(code)) {
            throw QqPtloginException("authorize", "QQ 授权回调 code 缺失或格式异常")
        }
        val returnedState = callback.queryParameter("state")
        if (returnedState != stateValue) {
            throw QqPtloginException("authorize", "QQ 授权 state 校验不一致，已中止")
        }

        // 4) QQLogin：用 code 换 musickey / musicid（等价 qm_keyst / qqmusic_key）
        val payload = buildJsonObject {
            putJsonObject("comm") {
                put("g_tk", 5381)
                put("platform", "yqq")
                put("ct", 24)
                put("cv", 0)
            }
            putJsonObject("req") {
                put("module", "QQConnectLogin.LoginServer")
                put("method", "QQLogin")
                putJsonObject("param") { put("code", code) }
            }
        }.toString()
        val loginReq = PtloginRequest(
            method = "POST",
            url = QqPtlogin.MUSICU_URL,
            headers = mapOf(
                "User-Agent" to QqPtlogin.UA,
                "Accept" to "application/json, text/plain, */*",
            ),
            body = payload,
            contentType = "application/x-www-form-urlencoded",
        )
        val loginCall = send("qq-login", loginReq)
        if (loginCall.response.status != 200) {
            logResponse("qq-login", loginReq, loginCall)
            throw QqPtloginException("qq-login", "QQ 音乐登录接口失败：HTTP ${loginCall.response.status}", httpStatus = loginCall.response.status)
        }
        val root = runCatching {
            SourceJson.parseToJsonElement(loginCall.response.bodyText()).jsonObject
        }.getOrNull()
        if (root == null) {
            logResponse("qq-login", loginReq, loginCall)
            throw QqPtloginException("qq-login", "QQ 音乐登录接口返回非 JSON")
        }
        val reqObj = root["req"] as? JsonObject
        val errCode = reqObj?.get("code")?.jsonPrimitive?.contentOrNull ?: root["code"]?.jsonPrimitive?.contentOrNull
        val reqCode = reqObj?.get("code")?.jsonPrimitive?.intOrNull
        val rootCode = root["code"]?.jsonPrimitive?.intOrNull
        if (rootCode != 0 || reqCode != 0) {
            logResponse("qq-login", loginReq, loginCall, errCode = errCode)
            val msg = reqObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: root["message"]?.jsonPrimitive?.contentOrNull
                ?: "code=$errCode"
            throw QqPtloginException("qq-login", "QQ 音乐登录失败：$msg", upstreamCode = reqCode ?: rootCode)
        }
        val data = reqObj?.get("data") as? JsonObject
        val musicKey = data?.get("musickey")?.jsonPrimitive?.contentOrNull.orEmpty()
        val loginType = data?.get("loginType")?.jsonPrimitive?.intOrNull ?: 0
        val musicId = data?.get("str_musicid")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data?.get("musicid")?.jsonPrimitive?.contentOrNull.orEmpty()
        val nick = data?.get("nick")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: data?.get("nickname")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (musicKey.isBlank() || musicId.isBlank()) {
            logResponse("qq-login", loginReq, loginCall, errCode = errCode)
            throw QqPtloginException("qq-login", "QQ 音乐登录响应缺少 musickey / musicid")
        }
        if (loginType != 2) {
            logResponse("qq-login", loginReq, loginCall, errCode = errCode)
            throw QqPtloginException(
                "qq-login", "QQLogin 未返回 QQ 账号登录态（loginType=$loginType）",
                upstreamCode = loginType,
            )
        }
        logResponse(
            "qq-login", loginReq, loginCall, errCode = "0",
            responseCookieNames = listOf("qm_keyst", "qqmusic_key"),
            note = "已换到登录态（musickey/musicid 脱敏）",
        )
        return QqCredential(
            musicid = musicId,
            musickey = musicKey,
            loginType = loginType,
            nickname = nick,
        )
    }

    private fun trustedQqUrl(raw: String, host: String, path: String): HttpUrl? = runCatching {
        val url = raw.toHttpUrl()
        if (url.scheme != "https" || url.host != host || url.port != 443 ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.encodedPath != path || url.fragment != null
        ) null else url
    }.getOrNull()
}
