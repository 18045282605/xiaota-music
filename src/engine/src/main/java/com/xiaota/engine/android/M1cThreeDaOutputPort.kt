package com.xiaota.engine.android

import android.content.Context
import android.util.Log
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.bus16.EngineOutputPort
import com.xiaota.engine.core.ThreeDaProtocol
import java.nio.ByteBuffer

/**
 * 16ch 内部母线内核 → M1c 12ch 3DA 输出路径的薄适配器（不重复实现 12ch sink）：
 *
 *  - 建轨完全复用 M1c [AudioOutputFactory.openThreeDa]（真机即 [AndroidThreeDaAudioTrackOutput]：
 *    ENC=1001 / 48000 / MASK=0x000B58FC / 12ch / 按 address 含 `bus10_3da_out` 选设备，
 *    建轨日志已打印 requestMask/actualMask/HAL mask 供 485 复核）；
 *  - 打包复用 M1c [com.xiaota.engine.core.ThreeDaPacketizer]（本适配器只写 44,472 B 完整 12ch 包）；
 *  - 任何非 44,472 B 包（含实车 16ch 实验包 52,704 B / 1647 帧 / frame1=19840）一律拒绝，
 *    主输出永远 12ch，禁止向 `bus10_3da_out` 写 16ch 包。
 */
class M1cThreeDaOutputPort internal constructor(
    private val outputFactory: AudioOutputFactory,
    private val logger: (String) -> Unit,
) : EngineOutputPort {

    @JvmOverloads
    constructor(context: Context? = null, logger: ((String) -> Unit)? = null) : this(
        DefaultAudioOutputFactory(context),
        logger ?: { msg ->
            try {
                Log.i(TAG, msg)
            } catch (_: Throwable) {
            }
            Unit
        },
    )

    private var output: AudioOutput? = null
    private var pending: ByteBuffer? = null
    private var opened = false

    var lastDeviceAddress: String? = null
        private set

    override val isReady: Boolean get() = opened && output != null
    override val isPlaying: Boolean get() = output != null && opened

    override fun open(route: OutputRoute): Boolean {
        if (route != OutputRoute.THREE_DA_12CH) return false
        release()
        val out = outputFactory.openThreeDa(
            ThreeDaAudioTrackConfig.SAMPLE_RATE,
            null,
            0,
        ) ?: return false
        output = out
        opened = true
        lastDeviceAddress = out.deviceAddress
        logger(
            "M1cThreeDaOutputPort opened: rate=${ThreeDaAudioTrackConfig.SAMPLE_RATE} " +
                "ch=${ThreeDaAudioTrackConfig.CHANNELS} enc=${ThreeDaAudioTrackConfig.ENCODING} " +
                "mask=0x${Integer.toHexString(ThreeDaAudioTrackConfig.CHANNEL_MASK).uppercase()} " +
                "halMaskKnown=0x0002D63F device=${out.deviceAddress ?: "null"} " +
                "packetBytes=${ThreeDaAudioTrackConfig.PACKET_BYTES}",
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
     * 非阻塞写一个 44,472 B 的 12ch 3DA 包；未写完的字节留在 pending，重投同一包只续写。
     * 长度不是 44,472 B（例如 16ch 实验包 52,704 B）直接拒绝。
     */
    fun writePacket(packet: ByteBuffer, blocking: Boolean = false): Int {
        val out = output ?: return -1
        var buf = pending
        if (buf == null) {
            if (packet.remaining() != ThreeDaProtocol.PACKET_BYTES) {
                throw IllegalArgumentException(
                    "3DA main output only accepts ${ThreeDaProtocol.PACKET_BYTES}-byte 12ch packets, " +
                        "got ${packet.remaining()} (16ch car protocol 52,704 B must not be emitted here)",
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
