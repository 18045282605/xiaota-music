package com.aurora06.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TaiheSourceTest {

    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun signedQueryMatchesOfficialWebAlgorithm() {
        // 期望值由官方 Web 端算法（原始值 + appid/timestamp 参与排序 + secret + MD5）用 Node 计算
        val searchParams = mapOf("word" to "晴天 周杰伦", "pageNo" to "1", "type" to "1")
        val search = TaiheProtocol.signedQuery(searchParams, 1797825149L)
        assertEquals("16073360", search["appid"])
        assertEquals("1797825149", search["timestamp"])
        assertEquals("69c8e7a05b01ef2f8739ae2f3d7452a2", search["sign"])
        // 顺序必须按 key 升序：appid, pageNo, timestamp, type, word；sign 值由该串 + secret 的 MD5 得到
        val tracklink = TaiheProtocol.signedQuery(mapOf("TSID" to "T10065639572"), 1797825149L)
        assertEquals("2f184787258d660377e44558382aa986", tracklink["sign"])

        val url = TaiheProtocol.signedUrl(
            "https://music.taihe.com",
            TaiheProtocol.PATH_SEARCH,
            searchParams,
            1797825149L,
        ).toHttpUrl()
        assertEquals("https", url.scheme)
        assertEquals("music.taihe.com", url.host)
        assertEquals("/v1/search", url.encodedPath)
        assertEquals("晴天 周杰伦", url.queryParameter("word"))
        assertEquals("69c8e7a05b01ef2f8739ae2f3d7452a2", url.queryParameter("sign"))
    }

    @Test
    fun parseSearchMapsTracksAndEntities() {
        val root = obj(
            """
            {"state":true,"errno":22000,"errmsg":"","data":{"total":2,"typeTrack":[
              {"id":"T10065639572","assetId":"A100","title":"笑眼晴天 &amp; Live","artist":[{"name":"歌手A"},{"name":"歌手B"}],
               "albumTitle":"专辑X","pic":"//img.example/x.jpg","duration":184,"lyric":"https://static.example/a.lrc"},
              {"id":"T2","title":"无封面","artist":[],"duration":0}
            ]}}
            """.trimIndent(),
        )
        val list = parseTaiheSearch(root, "晴天")
        assertEquals(2, list.size)
        val t = list[0]
        assertEquals(Source.TAIHE, t.source)
        assertEquals("T10065639572", t.id)
        assertEquals("笑眼晴天 & Live", t.title)
        assertEquals(listOf("歌手A", "歌手B"), t.artists)
        assertEquals("专辑X", t.album)
        assertEquals("https://img.example/x.jpg", t.coverUrl)
        assertEquals(184_000L, t.durationMs)
        assertEquals("A100", t.mediaId)
        assertEquals("T10065639572", t.extra["th.tsid"])
        assertEquals("A100", t.extra["th.assetId"])
        assertEquals("https://static.example/a.lrc", t.extra["th.lyric"])

        val t2 = list[1]
        assertEquals("未知歌手", t2.artists.joinToString())
        assertEquals(null, t2.coverUrl)
        assertEquals("T2", t2.mediaId)
        assertEquals("taihe:T10065639572", t.key)
    }

    @Test
    fun parseSearchFailureClassification() {
        val notFound = assertFailsWith<SourceException> {
            parseTaiheSearch(obj("""{"state":false,"errno":23001,"errmsg":"未找到歌曲"}"""), "x")
        }
        assertEquals(FailureReason.NOT_FOUND, notFound.reason)

        val region = assertFailsWith<SourceException> {
            parseTaiheSearch(obj("""{"state":true,"errno":22001,"errmsg":"当前地区限制无法访问"}"""), "x")
        }
        assertEquals(FailureReason.REGION_BLOCKED, region.reason)

        val copyright = assertFailsWith<SourceException> {
            parseTaiheSearch(obj("""{"state":true,"errno":22001,"errmsg":"版权受限"}"""), "x")
        }
        assertEquals(FailureReason.COPYRIGHT_RESTRICTED, copyright.reason)

        val empty = assertFailsWith<SourceException> {
            parseTaiheSearch(obj("""{"state":true,"errno":22000,"data":{"typeTrack":[]}}"""), "没有结果")
        }
        assertEquals(FailureReason.NOT_FOUND, empty.reason)
        assertTrue(empty.message.orEmpty().contains("没有结果"))
    }

    @Test
    fun buildStreamProbesRangeAndLabelsQuality() {
        val track = Track(
            source = Source.TAIHE,
            id = "T10065639572",
            title = "笑眼晴天",
            artists = listOf("歌手"),
            durationMs = 164_000L,
        )
        val root = obj(
            """
            {"state":true,"errno":22000,"data":{
              "path":"http://audio.example/71_53_a.mp3","rate":128,"title":"笑眼晴天","isVip":0,"pay_model":2,
              "bizList":[{"bizType":"sdk_cpm"}]
            }}
            """.trimIndent(),
        )
        var probedUrl: String? = null
        val okProbe = ProbeResult(
            ok = true, httpCode = 206, contentType = "audio/mpeg", contentLength = 2_640_710L,
            contentRange = "bytes 0-127/2640710", headHex = "49443304",
        )
        val stream = buildTaiheStream(track, root, "T10065639572") {
            probedUrl = it
            okProbe
        }
        assertEquals("https://audio.example/71_53_a.mp3", probedUrl)
        assertEquals("https://audio.example/71_53_a.mp3", stream.url)
        assertEquals(AudioQuality.STANDARD.label, stream.quality)
        assertEquals(128_000, stream.bitrate)
        assertEquals(2_640_710L, stream.contentLength)
        assertEquals("audio/mpeg", stream.contentType)
        assertTrue(stream.note.contains("TSID=T10065639572"))
        assertTrue(stream.note.contains("http=206"))

        // 码率标签按 rate 映射
        val root320 = obj("""{"state":true,"errno":22000,"data":{"path":"https://a/1.mp3","rate":320,"isVip":0}}""")
        assertEquals(AudioQuality.EXHIGH.label, buildTaiheStream(track, root320, "T") { okProbe }.quality)
        val root900 = obj("""{"state":true,"errno":22000,"data":{"path":"https://a/1.mp3","rate":900,"isVip":0}}""")
        assertEquals(AudioQuality.LOSSLESS.label, buildTaiheStream(track, root900, "T") { okProbe }.quality)
        val root192 = obj("""{"state":true,"errno":22000,"data":{"path":"https://a/1.mp3","rate":192,"isVip":0}}""")
        assertEquals(AudioQuality.HIGHER.label, buildTaiheStream(track, root192, "T") { okProbe }.quality)
    }

    @Test
    fun buildStreamClassifiesVipDrmRegionCopyrightAndProbeFailures() {
        val track = Track(source = Source.TAIHE, id = "T1", title = "x", artists = listOf("a"))

        // VIP 曲目：无 path + isVip=1
        val vipRoot = obj(
            """
            {"state":true,"errno":22000,"data":{"title":"等晴天","isVip":1,"pay_model":3,"bizList":[{"bizType":"sdk_cpm"}]}}
            """.trimIndent(),
        )
        val vip = assertFailsWith<SourceException> { buildTaiheStream(track, vipRoot, "T1") { error("不应探测") } }
        assertEquals(FailureReason.VIP_REQUIRED, vip.reason)
        assertTrue(vip.detail.contains("isVip=true"))
        assertTrue(vip.detail.contains("pay_model=3"))

        val noPath = """{"state":true,"errno":22000,"errmsg":"%s","data":{"title":"x","isVip":0}}"""
        val drm = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(noPath.format("DRM 加密音源")), "T1") { error("x") }
        }
        assertEquals(FailureReason.DRM_BLOCKED, drm.reason)
        val region = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(noPath.format("当前地区不可播放")), "T1") { error("x") }
        }
        assertEquals(FailureReason.REGION_BLOCKED, region.reason)
        val copyright = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(noPath.format("版权方限制下架")), "T1") { error("x") }
        }
        assertEquals(FailureReason.COPYRIGHT_RESTRICTED, copyright.reason)

        // TSID 不存在
        val notFound = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj("""{"state":false,"errno":23001,"errmsg":"未找到歌曲"}"""), "bad") { error("x") }
        }
        assertEquals(FailureReason.NOT_FOUND, notFound.reason)

        // 直链探测失败按 HTTP 状态归类
        val okRoot = """{"state":true,"errno":22000,"data":{"path":"https://a/1.mp3","rate":128,"isVip":0}}"""
        val fail403 = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(okRoot), "T1") { ProbeResult(ok = false, httpCode = 403, contentType = "text/html") }
        }
        assertEquals(FailureReason.REGION_BLOCKED, fail403.reason)
        assertEquals(403, fail403.httpCode)

        val fail429 = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(okRoot), "T1") { ProbeResult(ok = false, httpCode = 429) }
        }
        assertEquals(FailureReason.RATE_LIMITED, fail429.reason)

        val fail404 = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(okRoot), "T1") { ProbeResult(ok = false, httpCode = 404) }
        }
        assertEquals(FailureReason.NOT_FOUND, fail404.reason)

        val failCopyright = assertFailsWith<SourceException> {
            buildTaiheStream(track, obj(okRoot), "T1") { ProbeResult(ok = false, httpCode = 0, error = "版权方限制") }
        }
        assertEquals(FailureReason.COPYRIGHT_RESTRICTED, failCopyright.reason)
    }
}
