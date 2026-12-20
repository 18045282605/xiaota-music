package com.xiaota.engine.android

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink

/**
 * Media3 接入工厂（契约 §3.3）：
 *
 * ```
 * val player = ExoPlayer.Builder(context, EngineRenderersFactory(context)).build()
 * player.setMediaItem(MediaItem.fromUri(Uri.fromFile(localFile)))
 * player.prepare(); player.play()
 * ```
 *
 * M1b-2ch-render 阶段，音频输出固定走 [EngineAudioSink]（2ch AudioTrack 48 kHz PCM16 + 自研 DSP），
 * 本地文件由 ExoPlayer 解码成 PCM 后进入该 sink；12ch/3DA 的 RoutingAudioSink 切换留给后续。
 * [fallbackResync] 为与契约签名对齐的占位参数（2ch 无运行期 3DA 回退，不会触发）。
 */
class EngineRenderersFactory @JvmOverloads constructor(
    context: Context,
    private val fallbackResync: ((Long) -> Unit)? = null,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = EngineAudioSink(context, fallbackResync)
}
