package com.xiaota.engine.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.xiaota.engine.api.EngineSpec
import java.nio.ByteBuffer

/**
 * PCM 输出后端抽象：真机由 [AndroidAudioTrackOutput]（2ch）/[AndroidThreeDaAudioTrackOutput]（3DA 12ch）
 * 直出 AudioTrack；JVM 单测（Android stub 环境 SDK_INT=0）用 [VirtualAudioOutput] 兜底，
 * 测试也可注入自定义 [AudioOutputFactory]。
 */
internal interface AudioOutput {
    val sampleRate: Int
    val bufferSizeBytes: Int
    val playbackHeadPosition: Int
    val underrunCount: Int

    /** 3DA 路由命中的输出设备地址（`AudioDeviceInfo.address`）；2ch/虚拟后端为 null。 */
    val deviceAddress: String? get() = null

    fun play(): Boolean
    fun pause()
    fun flush()
    fun stop()
    fun release()

    /** 非阻塞写；返回实际写入字节数（≥0）或 AudioTrack 负错误码。 */
    fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int

    /** 阻塞写；返回实际写入字节数（≥0）或 AudioTrack 负错误码。 */
    fun writeBlocking(buffer: ByteBuffer, size: Int): Int
}

internal interface AudioOutputFactory {
    fun open(sampleRate: Int, attributes: AudioAttributes?, sessionId: Int): AudioOutput?

    /**
     * 打开 3DA 12ch 输出（ENC=1001 / 48 kHz / mask 0x000B58FC / 按 address 选 `bus10_3da_out`）。
     * 返回 null 表示设备不存在或建轨失败；默认实现返回 null，保持既有 2ch 假工厂兼容。
     */
    fun openThreeDa(sampleRate: Int, attributes: AudioAttributes?, sessionId: Int): AudioOutput? = null
}

/**
 * 默认输出工厂：真机（SDK_INT > 0）走 AudioTrack；JVM 单测的 Android stub 环境（SDK_INT == 0）
 * 返回虚拟后端，保持契约生命周期与诊断在无设备/无模拟器的单测里也可运行。
 * 3DA 输出需要 [Context] 读取 `AudioManager.getDevices`，无设备/stub 环境返回 null。
 */
internal class DefaultAudioOutputFactory(private val context: Context? = null) : AudioOutputFactory {
    override fun open(sampleRate: Int, attributes: AudioAttributes?, sessionId: Int): AudioOutput? {
        if (Build.VERSION.SDK_INT == 0) return VirtualAudioOutput(sampleRate)
        return AndroidAudioTrackOutput.open(sampleRate, attributes, sessionId)
    }

    override fun openThreeDa(sampleRate: Int, attributes: AudioAttributes?, sessionId: Int): AudioOutput? {
        if (Build.VERSION.SDK_INT == 0) return null
        val ctx = context ?: return null
        return AndroidThreeDaAudioTrackOutput.open(ctx, sampleRate, attributes, sessionId)
    }
}

/**
 * 2ch AudioTrack 直出：固定 PCM16（契约 §7 输出位深）/ [EngineSpec.SAMPLE_RATE] 48 kHz / STEREO。
 * 建轨后显式 `setVolume(1.0f)`，此后不再缩放（CON-AUDIO-013）；用户音量由引擎末级数字衰减处理。
 */
internal class AndroidAudioTrackOutput private constructor(
    private val track: AudioTrack,
    override val sampleRate: Int,
    override val bufferSizeBytes: Int,
) : AudioOutput {

    override val playbackHeadPosition: Int
        get() = try {
            track.playbackHeadPosition
        } catch (_: Throwable) {
            0
        }

    override val underrunCount: Int
        get() = try {
            track.underrunCount
        } catch (_: Throwable) {
            0
        }

    override fun play(): Boolean = try {
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        true
    } catch (_: Throwable) {
        false
    }

    override fun pause() {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
        } catch (_: Throwable) {
        }
    }

    override fun flush() {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.flush()
        } catch (_: Throwable) {
        }
    }

    override fun stop() {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.flush()
            track.stop()
        } catch (_: Throwable) {
        }
    }

    override fun release() {
        try {
            track.release()
        } catch (_: Throwable) {
        }
    }

    override fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int {
        val n = minOf(size, buffer.remaining())
        if (n <= 0) return 0
        return try {
            track.write(buffer, n, AudioTrack.WRITE_NON_BLOCKING)
        } catch (_: Throwable) {
            AudioTrack.ERROR_INVALID_OPERATION
        }
    }

    override fun writeBlocking(buffer: ByteBuffer, size: Int): Int {
        val n = minOf(size, buffer.remaining())
        if (n <= 0) return 0
        return try {
            track.write(buffer, n, AudioTrack.WRITE_BLOCKING)
        } catch (_: Throwable) {
            AudioTrack.ERROR_INVALID_OPERATION
        }
    }

    companion object {
        private const val MIN_BUFFER_BYTES = 16 * 1024 // ≈ 85 ms @ 48k/2ch/PCM16，避免过小缓冲抖动

        fun open(sampleRate: Int, attributes: AudioAttributes?, sessionId: Int): AudioOutput? {
            return try {
                val channelMask = AudioFormat.CHANNEL_OUT_STEREO
                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
                if (minBuf <= 0) return null
                val bufferBytes = maxOf(minBuf, MIN_BUFFER_BYTES)
                val attrs = attributes ?: AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build()
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (sessionId != 0) builder.setSessionId(sessionId)
                val track = builder.build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return null
                }
                // 硬口径：AudioTrack 自身音量恒 1.0f；用户音量走引擎末级数字衰减。
                track.setVolume(1.0f)
                AndroidAudioTrackOutput(track, sampleRate, bufferBytes)
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/** JVM 单测/无设备兜底：消费写入字节并模拟播放头推进，不产生真实声音。 */
internal class VirtualAudioOutput(override val sampleRate: Int = EngineSpec.SAMPLE_RATE) : AudioOutput {
    var bytesWritten: Long = 0L
        private set
    private var playing = false
    private var frozenHeadFrames = 0

    override val bufferSizeBytes: Int = 0
    override val underrunCount: Int = 0

    override val playbackHeadPosition: Int
        get() {
            if (!playing) return frozenHeadFrames
            val frames = (bytesWritten / 4L).toInt()
            frozenHeadFrames = frames
            return frames
        }

    override fun play(): Boolean {
        playing = true
        return true
    }

    override fun pause() {
        if (playing) frozenHeadFrames = (bytesWritten / 4L).toInt()
        playing = false
    }

    override fun flush() {
        bytesWritten = 0L
        frozenHeadFrames = 0
    }

    override fun stop() {
        playing = false
        flush()
    }

    override fun release() {
        playing = false
    }

    override fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int {
        val n = minOf(size, buffer.remaining())
        if (n <= 0) return 0
        buffer.position(buffer.position() + n)
        bytesWritten += n.toLong()
        return n
    }

    override fun writeBlocking(buffer: ByteBuffer, size: Int): Int = writeNonBlocking(buffer, size)
}
