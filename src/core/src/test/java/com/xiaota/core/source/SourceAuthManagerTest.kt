package com.xiaota.core.source

import com.aurora06.source.FailureReason
import com.aurora06.source.MemorySessionStore
import com.aurora06.source.QrLoginState
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.SourceKit
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SourceAuthManagerTest {

    private fun newAuth(): Triple<SourceKit, MemorySessionStore, SourceAuthManager> {
        val store = MemorySessionStore()
        val kit = SourceKit(store)
        return Triple(kit, store, SourceAuthManager(kit))
    }

    @Test
    fun loginMethodsMatchKitCapability() {
        // 套件真实能力：网易云/酷狗 有 QrLogin；QQ 只有 loginWithCookie；其余为游客接口
        assertEquals(LoginMethod.QR, loginMethodOf(Source.NETEASE))
        assertEquals(LoginMethod.QR, loginMethodOf(Source.KUGOU))
        assertEquals(LoginMethod.COOKIE, loginMethodOf(Source.QQ))
        assertEquals(LoginMethod.NONE, loginMethodOf(Source.KUWO))
        assertEquals(LoginMethod.NONE, loginMethodOf(Source.MIGU))
        assertEquals(LoginMethod.NONE, loginMethodOf(Source.BILIBILI))
        assertEquals(listOf(Source.QQ, Source.NETEASE, Source.KUGOU), LOGINABLE_SOURCES)
        assertEquals("游客 / 试听 30s", GUEST_TRIAL_LABEL)
    }

    @Test
    fun qqQrIsNotFaked() = runBlocking {
        val (kit, _, auth) = newAuth()
        val ex = assertFailsWith<SourceException> { auth.createQrLogin(Source.QQ) }
        assertTrue(ex.message.orEmpty().contains("Cookie"))
        assertTrue(auth.checkQrLogin(Source.QQ, "any") is QrLoginState.Failed)
        assertFalse(kit.isLoggedIn(Source.QQ))
    }

    @Test
    fun qqCookieImportValidatesPersistsAndLogsOut() {
        val (kit, store, auth) = newAuth()
        val bad = auth.loginWithCookie(Source.QQ, "foo=bar; musicid=9001")
        assertFalse(bad.ok)
        assertTrue(bad.error.orEmpty().contains("uin"))
        assertFalse(kit.isLoggedIn(Source.QQ))

        val ok = auth.loginWithCookie(
            Source.QQ,
            "uin=o123456; qm_keyst=ABCDEF123456; musicid=9001; tmeLoginType=2",
        )
        assertTrue(ok.ok)
        assertTrue(kit.isLoggedIn(Source.QQ))
        assertTrue(store.get("qq.uin").orEmpty().isNotBlank())
        assertTrue(store.get("qq.musicKey").orEmpty().isNotBlank())
        assertNotNull(store.get("qq.cookie"))
        // 模拟重启：同一 store 新建 kit 仍保持登录（持久化）
        assertTrue(SourceKit(store).isLoggedIn(Source.QQ))

        auth.logout(Source.QQ)
        assertFalse(kit.isLoggedIn(Source.QQ))
        assertFalse(SourceKit(store).isLoggedIn(Source.QQ))
    }

    @Test
    fun neteaseCookieImportValidatesPersistsAndLogsOut() {
        val (kit, store, auth) = newAuth()
        val bad = auth.loginWithCookie(Source.NETEASE, "foo=bar; __csrf=123")
        assertFalse(bad.ok)
        assertTrue(bad.error.orEmpty().contains("MUSIC_U"))
        assertFalse(kit.isLoggedIn(Source.NETEASE))

        val ok = auth.loginWithCookie(
            Source.NETEASE,
            "MUSIC_U=token123456; __csrf=csrf123456; Path=/; HttpOnly",
        )
        assertTrue(ok.ok)
        assertTrue(kit.isLoggedIn(Source.NETEASE))
        assertTrue(store.keys("ne.cookie.").isNotEmpty())
        assertTrue(SourceKit(store).isLoggedIn(Source.NETEASE))

        auth.logout(Source.NETEASE)
        assertFalse(kit.isLoggedIn(Source.NETEASE))
        assertFalse(SourceKit(store).isLoggedIn(Source.NETEASE))
    }

    @Test
    fun kugouRejectsCookieImportButSessionLogoutWorks() {
        val (kit, store, auth) = newAuth()
        val rejected = auth.loginWithCookie(Source.KUGOU, "token=abc; userid=42")
        assertFalse(rejected.ok)
        assertTrue(rejected.error.orEmpty().contains("扫码"))
        assertFalse(kit.isLoggedIn(Source.KUGOU))

        kit.kugou.saveSession(userId = "42", token = "ktok", nickname = "酷狗用户")
        assertTrue(kit.isLoggedIn(Source.KUGOU))
        assertTrue(SourceKit(store).isLoggedIn(Source.KUGOU))

        auth.logout(Source.KUGOU)
        assertFalse(kit.isLoggedIn(Source.KUGOU))
        assertFalse(SourceKit(store).isLoggedIn(Source.KUGOU))
    }

    @Test
    fun logoutAllClearsThreeLoginableSources() {
        val (kit, _, auth) = newAuth()
        auth.loginWithCookie(Source.QQ, "uin=o1; qm_keyst=k1; musicid=1")
        auth.loginWithCookie(Source.NETEASE, "MUSIC_U=tok")
        kit.kugou.saveSession("7", "kt", "酷狗")
        assertTrue(kit.isLoggedIn(Source.QQ))
        assertTrue(kit.isLoggedIn(Source.NETEASE))
        assertTrue(kit.isLoggedIn(Source.KUGOU))

        auth.logoutAll()
        assertFalse(kit.isLoggedIn(Source.QQ))
        assertFalse(kit.isLoggedIn(Source.NETEASE))
        assertFalse(kit.isLoggedIn(Source.KUGOU))
    }

    @Test
    fun realImporterMapsOutcomes() {
        val (_, _, auth) = newAuth()
        val importer = RealSourceCredentialImporter(auth)
        val empty = importer.import(SourceImportRequest(Source.QQ, SourceImportKind.COOKIE_TEXT, "   "))
        assertTrue(empty is SourceImportResult.Failed && empty.code == "EMPTY_PAYLOAD")

        val bad = importer.import(SourceImportRequest(Source.QQ, SourceImportKind.COOKIE_TEXT, "uin=o1"))
        assertTrue(bad is SourceImportResult.Failed && bad.code == "COOKIE_INVALID")

        val ok = importer.import(
            SourceImportRequest(Source.QQ, SourceImportKind.COOKIE_TEXT, "uin=o123; qm_keyst=KEY; musicid=123"),
        )
        assertTrue(ok is SourceImportResult.Accepted && ok.account.isNotBlank())
    }

    @Test
    fun sessionExpiredReasonsOnlyLoginOrCrisis() {
        assertTrue(FailureReason.LOGIN_REQUIRED.isSessionExpiredLike())
        assertTrue(FailureReason.CRISIS_BLOCKED.isSessionExpiredLike())
        assertFalse(FailureReason.VIP_REQUIRED.isSessionExpiredLike())
        assertFalse(FailureReason.NETWORK.isSessionExpiredLike())
        assertFalse(FailureReason.NO_STREAM.isSessionExpiredLike())
    }
}
