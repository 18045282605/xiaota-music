package com.xiaota.engine.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 12ch double → 3DA16 44,472 B 包（口径对齐云屿 496 基线 ThreeDaPacketizer，与 484 真车结论一致，
 * 行为逐位一致；协议层已验证到 MCR metadata 层，真车出声仍待 probe18）。
 *
 * 两个 direct buffer 轮换：
 *  - fill    ：正在拼的包（先 copy 19,896 B 包头，再写 1024 帧 × 12ch PCM16）
 *  - pending ：已拼好、尚未被 AudioTrack 吃完的包，由 sink 原样重投
 * 写完一个包立刻换到另一个 buffer 并先填好包头；pending 未吃完前不得再 pushFrame，
 * 避免覆写 AudioTrack 仍可能持有的数据（#50 反压规则）。
 *
 * 打包参数可配置（默认取真车验证口径）：
 *  - [metaFrames] = metadata 帧数 N（默认 826）
 *  - [payloadFrames] = 每包 payload 帧数（默认 1024）
 *  - [channels] = 每帧通道数（默认 12）
 *  - [dither] / [seed] = TPDF 抖动开关与 RNG 种子
 *
 * 输出前做 TPDF 抖动（±1 LSB 三角分布）到 16 bit；可关（dither=false 时用于金标准向量比对）。
 */
class ThreeDaPacketizer(
    private val dither: Boolean = true,
    seed: Int = 0x5EED1234,
    val metaFrames: Int = ThreeDaProtocol.META_FRAMES,
    val payloadFrames: Int = ThreeDaProtocol.PAYLOAD_FRAMES,
    val channels: Int = ThreeDaProtocol.CHANNELS,
) {
    /** 单包总字节数（默认 44,472 B）。 */
    val packetBytes: Int = ThreeDaProtocol.packetBytes(metaFrames, payloadFrames, channels)

    /** 包头字节数（默认 19,896 B）。 */
    val headerBytes: Int = ThreeDaProtocol.headerBytes(metaFrames)

    private val header = ThreeDaProtocol.buildHeaderTemplate(metaFrames, payloadFrames, channels)
    private val bufA = newPacketBuffer()
    private val bufB = newPacketBuffer()
    private var fill: ByteBuffer = bufA
    private var spare: ByteBuffer? = bufB
    private var pending: ByteBuffer? = null
    private var filledFrames = 0
    private var rng = seed

    var packetsBuilt = 0L
        private set
    var packetsDrained = 0L
        private set

    init {
        require(metaFrames >= 0) { "metaFrames must be >= 0" }
        require(payloadFrames > 0) { "payloadFrames must be > 0" }
        require(channels > 0) { "channels must be > 0" }
        beginFill()
    }

    private fun newPacketBuffer(): ByteBuffer =
        ByteBuffer.allocateDirect(packetBytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun beginFill() {
        fill.clear()
        fill.put(header, 0, headerBytes)
        filledFrames = 0
    }

    fun reset() {
        pending?.let { p ->
            p.clear()
            if (spare == null) spare = p
        }
        pending = null
        fill = bufA
        spare = bufB
        bufA.clear()
        bufB.clear()
        filledFrames = 0
        beginFill()
    }

    fun hasPending(): Boolean = pending != null
    fun hasPartial(): Boolean = filledFrames > 0

    /** 当前待写出的整包（position=已写偏移，limit=packetBytes）；无 pending 时为 null。 */
    fun pendingBuffer(): ByteBuffer? = pending

    fun pendingRemaining(): Int = pending?.remaining() ?: 0

    /** 写完 pending 的全部字节后调用：清空 pending 并把 buffer 还回 spare。 */
    fun markPendingConsumed() {
        val p = pending ?: return
        pending = null
        p.clear()
        if (spare == null) spare = p
        packetsDrained++
    }

    /**
     * 喂入一帧 [channels] 通道样本（已乘前级、限幅后的 double，范围约 ±1）。
     * 返回 true 表示此帧填满了 [payloadFrames] 帧 payload，可以 drain 了。
     * 调用前必须保证 pending == null；否则说明上一包还没写完，调用方逻辑有误。
     */
    fun pushFrame(src: DoubleArray, offset: Int = 0): Boolean {
        check(pending == null) { "pushFrame while packet pending" }
        require(offset >= 0 && offset + channels <= src.size) {
            "frame buffer too small: offset=$offset channels=$channels size=${src.size}"
        }
        for (c in 0 until channels) {
            val v = src[offset + c]
            val x: Double = (if (v.isFinite()) v else 0.0) * 32768.0 + (if (dither) nextUnit() - nextUnit() else 0.0)
            val clamped = if (x > 32767.0) 32767.0 else if (x < -32768.0) -32768.0 else x
            val q = Math.round(clamped).toInt().coerceIn(-32768, 32767)
            fill.putShort(q.toShort())
        }
        filledFrames++
        if (filledFrames >= payloadFrames) {
            finishPacket()
            return true
        }
        return false
    }

    private fun finishPacket() {
        fill.flip()
        pending = fill
        filledFrames = 0
        val next = spare
        check(next != null) { "no spare packet buffer" }
        spare = null
        fill = next
        beginFill()
        packetsBuilt++
    }

    /** 把不足 [payloadFrames] 帧的尾包用静音补满并封包；返回是否有 pending。 */
    fun padTailToPacket(): Boolean {
        if (pending != null) return true
        if (filledFrames > 0) {
            while (filledFrames < payloadFrames) {
                for (c in 0 until channels) {
                    val d = if (dither) nextUnit() - nextUnit() else 0.0
                    val q = Math.round(d).toInt().coerceIn(-32768, 32767)
                    fill.putShort(q.toShort())
                }
                filledFrames++
            }
            finishPacket()
        }
        return pending != null
    }

    /** 离线/测试便利：把 pending 的全部字节复制到 dst 并消费。返回复制的字节数（无 pending 返回 0）。 */
    fun drainTo(dst: ByteArray): Int {
        val p = pending ?: return 0
        val n = p.remaining()
        require(dst.size >= n) { "dst too small: ${dst.size} < $n" }
        p.get(dst, 0, n)
        markPendingConsumed()
        return n
    }

    private fun nextUnit(): Double {
        var x = rng
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rng = x
        return (x ushr 8).toDouble() / 16777216.0
    }
}
