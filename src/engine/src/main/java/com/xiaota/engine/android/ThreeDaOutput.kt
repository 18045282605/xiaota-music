package com.xiaota.engine.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.xiaota.engine.core.ThreeDaProtocol
import java.nio.ByteBuffer

/** 3DA AudioTrack 固定参数（与真车实测口径一致，供单测/诊断引用）。 */
internal object ThreeDaAudioTrackConfig {
    const val SAMPLE_RATE = ThreeDaProtocol.SAMPLE_RATE // 48000
    const val ENCODING = ThreeDaProtocol.ENCODING_3DA_16BIT // 1001
    const val CHANNEL_MASK = ThreeDaProtocol.CHANNEL_MASK // 0x000B58FC
    const val CHANNELS = ThreeDaProtocol.CHANNELS // 12
    const val FRAME_BYTES = ThreeDaProtocol.FRAME_BYTES // 24
    const val PACKET_BYTES = ThreeDaProtocol.PACKET_BYTES // 44472
    const val BUFFER_PACKETS = 6
    const val MIN_BUFFER_BYTES = PACKET_BYTES * BUFFER_PACKETS // 266,832 B ≈ 231.6 ms @ 48k
    const val DEVICE_ADDRESS_HINT = ThreeDaProtocol.DEVICE_ADDRESS_HINT // "bus10_3da_out"
    const val VOLUME = 1.0f
}

/**
 * 3DA 输出设备选择：只按 `AudioDeviceInfo.address` 是否包含 `bus10_3da_out` 命中，
 * 不写死 dev id（dev id 随开机变化，见 docs/裁决_20261220.md 修订 3）。
 */
internal object ThreeDaDeviceSelector {
    /** 返回地址列表里第一个包含 [hint] 的下标；无命中返回 -1。纯 JVM 可测。 */
    fun selectIndex(addresses: List<String>, hint: String = ThreeDaAudioTrackConfig.DEVICE_ADDRESS_HINT): Int =
        addresses.indexOfFirst { it.contains(hint) }

    /** 从真实输出设备列表中按地址查找；找不到返回 null。 */
    fun findDevice(
        audioManager: AudioManager,
        hint: String = ThreeDaAudioTrackConfig.DEVICE_ADDRESS_HINT,
    ): AudioDeviceInfo? {
        val devices = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } catch (_: Throwable) {
            null
        } ?: return null
        val idx = selectIndex(devices.map { it.address ?: "" }, hint)
        return if (idx >= 0) devices[idx] else null
    }
}

/**
 * 3DA 12ch AudioTrack 直出：固定 ENC=1001 / 48000 Hz / mask 0x000B58FC / 12ch，
 * `setPreferredDevice` 指向地址含 `bus10_3da_out` 的输出设备；建轨后 `setVolume(1.0f)` 且不再缩放
 * （缩放会破坏 3DA 包 magic，见 CON-AUDIO-013）。
 */
internal class AndroidThreeDaAudioTrackOutput private constructor(
    private val track: AudioTrack,
    override val sampleRate: Int,
    override val bufferSizeBytes: Int,
    override val deviceAddress: String?,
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
        fun open(
            context: Context,
            sampleRate: Int,
            attributes: AudioAttributes?,
            sessionId: Int,
            bufferPackets: Int = ThreeDaAudioTrackConfig.BUFFER_PACKETS,
        ): AudioOutput? {
            if (sampleRate != ThreeDaAudioTrackConfig.SAMPLE_RATE) return null
            return try {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
                val device = ThreeDaDeviceSelector.findDevice(audioManager) ?: return null
                val channelMask = ThreeDaAudioTrackConfig.CHANNEL_MASK
                val encoding = ThreeDaAudioTrackConfig.ENCODING
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
                val requested = ThreeDaAudioTrackConfig.PACKET_BYTES * bufferPackets.coerceAtLeast(1)
                val bufferBytes = maxOf(minBuf.coerceAtLeast(0), requested)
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
                // 设备按 AudioDeviceInfo.address 命中，不写死 dev id；路由结果由系统按 preferred device 选定。
                try {
                    track.setPreferredDevice(device)
                } catch (_: Throwable) {
                    track.release()
                    return null
                }
                // 硬口径：AudioTrack 自身音量恒 1.0f；用户音量走引擎末级数字衰减。
                track.setVolume(ThreeDaAudioTrackConfig.VOLUME)
                // 入参 mask 0x000B58FC 为 Java AudioFormat 12ch mask；HAL 实际打印 0x0002d63f（12 bit），
                // 不改协议，仅记录入参/实际 AudioTrack mask 与路由设备供诊断对照。
                try {
                    val actualMask = try {
                        track.format.channelMask
                    } catch (_: Throwable) {
                        channelMask
                    }
                    val routed = try {
                        track.routedDevice
                    } catch (_: Throwable) {
                        null
                    }
                    android.util.Log.i(
                        "Avtr3DA",
                        "AudioTrack built minBuf=$minBuf bufBytes=$bufferBytes requestMask=0x" +
                            Integer.toHexString(channelMask).uppercase() +
                            " actualMask=0x" + Integer.toHexString(actualMask).uppercase() +
                            " halMaskKnown=0x0002D63F" +
                            " enc=$encoding sr=$sampleRate ch=${ThreeDaAudioTrackConfig.CHANNELS} " +
                            "dev=${device.id}:${device.address} routed=${routed?.id}:${routed?.address}",
                    )
                } catch (_: Throwable) {
                }
                AndroidThreeDaAudioTrackOutput(track, sampleRate, bufferBytes, device.address)
            } catch (_: Throwable) {
                null
            }
        }
    }
}
