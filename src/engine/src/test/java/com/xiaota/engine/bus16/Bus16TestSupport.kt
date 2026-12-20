package com.xiaota.engine.bus16

import com.xiaota.engine.core.LoudnessMeter
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal object Bus16TestSupport {

    /** duplicate() 会重置为 BIG_ENDIAN，测试 PCM 统一小端，复制时必须显式指定。 */
    fun ByteBuffer.leCopy(): ByteBuffer = this.duplicate().order(ByteOrder.LITTLE_ENDIAN)

    fun makePcm16(
        frames: Int,
        channels: Int,
        gen: (Int, Int) -> Double,
    ): ByteBuffer {
        val bb = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val v = (gen(f, c) * 32767.0).roundToInt().coerceIn(-32768, 32767)
                bb.putShort(v.toShort())
            }
        }
        bb.flip()
        return bb
    }

    fun makePcmFloat(
        frames: Int,
        channels: Int,
        gen: (Int, Int) -> Float,
    ): ByteBuffer {
        val bb = ByteBuffer.allocate(frames * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                bb.putFloat(gen(f, c))
            }
        }
        bb.flip()
        return bb
    }

    /** 确定性 12ch 合成 PCM（覆盖满量程范围，用于逐字节回归）。 */
    fun deterministicPcm16(frames: Int, channels: Int = 12): ByteBuffer =
        makePcm16(frames, channels) { f, c ->
            val q = ((f * 131 + c * 977 + 17) % 4001) - 2000
            q / 32768.0
        }

    fun sinePcm16(
        frames: Int,
        channels: Int,
        freqHz: Double,
        amplitude: Double,
        sampleRate: Int = 48000,
    ): ByteBuffer = makePcm16(frames, channels) { f, _ ->
        amplitude * sin(2.0 * PI * freqHz * f / sampleRate)
    }

    /** 现有 12ch 参考路径（仓库已验证 ThreeDaPacketizer，直接量化，不经过 16ch 内核）。 */
    fun reference12chPackets(
        input: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
        dither: Boolean = false,
        seed: Int = 0x5EED1234,
    ): ByteArray {
        require(sampleRate == 48000) { "reference helper only supports 48k" }
        val pkt = ThreeDaPacketizer(dither = dither, seed = seed)
        val frames = input.remaining() / (PcmEncoding.bytesPerSample(encoding) * channelCount)
        val out = ByteArrayOutputStream()
        val frame = DoubleArray(12)
        val buf = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES)
        val map = when (channelCount) {
            2 -> intArrayOf(0, 1)
            6 -> intArrayOf(0, 1, 2, 3, 4, 5)
            8 -> intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
            12 -> IntArray(12) { it }
            else -> IntArray(0)
        }
        val bb = input.duplicate().order(input.order())
        for (f in 0 until frames) {
            frame.fill(0.0)
            for (c in 0 until channelCount) {
                val v = when (encoding) {
                    PcmEncoding.PCM_16BIT -> bb.short.toDouble() / 32768.0
                    PcmEncoding.PCM_FLOAT -> {
                        val x = bb.float
                        if (x.isFinite()) x.toDouble() else 0.0
                    }
                    else -> error("unsupported in test helper: $encoding")
                }
                val target = map.getOrNull(c) ?: -1
                if (target >= 0) frame[target] = v
            }
            val done = pkt.pushFrame(frame)
            if (done) {
                buf.clear()
                pkt.drainTo(buf.array())
                out.write(buf.array(), 0, ThreeDaProtocol.PACKET_BYTES)
            }
        }
        if (pkt.hasPartial()) {
            pkt.padTailToPacket()
            buf.clear()
            pkt.drainTo(buf.array())
            out.write(buf.array(), 0, ThreeDaProtocol.PACKET_BYTES)
        }
        return out.toByteArray()
    }

    /** 用指定 pipeline 离线渲染并收集全部 3DA 包（便于读取 pipeline 统计）。 */
    fun renderWithPipeline(
        pipeline: Bus16Pipeline,
        input: ByteBuffer,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
        padTail: Boolean = true,
    ): ByteArray {
        pipeline.configureInput(sampleRate, channelCount, encoding)
        val out = ByteArrayOutputStream()
        val pkt = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES)
        fun drainAll() {
            while (true) {
                pkt.clear()
                val n = pipeline.drainPacket(pkt)
                if (n <= 0) break
                out.write(pkt.array(), 0, n)
            }
        }
        while (input.hasRemaining()) {
            val before = input.position()
            pipeline.processPcm(input)
            drainAll()
            if (input.position() == before && !pipeline.hasPendingPacket()) break
        }
        while (true) {
            val tail = pipeline.drainInputTail()
            drainAll()
            if (tail <= 0) break
        }
        if (padTail) {
            pipeline.padTail()
            drainAll()
        }
        return out.toByteArray()
    }

    fun splitPackets(bytes: ByteArray): List<ByteArray> {
        val n = bytes.size / ThreeDaProtocol.PACKET_BYTES
        return (0 until n).map { i ->
            bytes.copyOfRange(i * ThreeDaProtocol.PACKET_BYTES, (i + 1) * ThreeDaProtocol.PACKET_BYTES)
        }
    }

    /** 解析一个 3DA 包的 payload 为交错 int16（1024 帧 × 12ch）。 */
    fun packetPayloadShorts(packet: ByteArray): ShortArray {
        require(packet.size == ThreeDaProtocol.PACKET_BYTES)
        val bb = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        val out = ShortArray(ThreeDaProtocol.PAYLOAD_FRAMES * ThreeDaProtocol.CHANNELS)
        val base = ThreeDaProtocol.PAYLOAD_OFFSET
        for (i in out.indices) out[i] = bb.getShort(base + i * 2)
        return out
    }

    fun packetsToShorts(packets: ByteArray): ShortArray {
        val list = splitPackets(packets)
        val out = ShortArray(list.size * ThreeDaProtocol.PAYLOAD_FRAMES * ThreeDaProtocol.CHANNELS)
        var pos = 0
        for (p in list) {
            val s = packetPayloadShorts(p)
            System.arraycopy(s, 0, out, pos, s.size)
            pos += s.size
        }
        return out
    }

    fun maxAbs(shorts: ShortArray): Int {
        var m = 0
        for (s in shorts) {
            val a = abs(s.toInt())
            if (a > m) m = a
        }
        return m
    }

    fun maxDelta(shorts: ShortArray, channels: Int = 12): Int {
        var m = 0
        val frames = shorts.size / channels
        for (f in 1 until frames) {
            for (c in 0 until channels) {
                val d = abs(shorts[f * channels + c].toInt() - shorts[(f - 1) * channels + c].toInt())
                if (d > m) m = d
            }
        }
        return m
    }

    fun rms(shorts: ShortArray, channel: Int = 0, channels: Int = 12, startFrame: Int = 0, endFrame: Int = shorts.size / channels): Double {
        var sum = 0.0
        var n = 0
        for (f in startFrame until endFrame) {
            val v = shorts[f * channels + channel] / 32768.0
            sum += v * v
            n++
        }
        return if (n > 0) sqrt(sum / n) else 0.0
    }

    /** 用现有 BS.1770-4 响度计测 12ch 输出的 LUFS（M / I）。 */
    fun measureLufs(packets: ByteArray): LoudnessMeter.Reading {
        val shorts = packetsToShorts(packets)
        val meter = LoudnessMeter(12, LoudnessMeter.DEFAULT_WEIGHTS_12)
        meter.configure(48000, 12)
        val frame = DoubleArray(12)
        val frames = shorts.size / 12
        for (f in 0 until frames) {
            for (c in 0 until 12) frame[c] = shorts[f * 12 + c] / 32768.0
            meter.push(frame, 0)
        }
        return meter.reading()
    }

    /** 返回当前线程已分配字节数；Android 单测 classpath 不暴露 management 时返回 null。 */
    fun allocatedBytes(): Long? {
        return try {
            val mf = Class.forName("java.lang.management.ManagementFactory")
            val bean = mf.getMethod("getThreadMXBean").invoke(null)
            val mx = Class.forName("com.sun.management.ThreadMXBean")
            val method = mx.getMethod("getCurrentThreadAllocatedBytes")
            method.invoke(bean) as Long
        } catch (_: Throwable) {
            null
        }
    }
}
