package com.xiaota.core.source

import com.aurora06.source.FailureReason
import com.aurora06.source.QqDiagEvent
import com.aurora06.source.QqPtloginException
import com.aurora06.source.QqQrPoll
import com.aurora06.source.QrLoginKey
import com.aurora06.source.QrLoginState
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.SourceKit
import kotlinx.coroutines.CancellationException

/** 登录方式：全部走扫码，不提供任何 Cookie 手输入口。 */
enum class LoginMethod(val label: String) {
    /** 扫码登录：网易云 / 酷狗套件 QrLogin；QQ 为原生 ptlogin2 扫码（PNG 直显）+ WebView 兜底。 */
    QR("扫码登录"),

    /** 游客接口，无登录（酷我 / 咪咕 / 哔哩哔哩）。 */
    NONE("无需登录"),
}

data class CookieLoginOutcome(
    val ok: Boolean,
    val account: String = "",
    val error: String? = null,
)

/** 设置页账号区固定展示的三个可登录音源。 */
val LOGINABLE_SOURCES: List<Source> = listOf(Source.QQ, Source.NETEASE, Source.KUGOU)

/** 未登录态统一文案。 */
const val GUEST_TRIAL_LABEL = "游客 / 试听 30s"

/** Cookie 失效 / 登录态被风控拒绝的失败原因判定。 */
fun FailureReason.isSessionExpiredLike(): Boolean =
    this == FailureReason.LOGIN_REQUIRED || this == FailureReason.CRISIS_BLOCKED

/**
 * 登录执行层：
 *  - 网易云：套件 `createQrLogin / checkQrLogin`（eapi 扫码，确认后 Set-Cookie 由持久化 CookieJar 落盘）；
 *  - 酷狗：套件 `createQrLogin / checkQrLogin`（状态 4 时自动 saveSession 落盘）；
 *  - QQ：原生 ptlogin2 扫码（ptqrshow 返回 PNG 直显 + 2 秒轮询 + check_sig/authorize/QQLogin 换票），
 *        成功后把 musickey/musicid 作为 qm_keyst/qqmusic_key 写入本机会话；
 *        UI 不提供任何 Cookie 粘贴入口，WebView 兜底捕获的 cookie 也只走内部 `loginWithCookie` 落盘。
 * 会话只保存到 `PrefSourceSessionStore`（同步 commit），冷启由各音源从 store 恢复；只有主动 logout 才清理。
 */
class SourceAuthManager(private val kit: SourceKit) {

    fun loginMethod(source: Source): LoginMethod = loginMethodOf(source)

    suspend fun createQrLogin(source: Source): QrLoginKey = when (source) {
        Source.NETEASE -> kit.netease.createQrLogin()
        Source.KUGOU -> kit.kugou.createQrLogin()
        Source.QQ -> createQqQr()
        else -> throw SourceException(FailureReason.NO_STREAM, "${source.label}为游客接口，无需登录")
    }

    suspend fun checkQrLogin(source: Source, key: String): QrLoginState = when (source) {
        Source.NETEASE -> kit.netease.checkQrLogin(key)
        Source.KUGOU -> kit.kugou.checkQrLogin(key)
        Source.QQ -> checkQqQr(key)
        else -> QrLoginState.Failed("${source.label}为游客接口，无需登录")
    }

    /** QQ 原生扫码诊断：状态码、errcode、域名、时间、脱敏后的关键 Cookie 名。 */
    fun qqDiagnostics(): List<QqDiagEvent> = kit.qqPtlogin.diagnostics()

    private suspend fun createQqQr(): QrLoginKey = try {
        val ticket = kit.qqPtlogin.createQr()
        QrLoginKey(
            key = ticket.qrsig,
            content = "",
            pngBytes = ticket.pngBytes,
            expiresInSeconds = ticket.expiresInSeconds,
        )
    } catch (e: QqPtloginException) {
        throw SourceException(e.failureReason(), e.userMessage, httpCode = e.httpStatus, detail = e.step, cause = e)
    }

    private suspend fun checkQqQr(qrsig: String): QrLoginState = try {
        when (val polled = kit.qqPtlogin.poll(qrsig)) {
            QqQrPoll.Waiting -> QrLoginState.Waiting
            QqQrPoll.Scanned -> QrLoginState.Scanned
            QqQrPoll.Expired -> QrLoginState.Expired
            is QqQrPoll.Confirmed -> finishQqExchange(polled.checkSigUrl)
        }
    } catch (e: QqPtloginException) {
        QrLoginState.Failed(e.userMessage)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        QrLoginState.Failed("QQ 扫码登录失败：${e.message?.take(80) ?: e.javaClass.simpleName}")
    }

    private suspend fun finishQqExchange(checkSigUrl: String): QrLoginState = try {
        val cred = kit.qqPtlogin.exchange(checkSigUrl)
        val outcome = loginWithCookie(Source.QQ, cred.cookieHeader)
        if (!outcome.ok) {
            QrLoginState.Failed("QQ 登录态保存失败：${outcome.error ?: "未知原因"}")
        } else {
            val nick = cred.nickname?.takeIf { it.isNotBlank() } ?: outcome.account
            QrLoginState.Success(nickname = nick, userId = cred.musicid)
        }
    } catch (e: QqPtloginException) {
        QrLoginState.Failed(e.userMessage)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        QrLoginState.Failed("QQ 登录态换取失败：${e.message?.take(80) ?: e.javaClass.simpleName}")
    }

    /**
     * 内部登录态存储入口（不暴露任何手输 UI）：
     *  - QQ：扫码换票或 WebView 兜底捕获的 cookie 串，必须含 uin/qqmusic_uin/musicid 与 qm_keyst/qqmusic_key；
     *  - 网易云：保留内部会话写入能力（必须含 MUSIC_U / MUSIC_A）；
     *  - 酷狗：套件只有 uid/token 会话（扫码写入），拒绝；
     *  - 酷我 / 咪咕 / 哔哩哔哩：游客接口，无需登录。
     */
    fun loginWithCookie(source: Source, raw: String): CookieLoginOutcome {
        val payload = raw.replace("\uFEFF", "").trim()
        if (payload.isEmpty()) return CookieLoginOutcome(false, error = "Cookie 内容为空")
        return when (source) {
            Source.QQ -> {
                val ok = kit.qq.loginWithCookie(payload)
                if (!ok) {
                    CookieLoginOutcome(
                        false,
                        error = kit.qq.lastError.ifBlank { "Cookie 缺少 uin / qm_keyst，导入失败" },
                    )
                } else {
                    val profile = kit.qq.profile()
                    val account = profile?.let { p ->
                        val tail = p.userId.takeLast(4)
                        if (tail.isNotBlank()) "QQ $tail（uin …$tail）" else p.nickname
                    } ?: "QQ 用户"
                    CookieLoginOutcome(true, account)
                }
            }

            Source.NETEASE -> {
                val hasToken = NETEASE_TOKEN_REGEX.containsMatchIn(payload)
                if (!hasToken) {
                    return CookieLoginOutcome(false, error = "Cookie 里没找到 MUSIC_U / MUSIC_A")
                }
                kit.netease.loginWithCookie(payload)
                if (!kit.netease.isLoggedIn) {
                    return CookieLoginOutcome(false, error = "网易云 Cookie 未生效（MUSIC_U 为空或格式不对）")
                }
                CookieLoginOutcome(true, "网易云 Cookie 已保存")
            }

            Source.KUGOU -> CookieLoginOutcome(false, error = "酷狗请使用扫码登录（套件不支持 Cookie 导入）")
            else -> CookieLoginOutcome(false, error = "${source.label}为游客接口，无需登录")
        }
    }

    fun logout(source: Source) {
        when (source) {
            Source.NETEASE -> kit.netease.logout()
            Source.QQ -> kit.qq.logout()
            Source.KUGOU -> kit.kugou.logout()
            Source.KUWO -> kit.kuwo.logout()
            Source.MIGU -> kit.migu.logout()
            Source.BILIBILI -> kit.bilibili.logout()
            Source.TAIHE -> kit.taihe.logout()
            Source.LOCAL -> Unit
        }
    }

    fun logoutAll() {
        Source.values().forEach { logout(it) }
    }

    private companion object {
        val NETEASE_TOKEN_REGEX = Regex("""(?:^|[;\s])MUSIC_[UA]=([^;\s]+)""")
    }
}

fun loginMethodOf(source: Source): LoginMethod = when (source) {
    Source.NETEASE, Source.KUGOU, Source.QQ -> LoginMethod.QR
    else -> LoginMethod.NONE
}

/** 真实凭据导入实现：替换原先的 StubSourceCredentialImporter，写入各语音源既有会话存储。 */
class RealSourceCredentialImporter(private val auth: SourceAuthManager) : SourceCredentialImporter {
    override fun import(request: SourceImportRequest): SourceImportResult {
        if (request.payload.isBlank()) {
            return SourceImportResult.Failed("EMPTY_PAYLOAD", "导入内容为空")
        }
        val r = auth.loginWithCookie(request.source, request.payload)
        return if (r.ok) {
            SourceImportResult.Accepted(r.account)
        } else {
            SourceImportResult.Failed("COOKIE_INVALID", r.error ?: "Cookie 无效")
        }
    }
}
