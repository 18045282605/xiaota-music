package com.xiaota.engine.core

import com.xiaota.engine.api.EngineSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor

/** 与 Android `AudioFormat` / Media3 `C.ENCODING_PCM_*` 同值的 PCM 编码常量（core 保持纯 JVM）。 */
object PcmEncoding {
    const val PCM_16BIT = 2
    const val PCM_FLOAT = 4
    const val PCM_24BIT = 21
    const val PCM_32BIT = 22

    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        PCM_16BIT -> 2
        PCM_24BIT -> 3
        PCM_32BIT -> 4
        PCM_FLOAT -> 4
        else -> 0
    }

    fun isSupported(encoding: Int): Boolean = bytesPerSample(encoding) > 0
}

/**
 * 流式 2ch 重采样（任意输入采样率 → 48 kHz）：4 点 Catmull-Rom / 三次 Hermite 插值，
 * 固定环形缓冲，音频线程零分配。输入与输出同采样率时上层直接旁路，不走本类。
 *
 * 时间坐标：环形缓冲 0/1 预置两个 0，真实输入从索引 2 开始；每个输出帧取
 * `pos` 处插值，`pos += inRate/outRate`。正常情况下需要 2 个输入样本 lookahead；
 * [finish] 追加 2 个 0 并输出尾样本，输出帧数约等于 `inFrames * outRate / inRate`。
 */
class StereoResampler(
    private val inputSampleRate: Int,
    private val outputSampleRate: Int,
) {
    private val step = inputSampleRate.toDouble() / outputSampleRate.toDouble()
    private val ringMask = RING_SIZE - 1
    private val ringL = DoubleArray(RING_SIZE)
    private val ringR = DoubleArray(RING_SIZE)
    private var totalWritten = 0L
    private var realSamples = 0L
    private var emittedTotal = 0L
    private var expectedTotal = Long.MAX_VALUE
    private var pos = 2.0
    private var finished = false
    private var finishLimit = 0.0

    init {
        require(inputSampleRate > 0 && outputSampleRate > 0) { "invalid sample rates" }
        reset()
    }

    fun reset() {
        ringL.fill(0.0)
        ringR.fill(0.0)
        totalWritten = 2L // 索引 0、1 为预置 0
        realSamples = 0L
        emittedTotal = 0L
        expectedTotal = Long.MAX_VALUE
        pos = 2.0
        finished = false
        finishLimit = 0.0
    }

    /** 喂入一段输入并输出所有可计算的输出帧；返回写入 outL/outR 的帧数。 */
    fun push(
        inL: DoubleArray,
        inR: DoubleArray,
        frames: Int,
        outL: DoubleArray,
        outR: DoubleArray,
        maxOut: Int,
    ): Int {
        var w = totalWritten
        for (i in 0 until frames) {
            val idx = (w and ringMask.toLong()).toInt()
            ringL[idx] = inL[i]
            ringR[idx] = inR[i]
            w++
        }
        totalWritten += frames.toLong()
        realSamples += frames.toLong()
        return emit(outL, outR, maxOut)
    }

    /** EOS：追加 2 个 0 并吐出剩余尾样本；无更多输出时返回 0。 */
    fun finish(outL: DoubleArray, outR: DoubleArray, maxOut: Int): Int {
        if (!finished) {
            val i0 = (totalWritten and ringMask.toLong()).toInt()
            val i1 = ((totalWritten + 1) and ringMask.toLong()).toInt()
            ringL[i0] = 0.0; ringR[i0] = 0.0
            ringL[i1] = 0.0; ringR[i1] = 0.0
            totalWritten += 2L
            finishLimit = realSamples + 2.0
            // 用整数 ceil 定死总输出帧数，避免浮点累加误差多吐 1 帧。
            expectedTotal = (realSamples * outputSampleRate + inputSampleRate - 1L) / inputSampleRate
            finished = true
        }
        return emit(outL, outR, maxOut)
    }

    private fun emit(outL: DoubleArray, outR: DoubleArray, maxOut: Int): Int {
        var count = 0
        while (count < maxOut && emittedTotal < expectedTotal) {
            if (finished && pos >= finishLimit) break
            val i = floor(pos).toLong()
            if (i + 2L >= totalWritten) break
            val p0 = (i - 1L) and ringMask.toLong()
            val p1 = i and ringMask.toLong()
            val p2 = (i + 1L) and ringMask.toLong()
            val p3 = (i + 2L) and ringMask.toLong()
            val t = pos - i.toDouble()
            val l0 = ringL[p0.toInt()]
            val l1 = ringL[p1.toInt()]
            val l2 = ringL[p2.toInt()]
            val l3 = ringL[p3.toInt()]
            val r0 = ringR[p0.toInt()]
            val r1 = ringR[p1.toInt()]
            val r2 = ringR[p2.toInt()]
            val r3 = ringR[p3.toInt()]
            outL[count] = hermite(l0, l1, l2, l3, t)
            outR[count] = hermite(r0, r1, r2, r3, t)
            pos += step
            count++
            emittedTotal++
        }
        return count
    }

    private fun hermite(p0: Double, p1: Double, p2: Double, p3: Double, t: Double): Double {
        val c0 = p1
        val c1 = 0.5 * (p2 - p0)
        val c2 = p0 - 2.5 * p1 + 2.0 * p2 - 0.5 * p3
        val c3 = 0.5 * (p3 - p0) + 1.5 * (p1 - p2)
        return ((c3 * t + c2) * t + c1) * t + c0
    }

    private companion object {
        const val RING_SIZE = 4096
    }
}

/**
 * PCM 输入 → 48 kHz 立体声双精度样本（契约 §3.2）：支持 PCM16 / float / 24bit / 32bit，
 * 1–8 通道，任意采样率。多声道按标准 WAVE 顺序做基础下混，1ch 复制到 L/R，2ch 直通。
 *
 * 所有临时数组在构造时按输入格式一次性分配；[processNext] 在音频线程零分配、无锁。
 */
class PcmInputProcessor(
    val inputSampleRate: Int,
    val inputChannelCount: Int,
    val inputEncoding: Int,
    private val outputSampleRate: Int = EngineSpec.SAMPLE_RATE,
) {
    val bytesPerSample: Int = PcmEncoding.bytesPerSample(inputEncoding)
    val bytesPerFrame: Int
    private val resampler: StereoResampler?
    val maxInputChunkFrames: Int
    val maxOutputFrames: Int

    private val decL: DoubleArray
    private val decR: DoubleArray
    val outLeft: DoubleArray
    val outRight: DoubleArray

    private val downmixL: DoubleArray
    private val downmixR: DoubleArray

    init {
        require(inputSampleRate > 0) { "invalid input sample rate: $inputSampleRate" }
        require(inputChannelCount in 1..EngineSpec.MAX_INPUT_CHANNELS) {
            "unsupported input channels: $inputChannelCount"
        }
        require(bytesPerSample > 0) { "unsupported PCM encoding: $inputEncoding" }
        bytesPerFrame = bytesPerSample * inputChannelCount

        val sameRate = inputSampleRate == outputSampleRate
        val ratio = outputSampleRate.toDouble() / inputSampleRate.toDouble()
        if (sameRate) {
            maxInputChunkFrames = DEFAULT_CHUNK_FRAMES
            maxOutputFrames = DEFAULT_CHUNK_FRAMES
            resampler = null
        } else {
            val fit = (TARGET_MAX_OUTPUT_FRAMES / ratio).toInt()
            maxInputChunkFrames = fit.coerceIn(1, DEFAULT_CHUNK_FRAMES)
            maxOutputFrames = ceil(maxInputChunkFrames * ratio).toInt() + TAIL_MARGIN
            resampler = StereoResampler(inputSampleRate, outputSampleRate)
        }
        decL = DoubleArray(maxInputChunkFrames)
        decR = DoubleArray(maxInputChunkFrames)
        outLeft = DoubleArray(maxOutputFrames)
        outRight = DoubleArray(maxOutputFrames)
        downmixL = DoubleArray(inputChannelCount)
        downmixR = DoubleArray(inputChannelCount)
        buildDownmix(inputChannelCount, downmixL, downmixR)
    }

    fun reset() {
        resampler?.reset()
    }

    /**
     * 从 [input] 当前 position 读入一块（最多 [maxInputChunkFrames] 帧）并转成 48 kHz 立体声，
     * 结果写入 [outLeft]/[outRight]，返回输出帧数。输入 position 会前进；尾部不足一帧的字节直接丢弃。
     */
    fun processNext(input: ByteBuffer): Int {
        val remaining = input.remaining()
        if (remaining < bytesPerFrame) {
            if (remaining > 0) input.position(input.limit())
            return 0
        }
        var frames = remaining / bytesPerFrame
        if (frames > maxInputChunkFrames) frames = maxInputChunkFrames
        val bigEndian = input.order() == ByteOrder.BIG_ENDIAN
        if (resampler == null) {
            decode(input, frames, bigEndian, outLeft, outRight)
            return frames
        }
        decode(input, frames, bigEndian, decL, decR)
        return resampler.push(decL, decR, frames, outLeft, outRight, maxOutputFrames)
    }

    /** EOS 尾样本：仅重采样路径会产生输出，返回写入 [outLeft]/[outRight] 的帧数。 */
    fun drainTail(): Int {
        val r = resampler ?: return 0
        return r.finish(outLeft, outRight, maxOutputFrames)
    }

    private fun decode(input: ByteBuffer, frames: Int, bigEndian: Boolean, dstL: DoubleArray, dstR: DoubleArray) {
        when (inputChannelCount) {
            1 -> {
                for (i in 0 until frames) {
                    val s = readSample(input, bigEndian)
                    dstL[i] = s
                    dstR[i] = s
                }
            }
            2 -> {
                for (i in 0 until frames) {
                    dstL[i] = readSample(input, bigEndian)
                    dstR[i] = readSample(input, bigEndian)
                }
            }
            else -> {
                val dl = downmixL
                val dr = downmixR
                val ch = inputChannelCount
                for (i in 0 until frames) {
                    var l = 0.0
                    var r = 0.0
                    for (c in 0 until ch) {
                        val v = readSample(input, bigEndian)
                        l += v * dl[c]
                        r += v * dr[c]
                    }
                    dstL[i] = l
                    dstR[i] = r
                }
            }
        }
    }

    private fun readSample(input: ByteBuffer, bigEndian: Boolean): Double {
        return when (inputEncoding) {
            PcmEncoding.PCM_16BIT -> {
                val b0 = input.get().toInt() and 0xFF
                val b1 = input.get().toInt() and 0xFF
                val u = if (bigEndian) (b0 shl 8) or b1 else (b1 shl 8) or b0
                u.toShort().toDouble() / 32768.0
            }
            PcmEncoding.PCM_24BIT -> {
                val b0 = input.get().toInt() and 0xFF
                val b1 = input.get().toInt() and 0xFF
                val b2 = input.get().toInt() and 0xFF
                val u = if (bigEndian) (b0 shl 16) or (b1 shl 8) or b2 else (b2 shl 16) or (b1 shl 8) or b0
                val s = (u shl 8) shr 8
                s.toDouble() / 8388608.0
            }
            PcmEncoding.PCM_32BIT -> {
                val bits = readInt(input, bigEndian)
                bits.toDouble() / 2147483648.0
            }
            PcmEncoding.PCM_FLOAT -> {
                val bits = readInt(input, bigEndian)
                val f = Float.fromBits(bits)
                if (f.isFinite()) f.toDouble() else 0.0
            }
            else -> {
                // 构造时已校验，理论上不可达；消费字节防止死循环。
                input.position(input.position() + bytesPerSample)
                0.0
            }
        }
    }

    private fun readInt(input: ByteBuffer, bigEndian: Boolean): Int {
        val b0 = input.get().toInt() and 0xFF
        val b1 = input.get().toInt() and 0xFF
        val b2 = input.get().toInt() and 0xFF
        val b3 = input.get().toInt() and 0xFF
        return if (bigEndian) {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        } else {
            (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        }
    }

    private fun buildDownmix(channels: Int, l: DoubleArray, r: DoubleArray) {
        val k = 0.7071067811865476 // -3 dB
        when (channels) {
            1 -> { l[0] = 1.0; r[0] = 1.0 }
            2 -> { l[0] = 1.0; r[1] = 1.0 }
            3 -> { l[0] = 1.0; r[1] = 1.0; l[2] = k; r[2] = k }
            4 -> { l[0] = 1.0; r[1] = 1.0; l[2] = k; r[3] = k }
            5 -> { l[0] = 1.0; r[1] = 1.0; l[2] = k; r[2] = k; l[3] = k; r[4] = k }
            6 -> {
                // WAVE 5.1: FL FR FC LFE BL BR
                l[0] = 1.0; l[2] = k; l[3] = 0.5; l[4] = k
                r[1] = 1.0; r[2] = k; r[3] = 0.5; r[5] = k
            }
            7 -> {
                // WAVE 6.1: FL FR FC LFE BC SL SR
                l[0] = 1.0; l[2] = k; l[3] = 0.5; l[4] = 0.5; l[5] = k
                r[1] = 1.0; r[2] = k; r[3] = 0.5; r[4] = 0.5; r[6] = k
            }
            8 -> {
                // WAVE 7.1: FL FR FC LFE BL BR SL SR
                l[0] = 1.0; l[2] = k; l[3] = 0.5; l[4] = k; l[6] = k
                r[1] = 1.0; r[2] = k; r[3] = 0.5; r[5] = k; r[7] = k
            }
            else -> {
                // 保险：未知布局按 FL/FR + 其余均分
                l[0] = 1.0
                r[1] = 1.0
                for (c in 2 until channels) {
                    l[c] = 0.5
                    r[c] = 0.5
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_CHUNK_FRAMES = 1024
        const val TARGET_MAX_OUTPUT_FRAMES = 16384
        const val TAIL_MARGIN = 8
    }
}
