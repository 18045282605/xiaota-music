package com.xiaota.engine.android

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.api.RoutingMode

/**
 * Media3 接入工厂（契约 §3.3）：
 *
 * ```
 * val player = ExoPlayer.Builder(context, EngineRenderersFactory(context)).build()
 * player.setMediaItem(MediaItem.fromUri(Uri.fromFile(localFile)))
 * player.prepare(); player.play()
 * ```
 *
 * M1c 起音频出口走 [RoutingAudioSink]（AUTO：`Avtr3daAudioSink` 12ch 3DA ↔ `EngineAudioSink` 2ch）：
 * 3DA 设备（`bus10_3da_out`）可用时输出 12ch 3DA16 包；设备缺失/建轨失败自动回退 2ch 并锁本次进程。
 * 运行期 3DA 写失败或 6 s 看门狗超时自动切 2ch，并通过 [fallbackResync] 回调失败位置（微秒）。
 */
class EngineRenderersFactory @JvmOverloads constructor(
    context: Context,
    private val fallbackResync: ((Long) -> Unit)? = null,
    private val routingMode: RoutingMode = RoutingMode.AUTO,
    private val onRouteReallowed: (() -> Unit)? = null,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = RoutingAudioSink(
        context = context,
        fallbackResync = fallbackResync,
        routingMode = routingMode,
        onRouteReallowed = onRouteReallowed,
    )
}
