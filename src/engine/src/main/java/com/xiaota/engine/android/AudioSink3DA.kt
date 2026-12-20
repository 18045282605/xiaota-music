package com.xiaota.engine.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.bus16.EngineOutputPort
import com.xiaota.engine.core.ThreeDaProtocol
import java.nio.ByteBuffer

/** 3DA 输出建轨参数（协议常量全部来自 [ThreeDaProtocol]，不重新发明协议）。 */
data class ThreeDaSinkConfig(
    val sampleRate: Int = ThreeDaProtocol.SAMPLE_RATE,
    val channelCount: Int = ThreeDaProtocol.CHANNELS,
    val encoding: Int = ThreeDaProtocol.ENCODING_3DA_16BIT,
    val channelMask: Int = ThreeDaProtocol.CHANNEL_MASK,
    val deviceAddressHint: String = ThreeDaProtocol.DEVICE_ADDRESS_HINT,
    val packetBytes: Int = ThreeDaProtocol.PACKET_BYTES,
)

internal interface ThreeDaAudioOutput {
    val sampleRate: Int
    val channelCount: Int
    val encoding: Int
    val channelMask: Int
    /** AudioTrack.getChannelConfiguration() 实际值（用于 485 复核日志；HAL 侧另报 0x0002d63f）。 */
    val channelConfiguration: Int
    val bufferSizeBytes: Int
    val playbackHeadPosition: Int
    val underrunCount: Int
    val isPlaying: Boolean

    fun play(): Boolean
    fun pause()
    fun flush()
    fun stop()
    fun release()
    fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int
    fun writeBlocking(buffer: ByteBuffer, size: Int): Int
}

internal fun interface ThreeDaAudioOutputFactory {
    fun open(config: ThreeDaSinkConfig, log: (String) -> Unit): ThreeDaAudioOutput?
}

/**
 * 3DA 12ch 直出 sink：ENC=1001、MASK=0x000B58FC、设备 `bus10_3da_out`（按 address 查找，不写死 dev id）。
 *
 * 硬约束：
 *  - 只接受 44,472 B 的 12ch 包；任何 16ch 包/错误长度直接拒绝（16ch 只在引擎内部母线存在）。
 *  - AudioTrack.volume 恒 1.0f；不修改 ENC/MASK/CH/FS/META/HDR/PAYLOAD。
 *  - 建轨时记录 getChannelConfiguration()/实际 mask（供 485 复核；HAL 报 0x0002d63f 是 12 bit）。
 *  - 音频线程不分配、不打日志；日志只在建轨/控制路径。
 */
class AudioSink3DA internal constructor(
    private val outputFactory: ThreeDaAudioOutputFactory,
    private val logger: (String) -> Unit,
) : EngineOutputPort {

    @JvmOverloads
    constructor(context: Context? = null, logger: ((String) -> Unit)? = null) : this(
        DefaultThreeDaAudioOutputFactory(context),
        logger ?: { msg ->
            try {
                Log.i(TAG, msg)
            } catch (_: Throwable) {
            }
            Unit
        },
    )

    private var output: ThreeDaAudioOutput? = null
    private var pending: ByteBuffer? = null
    private var opened = false

    var lastConfig: ThreeDaSinkConfig? = null
        private set
    var lastActualChannelConfiguration: Int = 0
        private set

    override val isReady: Boolean get() = opened && output != null
    override val isPlaying: Boolean get() = output?.isPlaying ?: false

    override fun open(route: OutputRoute): Boolean {
        if (route != OutputRoute.THREE_DA_12CH) return false
        release()
        val config = ThreeDaSinkConfig()
        val out = outputFactory.open(config) { msg -> logger(msg) } ?: return false
        output = out
        lastConfig = config
        lastActualChannelConfiguration = out.channelConfiguration
        opened = true
        logger(
            "AudioSink3DA opened: rate=${config.sampleRate} ch=${config.channelCount} " +
                "enc=${config.encoding} mask=0x${Integer.toHexString(config.channelMask).uppercase()} " +
                "actualMask=0x${Integer.toHexString(out.channelConfiguration).uppercase()} " +
                "device=${config.deviceAddressHint} packetBytes=${config.packetBytes}",
        )
        return true
    }

    override fun start(): Boolean {
        val out = output ?: return false
        return try {
            out.play()
        } catch (_: Throwable) {
            false
        }
    }

    override fun pause() {
        output?.pause()
    }

    override fun flush() {
        output?.flush()
        pending = null
    }

    override fun stop() {
        output?.stop()
        pending = null
    }

    override fun release() {
        val out = output
        output = null
        pending = null
        opened = false
        try {
            out?.release()
        } catch (_: Throwable) {
        }
    }

    /**
     * 非阻塞写一个 3DA 12ch 包（44,472 B）。未写完的字节留在 pending，重投同一包只续写。
     * 长度不是 44,472 B 的包（包括任何 16ch 包）直接拒绝。
     */
    fun writePacket(packet: ByteBuffer, blocking: Boolean = false): Int {
        val out = output ?: return -1
        var buf = pending
        if (buf == null) {
            if (packet.remaining() != ThreeDaProtocol.PACKET_BYTES) {
                throw IllegalArgumentException(
                    "3DA sink only accepts ${ThreeDaProtocol.PACKET_BYTES}-byte 12ch packets, got ${packet.remaining()}",
                )
            }
            pending = packet
            buf = packet
        }
        val n = if (blocking) out.writeBlocking(buf, buf.remaining()) else out.writeNonBlocking(buf, buf.remaining())
        if (n < 0) return n
        if (!buf.hasRemaining()) pending = null
        return n
    }

    fun playbackHeadPosition(): Int = output?.playbackHeadPosition ?: 0
    fun underrunCount(): Int = output?.underrunCount ?: 0

    companion object {
        const val TAG = "Xiaota3DA"
        val EXPECTED_PACKET_BYTES: Int = ThreeDaProtocol.PACKET_BYTES
        val EXPECTED_ENCODING: Int = ThreeDaProtocol.ENCODING_3DA_16BIT
        val EXPECTED_CHANNEL_MASK: Int = ThreeDaProtocol.CHANNEL_MASK
        const val EXPECTED_CHANNELS: Int = ThreeDaProtocol.CHANNELS
        const val EXPECTED_SAMPLE_RATE: Int = ThreeDaProtocol.SAMPLE_RATE
        const val DEVICE_ADDRESS_HINT: String = ThreeDaProtocol.DEVICE_ADDRESS_HINT
    }
}

/** 默认 3DA AudioTrack 工厂：按 AudioDeviceInfo.address 含 `bus10_3da_out` 查找设备。 */
internal class DefaultThreeDaAudioOutputFactory(private val context: Context?) : ThreeDaAudioOutputFactory {
    override fun open(config: ThreeDaSinkConfig, log: (String) -> Unit): ThreeDaAudioOutput? {
        if (context == null || Build.VERSION.SDK_INT == 0) return null
        return try {
            val am = context.getSystemService(AudioManager::class.java) ?: return null
            val device = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.address?.contains(config.deviceAddressHint) == true }
            if (device == null) {
                log("3DA device not found by address hint '${config.deviceAddressHint}'")
                return null
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(config.encoding)
                .setSampleRate(config.sampleRate)
                .setChannelMask(config.channelMask)
                .build()
            val minBuf = AudioTrack.getMinBufferSize(config.sampleRate, config.channelMask, config.encoding)
            val bufferBytes = maxOf(minBuf.coerceAtLeast(0), config.packetBytes * 4)
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return null
            }
            track.setPreferredDevice(device)
            // 硬口径：AudioTrack.volume 恒 1.0f
            track.setVolume(1.0f)
            val actualMask = try {
                track.channelConfiguration
            } catch (_: Throwable) {
                config.channelMask
            }
            AndroidThreeDaAudioOutput(track, config, actualMask)
        } catch (t: Throwable) {
            log("3DA AudioTrack open failed: ${t.message}")
            null
        }
    }
}

private class AndroidThreeDaAudioOutput(
    private val track: AudioTrack,
    private val config: ThreeDaSinkConfig,
    override val channelConfiguration: Int,
) : ThreeDaAudioOutput {
    override val sampleRate: Int = config.sampleRate
    override val channelCount: Int = config.channelCount
    override val encoding: Int = config.encoding
    override val channelMask: Int = config.channelMask
    override val bufferSizeBytes: Int = 0
    override val playbackHeadPosition: Int
        get() = try { track.playbackHeadPosition } catch (_: Throwable) { 0 }
    override val underrunCount: Int
        get() = try { track.underrunCount } catch (_: Throwable) { 0 }
    override val isPlaying: Boolean
        get() = try { track.playState == AudioTrack.PLAYSTATE_PLAYING } catch (_: Throwable) { false }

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
}
