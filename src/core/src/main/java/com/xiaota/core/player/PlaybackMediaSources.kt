package com.xiaota.core.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource

/**
 * 播放数据源装配：
 * 网络流继续使用带 UA / Referer 的 [DefaultHttpDataSource.Factory]；外层必须包一层
 * [DefaultDataSource.Factory]，由它按 URI scheme 分发到 ContentDataSource / FileDataSource，
 * 否则 `content://`（MediaStore 本地音乐）与 `file://` 会在 ExoPlayer 取流阶段直接失败。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object PlaybackMediaSources {
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Safari/537.36"

    fun dataSourceFactory(context: Context, headers: Map<String, String>): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: DEFAULT_UA)
            .setDefaultRequestProperties(headers.filterKeys { it != "User-Agent" })
            .setAllowCrossProtocolRedirects(true)
        return DefaultDataSource.Factory(context.applicationContext, httpFactory)
    }

    fun createMediaSource(context: Context, url: String, headers: Map<String, String>): MediaSource =
        DefaultMediaSourceFactory(dataSourceFactory(context, headers))
            .createMediaSource(MediaItem.fromUri(url))
}
