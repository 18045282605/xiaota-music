package com.xiaota.engine.bus16

import com.xiaota.engine.core.PcmEncoding
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 多声道 PCM 输入层：PCM16/float/24bit/32bit、1–16ch、任意采样率 → 48 kHz 多声道 float32。
 *
 * 采样率转换由输入层负责（4 点 Catmull-Rom，与现有 StereoResampler 同算法），DSP 核不混入重采样。
 * 所有缓冲在构造时一次性分配；[processNext]/[drainTail] 音频线程零分配、无锁。
 */
class MultiChannelPcmInput(
    val inputSampleRate: Int,
    val channelCount: Int,
    val inputEncoding: Int,
    private val outputSampleRate: Int = OUTPUT_SAMPLE_RATE,
    private val blockFrames: Int = 256,
) {
    val bytesPerSample: Int = PcmEncoding.bytesPerSample(inputEncoding)
    val bytesPerFrame: Int
    private val resampler: MultiChannelResampler?
    private val decoded: Array<FloatArray>
    private val maxInputChunkFrames: Int

    /** 输出平面（每个声道长度 ≥ maxOutputFrames）。 */
    val output: Array<FloatArray>
    val maxOutputFrames: Int

    init {
        require(inputSampleRate > 0) { "invalid input sample rate: $inputSampleRate" }
        require(channelCount in 1..AudioBlock16.CHANNELS) { "unsupported input channels: $channelCount" }
        require(bytesPerSample > 0) { "unsupported PCM encoding: $inputEncoding" }
        require(blockFrames > 0) { "blockFrames must be > 0" }
        bytesPerFrame = bytesPerSample * channelCount

        val sameRate = inputSampleRate == outputSampleRate
        if (sameRate) {
            maxInputChunkFrames = blockFrames
            maxOutputFrames = blockFrames
            resampler = null
            decoded = Array(channelCount) { FloatArray(0) }
            output = Array(channelCount) { FloatArray(maxOutputFrames) }
        } else {
            val ratio = outputSampleRate.toDouble() / inputSampleRate.toDouble()
            val fit = floor(blockFrames / ratio).toInt().coerceAtLeast(1).coerceAtMost(MAX_CHUNK_FRAMES)
            maxInputChunkFrames = fit
            maxOutputFrames = ceil(fit * ratio).toInt() + TAIL_MARGIN
            resampler = MultiChannelResampler(inputSampleRate, outputSampleRate, channelCount)
            decoded = Array(channelCount) { FloatArray(maxInputChunkFrames) }
            output = Array(channelCount) { FloatArray(maxOutputFrames) }
        }
    }

    fun reset() {
        resampler?.reset()
    }

    /**
     * 从 [input] 当前 position 解码并重采样，最多写出 [maxOut] 帧（≤ maxOutputFrames），
     * 结果写入 [output][ch][0..n)。返回输出帧数；返回 0 表示输入不足或重采样 lookahead 未满。
     * 音频线程零分配。
     */
    fun processNext(input: ByteBuffer, maxOut: Int = maxOutputFrames): Int {
        val limit = maxOut.coerceIn(0, maxOutputFrames)
        if (limit <= 0) return 0
        val remaining = input.remaining()
        if (remaining < bytesPerFrame) {
            if (remaining > 0) input.position(input.limit())
            return 0
        }
        var frames = remaining / bytesPerFrame
        if (frames > maxInputChunkFrames) frames = maxInputChunkFrames
        val bigEndian = input.order() == ByteOrder.BIG_ENDIAN
        if (resampler == null) {
            val n = minOf(frames, limit)
            decode(input, n, bigEndian, output, 0)
            return n
        }
        decode(input, frames, bigEndian, decoded, 0)
        return resampler.push(decoded, frames, output, limit)
    }

    /** 输入流 EOS：吐出重采样尾样本；非重采样路径返回 0。 */
    fun drainTail(maxOut: Int = maxOutputFrames): Int {
        val r = resampler ?: return 0
        return r.finish(output, maxOut.coerceIn(0, maxOutputFrames))
    }

    private fun decode(input: ByteBuffer, frames: Int, bigEndian: Boolean, dst: Array<FloatArray>, dstOffset: Int) {
        val ch = channelCount
        when (inputEncoding) {
            PcmEncoding.PCM_16BIT -> {
                for (i in 0 until frames) {
                    for (c in 0 until ch) {
                        val b0 = input.get().toInt() and 0xFF
                        val b1 = input.get().toInt() and 0xFF
                        val u = if (bigEndian) (b0 shl 8) or b1 else (b1 shl 8) or b0
                        dst[c][dstOffset + i] = u.toShort() / 32768.0f
                    }
                }
            }
            PcmEncoding.PCM_24BIT -> {
                for (i in 0 until frames) {
                    for (c in 0 until ch) {
                        val b0 = input.get().toInt() and 0xFF
                        val b1 = input.get().toInt() and 0xFF
                        val b2 = input.get().toInt() and 0xFF
                        val u = if (bigEndian) (b0 shl 16) or (b1 shl 8) or b2 else (b2 shl 16) or (b1 shl 8) or b0
                        val s = (u shl 8) shr 8
                        dst[c][dstOffset + i] = s / 8388608.0f
                    }
                }
            }
            PcmEncoding.PCM_32BIT -> {
                for (i in 0 until frames) {
                    for (c in 0 until ch) {
                        val bits = readInt(input, bigEndian)
                        dst[c][dstOffset + i] = (bits / 2147483648.0).toFloat()
                    }
                }
            }
            PcmEncoding.PCM_FLOAT -> {
                for (i in 0 until frames) {
                    for (c in 0 until ch) {
                        val bits = readInt(input, bigEndian)
                        val f = Float.fromBits(bits)
                        dst[c][dstOffset + i] = if (f.isFinite()) f else 0f
                    }
                }
            }
            else -> {
                // 构造时已校验，不可达。
                input.position(input.limit())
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

    companion object {
        const val OUTPUT_SAMPLE_RATE = 48000
        private const val MAX_CHUNK_FRAMES = 4096
        private const val TAIL_MARGIN = 8
    }
}

/**
 * N 声道流式重采样（任意输入采样率 → 48 kHz）：4 点 Catmull-Rom，固定环形缓冲，零分配。
 */
class MultiChannelResampler(
    private val inputSampleRate: Int,
    private val outputSampleRate: Int,
    private val channels: Int,
) {
    private val step = inputSampleRate.toDouble() / outputSampleRate.toDouble()
    private val ringMask = RING_SIZE - 1
    private val rings: Array<FloatArray> = Array(channels) { FloatArray(RING_SIZE) }
    private var totalWritten = 0L
    private var realSamples = 0L
    private var emittedTotal = 0L
    private var expectedTotal = Long.MAX_VALUE
    private var pos = 2.0
    private var finished = false
    private var finishLimit = 0.0

    init {
        require(inputSampleRate > 0 && outputSampleRate > 0 && channels > 0) { "invalid resampler params" }
        reset()
    }

    fun reset() {
        for (r in rings) r.fill(0f)
        totalWritten = 2L
        realSamples = 0L
        emittedTotal = 0L
        expectedTotal = Long.MAX_VALUE
        pos = 2.0
        finished = false
        finishLimit = 0.0
    }

    fun push(src: Array<FloatArray>, frames: Int, dst: Array<FloatArray>, maxOut: Int): Int {
        var w = totalWritten
        for (i in 0 until frames) {
            val idx = (w and ringMask.toLong()).toInt()
            for (c in 0 until channels) rings[c][idx] = src[c][i]
            w++
        }
        totalWritten += frames.toLong()
        realSamples += frames.toLong()
        return emit(dst, maxOut)
    }

    fun finish(dst: Array<FloatArray>, maxOut: Int): Int {
        if (!finished) {
            val i0 = (totalWritten and ringMask.toLong()).toInt()
            val i1 = ((totalWritten + 1) and ringMask.toLong()).toInt()
            for (c in 0 until channels) {
                rings[c][i0] = 0f
                rings[c][i1] = 0f
            }
            totalWritten += 2L
            finishLimit = realSamples + 2.0
            expectedTotal = (realSamples * outputSampleRate + inputSampleRate - 1L) / inputSampleRate
            finished = true
        }
        return emit(dst, maxOut)
    }

    private fun emit(dst: Array<FloatArray>, maxOut: Int): Int {
        var count = 0
        while (count < maxOut && emittedTotal < expectedTotal) {
            if (finished && pos >= finishLimit) break
            val i = floor(pos).toLong()
            if (i + 2L >= totalWritten) break
            val p0 = ((i - 1L) and ringMask.toLong()).toInt()
            val p1 = (i and ringMask.toLong()).toInt()
            val p2 = ((i + 1L) and ringMask.toLong()).toInt()
            val p3 = ((i + 2L) and ringMask.toLong()).toInt()
            val t = pos - i.toDouble()
            for (c in 0 until channels) {
                val r = rings[c]
                dst[c][count] = hermite(r[p0].toDouble(), r[p1].toDouble(), r[p2].toDouble(), r[p3].toDouble(), t).toFloat()
            }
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
