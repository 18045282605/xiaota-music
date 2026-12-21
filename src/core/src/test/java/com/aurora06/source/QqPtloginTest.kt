package com.aurora06.source

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QqPtloginTest {

    @Test
    fun hash33MatchesQqLoginJs() {
        // 期望值由 Node.js 执行 QQ 登录页同款 hash33（Int32 溢出 + & 0x7fffffff）得出
        assertEquals(1924730676, QqPtlogin.hash33("fake-qrsig-value_01", 0))
        assertEquals(1941394343, QqPtlogin.hash33(QQ_FAKE_QRSIG, 0))
        assertEquals(608739077, QqPtlogin.hash33(QQ_FAKE_PSKEY, 5381))
        assertEquals(74200821, QqPtlogin.hash33("fake-pskey", 5381))
        assertEquals(1768482556, QqPtlogin.hash33("abc123", 0))
        assertEquals(5381, QqPtlogin.hash33("", 5381))
        assertEquals(0, QqPtlogin.hash33("", 0))
    }

    @Test
    fun parsePtuiCbHandlesStatesAndRejectsGarbage() {
        val waiting = QqPtlogin.parsePtuiCb("ptuiCB('66','0','','0','二维码未失效。', '')")
        assertNotNull(waiting)
        assertEquals(listOf("66", "0", "", "0", "二维码未失效。", ""), waiting)

        val confirmed = QqPtlogin.parsePtuiCb(
            "ptuiCB('0','0','$QQ_FAKE_CHECK_SIG','0','登录成功！', 'nick')",
        )
        assertNotNull(confirmed)
        assertEquals("0", confirmed[0])
        assertEquals(QQ_FAKE_CHECK_SIG, confirmed[2])

        val escaped = QqPtlogin.parsePtuiCb("ptuiCB('65','0','','0','it\\'s expired', '')")
        assertNotNull(escaped)
        assertEquals("it's expired", escaped[4])

        assertNull(QqPtlogin.parsePtuiCb("ok"))
        assertNull(QqPtlogin.parsePtuiCb("ptuiCB('abc','0','','0','x','')"))
        assertNull(QqPtlogin.parsePtuiCb("ptuiCB('66','0','','0'"))
        assertNull(QqPtlogin.parsePtuiCb("<html>403</html>"))
    }

    @Test
    fun createQrBuildsReferenceRequestAndValidatesPng() = runBlocking {
        val transport = QqHappyPathTransport()
        val client = QqPtloginClient(transport)
        val ticket = client.createQr()

        assertEquals(QQ_FAKE_QRSIG, ticket.qrsig)
        assertContentEquals(qqFakePng(), ticket.pngBytes)
        assertEquals(QqPtlogin.QR_TTL_SECONDS, ticket.expiresInSeconds)
        assertTrue(ticket.issuedAtMs > 0)

        assertEquals(1, transport.requests.size)
        val req = transport.requests[0]
        assertEquals("GET", req.method)
        val url = req.url.toHttpUrl()
        assertEquals("https", url.scheme)
        assertEquals("xui.ptlogin2.qq.com", url.host)
        assertEquals("/ssl/ptqrshow", url.encodedPath)
        assertEquals("716027609", url.queryParameter("appid"))
        assertEquals("2", url.queryParameter("e"))
        assertEquals("M", url.queryParameter("l"))
        assertEquals("3", url.queryParameter("s"))
        assertEquals("72", url.queryParameter("d"))
        assertEquals("4", url.queryParameter("v"))
        assertEquals("383", url.queryParameter("daid"))
        assertEquals("100497308", url.queryParameter("pt_3rd_aid"))
        assertEquals("https://graph.qq.com/oauth2.0/login_jump", url.queryParameter("u1"))
        assertTrue(!url.queryParameter("t").isNullOrBlank())
        assertTrue(req.headers["User-Agent"].orEmpty().contains("Chrome/"))
        assertEquals("https://xui.ptlogin2.qq.com/", req.headers["Referer"])
        assertNull(req.headers["Cookie"])

        val diag = client.diagnostics()
        assertEquals(1, diag.size)
        assertEquals("qr-show", diag[0].step)
        assertEquals("xui.ptlogin2.qq.com", diag[0].host)
        assertEquals(200, diag[0].httpStatus)
        assertTrue("qrsig" in diag[0].cookieNames)
        val line = diag[0].line()
        assertTrue(line.contains("qrsig=***"))
        assertFalse(line.contains(QQ_FAKE_QRSIG), "诊断不能记录 Cookie 明文")
    }

    @Test
    fun createQrRejects403WrongDomainAndNonPng() {
        val forbidden = QqPtloginClient(QqQueueTransport { _, _ -> qqResp(403, "") })
        val e403 = assertFailsWith<QqPtloginException> { forbidden.createQrBlocking() }
        assertEquals(403, e403.httpStatus)
        assertTrue(e403.userMessage.contains("403"))
        assertTrue(e403.userMessage.contains("网页扫码"))
        assertEquals(FailureReason.REGION_BLOCKED, e403.failureReason())
        assertEquals(403, forbidden.diagnostics().last().httpStatus)

        val wrongDomain = QqPtloginClient(
            QqQueueTransport { _, _ ->
                qqResp(
                    200, bodyBytes = qqFakePng(), contentType = "image/png",
                    setCookies = listOf("qrsig=$QQ_FAKE_QRSIG; Path=/; Domain=y.qq.com; Secure"),
                )
            },
        )
        val eCookie = assertFailsWith<QqPtloginException> { wrongDomain.createQrBlocking() }
        assertTrue(eCookie.message.orEmpty().contains("qrsig"))

        val notPng = QqPtloginClient(
            QqQueueTransport { _, _ ->
                qqResp(
                    200, body = "<html>not png</html>",
                    setCookies = listOf("qrsig=$QQ_FAKE_QRSIG; Path=/; Domain=ptlogin2.qq.com; Secure"),
                )
            },
        )
        val ePng = assertFailsWith<QqPtloginException> { notPng.createQrBlocking() }
        assertTrue(ePng.message.orEmpty().contains("PNG"))
    }

    @Test
    fun pollSendsQrsigCookieAndParsesAllPtuiCbStates() {
        val bodies = listOf(
            "ptuiCB('66','0','','0','二维码未失效。', '')",
            "ptuiCB('67','0','','0','已扫码，请在手机上确认登录。', '')",
            "ptuiCB('65','0','','0','二维码已失效。', '')",
            "ptuiCB('0','0','$QQ_FAKE_CHECK_SIG','0','登录成功！', '测试昵称')",
        )
        val transport = QqQueueTransport { _, i -> qqResp(200, bodies[i]) }
        val client = QqPtloginClient(transport)

        assertEquals(QqQrPoll.Waiting, client.pollBlocking(QQ_FAKE_QRSIG))
        assertEquals(QqQrPoll.Scanned, client.pollBlocking(QQ_FAKE_QRSIG))
        assertEquals(QqQrPoll.Expired, client.pollBlocking(QQ_FAKE_QRSIG))
        val confirmed = client.pollBlocking(QQ_FAKE_QRSIG)
        assertTrue(confirmed is QqQrPoll.Confirmed)
        assertEquals(QQ_FAKE_CHECK_SIG, confirmed.checkSigUrl)

        val req = transport.requests[0]
        val url = req.url.toHttpUrl()
        assertEquals("xui.ptlogin2.qq.com", url.host)
        assertEquals("/ssl/ptqrlogin", url.encodedPath)
        assertEquals("https://graph.qq.com/oauth2.0/login_jump", url.queryParameter("u1"))
        assertEquals("1", url.queryParameter("from_ui"))
        assertEquals("716027609", url.queryParameter("aid"))
        assertEquals("383", url.queryParameter("daid"))
        assertEquals("100497308", url.queryParameter("pt_3rd_aid"))
        assertEquals(QqPtlogin.hash33(QQ_FAKE_QRSIG, 0).toString(), url.queryParameter("ptqrtoken"))
        assertEquals("qrsig=$QQ_FAKE_QRSIG", req.headers["Cookie"])
        assertTrue(req.headers["User-Agent"].orEmpty().contains("Chrome/"))
        assertEquals("https://xui.ptlogin2.qq.com/", req.headers["Referer"])

        val diag = client.diagnostics()
        assertEquals(4, diag.size)
        assertEquals("66", diag[0].errCode)
        assertEquals("67", diag[1].errCode)
        assertEquals("65", diag[2].errCode)
        assertEquals("0", diag[3].errCode)
        assertTrue("qrsig" in diag[0].cookieNames)
        assertFalse(diag.joinToString("\n") { it.line() }.contains(QQ_FAKE_QRSIG))
        assertTrue(diag[0].line().contains("xui.ptlogin2.qq.com/ssl/ptqrlogin"))
    }

    @Test
    fun pollHandles403MalformedAndUntrustedCheckSig() {
        val forbidden = QqPtloginClient(QqQueueTransport { _, _ -> qqResp(403, "") })
        val e403 = assertFailsWith<QqPtloginException> { forbidden.pollBlocking(QQ_FAKE_QRSIG) }
        assertTrue(e403.userMessage.contains("403"))
        assertEquals(FailureReason.REGION_BLOCKED, e403.failureReason())

        val malformed = QqPtloginClient(QqQueueTransport { _, _ -> qqResp(200, "login failed") })
        val eMal = assertFailsWith<QqPtloginException> { malformed.pollBlocking(QQ_FAKE_QRSIG) }
        assertTrue(eMal.message.orEmpty().contains("ptuiCB"))

        val evil = QqPtloginClient(
            QqQueueTransport { _, _ ->
                qqResp(200, "ptuiCB('0','0','https://evil.example/check_sig?x=1','0','ok','nick')")
            },
        )
        val eEvil = assertFailsWith<QqPtloginException> { evil.pollBlocking(QQ_FAKE_QRSIG) }
        assertTrue(eEvil.message.orEmpty().contains("不可信"))

        val badKey = QqPtloginClient(QqQueueTransport { _, _ -> qqResp(200, "") })
        assertFailsWith<QqPtloginException> { badKey.pollBlocking("bad key; drop") }
    }

    @Test
    fun exchangeFollowsCheckSigLoginJumpAuthorizeQqLogin() {
        val transport = QqHappyPathTransport()
        val client = QqPtloginClient(transport, state = { "1".repeat(32) })
        val cred = client.exchangeBlocking(QQ_FAKE_CHECK_SIG)

        assertEquals(QQ_FAKE_MUSIC_ID, cred.musicid)
        assertEquals(QQ_FAKE_MUSIC_KEY, cred.musickey)
        assertEquals(2, cred.loginType)
        assertEquals("测试昵称", cred.nickname)
        assertEquals(
            "uin=$QQ_FAKE_MUSIC_ID; qqmusic_uin=$QQ_FAKE_MUSIC_ID; qm_keyst=$QQ_FAKE_MUSIC_KEY; qqmusic_key=$QQ_FAKE_MUSIC_KEY",
            cred.cookieHeader,
        )

        assertEquals(4, transport.requests.size)
        val sigReq = transport.requests[0]
        val jumpReq = transport.requests[1]
        val authReq = transport.requests[2]
        val loginReq = transport.requests[3]

        // 1) check_sig
        assertEquals("GET", sigReq.method)
        assertEquals(QQ_FAKE_CHECK_SIG, sigReq.url)
        assertNull(sigReq.headers["Cookie"])
        assertTrue(sigReq.headers["User-Agent"].orEmpty().contains("Chrome/"))

        // 2) login_jump
        assertEquals("GET", jumpReq.method)
        assertEquals("https://graph.qq.com/oauth2.0/login_jump", jumpReq.url)
        assertNull(jumpReq.headers["Cookie"])

        // 3) authorize
        assertEquals("POST", authReq.method)
        assertEquals("https://graph.qq.com/oauth2.0/authorize", authReq.url)
        assertEquals("application/x-www-form-urlencoded", authReq.contentType)
        val authCookie = authReq.headers["Cookie"].orEmpty()
        assertTrue(authCookie.contains("p_uin=o0010001"))
        assertTrue(authCookie.contains("p_skey=$QQ_FAKE_PSKEY"))
        assertTrue(authCookie.contains("pt_oauth_token=$QQ_FAKE_OAUTH_TOKEN"))
        val form = authReq.body.orEmpty().split('&').associate { seg ->
            val i = seg.indexOf('=')
            if (i < 0) seg to "" else seg.substring(0, i) to URLDecoder.decode(seg.substring(i + 1), "UTF-8")
        }
        assertEquals("code", form["response_type"])
        assertEquals("100497308", form["client_id"])
        assertEquals("get_user_info,get_app_friends", form["scope"])
        assertEquals("1".repeat(32), form["state"])
        assertEquals("1", form["from_ptlogin"])
        assertEquals("1", form["src"])
        assertEquals("1", form["update_auth"])
        assertEquals("1010_1030", form["openapi"])
        assertEquals(QqPtlogin.hash33(QQ_FAKE_PSKEY, 5381).toString(), form["g_tk"])
        assertNotNull(form["auth_time"])
        assertNotNull(form["ui"])
        assertTrue(form.containsKey("switch"))
        val redirect = form["redirect_uri"]!!.toHttpUrl()
        assertEquals("https", redirect.scheme)
        assertEquals("y.qq.com", redirect.host)
        assertEquals("/portal/wx_redirect.html", redirect.encodedPath)
        assertEquals("1", redirect.queryParameter("login_type"))
        assertEquals("https://y.qq.com/", redirect.queryParameter("surl"))

        // 4) QQLogin
        assertEquals("POST", loginReq.method)
        assertEquals("https://u.y.qq.com/cgi-bin/musicu.fcg", loginReq.url)
        assertEquals("application/x-www-form-urlencoded", loginReq.contentType)
        assertNull(loginReq.headers["Cookie"])
        val json = Json.parseToJsonElement(loginReq.body.orEmpty()).jsonObject
        val comm = json["comm"]!!.jsonObject
        assertEquals(5381, comm["g_tk"]!!.jsonPrimitive.int)
        assertEquals("yqq", comm["platform"]!!.jsonPrimitive.content)
        assertEquals(24, comm["ct"]!!.jsonPrimitive.int)
        assertEquals(0, comm["cv"]!!.jsonPrimitive.int)
        val reqObj = json["req"]!!.jsonObject
        assertEquals("QQConnectLogin.LoginServer", reqObj["module"]!!.jsonPrimitive.content)
        assertEquals("QQLogin", reqObj["method"]!!.jsonPrimitive.content)
        assertEquals(QQ_FAKE_AUTH_CODE, reqObj["param"]!!.jsonObject["code"]!!.jsonPrimitive.content)

        // 诊断：状态码 / 域名 / 时间 / 脱敏 Cookie 名；不落明文密钥
        val diag = client.diagnostics()
        assertEquals(listOf("check-sig", "login-jump", "authorize", "qq-login"), diag.map { it.step })
        assertEquals(302, diag[0].httpStatus)
        assertEquals("ssl.ptlogin2.graph.qq.com", diag[0].host)
        assertEquals(200, diag[1].httpStatus)
        assertEquals("graph.qq.com", diag[1].host)
        assertEquals(302, diag[2].httpStatus)
        assertTrue(diag[0].cookieNames.containsAll(listOf("p_uin", "p_skey", "pt_oauth_token")))
        assertTrue(diag[2].cookieNames.containsAll(listOf("p_uin", "p_skey", "pt_oauth_token")))
        assertTrue(diag[3].cookieNames.containsAll(listOf("qm_keyst", "qqmusic_key")))
        val allLines = diag.joinToString("\n") { it.line() }
        assertTrue(allLines.contains("p_skey=***"))
        assertTrue(allLines.contains("qm_keyst=***"))
        assertFalse(allLines.contains(QQ_FAKE_PSKEY))
        assertFalse(allLines.contains(QQ_FAKE_OAUTH_TOKEN))
        assertFalse(allLines.contains(QQ_FAKE_MUSIC_KEY))
        assertFalse(allLines.contains(QQ_FAKE_AUTH_CODE))
    }

    @Test
    fun exchangeRejectsStateMismatchHttpErrorsAndBadPayloads() {
        fun clientWith(handler: (PtloginRequest, Int) -> PtloginResponse, state: String = "1".repeat(32)) =
            QqPtloginClient(QqQueueTransport(handler), state = { state })

        val goodCheckSig = qqResp(
            302, location = "https://graph.qq.com/oauth2.0/login_jump",
            setCookies = listOf(
                "p_uin=o0010001; Domain=graph.qq.com; Path=/",
                "p_skey=$QQ_FAKE_PSKEY; Domain=graph.qq.com; Path=/",
                "pt_oauth_token=$QQ_FAKE_OAUTH_TOKEN; Domain=graph.qq.com; Path=/",
            ),
        )

        // state 不一致
        val mismatch = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            when {
                u.host == "ssl.ptlogin2.graph.qq.com" -> goodCheckSig
                u.encodedPath == "/oauth2.0/login_jump" -> qqResp(200, "ok")
                u.encodedPath == "/oauth2.0/authorize" ->
                    qqResp(302, location = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=$QQ_FAKE_AUTH_CODE&state=${"2".repeat(32)}")
                else -> qqResp(404)
            }
        })
        val eState = assertFailsWith<QqPtloginException> { mismatch.exchangeBlocking(QQ_FAKE_CHECK_SIG) }
        assertTrue(eState.message.orEmpty().contains("state"))

        // check_sig 未下发 p_skey
        val missingPSkey = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            if (u.host == "ssl.ptlogin2.graph.qq.com") {
                qqResp(
                    302, location = "https://graph.qq.com/oauth2.0/login_jump",
                    setCookies = listOf(
                        "p_uin=o0010001; Domain=graph.qq.com; Path=/",
                        "pt_oauth_token=$QQ_FAKE_OAUTH_TOKEN; Domain=graph.qq.com; Path=/",
                    ),
                )
            } else {
                qqResp(404)
            }
        })
        val ePskey = assertFailsWith<QqPtloginException> { missingPSkey.exchangeBlocking(QQ_FAKE_CHECK_SIG) }
        assertTrue(ePskey.message.orEmpty().contains("p_skey"))

        // check_sig 跳转到非 graph.qq.com
        val badJump = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            if (u.host == "ssl.ptlogin2.graph.qq.com") {
                qqResp(
                    302, location = "https://evil.example/oauth2.0/login_jump",
                    setCookies = goodCheckSig.headerValues("set-cookie"),
                )
            } else {
                qqResp(404)
            }
        })
        assertFailsWith<QqPtloginException> { badJump.exchangeBlocking(QQ_FAKE_CHECK_SIG) }

        // authorize 非 302
        val authFail = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            when {
                u.host == "ssl.ptlogin2.graph.qq.com" -> goodCheckSig
                u.encodedPath == "/oauth2.0/login_jump" -> qqResp(200, "ok")
                u.encodedPath == "/oauth2.0/authorize" -> qqResp(200, "login required")
                else -> qqResp(404)
            }
        })
        val eAuth = assertFailsWith<QqPtloginException> { authFail.exchangeBlocking(QQ_FAKE_CHECK_SIG) }
        assertEquals(200, eAuth.httpStatus)

        // QQLogin 业务错误
        val loginErr = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            when {
                u.host == "ssl.ptlogin2.graph.qq.com" -> goodCheckSig
                u.encodedPath == "/oauth2.0/login_jump" -> qqResp(200, "ok")
                u.encodedPath == "/oauth2.0/authorize" ->
                    qqResp(302, location = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=$QQ_FAKE_AUTH_CODE&state=${"1".repeat(32)}")
                u.host == "u.y.qq.com" -> qqResp(200, """{"code":0,"req":{"code":-1,"message":"code invalid"}}""")
                else -> qqResp(404)
            }
        })
        val eLogin = assertFailsWith<QqPtloginException> { loginErr.exchangeBlocking(QQ_FAKE_CHECK_SIG) }
        assertEquals(-1, eLogin.upstreamCode)
        assertTrue(eLogin.message.orEmpty().contains("code invalid"))

        // loginType 非 QQ（例如微信）
        val notQq = clientWith({ req, _ ->
            val u = req.url.toHttpUrl()
            when {
                u.host == "ssl.ptlogin2.graph.qq.com" -> goodCheckSig
                u.encodedPath == "/oauth2.0/login_jump" -> qqResp(200, "ok")
                u.encodedPath == "/oauth2.0/authorize" ->
                    qqResp(302, location = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=$QQ_FAKE_AUTH_CODE&state=${"1".repeat(32)}")
                u.host == "u.y.qq.com" ->
                    qqResp(200, """{"code":0,"req":{"code":0,"data":{"loginType":1,"musicid":10001,"musickey":"k"}}}""")
                else -> qqResp(404)
            }
        })
        val eType = assertFailsWith<QqPtloginException> { notQq.exchangeBlocking(QQ_FAKE_CHECK_SIG) }
        assertTrue(eType.message.orEmpty().contains("loginType"))

        // 不可信 check_sig 输入直接拒绝，不发请求
        val noRequests = QqQueueTransport { _, _ -> qqResp(500, "") }
        val guard = QqPtloginClient(noRequests)
        assertFailsWith<QqPtloginException> { guard.exchangeBlocking("http://ssl.ptlogin2.graph.qq.com/check_sig") }
        assertTrue(noRequests.requests.isEmpty())
    }

    @Test
    fun okHttpTransportTreatsEmptyGzip302AsEmptyBodyAndSendsIdentityEncoding() {
        // 本地 HTTP 桩：真实返回 302 + Content-Length: 0 + Content-Encoding: gzip（复现 authorize 网关响应）
        val location = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=${QQ_FAKE_AUTH_CODE}&state=${"b".repeat(32)}"
        val capturedEncoding = AtomicReference<String?>()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            server.accept().use { socket ->
                socket.soTimeout = 5000
                val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Accept-Encoding:", ignoreCase = true)) {
                        capturedEncoding.set(line.substringAfter(':').trim())
                    }
                }
                val response = buildString {
                    append("HTTP/1.1 302 Moved Temporarily\r\n")
                    append("Content-Type: text/html\r\n")
                    append("Content-Length: 0\r\n")
                    append("Content-Encoding: gzip\r\n")
                    append("Location: $location\r\n")
                    append("Connection: close\r\n")
                    append("\r\n")
                }
                socket.getOutputStream().apply {
                    write(response.toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            val transport = OkHttpPtloginTransport(
                OkHttpClient.Builder()
                    .proxy(Proxy.NO_PROXY)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .writeTimeout(5, TimeUnit.SECONDS)
                    .build(),
            )
            val request = PtloginRequest(
                method = "POST",
                url = "http://127.0.0.1:${server.localPort}/oauth2.0/authorize",
                headers = mapOf(
                    "User-Agent" to QqPtlogin.UA,
                    "Content-Type" to "application/x-www-form-urlencoded",
                ),
                body = "response_type=code&client_id=100497308",
                contentType = "application/x-www-form-urlencoded",
            )
            val response = transport.execute(request)

            // 不抛 EOFException，状态码/响应头保留，body 为空
            assertEquals(302, response.status)
            assertEquals(location, response.header("location"))
            assertEquals("text/html", response.header("content-type"))
            assertEquals(0, response.body.size)
            // ptlogin 请求统一带 Accept-Encoding: identity，避免 OkHttp 自动 gzip 解包
            assertEquals("identity", capturedEncoding.get())
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun transportEofIsInvalidResponseWithFullExceptionClassInMessageAndDiagnostics() {
        val client = QqPtloginClient(QqQueueTransport { _, _ -> throw java.io.EOFException() })
        val error = assertFailsWith<QqPtloginException> { client.createQrBlocking() }

        assertEquals("qr-show", error.step)
        assertEquals(FailureReason.INVALID_RESPONSE, error.failureReason())
        assertNull(error.httpStatus)
        assertTrue(error.message.contains("响应异常"), "非业务异常不应标成网络失败：${error.message}")
        assertTrue(error.message.contains("java.io.EOFException"), "错误文案应保留完整异常类名：${error.message}")
        assertFalse(error.failureReason() == FailureReason.NETWORK)

        val diag = client.diagnostics().single()
        assertNull(diag.httpStatus)
        assertTrue(diag.note.contains("java.io.EOFException"), "诊断应保留完整异常类名：${diag.note}")
    }

    @Test
    fun webLoginUrlBuildsOfficialXloginForWebViewFallback() {
        val url = QqPtlogin.webLoginUrl().toHttpUrl()
        assertEquals("https", url.scheme)
        assertEquals("xui.ptlogin2.qq.com", url.host)
        assertEquals("/cgi-bin/xlogin", url.encodedPath)
        assertEquals("716027609", url.queryParameter("appid"))
        assertEquals("383", url.queryParameter("daid"))
        assertEquals("100497308", url.queryParameter("pt_3rd_aid"))
        assertEquals("33", url.queryParameter("style"))
        assertEquals("self", url.queryParameter("target"))
        val sUrl = url.queryParameter("s_url").orEmpty().toHttpUrl()
        assertEquals("y.qq.com", sUrl.host)
        assertEquals("/portal/wx_redirect.html", sUrl.encodedPath)
        assertEquals("1", sUrl.queryParameter("login_type"))
        assertEquals("https://y.qq.com/", sUrl.queryParameter("surl"))
        assertTrue(url.queryParameter("pt_feedback_link").orEmpty().startsWith("https://support.qq.com"))
    }
}
