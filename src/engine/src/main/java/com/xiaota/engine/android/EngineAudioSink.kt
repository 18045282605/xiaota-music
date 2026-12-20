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
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.StereoRenderPipeline
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Media3 [AudioSink] 的 2ch 实现：把解码后的 PCM（PCM16/float/24bit/32bit、1–8ch、任意采样率）
 * 喂进 [StereoRenderPipeline]（重采样 48k → ChannelProcessor → 音量斜坡 → LoudnessMeter → PCM16），
 * 再非阻塞写 2ch AudioTrack（48 kHz / PCM16 / STEREO，AudioTrack.volume 恒 1.0f）。
 *
 * 反压规则（契约 §3.3 / #50）：`handleBuffer` 非阻塞写；写不完的输出留在内部 pending buffer，
 * 返回 false 时 Media3 重投同一输入包只续写 pending，不重跑 DSP（输入 position 已按消费量前移）。
 * 音频回调线程零分配、无锁、无日志；异常仅在 AudioTrack 返回负错误码时创建。
 *
 * 2ch 路径不做原厂 pin/restore 与 3DA 切换；`fallbackResync` 仅为与工厂签名对齐保留。
 */
class EngineAudioSink internal constructor(
    private val outputFactory: AudioOutputFactory,
    @Suppress("UNUSED_PARAMETER") fallbackResync: ((Long) -> Unit)? = null,
) : AudioSink {

    @JvmOverloads
    constructor(
        context: Context,
        fallbackResync: ((Long) -> Unit)? = null,
    ) : this(DefaultAudioOutputFactory(context), fallbackResync)

    private var listener: AudioSink.Listener? = null

    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var audioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var auxEffectInfo: AuxEffectInfo? = null
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var skipSilenceEnabled: Boolean = false

    private var format: Format? = null
    private val pipeline = StereoRenderPipeline(EngineSpec.SAMPLE_RATE)
    private var output: AudioOutput? = null
    private var pcmOut: ByteBuffer? = null
    private var maxOutputFrames: Int = 0

    private var configured: Boolean = false
    private var playing: Boolean = false
    private var ended: Boolean = false
    private var pcmPending: Boolean = false
    private var activeInput: ByteBuffer? = null
    private var framesWrittenSinceFlush: Long = 0L
    private var shortWrites: Long = 0L

    private var anchorSet: Boolean = false
    private var startMediaTimeUs: Long = 0L
    private var clockBaseMediaUs: Long = 0L
    private var playClockAnchorNs: Long = 0L
    private var pausedPositionUs: Long = AudioSink.CURRENT_POSITION_NOT_SET

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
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
        val ch = inputFormat.channelCount
        val sr = inputFormat.sampleRate
        val enc = inputFormat.pcmEncoding
        if (sr <= 0 || ch < 1 || ch > EngineSpec.MAX_INPUT_CHANNELS || !PcmEncoding.isSupported(enc)) {
            throw AudioSink.ConfigurationException(
                "Unsupported PCM format: channels=$ch sampleRate=$sr encoding=$enc",
                inputFormat,
            )
        }
        output?.release()
        output = null
        configured = false

        try {
            pipeline.configureInput(sr, ch, enc)
            format = inputFormat
            maxOutputFrames = pipeline.maxOutputFrames
            val pcm = ByteBuffer.allocateDirect(maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
            pcmOut = pcm
            pcmPending = false
            activeInput = null
            framesWrittenSinceFlush = 0L
            shortWrites = 0L
            anchorSet = false
            startMediaTimeUs = 0L
            clockBaseMediaUs = 0L
            playClockAnchorNs = 0L
            pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
            ended = false

            val androidAttrs = try {
                audioAttributes.audioAttributesV21?.audioAttributes
            } catch (_: Throwable) {
                null
            }
            val out = outputFactory.open(EngineSpec.SAMPLE_RATE, androidAttrs, audioSessionId)
                ?: throw AudioSink.ConfigurationException(
                    "2ch AudioTrack open failed: sampleRate=${EngineSpec.SAMPLE_RATE}, pcm16, stereo",
                    inputFormat,
                )
            output = out
            out.flush()
            configured = true
            if (playing) out.play()
        } catch (e: AudioSink.ConfigurationException) {
            throw e
        } catch (t: Throwable) {
            throw AudioSink.ConfigurationException(t, inputFormat)
        }
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (!configured || !anchorSet) return AudioSink.CURRENT_POSITION_NOT_SET
        val writtenUs = framesWrittenSinceFlush * 1_000_000L / EngineSpec.SAMPLE_RATE
        val endUs = startMediaTimeUs + writtenUs
        if (ended && sourceEnded) return endUs
        if (!playing) {
            if (pausedPositionUs != AudioSink.CURRENT_POSITION_NOT_SET) {
                return pausedPositionUs.coerceIn(startMediaTimeUs, endUs)
            }
            return startMediaTimeUs
        }
        val out = output
        val head = out?.playbackHeadPosition?.toLong()?.coerceAtLeast(0L) ?: 0L
        val progressedUs = if (head > 0L) {
            val playedFrames = if (head > framesWrittenSinceFlush) framesWrittenSinceFlush else head
            playedFrames * 1_000_000L / EngineSpec.SAMPLE_RATE
        } else {
            // 输出端尚未上报播放头时，用已写帧数上限 + 系统单调时钟估算（不使用 UI 时钟）。
            val elapsedUs = if (playClockAnchorNs != 0L) {
                ((System.nanoTime() - playClockAnchorNs) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            val fromClock = (clockBaseMediaUs - startMediaTimeUs).coerceAtLeast(0L) + elapsedUs
            if (fromClock > writtenUs) writtenUs else fromClock
        }
        return (startMediaTimeUs + progressedUs).coerceAtMost(endUs)
    }

    override fun play() {
        if (!playing) {
            if (anchorSet) {
                val base = if (pausedPositionUs != AudioSink.CURRENT_POSITION_NOT_SET) {
                    pausedPositionUs
                } else {
                    val head = output?.playbackHeadPosition?.toLong()?.coerceAtLeast(0L) ?: 0L
                    val played = if (head > framesWrittenSinceFlush) framesWrittenSinceFlush else head
                    startMediaTimeUs + played * 1_000_000L / EngineSpec.SAMPLE_RATE
                }
                clockBaseMediaUs = base.coerceAtLeast(startMediaTimeUs)
                playClockAnchorNs = System.nanoTime()
                pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
            }
            playing = true
        }
        output?.play()
    }

    override fun handleDiscontinuity() {
        anchorSet = false
    }

    @Throws(AudioSink.InitializationException::class, AudioSink.WriteException::class)
    override fun handleBuffer(
        inputBuffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        val out = output ?: return false
        val p = pipeline
        val pcm = pcmOut ?: return false
        val currentActive = activeInput
        if (currentActive == null) {
            activeInput = inputBuffer
            if (!anchorSet) {
                startMediaTimeUs = if (presentationTimeUs > 0L) presentationTimeUs else 0L
                clockBaseMediaUs = startMediaTimeUs
                playClockAnchorNs = if (playing) System.nanoTime() else 0L
                pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
                anchorSet = true
            }
            ended = false
        } else if (currentActive !== inputBuffer) {
            // 契约要求 Media3 重投同一输入包；换包说明上层违反协议，直接报错便于定位。
            throw IllegalArgumentException("handleBuffer called with a new buffer before previous was consumed")
        }
        val inBuf = activeInput ?: return false

        while (true) {
            // 1) 先续写上次没写完的渲染输出（不重跑 DSP）。
            if (pcmPending) {
                val remaining = pcm.remaining()
                val written = out.writeNonBlocking(pcm, remaining)
                if (written < 0) throw writeException(written)
                if (written == 0) return false
                if (written < remaining) shortWrites++
                if (pcm.hasRemaining()) return false
                pcmPending = false
            }
            // 2) 处理输入的下一个 chunk；过程可产生 0 帧（重采样 lookahead）。
            if (inBuf.hasRemaining()) {
                pcm.clear()
                val n = p.processNext(inBuf, pcm)
                if (n > 0) {
                    pcm.flip()
                    framesWrittenSinceFlush += n
                    pcmPending = true
                }
                continue
            }
            // 3) 输入耗尽且 pending 已写空。
            activeInput = null
            return true
        }
    }

    @Throws(AudioSink.WriteException::class)
    override fun playToEndOfStream() {
        val out = output ?: run {
            ended = true
            return
        }
        val pcm = pcmOut
        if (pcmPending && pcm != null) {
            writeAllBlocking(out, pcm)
            pcmPending = false
        }
        if (pcm != null) {
            while (true) {
                pcm.clear()
                val n = pipeline.drainTail(pcm)
                if (n <= 0) break
                pcm.flip()
                framesWrittenSinceFlush += n
                writeAllBlocking(out, pcm)
            }
        }
        ended = true
    }

    override fun isEnded(): Boolean {
        if (!ended || pcmPending || activeInput != null) return false
        val out = output ?: return true
        return out.playbackHeadPosition.toLong() >= framesWrittenSinceFlush
    }

    override fun hasPendingData(): Boolean = pcmPending || activeInput != null

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) {
        this.audioSessionId = audioSessionId
    }

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {
        this.auxEffectInfo = auxEffectInfo
    }

    override fun getAudioTrackBufferSizeUs(): Long {
        val bytes = output?.bufferSizeBytes ?: 0
        if (bytes <= 0) return 0L
        return bytes.toLong() * 1_000_000L / (EngineSpec.SAMPLE_RATE * 4L)
    }

    override fun enableTunnelingV21() {
        // 2ch 模板不做 tunneling/offload。
    }

    override fun disableTunneling() {
        // 同上。
    }

    override fun setVolume(volume: Float) {
        // AudioTrack.volume 恒 1.0f；Media3/用户音量在这里进入引擎末级数字衰减（130 ms 平滑）。
        pipeline.setMasterVolume(volume)
    }

    override fun pause() {
        if (playing && configured && anchorSet) {
            pausedPositionUs = getCurrentPositionUs(false)
        }
        playing = false
        output?.pause()
    }

    override fun flush() {
        val out = output
        if (out != null) {
            out.pause()
            out.flush()
            if (playing) out.play()
        }
        activeInput = null
        pcmPending = false
        pcmOut?.clear()
        pipeline.reset()
        framesWrittenSinceFlush = 0L
        shortWrites = 0L
        anchorSet = false
        startMediaTimeUs = 0L
        clockBaseMediaUs = 0L
        playClockAnchorNs = 0L
        pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        ended = false
    }

    override fun reset() {
        output?.release()
        output = null
        pipeline.reset()
        activeInput = null
        pcmPending = false
        pcmOut?.clear()
        configured = false
        playing = false
        ended = false
        anchorSet = false
        startMediaTimeUs = 0L
        clockBaseMediaUs = 0L
        playClockAnchorNs = 0L
        pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        framesWrittenSinceFlush = 0L
        shortWrites = 0L
    }

    override fun release() {
        reset()
        listener = null
        auxEffectInfo = null
    }

    private fun writeException(errorCode: Int): AudioSink.WriteException {
        val f = format ?: Format.Builder().build()
        return AudioSink.WriteException(errorCode, f, errorCode == AudioTrack.ERROR_DEAD_OBJECT)
    }

    private fun writeAllBlocking(out: AudioOutput, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            val remaining = buffer.remaining()
            val written = out.writeBlocking(buffer, remaining)
            if (written < 0) throw writeException(written)
            if (written == 0) return
            if (written < remaining) shortWrites++
        }
    }
}
