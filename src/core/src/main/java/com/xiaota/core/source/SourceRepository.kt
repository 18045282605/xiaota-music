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
import com.aurora06.source.userHint

/**
 * 音源门面：UI/播放器只依赖这里，不直接碰各音源实现。
 * 搜索走三源并发（单源失败不影响整页）；取流走主源 → 同曲跨源兜底。
 */
class SourceRepository(context: Context) {

    val kit: SourceKit = SourceKit(PrefSourceSessionStore(context.applicationContext))

    suspend fun searchAll(
        keyword: String,
        limit: Int = 10,
        sources: List<Source>? = null,
    ): SearchReport = if (sources == null) kit.searchAll(keyword, limit) else kit.searchAll(keyword, limit, sources)

    suspend fun play(track: Track, quality: AudioQuality = AudioQuality.EXHIGH): PlayResolution =
        kit.play(track, quality, allowFallback = true)

    suspend fun health(): List<SourceHealth> = kit.health()

    /**
     * 一键清除本机保存的三源登录会话（Cookie / token / 昵称缓存）。
     * 只调用各音源自己的 logout()，不动播放队列、历史与其它偏好；设备标识（kg.mid 等）保留。
     */
    fun clearAllSessions() {
        kit.netease.logout()
        kit.qq.logout()
        kit.kugou.logout()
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

        Source.NETEASE -> mapOf("User-Agent" to DESKTOP_UA)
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
