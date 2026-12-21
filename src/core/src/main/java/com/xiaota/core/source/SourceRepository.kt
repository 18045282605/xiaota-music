package com.xiaota.core.source

import android.content.Context
import com.aurora06.source.AudioQuality
import com.aurora06.source.PlayResolution
import com.aurora06.source.SearchReport
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.SourceHealth
import com.aurora06.source.SourceKit
import com.aurora06.source.Track
import com.aurora06.source.TrackMatcher
import com.aurora06.source.userHint
import com.xiaota.core.player.LrcParser
import com.xiaota.core.player.TimedLyricLine

/**
 * 音源门面：UI/播放器只依赖这里，不直接碰各音源实现。
 * 搜索走三源并发（单源失败不影响整页）；取流走主源 → 同曲跨源兜底。
 */
class SourceRepository(context: Context) {

    val kit: SourceKit = SourceKit(PrefSourceSessionStore(context.applicationContext))

    /** 登录执行层（扫码 / Cookie 导入 / 退出 / 失效判定），复用套件已有能力。 */
    val auth: SourceAuthManager = SourceAuthManager(kit)

    suspend fun searchAll(
        keyword: String,
        limit: Int = 10,
        sources: List<Source>? = null,
    ): SearchReport = if (sources == null) kit.searchAll(keyword, limit) else kit.searchAll(keyword, limit, sources)

    suspend fun play(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): PlayResolution =
        kit.play(track, quality, allowFallback = true)

    suspend fun health(): List<SourceHealth> = kit.health()

    /** 取当前曲目 LRC 并解析成行级歌词；没有歌词或解析失败返回空列表（不抛错）。 */
    suspend fun lyrics(track: Track): List<TimedLyricLine> {
        val result = kit.lyrics(track) ?: return emptyList()
        val main = LrcParser.parse(result.lrc)
        if (main.isNotEmpty()) return main
        return LrcParser.parse(result.translation)
    }

    /**
     * 切源保进度用：在其它音源里找同曲（标题/歌手/时长匹配，阈值与跨源兜底一致）。
     * 只做搜索匹配，不解析直链；解析仍走 [play]（含跨源兜底）。
     */
    suspend fun findOnOtherSources(track: Track, sources: List<Source>): Track? {
        val candidates = sources.filter { it != track.source && it != Source.LOCAL }
        if (candidates.isEmpty()) return null
        val keyword = listOf(track.title, track.artists.firstOrNull().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (keyword.isBlank()) return null
        val report = kit.searchAll(keyword, limit = 8, sources = candidates)
        return report.allTracks
            .map { it to TrackMatcher.score(track, it) }
            .filter { (_, score) -> score >= 0.72 }
            .maxByOrNull { it.second }
            ?.first
    }

    /**
     * 一键清除本机保存的三源登录会话（Cookie / token / 昵称缓存）。
     * 只调用各音源自己的 logout()，不动播放队列、历史与其它偏好；设备标识（kg.mid 等）保留。
     */
    fun clearAllSessions() {
        auth.logoutAll()
    }

    suspend fun diagnoseText(keyword: String): String = kit.diagnoseText(keyword, AudioQuality.STANDARD)

    /** 取流探测时各源用的 Referer，播放时必须带上，否则 CDN 可能返回 HTML/403。 */
    fun playbackHeaders(source: Source): Map<String, String> = when (source) {
        Source.QQ -> mapOf(
            "Referer" to "https://y.qq.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.KUGOU -> mapOf(
            "Referer" to "https://www.kugou.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.KUWO -> mapOf(
            "Referer" to "https://www.kuwo.cn/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.MIGU -> mapOf(
            "Referer" to "https://music.migu.cn/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.BILIBILI -> mapOf(
            "Referer" to "https://www.bilibili.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.TAIHE -> mapOf(
            "Referer" to "https://music.taihe.com/",
            "User-Agent" to DESKTOP_UA,
        )

        Source.NETEASE -> mapOf("User-Agent" to DESKTOP_UA)

        Source.LOCAL -> emptyMap()
    }

    /** 给 UI 的一句话原因；登录/会员/风控/限流等由套件分类，这里不重造。 */
    fun hint(t: Throwable): String = when (t) {
        is SourceException -> "${t.userHint()}（${t.reason}）"
        else -> "网络或解析失败：${t.javaClass.simpleName}"
    }

    private companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
    }
}
