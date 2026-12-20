package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10

/**
 * 2ch 实时渲染流水线（契约 §4.1/§6/§7 的 2ch 子集）：
 *
 *   输入 PCM（任意采样率/位深/1–8ch） → 48 kHz 立体声 → 左右 ChannelProcessor（增益/PEQ/延时/极性/静音）
 *   → 预设法 10 ms 淡出/淡入 + 主音量 130 ms raised-cosine 数字衰减 → LoudnessMeter 计量
 *   → TPDF dither → PCM16 小端字节写入调用方 ByteBuffer。
 *
 * 线程约定：
 *  - [setPreset] / [setMasterVolume] / [configureInput] / [reset] 在控制或配置线程调用；
 *  - [processNext] / [drainTail] 在音频线程调用，零分配、零锁、零日志：预设通过预配置好的
 *    [ProcessorBank] + [AtomicReference] 在块边界交换，主音量目标用 volatile 读取。
 *  - AudioTrack `volume` 不在本类控制；本类只做末级数字衰减（0f..1f）。
 */
class StereoRenderPipeline(
    val outputSampleRate: Int = EngineSpec.SAMPLE_RATE,
    private val dither: Boolean = true,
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
    private var rng = 0x5EED1234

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
        val p = PcmInputProcessor(outputSampleRate, 2, PcmEncoding.PCM_16BIT, outputSampleRate)
        inputProcessor = p
        maxOutputFrames = p.maxOutputFrames
        workLeft = DoubleArray(maxOutputFrames)
        workRight = DoubleArray(maxOutputFrames)
    }

    /** 切换输入 PCM 格式（会重建输入解码/重采样状态并 reset DSP 状态；不改变预设与主音量）。 */
    fun configureInput(sampleRate: Int, channelCount: Int, encoding: Int) {
        val p = PcmInputProcessor(sampleRate, channelCount, encoding, outputSampleRate)
        inputProcessor = p
        maxOutputFrames = p.maxOutputFrames
        workLeft = DoubleArray(maxOutputFrames)
        workRight = DoubleArray(maxOutputFrames)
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
     * 消费 [input] 当前 position 起的一块输入并渲染到 [pcmOut]（调用方保证容量 ≥
     * [maxOutputFrames] * 4 字节、小端序、当前位置可写）。返回写入 PcmOut 的输出帧数（可为 0：
     * 重采样器还在凑 lookahead）。音频线程零分配。
     */
    fun processNext(input: ByteBuffer, pcmOut: ByteBuffer): Int {
        val t0 = System.nanoTime()
        val n = inputProcessor.processNext(input)
        if (n <= 0) return 0
        renderBlock(inputProcessor.outLeft, inputProcessor.outRight, n, pcmOut)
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

    /** 输入流结束后吐出重采样尾样本（最多 [maxOutputFrames] 帧，重复调用直到返回 0）。 */
    fun drainTail(pcmOut: ByteBuffer): Int {
        val n = inputProcessor.drainTail()
        if (n <= 0) return 0
        renderBlock(inputProcessor.outLeft, inputProcessor.outRight, n, pcmOut)
        return n
    }

    private fun renderBlock(srcL: DoubleArray, srcR: DoubleArray, frames: Int, pcmOut: ByteBuffer) {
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
                // 防御：状态已到边界但未切换时立即推进，避免死循环。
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

                writePcm16(pcmOut, l, r)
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

    private fun writePcm16(out: ByteBuffer, l: Double, r: Double) {
        val dl = if (dither) nextUnit() - nextUnit() else 0.0
        val dr = if (dither) nextUnit() - nextUnit() else 0.0
        out.putShort(quantize(l, dl))
        out.putShort(quantize(r, dr))
    }

    private fun quantize(v: Double, ditherOffset: Double): Short {
        val x = v * 32768.0 + ditherOffset
        val clamped = if (x > 32767.0) 32767.0 else if (x < -32768.0) -32768.0 else x
        return Math.round(clamped).toInt().toShort()
    }

    private fun nextUnit(): Double {
        var x = rng
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rng = x
        return (x ushr 8).toDouble() / 16777216.0
    }

    private companion object {
        const val FADE_NONE = 0
        const val FADE_OUT = 1
        const val FADE_IN = 2
    }
}
