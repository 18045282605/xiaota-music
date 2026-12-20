package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10

/**
 * 3DA 12ch 实时渲染流水线（M1c 输出链路子集）：
 *
 *   输入 PCM（任意采样率/位深/1–8ch） → 48 kHz 立体声 → FL/FR ChannelProcessor
 *   → 预设法 10 ms 淡出/淡入 + 主音量 130 ms raised-cosine 数字衰减 → LoudnessMeter 计量
 *   → 12ch double 帧（FL/FR 来自左右声道，其余通道暂置 0，等待 12 路 DSP / 上混链接入）
 *
 * 输出帧直接喂给 [ThreeDaPacketizer]（TPDF 抖动与 PCM16 量化由打包器完成，避免二次抖动）。
 * 线程约定同 [StereoRenderPipeline]：控制/配置方法在控制线程，[processNext]/[drainTail]
 * 在音频线程零分配、无锁、无日志。
 */
class ThreeDaRenderPipeline(
    val outputSampleRate: Int = EngineSpec.SAMPLE_RATE,
    val channelCount: Int = EngineSpec.OUT_CHANNELS,
) {
    private class ProcessorBank(sampleRate: Int) {
        val left = ChannelProcessor(sampleRate)
        val right = ChannelProcessor(sampleRate)
    }

    private val loudness = LoudnessMeter(2, LoudnessMeter.STEREO_WEIGHTS).also {
        it.configure(outputSampleRate, 2)
    }
    private val pendingBank = AtomicReference<ProcessorBank?>()
    private var activeBank = ProcessorBank(outputSampleRate)
    private val meterFrame = DoubleArray(2)

    private val fadeSamples = (outputSampleRate * 10 / 1000).coerceAtLeast(1)
    private val volumeRampSamples = (outputSampleRate * 130 / 1000).coerceAtLeast(1)

    private var inputProcessor: PcmInputProcessor
    var maxOutputFrames: Int
        private set
    private var workLeft: DoubleArray
    private var workRight: DoubleArray

    /** 交错 12ch 输出帧缓冲，容量 = maxOutputFrames * channelCount。 */
    var outFrames: DoubleArray
        private set

    @Volatile
    private var targetVolume: Float = 1.0f
    private var currentVolume = 1.0
    private var rampStart = 1.0
    private var rampTarget = 1.0
    private var rampPos = 0
    private var rampTotal = 0

    private var fadeState = FADE_NONE
    private var fadePos = 0
    private var hasProcessedAudio = false

    @Volatile
    var rmsDbLeft: Double = -120.0
        private set

    @Volatile
    var rmsDbRight: Double = -120.0
        private set

    @Volatile
    var peakDbLeft: Double = -120.0
        private set

    @Volatile
    var peakDbRight: Double = -120.0
        private set

    @Volatile
    var lufsM: Double = -120.0
        private set

    @Volatile
    var lufsS: Double = -120.0
        private set

    @Volatile
    var lufsI: Double = -120.0
        private set

    @Volatile
    var truePeakDb: Double = -120.0
        private set

    @Volatile
    var cpuLoadEstimate: Double = 0.0
        private set

    @Volatile
    var framesProcessed: Long = 0L
        private set

    init {
        require(outputSampleRate > 0) { "invalid output sample rate: $outputSampleRate" }
        require(channelCount >= 2) { "3DA pipeline needs at least 2 channels" }
        val p = PcmInputProcessor(outputSampleRate, 2, PcmEncoding.PCM_16BIT, outputSampleRate)
        inputProcessor = p
        maxOutputFrames = p.maxOutputFrames
        workLeft = DoubleArray(maxOutputFrames)
        workRight = DoubleArray(maxOutputFrames)
        outFrames = DoubleArray(maxOutputFrames * channelCount)
    }

    /** 切换输入 PCM 格式（重建输入解码/重采样状态并 reset DSP 状态；不改变预设与主音量）。 */
    fun configureInput(sampleRate: Int, channelCount: Int, encoding: Int) {
        val p = PcmInputProcessor(sampleRate, channelCount, encoding, outputSampleRate)
        inputProcessor = p
        maxOutputFrames = p.maxOutputFrames
        workLeft = DoubleArray(maxOutputFrames)
        workRight = DoubleArray(maxOutputFrames)
        outFrames = DoubleArray(maxOutputFrames * this.channelCount)
        reset()
    }

    /** 控制线程：配置下一份左右通道处理条，音频线程在块边界原子切换（10 ms 淡出→淡入）。 */
    fun setPreset(left: ChannelParams, right: ChannelParams) {
        val bank = ProcessorBank(outputSampleRate)
        bank.left.configure(left)
        bank.right.configure(right)
        pendingBank.set(bank)
    }

    /** 控制线程：主音量 0..1，末级数字衰减，130 ms raised-cosine 平滑。 */
    fun setMasterVolume(volume: Float) {
        targetVolume = if (volume.isNaN()) 0f else volume.coerceIn(0f, 1f)
    }

    /** 清空 DSP 状态/计量/输入重采样（不改变预设与主音量目标）。 */
    fun reset() {
        activeBank.left.reset()
        activeBank.right.reset()
        loudness.reset()
        inputProcessor.reset()
        fadeState = FADE_NONE
        fadePos = 0
        hasProcessedAudio = false
        currentVolume = targetVolume.toDouble()
        rampStart = currentVolume
        rampTarget = currentVolume
        rampPos = 0
        rampTotal = 0
        framesProcessed = 0L
        cpuLoadEstimate = 0.0
        rmsDbLeft = -120.0
        rmsDbRight = -120.0
        peakDbLeft = -120.0
        peakDbRight = -120.0
        lufsM = -120.0
        lufsS = -120.0
        lufsI = -120.0
        truePeakDb = -120.0
    }

    /**
     * 消费 [input] 当前 position 起的一块输入并渲染到内部 [outFrames]（交错 12ch double）。
     * 返回渲染的 48 kHz 输出帧数（可为 0：重采样器还在凑 lookahead）。音频线程零分配。
     */
    fun processNext(input: ByteBuffer): Int {
        val t0 = System.nanoTime()
        val n = inputProcessor.processNext(input)
        if (n <= 0) return 0
        renderBlock(inputProcessor.outLeft, inputProcessor.outRight, n)
        val elapsed = System.nanoTime() - t0
        val budgetNs = n.toDouble() * 1_000_000_000.0 / outputSampleRate
        if (budgetNs > 0.0) {
            val ratio = elapsed / budgetNs
            cpuLoadEstimate = cpuLoadEstimate * 0.9 + ratio * 0.1
        }
        return n
    }

    /** 清空输入侧重采样状态（一段流 endOfStream 后复用同一格式推下一段流时调用；保留 DSP/计量状态）。 */
    fun resetInputStage() {
        inputProcessor.reset()
    }

    /** 输入流结束后吐出重采样尾样本到内部 [outFrames]；重复调用直到返回 0。 */
    fun drainTail(): Int {
        val n = inputProcessor.drainTail()
        if (n <= 0) return 0
        renderBlock(inputProcessor.outLeft, inputProcessor.outRight, n)
        return n
    }

    private fun renderBlock(srcL: DoubleArray, srcR: DoubleArray, frames: Int) {
        if (!hasProcessedAudio) {
            val pending = pendingBank.get()
            if (pending != null) {
                val next = pendingBank.getAndSet(null)
                if (next != null) activeBank = next
            }
            currentVolume = targetVolume.toDouble()
            rampStart = currentVolume
            rampTarget = currentVolume
            rampPos = 0
            rampTotal = 0
            hasProcessedAudio = true
        } else {
            val tv = targetVolume.toDouble()
            if (tv != rampTarget) {
                rampStart = currentVolume
                rampTarget = tv
                rampPos = 0
                rampTotal = volumeRampSamples
            }
        }

        var sumSqL = 0.0
        var sumSqR = 0.0
        var peakL = 0.0
        var peakR = 0.0
        var done = 0
        while (done < frames) {
            if (fadeState == FADE_NONE && pendingBank.get() != null) {
                fadeState = FADE_OUT
                fadePos = 0
            }
            val remaining = frames - done
            val state = fadeState
            val segLen = when (state) {
                FADE_OUT -> minOf(remaining, fadeSamples - fadePos)
                FADE_IN -> minOf(remaining, fadeSamples - fadePos)
                else -> remaining
            }
            if (segLen <= 0) {
                if (state == FADE_OUT) {
                    val next = pendingBank.getAndSet(null)
                    if (next != null) activeBank = next
                    fadeState = FADE_IN
                    fadePos = 0
                } else {
                    fadeState = FADE_NONE
                    fadePos = 0
                }
                continue
            }
            activeBank.left.process(srcL, done, segLen, workLeft, 0)
            activeBank.right.process(srcR, done, segLen, workRight, 0)
            for (i in 0 until segLen) {
                var presetGain = 1.0
                if (state == FADE_OUT) {
                    fadePos++
                    val p = fadePos.toDouble() / fadeSamples
                    presetGain = 0.5 + 0.5 * cos(PI * p)
                } else if (state == FADE_IN) {
                    fadePos++
                    val p = fadePos.toDouble() / fadeSamples
                    presetGain = 0.5 - 0.5 * cos(PI * p)
                }
                if (rampPos < rampTotal) {
                    rampPos++
                    val p = rampPos.toDouble() / rampTotal
                    currentVolume = rampStart + (rampTarget - rampStart) * (0.5 - 0.5 * cos(PI * p))
                } else {
                    currentVolume = rampTarget
                }
                val g = presetGain * currentVolume
                var l = workLeft[i] * g
                var r = workRight[i] * g
                if (!l.isFinite()) l = 0.0
                if (!r.isFinite()) r = 0.0

                meterFrame[0] = l
                meterFrame[1] = r
                loudness.push(meterFrame, 0)
                sumSqL += l * l
                sumSqR += r * r
                val al = if (l < 0.0) -l else l
                val ar = if (r < 0.0) -r else r
                if (al > peakL) peakL = al
                if (ar > peakR) peakR = ar

                val base = (done + i) * channelCount
                outFrames[base] = l
                outFrames[base + 1] = r
                for (c in 2 until channelCount) outFrames[base + c] = 0.0
            }
            if (state == FADE_OUT && fadePos >= fadeSamples) {
                val next = pendingBank.getAndSet(null)
                if (next != null) activeBank = next
                fadeState = FADE_IN
                fadePos = 0
            } else if (state == FADE_IN && fadePos >= fadeSamples) {
                fadeState = FADE_NONE
                fadePos = 0
            }
            done += segLen
        }

        val f = frames.toDouble()
        rmsDbLeft = if (sumSqL > 0.0) 10.0 * log10(sumSqL / f) else -120.0
        rmsDbRight = if (sumSqR > 0.0) 10.0 * log10(sumSqR / f) else -120.0
        peakDbLeft = if (peakL > 0.0) 20.0 * log10(peakL) else -120.0
        peakDbRight = if (peakR > 0.0) 20.0 * log10(peakR) else -120.0
        lufsM = loudness.lufsM
        lufsS = loudness.lufsS
        lufsI = loudness.lufsI
        truePeakDb = loudness.truePeakDb
        framesProcessed += frames
    }

    private companion object {
        const val FADE_NONE = 0
        const val FADE_OUT = 1
        const val FADE_IN = 2
    }
}
