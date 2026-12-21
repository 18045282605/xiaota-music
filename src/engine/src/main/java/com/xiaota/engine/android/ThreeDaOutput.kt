package com.xiaota.engine.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
 * 3DA 建轨首包预填与空闲保活参数（REALCAR-001 ISSUE-01）：
 *  - 冷启建轨后 AudioTrack 立即 play 但无数据时，AudioFlinger 约 1.8–3 s 会按 buffer timeout 摘轨
 *    （`onAudioException -1003` / `dead IAudioTrack`）；建轨后先同步预填至少 2 个合法 44,472 B 静音包，
 *    播放期间应用无写入超过 [KEEPALIVE_IDLE_MS] 时由保活线程用静音包维持缓冲。
 *  - 静音包由现有 [ThreeDaPacketizer]（dither=false）生成，不改 3DA 协议。
 */
internal object ThreeDaSilence {
    const val PREFILL_PACKETS = 2
    const val KEEPALIVE_INTERVAL_MS = 10L
    const val KEEPALIVE_IDLE_MS = 40L
    const val KEEPALIVE_MAX_PACKETS_PER_TICK = 2

    val packetBytes: ByteArray by lazy { buildPacket() }

    fun buildPacket(): ByteArray {
        val packetizer = ThreeDaPacketizer(dither = false)
        val silenceFrame = DoubleArray(packetizer.channels)
        repeat(packetizer.payloadFrames) {
            packetizer.pushFrame(silenceFrame, 0)
        }
        val pending = packetizer.pendingBuffer()
            ?: error("3DA silence packetizer produced no pending packet")
        val n = pending.remaining()
        require(n == ThreeDaAudioTrackConfig.PACKET_BYTES) {
            "unexpected 3DA silence packet size: $n"
        }
        val out = ByteArray(n)
        pending.duplicate().get(out)
        return out
    }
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

    private val writeLock = Any()
    private val prefillPackets: Int = minOf(
        ThreeDaSilence.PREFILL_PACKETS,
        maxOf(1, bufferSizeBytes / ThreeDaAudioTrackConfig.PACKET_BYTES),
    )
    private val silenceBytes: ByteArray = ThreeDaSilence.packetBytes
    private val silenceBuffer: ByteBuffer = ByteBuffer.allocateDirect(silenceBytes.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .also { buf ->
            buf.put(silenceBytes)
            buf.flip()
        }

    private var totalBytesWritten: Long = 0L
    private var prefillWritten: Boolean = false
    private var lastAppWriteNs: Long = 0L
    @Volatile
    private var playing: Boolean = false
    @Volatile
    private var released: Boolean = false
    @Volatile
    private var keepAliveThread: Thread? = null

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
        val started = synchronized(writeLock) {
            if (released) {
                false
            } else if (!prefillLocked()) {
                false
            } else {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                playing = true
                true
            }
        }
        if (started) startKeepAlive()
        started
    } catch (_: Throwable) {
        false
    }

    override fun pause() {
        stopKeepAlive()
        synchronized(writeLock) {
            playing = false
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            } catch (_: Throwable) {
            }
        }
    }

    override fun flush() {
        stopKeepAlive()
        synchronized(writeLock) {
            playing = false
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
            } catch (_: Throwable) {
            }
            prefillWritten = false
            totalBytesWritten = 0L
            silenceBuffer.position(0)
        }
    }

    override fun stop() {
        stopKeepAlive()
        synchronized(writeLock) {
            playing = false
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
                track.stop()
            } catch (_: Throwable) {
            }
            prefillWritten = false
            totalBytesWritten = 0L
            silenceBuffer.position(0)
        }
    }

    override fun release() {
        stopKeepAlive()
        synchronized(writeLock) {
            if (released) return
            released = true
            playing = false
            try {
                track.release()
            } catch (_: Throwable) {
            }
        }
    }

    override fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int {
        val n = minOf(size, buffer.remaining())
        if (n <= 0) return 0
        return synchronized(writeLock) {
            if (released) return@synchronized AudioTrack.ERROR_INVALID_OPERATION
            finishKeepAlivePartialLocked()
            val w = try {
                track.write(buffer, n, AudioTrack.WRITE_NON_BLOCKING)
            } catch (_: Throwable) {
                AudioTrack.ERROR_INVALID_OPERATION
            }
            if (w > 0) recordAppWriteLocked(w)
            w
        }
    }

    override fun writeBlocking(buffer: ByteBuffer, size: Int): Int {
        val n = minOf(size, buffer.remaining())
        if (n <= 0) return 0
        return synchronized(writeLock) {
            if (released) return@synchronized AudioTrack.ERROR_INVALID_OPERATION
            finishKeepAlivePartialLocked()
            val w = try {
                track.write(buffer, n, AudioTrack.WRITE_BLOCKING)
            } catch (_: Throwable) {
                AudioTrack.ERROR_INVALID_OPERATION
            }
            if (w > 0) recordAppWriteLocked(w)
            w
        }
    }

    private fun recordAppWriteLocked(bytes: Int) {
        totalBytesWritten += bytes.toLong()
        lastAppWriteNs = System.nanoTime()
    }

    /** 建轨后同步预填：在 play() 前先塞入合法静音包，避免冷启空轨被 AudioFlinger 按 buffer timeout 摘除。 */
    internal fun prefillForOpen(): Boolean = synchronized(writeLock) {
        if (released) false else prefillLocked()
    }

    private fun prefillLocked(): Boolean {
        if (prefillWritten) return true
        // 暂停态下应用可能已先写入数据（例如 Media3 configure 后、play 前投包）；
        // 此时缓冲已有合法包，不能再阻塞补静音（否则缓冲满 + 未 play 会卡死）。
        if (totalBytesWritten > 0L) {
            lastAppWriteNs = System.nanoTime()
            prefillWritten = true
            return true
        }
        repeat(prefillPackets) {
            if (!writeSilencePacketBlockingLocked()) return false
        }
        lastAppWriteNs = System.nanoTime()
        prefillWritten = true
        return true
    }

    private fun writeSilencePacketBlockingLocked(): Boolean {
        if (silenceBuffer.position() == silenceBytes.size) silenceBuffer.position(0)
        var guard = 0
        while (silenceBuffer.hasRemaining()) {
            val remaining = silenceBuffer.remaining()
            val w = try {
                track.write(silenceBuffer, remaining, AudioTrack.WRITE_BLOCKING)
            } catch (_: Throwable) {
                -1
            }
            if (w <= 0) {
                silenceBuffer.position(0)
                return false
            }
            totalBytesWritten += w.toLong()
            if (++guard > 64) {
                silenceBuffer.position(0)
                return false
            }
        }
        silenceBuffer.position(0)
        return true
    }

    /**
     * 应用写入前若保活线程只写入了半个静音包，先把剩余字节补齐，保证后续 44,472 B 包边界不错位。
     */
    private fun finishKeepAlivePartialLocked() {
        if (silenceBuffer.position() == 0) return
        var guard = 0
        while (silenceBuffer.position() > 0) {
            val remaining = silenceBuffer.remaining()
            if (remaining <= 0) {
                silenceBuffer.position(0)
                return
            }
            val w = try {
                track.write(silenceBuffer, remaining, AudioTrack.WRITE_BLOCKING)
            } catch (_: Throwable) {
                -1
            }
            if (w <= 0) {
                silenceBuffer.position(0)
                return
            }
            totalBytesWritten += w.toLong()
            if (!silenceBuffer.hasRemaining()) silenceBuffer.position(0)
            if (++guard > 64) {
                silenceBuffer.position(0)
                return
            }
        }
    }

    private fun startKeepAlive() {
        if (released) return
        val existing = keepAliveThread
        if (existing != null && existing.isAlive) return
        val thread = Thread({ keepAliveLoop() }, "Xiaota3DA-keepalive")
        thread.isDaemon = true
        keepAliveThread = thread
        thread.start()
    }

    private fun stopKeepAlive() {
        val thread = keepAliveThread
        keepAliveThread = null
        thread?.interrupt()
    }

    private fun keepAliveLoop() {
        val self = Thread.currentThread()
        while (!self.isInterrupted && keepAliveThread === self && !released) {
            try {
                Thread.sleep(ThreeDaSilence.KEEPALIVE_INTERVAL_MS)
            } catch (_: InterruptedException) {
                break
            }
            if (keepAliveThread !== self) break
            pumpKeepAlive(self)
        }
    }

    private fun pumpKeepAlive(self: Thread) {
        synchronized(writeLock) {
            if (released || !playing || keepAliveThread !== self) return
            val idleNs = System.nanoTime() - lastAppWriteNs
            if (idleNs < ThreeDaSilence.KEEPALIVE_IDLE_MS * 1_000_000L) return
            // 应用写到一半包（非 44,472 B 对齐）时不插静音，避免破坏 3DA 包边界。
            if (silenceBuffer.position() == 0 &&
                totalBytesWritten % ThreeDaAudioTrackConfig.PACKET_BYTES != 0L
            ) {
                return
            }
            var packets = 0
            while (packets < ThreeDaSilence.KEEPALIVE_MAX_PACKETS_PER_TICK && keepAliveThread === self) {
                val remaining = silenceBuffer.remaining()
                if (remaining <= 0) {
                    silenceBuffer.position(0)
                    continue
                }
                val w = try {
                    track.write(silenceBuffer, remaining, AudioTrack.WRITE_NON_BLOCKING)
                } catch (_: Throwable) {
                    -1
                }
                if (w <= 0) {
                    if (w < 0) keepAliveThread = null
                    return
                }
                totalBytesWritten += w.toLong()
                if (!silenceBuffer.hasRemaining()) {
                    silenceBuffer.position(0)
                    packets++
                } else {
                    // 缓冲已满/只写入部分：下个 tick 续写剩余字节（应用写入前会先补齐该包）。
                    return
                }
            }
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
                val output = AndroidThreeDaAudioTrackOutput(track, sampleRate, bufferBytes, device.address)
                if (!output.prefillForOpen()) {
                    output.release()
                    return null
                }
                output
            } catch (_: Throwable) {
                null
            }
        }
    }
}
