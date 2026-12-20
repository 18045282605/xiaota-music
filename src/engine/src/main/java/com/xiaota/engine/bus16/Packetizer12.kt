package com.xiaota.engine.bus16

import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import java.nio.ByteBuffer

/**
 * 12ch 3DA 打包器封装：完全复用现有 [ThreeDaPacketizer]（44,472 B / 包、header、magic、
 * payload 计数、量化 clamp/round 均不变）。16ch 内部母线在进入本类前已经混成 12ch。
 */
class Packetizer12(
    dither: Boolean = false,
    seed: Int = 0x5EED1234,
) {
    private val delegate = ThreeDaPacketizer(dither = dither, seed = seed)
    private val scratch = DoubleArray(ThreeDaProtocol.CHANNELS)

    val packetsBuilt: Long get() = delegate.packetsBuilt
    val packetsDrained: Long get() = delegate.packetsDrained

    fun reset() = delegate.reset()
    fun hasPending(): Boolean = delegate.hasPending()
    fun hasPartial(): Boolean = delegate.hasPartial()
    fun pendingBuffer(): ByteBuffer? = delegate.pendingBuffer()
    fun pendingRemaining(): Int = delegate.pendingRemaining()
    fun markPendingConsumed() = delegate.markPendingConsumed()
    fun padTailToPacket(): Boolean = delegate.padTailToPacket()
    fun drainTo(dst: ByteArray): Int = delegate.drainTo(dst)

    /** 喂入一帧 12ch double 样本（范围约 ±1）。 */
    fun pushFrame(frame: DoubleArray, offset: Int = 0): Boolean = delegate.pushFrame(frame, offset)

    /** 喂入一帧 12ch float32 样本；转换为 double 后交给现有量化路径。 */
    fun pushFrameFloat(frame: FloatArray, offset: Int = 0): Boolean {
        for (c in 0 until ThreeDaProtocol.CHANNELS) {
            scratch[c] = frame[offset + c].toDouble()
        }
        return delegate.pushFrame(scratch, 0)
    }

    /** 从 12 条平面通道的第 [index] 帧取样本打包（零分配）。 */
    fun pushFramePlanes(planes: Array<FloatArray>, index: Int): Boolean {
        for (c in 0 until ThreeDaProtocol.CHANNELS) {
            scratch[c] = planes[c][index].toDouble()
        }
        return delegate.pushFrame(scratch, 0)
    }
}
