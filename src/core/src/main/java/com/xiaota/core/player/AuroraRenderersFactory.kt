package com.xiaota.core.player

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.android.RoutingAudioSink
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode

/**
 * Media3 出口工厂：与引擎的 `EngineRenderersFactory` 同口径（内部直接构建 [RoutingAudioSink]），
 * 额外把 sink 句柄留在播放层，用来做**通话态瞬态回退**：
 *
 *  - 正常：`RoutingMode.AUTO`（有 `bus10_3da_out` 走 12ch 3DA16，没有/建轨失败回退 2ch）；
 *  - 通话中：显式切 `STEREO_2CH`（3DA 被系统拒绝时不写失败锁）；
 *  - 挂断后：切 `THREE_DA` 重新尝试 3DA（显式模式会清掉本次进程的失败锁），失败再由 sink 自动回退 2ch。
 *
 * 不改引擎代码与 3DA 协议，只控制路由偏好。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AuroraRenderersFactory(
    context: Context,
    private val fallbackResync: ((Long) -> Unit)? = null,
    initialMode: RoutingMode = RoutingMode.AUTO,
    private val onRouteChanged: ((OutputRoute, String?) -> Unit)? = null,
) : DefaultRenderersFactory(context) {

    @Volatile
    private var mode: RoutingMode = initialMode

    @Volatile
    private var sink: RoutingAudioSink? = null

    val activeRoute: OutputRoute? get() = sink?.route

    val failedThisBoot: Boolean get() = sink?.failedThisBoot == true

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val created = RoutingAudioSink(
            context = context,
            fallbackResync = fallbackResync,
            routingMode = mode,
            onRouteChanged = onRouteChanged,
        )
        sink = created
        return created
    }

    /** 只写偏好；sink 在下次 `configure`（重建播放器/重载媒体）时按新偏好选路。 */
    fun setRoutingMode(newMode: RoutingMode) {
        mode = newMode
        sink?.setRoutingMode(newMode)
    }
}
