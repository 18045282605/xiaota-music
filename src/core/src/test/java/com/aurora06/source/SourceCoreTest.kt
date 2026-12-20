package com.aurora06.source

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SourceCoreTest {
    @Test fun neteaseCryptoVectorsAreStable() {
        // eapi 输出应为大写 hex，且同一输入确定可复现
        val json = """{"id":"1","type":1}"""
        val e1 = NeteaseCrypto.eapi("/api/cloudsearch/pc", json)
        val e2 = NeteaseCrypto.eapi("/api/cloudsearch/pc", json)
        assertEquals(e1, e2)
        assertTrue(e1.length % 32 == 0)
        assertTrue(e1.all { it in '0'..'9' || it in 'A'..'F' })

        val w = NeteaseCrypto.weapi(json)
        assertEquals(256, w.encSecKey.length)
        assertTrue(w.params.isNotBlank())
        val anon = NeteaseCrypto.anonymousUsername()
        assertTrue(anon.length > 30)
    }

    @Test fun kugouFilesParseAndFallback() {
        val row = SourceJson.parseToJsonElement(
            """{"FileHash":"BASE","HQFileHash":"HQ","SQFileHash":"SQ","ResFileHash":"RES","AlbumID":"12","MixSongID":"34"}"""
        ).obj()!!
        val f = KugouFiles.parse(row)
        assertEquals("BASE", f.base)
        assertEquals("HQ", f.high)
        assertEquals("SQ", f.lossless)
        assertEquals("RES", f.hires)
        assertEquals("RES", f.fileFor(AudioQuality.HIRES))
        assertEquals("SQ", f.fileFor(AudioQuality.LOSSLESS))
        assertEquals("HQ", f.fileFor(AudioQuality.EXHIGH))
        assertEquals("BASE", f.fileFor(AudioQuality.STANDARD))
        val extra = f.toExtra()
        assertEquals("SQ", extra["kg.sq"])
        assertEquals("12", extra["kg.album"])
    }

    @Test fun trackMatcherRejectsWrongArtist() {
        val a = Track(Source.NETEASE, "1", "晴天", listOf("周杰伦"), durationMs = 269_000)
        val exact = Track(Source.QQ, "m1", "晴天 (Live)", listOf("周杰伦"), durationMs = 270_000)
        val cover = Track(Source.QQ, "m2", "晴天", listOf("某翻唱歌手"), durationMs = 200_000)
        val other = Track(Source.KUGOU, "h1", "七里香", listOf("周杰伦"), durationMs = 299_000)
        val studio = Track(Source.QQ, "m0", "晴天", listOf("周杰伦"), durationMs = 269_500)
        assertTrue(TrackMatcher.score(a, studio) >= 0.72)
        assertTrue(TrackMatcher.score(a, exact) < 0.72) // 不把录音室版静默换到 Live
        assertTrue(TrackMatcher.score(a, cover) < 0.72)
        assertTrue(TrackMatcher.score(a, other) < 0.72)
    }

    @Test fun qqCookieParsing() {
        val store = MemorySessionStore()
        val qq = QqSource(store)
        assertTrue(qq.loginWithCookie("uin=o123456; qm_keyst=ABCDEF123456; musicid=9001; tmeLoginType=2"))
        assertTrue(qq.isLoggedIn)
        val p = qq.profile()
        assertTrue(p != null)
        qq.logout()
        assertTrue(!qq.isLoggedIn)
    }

    @Test fun neteaseCookieImport() {
        val store = MemorySessionStore()
        val ne = NeteaseSource(store)
        assertTrue(!ne.isLoggedIn)
        ne.loginWithCookie("MUSIC_U=token123456; __csrf=csrf123456; Path=/; HttpOnly")
        assertTrue(ne.isLoggedIn)
        assertTrue(store.keys("ne.cookie.").isNotEmpty())
        ne.logout()
        assertTrue(!ne.isLoggedIn)
    }

    @Test fun memoryStoreKeys() {
        val s = MemorySessionStore()
        s.put("a.one", "1"); s.put("b.two", "2")
        assertEquals(listOf("a.one"), s.keys("a."))
        assertEquals("2", s.get("b.two"))
    }
}
