package com.xiaota.core.source

import com.aurora06.source.FailureReason
import com.aurora06.source.QrLoginKey
import com.aurora06.source.QrLoginState
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.SourceKit

/** 登录方式：严格按套件实际支持的能力标注，不做假入口。 */
enum class LoginMethod(val label: String) {
    /** 扫码登录：套件已实现 createQrLogin + checkQrLogin（网易云、酷狗）。 */
    QR("扫码登录"),

    /** Cookie 导入：套件只提供 loginWithCookie（QQ；网易云也支持作为备用）。 */
    COOKIE("Cookie 导入"),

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
 * 登录执行层：复用 QsMusic 套件已有登录实现，不新造协议：
 *  - 网易云：套件 `createQrLogin / checkQrLogin`（eapi 扫码，确认后 Set-Cookie 由持久化 CookieJar 落盘）；
 *  - 酷狗：套件 `createQrLogin / checkQrLogin`（状态 4 时自动 saveSession 落盘）；
 *  - QQ：套件没有 QR 登录实现（只有 `loginWithCookie`），因此只接真实 Cookie 导入 + 校验落盘，
 *         不伪造 QQ 二维码入口。
 */
class SourceAuthManager(private val kit: SourceKit) {

    fun loginMethod(source: Source): LoginMethod = loginMethodOf(source)

    suspend fun createQrLogin(source: Source): QrLoginKey = when (source) {
        Source.NETEASE -> kit.netease.createQrLogin()
        Source.KUGOU -> kit.kugou.createQrLogin()
        Source.QQ -> throw SourceException(
            FailureReason.NO_STREAM,
            "QQ 音乐套件未提供扫码登录实现，请使用 Cookie 导入",
        )
        else -> throw SourceException(FailureReason.NO_STREAM, "${source.label}为游客接口，无需登录")
    }

    suspend fun checkQrLogin(source: Source, key: String): QrLoginState = when (source) {
        Source.NETEASE -> kit.netease.checkQrLogin(key)
        Source.KUGOU -> kit.kugou.checkQrLogin(key)
        Source.QQ -> QrLoginState.Failed("QQ 音乐套件未提供扫码登录，请使用 Cookie 导入")
        else -> QrLoginState.Failed("${source.label}为游客接口，无需登录")
    }

    /**
     * 真实 Cookie 导入并落盘（SharedPreferences 由 PrefSourceSessionStore 实现）：
     *  - QQ：必须含 uin（或 musicid）与 qm_keyst（或 qqmusic_key），校验失败返回套件 lastError；
     *  - 网易云：必须含 MUSIC_U（或 MUSIC_A），导入后检查 isLoggedIn；
     *  - 酷狗：套件只有 uid/token 会话（扫码写入），不接受 Cookie 导入；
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
    Source.NETEASE, Source.KUGOU -> LoginMethod.QR
    Source.QQ -> LoginMethod.COOKIE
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
