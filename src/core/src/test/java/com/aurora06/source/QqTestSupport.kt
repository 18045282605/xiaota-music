package com.aurora06.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URLDecoder

internal const val QQ_FAKE_QRSIG = "fakeQrsigValue0123456789"
internal const val QQ_FAKE_CHECK_SIG =
    "https://ssl.ptlogin2.graph.qq.com/check_sig?pttype=1&uin=10001&service=pt_to_oauth4&sigin=abc&sig=def"
internal const val QQ_FAKE_AUTH_CODE = "0123456789abcdef0123456789abcdef"
internal const val QQ_FAKE_PSKEY = "fakePskeyValue"
internal const val QQ_FAKE_OAUTH_TOKEN = "fakeOauthToken"
internal const val QQ_FAKE_MUSIC_KEY = "fakeMusickeyValue"
internal const val QQ_FAKE_MUSIC_ID = "10001"

/** 构造一个满足 IHDR 校验的最小 PNG（111x111，1-bit）。 */
internal fun qqFakePng(): ByteArray {
    val bytes = ByteArray(48)
    val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    sig.copyInto(bytes, 0)
    // IHDR length = 13
    bytes[11] = 13
    bytes[12] = 'I'.code.toByte()
    bytes[13] = 'H'.code.toByte()
    bytes[14] = 'D'.code.toByte()
    bytes[15] = 'R'.code.toByte()
    // width = 111, height = 111
    bytes[19] = 111
    bytes[23] = 111
    bytes[24] = 1
    bytes[25] = 0
    return bytes
}

internal fun qqResp(
    status: Int,
    body: String = "",
    setCookies: List<String> = emptyList(),
    location: String? = null,
    bodyBytes: ByteArray? = null,
    contentType: String = "text/plain; charset=utf-8",
): PtloginResponse {
    val headers = LinkedHashMap<String, MutableList<String>>()
    headers["content-type"] = mutableListOf(contentType)
    if (setCookies.isNotEmpty()) headers["set-cookie"] = setCookies.toMutableList()
    if (location != null) headers["location"] = mutableListOf(location)
    return PtloginResponse(status = status, headers = headers, body = bodyBytes ?: body.toByteArray())
}

internal class QqQueueTransport(
    private val handler: (PtloginRequest, Int) -> PtloginResponse,
) : PtloginTransport {
    val requests = ArrayList<PtloginRequest>()
    override fun execute(request: PtloginRequest): PtloginResponse {
        requests.add(request)
        return handler(request, requests.size - 1)
    }
}

/**
 * 覆盖 QQ 扫码全链路的假网关：ptqrshow → ptqrlogin(66.../0) → check_sig → login_jump → authorize → QQLogin。
 * 仅用于单测，不联网。
 */
internal class QqHappyPathTransport(
    var waitingPolls: Int = 1,
    var pSkey: String = QQ_FAKE_PSKEY,
) : PtloginTransport {
    val requests = ArrayList<PtloginRequest>()
    var pollCount = 0
    var lastState: String = ""
    var lastCode: String = QQ_FAKE_AUTH_CODE

    override fun execute(request: PtloginRequest): PtloginResponse {
        requests.add(request)
        val url = request.url.toHttpUrl()
        return when {
            url.host == "xui.ptlogin2.qq.com" && url.encodedPath == "/ssl/ptqrshow" ->
                qqResp(
                    200,
                    bodyBytes = qqFakePng(),
                    contentType = "image/png",
                    setCookies = listOf("qrsig=$QQ_FAKE_QRSIG; Path=/; Domain=ptlogin2.qq.com; Secure; HttpOnly"),
                )

            url.host == "xui.ptlogin2.qq.com" && url.encodedPath == "/ssl/ptqrlogin" -> {
                pollCount++
                if (pollCount <= waitingPolls) {
                    qqResp(200, "ptuiCB('66','0','','0','二维码未失效。', '')")
                } else {
                    qqResp(200, "ptuiCB('0','0','$QQ_FAKE_CHECK_SIG','0','登录成功！', '测试昵称')")
                }
            }

            url.host == "ssl.ptlogin2.graph.qq.com" && url.encodedPath == "/check_sig" ->
                qqResp(
                    302,
                    location = "https://graph.qq.com/oauth2.0/login_jump",
                    setCookies = listOf(
                        "p_uin=o0010001; Domain=graph.qq.com; Path=/",
                        "p_skey=$pSkey; Domain=graph.qq.com; Path=/",
                        "pt_oauth_token=$QQ_FAKE_OAUTH_TOKEN; Domain=graph.qq.com; Path=/",
                    ),
                )

            url.host == "graph.qq.com" && url.encodedPath == "/oauth2.0/login_jump" -> qqResp(200, "ok")

            url.host == "graph.qq.com" && url.encodedPath == "/oauth2.0/authorize" -> {
                val form = (request.body ?: "").split('&').associate { seg ->
                    val i = seg.indexOf('=')
                    if (i < 0) seg to "" else seg.substring(0, i) to URLDecoder.decode(seg.substring(i + 1), "UTF-8")
                }
                lastState = form["state"].orEmpty()
                lastCode = QQ_FAKE_AUTH_CODE
                qqResp(
                    302,
                    location = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=$lastCode&state=$lastState",
                )
            }

            url.host == "u.y.qq.com" && url.encodedPath == "/cgi-bin/musicu.fcg" -> {
                val payload = runCatching { Json.parseToJsonElement(request.body.orEmpty()).jsonObject }.getOrNull()
                val code = payload?.get("req")?.jsonObject?.get("param")?.jsonObject?.get("code")?.jsonPrimitive?.content
                if (code == lastCode) {
                    qqResp(
                        200,
                        """{"code":0,"req":{"code":0,"data":{"loginType":2,"musicid":10001,"str_musicid":"$QQ_FAKE_MUSIC_ID","musickey":"$QQ_FAKE_MUSIC_KEY","nick":"测试昵称","keyExpiresIn":259200}}}""",
                    )
                } else {
                    qqResp(200, """{"code":0,"req":{"code":-1,"message":"code invalid"}}""")
                }
            }

            else -> qqResp(404, "unexpected ${request.method} ${url.host}${url.encodedPath}")
        }
    }
}
