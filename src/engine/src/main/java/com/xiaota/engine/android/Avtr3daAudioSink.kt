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
import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import com.xiaota.engine.core.ThreeDaRenderPipeline
import java.nio.ByteBuffer

/**
 * 3DA 12ch Media3 [AudioSink]：把解码后的 PCM（PCM16/float/24bit/32bit、1–8ch、任意采样率）
 * 喂进 [ThreeDaRenderPipeline]（48 kHz → FL/FR ChannelProcessor → 音量斜坡 → LoudnessMeter → 12ch double），
 * 再用 [ThreeDaPacketizer] 组成 44,472 B 的 3DA16 包，非阻塞写 12ch AudioTrack（ENC=1001 / 48000 /
 * mask 0x000B58FC / 12ch，AudioTrack.volume 恒 1.0f）。
 *
 * 反压（#50）：`handleBuffer` 非阻塞写；写不完的整包留在 packetizer pending，已渲染但尚未组包的帧留在
 * 内部 cursor；Media3 重投同一输入包时只续写/续组包，不重跑 DSP。
 *
 * 看门狗（CON-AUDIO-006 / dd9ab10）：只在 `playing == true` 时对写阻塞计时，超过
 * [STALL_TIMEOUT_MS] = 6000 ms 抛 `WriteException(-101)`；`play()`/`pause()` 清零计时，
 * 非播放态（冷启预缓冲灌静音占位）不误判。
 *
 * 口径来源：云屿 496 移交说明（3DA 打包器与看门狗/回退设计，协议层已验证到 MCR metadata 层；
 * 真车出声仍待 probe18，本实现不把 JVM 单测当作真车出声结论）。
 */
class Avtr3daAudioSink internal constructor(
    private val outputFactory: AudioOutputFactory,
    private val nanoTime: () -> Long = System::nanoTime,
    dither: Boolean = true,
    metaFrames: Int = ThreeDaProtocol.META_FRAMES,
    payloadFrames: Int = ThreeDaProtocol.PAYLOAD_FRAMES,
    channels: Int = ThreeDaProtocol.CHANNELS,
) : AudioSink {

    @JvmOverloads
    constructor(
        context: Context,
        dither: Boolean = true,
    ) : this(DefaultAudioOutputFactory(context), System::nanoTime, dither)

    private var listener: AudioSink.Listener? = null

    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var audioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var auxEffectInfo: AuxEffectInfo? = null
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var skipSilenceEnabled: Boolean = false

    private var format: Format? = null
    private val pipeline = ThreeDaRenderPipeline(EngineSpec.SAMPLE_RATE, channels)
    private val packetizer = ThreeDaPacketizer(
        dither = dither,
        metaFrames = metaFrames,
        payloadFrames = payloadFrames,
        channels = channels,
    )
    private val channelCount: Int = channels
    private var output: AudioOutput? = null

    private var configured: Boolean = false
    private var playing: Boolean = false
    private var ended: Boolean = false
    private var activeInput: ByteBuffer? = null

    private var renderedFrames: Int = 0
    private var renderedCursor: Int = 0
    private var framesWrittenSinceFlush: Long = 0L
    private var shortWrites: Long = 0L

    private var blockedSinceNs: Long = Long.MIN_VALUE
    private var blockedRetries: Int = 0
    private var failReason: String? = null

    private var anchorSet: Boolean = false
    private var startMediaTimeUs: Long = 0L
    private var clockBaseMediaUs: Long = 0L
    private var playClockAnchorNs: Long = 0L
    private var pausedPositionUs: Long = AudioSink.CURRENT_POSITION_NOT_SET

    val packetsWritten: Long get() = packetizer.packetsBuilt
    val packetsDrained: Long get() = packetizer.packetsDrained
    val shortWriteCount: Long get() = shortWrites
    val lastFailReason: String? get() = failReason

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
            packetizer.reset()
            activeInput = null
            renderedFrames = 0
            renderedCursor = 0
            framesWrittenSinceFlush = 0L
            shortWrites = 0L
            clearStall()
            failReason = null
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
            val out = outputFactory.openThreeDa(EngineSpec.SAMPLE_RATE, androidAttrs, audioSessionId)
                ?: throw AudioSink.ConfigurationException(
                    "3DA AudioTrack open failed: device address containing " +
                        "${ThreeDaProtocol.DEVICE_ADDRESS_HINT} / ENC=${ThreeDaProtocol.ENCODING_3DA_16BIT} / " +
                        "${ThreeDaProtocol.SAMPLE_RATE} / ${ThreeDaProtocol.CHANNELS}ch",
                    inputFormat,
                )
            output = out
            out.flush()
            configured = true
            if (playing) out.play()
        } catch (e: AudioSink.ConfigurationException) {
            output?.release()
            output = null
            throw e
        } catch (t: Throwable) {
            output?.release()
            output = null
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
            val elapsedUs = if (playClockAnchorNs != 0L) {
                ((nanoTime() - playClockAnchorNs) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            val fromClock = (clockBaseMediaUs - startMediaTimeUs).coerceAtLeast(0L) + elapsedUs
            if (fromClock > writtenUs) writtenUs else fromClock
        }
        return (startMediaTimeUs + progressedUs).coerceAtMost(endUs)
    }

    override fun play() {
        clearStall()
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
                playClockAnchorNs = nanoTime()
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
        val currentActive = activeInput
        if (currentActive == null) {
            activeInput = inputBuffer
            if (!anchorSet) {
                startMediaTimeUs = if (presentationTimeUs > 0L) presentationTimeUs else 0L
                clockBaseMediaUs = startMediaTimeUs
                playClockAnchorNs = if (playing) nanoTime() else 0L
                pausedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
                anchorSet = true
            }
            ended = false
        } else if (currentActive !== inputBuffer) {
            throw IllegalArgumentException("handleBuffer called with a new buffer before previous was consumed")
        }
        val inBuf = activeInput ?: return false

        while (true) {
            // 1) 先续写上次没写完的整包（不重跑 DSP、不重推帧）。
            if (packetizer.hasPending()) {
                val pending = packetizer.pendingBuffer()
                if (pending == null) {
                    packetizer.markPendingConsumed()
                    continue
                }
                val remaining = pending.remaining()
                val written = out.writeNonBlocking(pending, remaining)
                if (written < 0) {
                    failReason = "3DA write failed code=$written"
                    throw writeException(written)
                }
                if (written == 0) {
                    checkStall()
                    return false
                }
                clearStall()
                if (written < remaining) shortWrites++
                if (pending.hasRemaining()) return false
                packetizer.markPendingConsumed()
                continue
            }
            // 2) 继续把已渲染的 12ch 帧推进打包器；满 1024 帧即封包并回到 1) 写包。
            if (renderedCursor < renderedFrames) {
                val base = renderedCursor * channelCount
                renderedCursor++
                framesWrittenSinceFlush++
                val complete = packetizer.pushFrame(p.outFrames, base)
                if (complete) continue
                continue
            }
            renderedFrames = 0
            renderedCursor = 0
            // 3) 处理输入的下一个 chunk；重采样 lookahead 可能产生 0 帧。
            if (inBuf.hasRemaining()) {
                val n = p.processNext(inBuf)
                if (n > 0) {
                    renderedFrames = n
                    renderedCursor = 0
                }
                continue
            }
            // 4) 输入耗尽且 pending 已写空。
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
        writePendingBlocking(out)
        while (true) {
            val n = pipeline.drainTail()
            if (n <= 0) break
            var f = 0
            while (f < n) {
                if (packetizer.hasPending()) writePendingBlocking(out)
                val complete = packetizer.pushFrame(pipeline.outFrames, f * channelCount)
                framesWrittenSinceFlush++
                f++
                if (complete) writePendingBlocking(out)
            }
        }
        if (packetizer.hasPending()) writePendingBlocking(out)
        if (packetizer.hasPartial()) {
            packetizer.padTailToPacket()
            writePendingBlocking(out)
        }
        ended = true
    }

    private fun writePendingBlocking(out: AudioOutput) {
        val pending = packetizer.pendingBuffer() ?: return
        while (pending.hasRemaining()) {
            val remaining = pending.remaining()
            val written = out.writeBlocking(pending, remaining)
            if (written < 0) {
                failReason = "3DA write failed code=$written"
                throw writeException(written)
            }
            if (written == 0) return
            if (written < remaining) shortWrites++
        }
        packetizer.markPendingConsumed()
    }

    override fun isEnded(): Boolean {
        if (!ended || hasPendingData()) return false
        val out = output ?: return true
        return out.playbackHeadPosition.toLong() >= framesWrittenSinceFlush
    }

    override fun hasPendingData(): Boolean =
        packetizer.hasPending() || renderedCursor < renderedFrames || activeInput != null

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
        return bytes.toLong() * 1_000_000L / (EngineSpec.SAMPLE_RATE * ThreeDaProtocol.FRAME_BYTES.toLong())
    }

    override fun enableTunnelingV21() {
        // 3DA 直出不做 tunneling/offload。
    }

    override fun disableTunneling() {
        // 同上。
    }

    override fun setVolume(volume: Float) {
        // AudioTrack.volume 恒 1.0f；音量走引擎末级数字衰减（130 ms 平滑）。
        pipeline.setMasterVolume(volume)
    }

    override fun pause() {
        clearStall()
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
        renderedFrames = 0
        renderedCursor = 0
        pipeline.reset()
        packetizer.reset()
        framesWrittenSinceFlush = 0L
        shortWrites = 0L
        clearStall()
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
        packetizer.reset()
        activeInput = null
        renderedFrames = 0
        renderedCursor = 0
        configured = false
        playing = false
        ended = false
        clearStall()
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

    private fun checkStall() {
        if (!playing) {
            clearStall()
            return
        }
        val now = nanoTime()
        if (blockedSinceNs == Long.MIN_VALUE) blockedSinceNs = now
        blockedRetries++
        val elapsedMs = (now - blockedSinceNs) / 1_000_000L
        if (elapsedMs > STALL_TIMEOUT_MS) {
            failReason = "write stalled ${elapsedMs}ms retries=$blockedRetries playing=$playing"
            throw writeException(ERROR_STALL)
        }
    }

    private fun clearStall() {
        blockedSinceNs = Long.MIN_VALUE
        blockedRetries = 0
    }

    private fun writeException(errorCode: Int): AudioSink.WriteException {
        val f = format ?: Format.Builder().build()
        return AudioSink.WriteException(errorCode, f, errorCode == AudioTrack.ERROR_DEAD_OBJECT)
    }

    companion object {
        const val STALL_TIMEOUT_MS: Long = 6_000L
        const val ERROR_STALL: Int = -101
    }
}
