package com.xiaota.engine.android

import android.content.Context
import android.media.AudioTrack
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.core.PcmEncoding
import java.nio.ByteBuffer

/**
 * Media3 路由 sink（契约 §3.3 / §3.1）：按 [RoutingMode] 在
 * [Avtr3daAudioSink]（12ch 3DA）与 [EngineAudioSink]（2ch 立体声）之间选择与回退。
 *
 * 行为（对齐云屿 496 基线 / 484 真车已验证口径，CON-AUDIO-002 / 006 / 007；真车出声仍待 probe18）：
 *  - `AUTO`：优先 3DA；设备不存在/建轨失败则回退 2ch，并锁本次进程为 2ch（[failedThisBoot]）。
 *  - `STEREO_2CH`：直接 2ch，不尝试 3DA。
 *  - 显式切路由（[setRoutingMode] 传 THREE_DA 或 STEREO_2CH）清 [failedThisBoot]，允许下次
 *    `configure()` 重试 3DA；AUTO 不清锁。
 *  - 运行期 3DA 写失败或 6 s 看门狗超时：自动切到 2ch、锁本次进程为 2ch，依次触发
 *    [onRouteChanged] 与 [fallbackResync]（微秒，失败位置）；启动/configure 阶段回退不触发 resync。
 *  - 2ch 是合法降级路由：切到 2ch 后保留 [fallbackReason] 供诊断标注。
 *
 * 控制方法可在主线程调用；[handleBuffer] 在 Media3 播放线程调用，委托给子 sink。
 */
class RoutingAudioSink internal constructor(
    private val outputFactory: AudioOutputFactory,
    private val fallbackResync: ((Long) -> Unit)? = null,
    initialMode: RoutingMode = RoutingMode.AUTO,
    private val onRouteChanged: ((OutputRoute, String?) -> Unit)? = null,
    private val nanoTime: () -> Long = System::nanoTime,
    private val dither: Boolean = true,
    private var onRouteReallowed: (() -> Unit)? = null,
) : AudioSink {

    @JvmOverloads
    constructor(
        context: Context,
        fallbackResync: ((Long) -> Unit)? = null,
        routingMode: RoutingMode = RoutingMode.AUTO,
        onRouteChanged: ((OutputRoute, String?) -> Unit)? = null,
        onRouteReallowed: (() -> Unit)? = null,
    ) : this(
        DefaultAudioOutputFactory(context),
        fallbackResync,
        routingMode,
        onRouteChanged,
        System::nanoTime,
        true,
        onRouteReallowed,
    )

    @Volatile
    var routingMode: RoutingMode = initialMode
        private set

    @Volatile
    var route: OutputRoute? = null
        private set

    @Volatile
    var fallbackReason: String? = null
        private set

    /** 本次进程是否已因 3DA 失败锁定 2ch；显式切路由清锁，AUTO 不主动清。通话态瞬态回退不锁。 */
    @Volatile
    var failedThisBoot: Boolean = false
        private set

    /** 通话态（486 蓝牙通话冷启 3DA 被 AudioPolicy 拒绝 status -38）：瞬态回退 2ch，不锁 failedThisBoot。 */
    @Volatile
    private var inCall: Boolean = false

    /** 是否处于通话态瞬态回退；挂断后触发 onRouteReallowed 让上层重载当前曲。 */
    @Volatile
    var transientCallFallback: Boolean = false
        private set

    /**
     * 通话态钩子：进入通话不锁失败；挂断时若之前发生通话态瞬态回退，触发 onRouteReallowed，
     * 由上层重新加载/配置当前曲（不自动续播、不锁 failedThisBoot）。
     */
    fun setInCall(inCall: Boolean) {
        val was = this.inCall
        this.inCall = inCall
        if (was && !inCall && transientCallFallback) {
            transientCallFallback = false
            try {
                onRouteReallowed?.invoke()
            } catch (_: Throwable) {
                // 回调异常不得影响引擎状态
            }
        }
    }

    fun setOnRouteReallowed(listener: (() -> Unit)?) {
        onRouteReallowed = listener
    }

    private var listener: AudioSink.Listener? = null
    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var audioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var auxEffectInfo: AuxEffectInfo? = null
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var skipSilenceEnabled: Boolean = false
    private var volume: Float = 1.0f

    private var threeDaSink: Avtr3daAudioSink? = null
    private var stereoSink: EngineAudioSink? = null
    private var active: AudioSink? = null

    private var inputFormat: Format? = null
    private var specifiedBufferSize: Int = 0
    private var outputChannels: IntArray? = null
    private var configured: Boolean = false
    private var playing: Boolean = false
    private var ended: Boolean = false
    private var routingBuffer: ByteBuffer? = null
    private var routingBufferStartPos: Int = 0

    /** 手动切换路由偏好；显式 THREE_DA / STEREO_2CH 清本次进程的失败锁（PND-AUDIO-014 三规则之一）。 */
    fun setRoutingMode(mode: RoutingMode) {
        routingMode = mode
        if (mode == RoutingMode.THREE_DA || mode == RoutingMode.STEREO_2CH) {
            failedThisBoot = false
            transientCallFallback = false
        }
    }

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        active?.setListener(listener)
    }

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int {
        if (format.sampleRate <= 0) return AudioSink.SINK_FORMAT_UNSUPPORTED
        val ch = format.channelCount
        if (ch < 1 || ch > EngineSpec.MAX_INPUT_CHANNELS) return AudioSink.SINK_FORMAT_UNSUPPORTED
        if (!PcmEncoding.isSupported(format.pcmEncoding)) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    }

    @Throws(AudioSink.ConfigurationException::class)
    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        this.inputFormat = inputFormat
        this.specifiedBufferSize = specifiedBufferSize
        this.outputChannels = outputChannels
        releaseDelegates()
        configured = false
        ended = false
        routingBuffer = null

        val previousRoute = route
        val previousReason = fallbackReason
        val preferThreeDa = routingMode != RoutingMode.STEREO_2CH && !failedThisBoot
        var threeDaError: String? = null

        if (preferThreeDa) {
            val sink = Avtr3daAudioSink(outputFactory, nanoTime, dither)
            try {
                applySettings(sink)
                listener?.let { sink.setListener(it) }
                sink.configure(inputFormat, specifiedBufferSize, outputChannels)
                threeDaSink = sink
                active = sink
                route = OutputRoute.THREE_DA_12CH
                fallbackReason = null
                transientCallFallback = false
                configured = true
                if (playing) sink.play()
                notifyRouteIfChanged(previousRoute, previousReason)
                return
            } catch (e: AudioSink.ConfigurationException) {
                sink.release()
                if (inCall) {
                    transientCallFallback = true
                    threeDaError = "3DA open failed in call (transient, no failedThisBoot lock): " +
                        (e.message ?: "configuration error")
                } else {
                    failedThisBoot = true
                    threeDaError = "3DA open failed: ${e.message ?: "configuration error"}"
                }
                fallbackReason = threeDaError
            } catch (t: Throwable) {
                sink.release()
                if (inCall) {
                    transientCallFallback = true
                    threeDaError = "3DA open failed in call (transient, no failedThisBoot lock): " +
                        (t.message ?: t.javaClass.simpleName)
                } else {
                    failedThisBoot = true
                    threeDaError = "3DA open failed: ${t.message ?: t.javaClass.simpleName}"
                }
                fallbackReason = threeDaError
            }
        }

        val stereo = EngineAudioSink(outputFactory, null)
        try {
            applySettings(stereo)
            listener?.let { stereo.setListener(it) }
            stereo.configure(inputFormat, specifiedBufferSize, outputChannels)
        } catch (e: AudioSink.ConfigurationException) {
            stereo.release()
            active = null
            route = null
            configured = false
            throw e
        } catch (t: Throwable) {
            stereo.release()
            active = null
            route = null
            configured = false
            throw AudioSink.ConfigurationException(t, inputFormat)
        }
        stereoSink = stereo
        active = stereo
        route = OutputRoute.STEREO_2CH
        if (!failedThisBoot && !transientCallFallback) fallbackReason = null
        configured = true
        if (playing) stereo.play()
        notifyRouteIfChanged(previousRoute, previousReason)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        active?.getCurrentPositionUs(sourceEnded) ?: AudioSink.CURRENT_POSITION_NOT_SET

    override fun play() {
        playing = true
        active?.play()
    }

    override fun handleDiscontinuity() {
        active?.handleDiscontinuity()
    }

    @Throws(AudioSink.InitializationException::class, AudioSink.WriteException::class)
    override fun handleBuffer(
        inputBuffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        val sink = active ?: return false
        if (routingBuffer !== inputBuffer) {
            routingBuffer = inputBuffer
            routingBufferStartPos = inputBuffer.position()
        }
        if (sink !== threeDaSink) {
            val done = sink.handleBuffer(inputBuffer, presentationTimeUs, encodedAccessUnitCount)
            if (done && !inputBuffer.hasRemaining()) routingBuffer = null
            return done
        }
        return try {
            val done = sink.handleBuffer(inputBuffer, presentationTimeUs, encodedAccessUnitCount)
            if (done && !inputBuffer.hasRemaining()) routingBuffer = null
            done
        } catch (e: AudioSink.WriteException) {
            val startPos = routingBufferStartPos
            routingBuffer = null
            fallbackFromThreeDa(e, inputBuffer, startPos, presentationTimeUs, encodedAccessUnitCount)
        }
    }

    private fun fallbackFromThreeDa(
        failure: AudioSink.WriteException,
        inputBuffer: ByteBuffer,
        startPos: Int,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        val failedSink = threeDaSink
        val rawPos = try {
            failedSink?.getCurrentPositionUs(false) ?: AudioSink.CURRENT_POSITION_NOT_SET
        } catch (_: Throwable) {
            AudioSink.CURRENT_POSITION_NOT_SET
        }
        val failedPositionUs = if (rawPos == AudioSink.CURRENT_POSITION_NOT_SET || rawPos < 0L) {
            presentationTimeUs.coerceAtLeast(0L)
        } else {
            rawPos
        }
        val reason = "3DA runtime failure code=${failure.errorCode} posUs=$failedPositionUs: " +
            (failedSink?.lastFailReason ?: failure.message ?: "write failed")

        failedSink?.release()
        threeDaSink = null
        active = null
        if (inCall) {
            // 通话态运行期回退同样是瞬态的，不锁 failedThisBoot；挂断后 onRouteReallowed 重载当前曲
            transientCallFallback = true
        } else {
            failedThisBoot = true
        }
        route = OutputRoute.STEREO_2CH
        fallbackReason = reason
        ended = false

        val format = inputFormat ?: throw failure
        val stereo = EngineAudioSink(outputFactory, null)
        try {
            applySettings(stereo)
            listener?.let { stereo.setListener(it) }
            stereo.configure(format, specifiedBufferSize, outputChannels)
            if (playing) stereo.play()
        } catch (t: Throwable) {
            stereo.release()
            route = null
            configured = false
            throw failure
        }
        stereoSink = stereo
        active = stereo
        configured = true
        inputBuffer.position(startPos)

        try {
            onRouteChanged?.invoke(OutputRoute.STEREO_2CH, reason)
        } catch (_: Throwable) {
            // 回调异常不得影响引擎状态/输出
        }
        try {
            fallbackResync?.invoke(failedPositionUs)
        } catch (_: Throwable) {
            // 同上
        }
        return stereo.handleBuffer(inputBuffer, presentationTimeUs, encodedAccessUnitCount)
    }

    @Throws(AudioSink.WriteException::class)
    override fun playToEndOfStream() {
        active?.playToEndOfStream()
        ended = true
    }

    override fun isEnded(): Boolean = active?.isEnded() ?: ended

    override fun hasPendingData(): Boolean = active?.hasPendingData() ?: false

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
        active?.setPlaybackParameters(playbackParameters)
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
        active?.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
        active?.setAudioAttributes(audioAttributes)
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) {
        this.audioSessionId = audioSessionId
        active?.setAudioSessionId(audioSessionId)
    }

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {
        this.auxEffectInfo = auxEffectInfo
        active?.setAuxEffectInfo(auxEffectInfo)
    }

    override fun getAudioTrackBufferSizeUs(): Long = active?.getAudioTrackBufferSizeUs() ?: 0L

    override fun enableTunnelingV21() {
        active?.enableTunnelingV21()
    }

    override fun disableTunneling() {
        active?.disableTunneling()
    }

    override fun setVolume(volume: Float) {
        this.volume = if (volume.isNaN()) 0f else volume.coerceIn(0f, 1f)
        active?.setVolume(this.volume)
    }

    override fun pause() {
        playing = false
        active?.pause()
    }

    override fun flush() {
        active?.flush()
        routingBuffer = null
        ended = false
    }

    override fun reset() {
        releaseDelegates()
        routingBuffer = null
        configured = false
        playing = false
        ended = false
        route = null
        if (!failedThisBoot && !transientCallFallback) fallbackReason = null
    }

    override fun release() {
        reset()
        listener = null
        auxEffectInfo = null
    }

    private fun releaseDelegates() {
        threeDaSink?.release()
        threeDaSink = null
        stereoSink?.release()
        stereoSink = null
        active = null
    }

    private fun applySettings(sink: AudioSink) {
        sink.setAudioAttributes(audioAttributes)
        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) sink.setAudioSessionId(audioSessionId)
        auxEffectInfo?.let { sink.setAuxEffectInfo(it) }
        sink.setPlaybackParameters(playbackParameters)
        sink.setSkipSilenceEnabled(skipSilenceEnabled)
        sink.setVolume(volume)
    }

    private fun notifyRouteIfChanged(previousRoute: OutputRoute?, previousReason: String?) {
        if (route == previousRoute && fallbackReason == previousReason) return
        val current = route ?: return
        try {
            onRouteChanged?.invoke(current, fallbackReason)
        } catch (_: Throwable) {
            // 回调异常不得影响引擎状态/输出
        }
    }
}
