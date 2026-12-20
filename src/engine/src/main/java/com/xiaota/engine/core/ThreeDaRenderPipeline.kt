package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow

/**
 * 3DA 12ch 实时渲染流水线（M1b 12 路 DSP 链）：
 *
 *   输入 PCM（任意采样率/位深/1–8ch → 48 kHz 立体声）
 *   → 全局 preamp → AutoEQ 独立层（可选）
 *   → 2→12 上混（`upmix.mode=off` 时 FL/FR 逐位直通，其余 10 路静音；`safe` 时按方案 §3.4 系数展开）
 *   → LR24 分频/低音管理（`safe` 时主通道 HP、LFE LP、可选卫星 LP）
 *   → 12 路 ChannelProcessor（增益/PEQ/延时/极性/静音）
 *   → 预设法 10 ms 淡出/淡入 + 主音量 130 ms raised-cosine 数字衰减
 *   → 12 路联动主 limiter（阈值来自 `TuningPreset.limiter.thresholdDb`）
 *   → 12 路 LoudnessMeter 计量 → 交错 12ch double 输出帧
 *
 * 输出帧直接喂给 [ThreeDaPacketizer]（TPDF 抖动与 PCM16 量化由打包器完成，避免二次抖动）。
 * 线程约定同 [StereoRenderPipeline]：控制/配置方法在控制线程，[processNext]/[drainTail]
 * 在音频线程零分配、无锁、无日志。
 */
class ThreeDaRenderPipeline(
    val outputSampleRate: Int = EngineSpec.SAMPLE_RATE,
    val channelCount: Int = EngineSpec.OUT_CHANNELS,
) {
    private class RenderBank(
        private val sampleRate: Int,
        private val channels: Int,
        preset: TuningPreset,
    ) {
        val processors: Array<ChannelProcessor> = Array(channels) { c ->
            ChannelProcessor(sampleRate).apply { configure(preset.channel(c)) }
        }

        val preampLin: Double = if (preset.preampDb.isFinite()) dbToLin(preset.preampDb) else 1.0

        val autoEqActive: Boolean
        val autoEqPreampLin: Double
        val autoEqLeft: Array<Biquad>
        val autoEqRight: Array<Biquad>

        val upmixSafe: Boolean = preset.upmix.mode.equals("safe", ignoreCase = true)
        val widthLin: Double = dbToLin(
            if (preset.upmix.widthDb.isFinite()) {
                preset.upmix.widthDb.coerceIn(0.0, MAX_WIDTH_DB)
            } else {
                0.0
            },
        )
        val heightActive: Boolean = upmixSafe &&
            preset.upmix.heightMode.equals("decorrelated", ignoreCase = true)
        val heightHp: Biquad?
        val heightLp: Biquad?

        val crossoverActive: Boolean = upmixSafe &&
            preset.crossover.type.equals("LR24", ignoreCase = true)
        val highPasses: Array<Lr24Crossover?>
        val lowPasses: Array<Lr24Crossover?>

        val limiterThresholdDb: Double = preset.limiter.thresholdDb

        init {
            val eq = preset.autoEq
            val amount = if (eq.amount.isFinite()) eq.amount.coerceIn(0.0, 1.0) else 1.0
            autoEqActive = eq.enabled && amount > 0.0 && eq.bands.isNotEmpty()
            if (autoEqActive) {
                autoEqPreampLin = if (eq.preampDb.isFinite()) dbToLin(eq.preampDb * amount) else 1.0
                autoEqLeft = buildBiquads(eq.bands, amount, sampleRate)
                autoEqRight = buildBiquads(eq.bands, amount, sampleRate)
            } else {
                autoEqPreampLin = 1.0
                autoEqLeft = emptyArray()
                autoEqRight = emptyArray()
            }

            if (heightActive) {
                heightHp = Biquad().apply {
                    set("HP", sampleRate.toDouble(), HEIGHT_HP_HZ, 0.0, Biquad.Q_BUTTERWORTH)
                }
                heightLp = Biquad().apply {
                    set("LP", sampleRate.toDouble(), HEIGHT_LP_HZ, 0.0, Biquad.Q_BUTTERWORTH)
                }
            } else {
                heightHp = null
                heightLp = null
            }

            if (crossoverActive) {
                val hpHz = clampCrossover(preset.crossover.hpHz)
                val lpHz = clampCrossover(preset.crossover.lpHz)
                val satLp = preset.crossover.satellitesLpHz
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(MIN_SATELLITE_LP_HZ, MAX_SATELLITE_LP_HZ)
                highPasses = Array(channels) { c ->
                    if (c == LFE_INDEX) null else Lr24Crossover(sampleRate.toDouble(), hpHz, true)
                }
                lowPasses = Array(channels) { c ->
                    if (c == LFE_INDEX) {
                        Lr24Crossover(sampleRate.toDouble(), lpHz, false)
                    } else if (satLp != null) {
                        Lr24Crossover(sampleRate.toDouble(), satLp, false)
                    } else {
                        null
                    }
                }
            } else {
                highPasses = arrayOfNulls(channels)
                lowPasses = arrayOfNulls(channels)
            }
        }

        fun reset() {
            for (p in processors) p.reset()
            for (f in autoEqLeft) f.reset()
            for (f in autoEqRight) f.reset()
            heightHp?.reset()
            heightLp?.reset()
            for (f in highPasses) f?.reset()
            for (f in lowPasses) f?.reset()
        }
    }

    private val loudness = LoudnessMeter(
        maxOf(channelCount, EngineSpec.OUT_CHANNELS),
        if (channelCount == EngineSpec.OUT_CHANNELS) {
            LoudnessMeter.DEFAULT_WEIGHTS_12
        } else {
            DoubleArray(channelCount) { 1.0 }
        },
    ).also { it.configure(outputSampleRate, channelCount) }

    private val limiter = MasterLimiter(channelCount, outputSampleRate)
    private val pendingBank = AtomicReference<RenderBank?>()
    private var activeBank = RenderBank(outputSampleRate, channelCount, TuningPreset.default())

    private val fadeSamples = (outputSampleRate * 10 / 1000).coerceAtLeast(1)
    private val volumeRampSamples = (outputSampleRate * 130 / 1000).coerceAtLeast(1)

    private var inputProcessor: PcmInputProcessor
    var maxOutputFrames: Int
        private set
    private var workChannels: Array<DoubleArray>

    /** 交错 12ch 输出帧缓冲，容量 = maxOutputFrames * channelCount。 */
    var outFrames: DoubleArray
        private set

    private val rmsByChannel = DoubleArray(channelCount) { -120.0 }
    private val peakByChannel = DoubleArray(channelCount) { -120.0 }
    private val sumSqScratch = DoubleArray(channelCount)
    private val peakScratch = DoubleArray(channelCount)

    /** 12 路 RMS（dBFS）；无信号为 -120。 */
    val rmsDb: DoubleArray
        get() = rmsByChannel

    /** 12 路峰值（dBFS）；无信号为 -120。 */
    val peakDb: DoubleArray
        get() = peakByChannel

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
        workChannels = Array(channelCount) { DoubleArray(maxOutputFrames) }
        outFrames = DoubleArray(maxOutputFrames * channelCount)
        limiter.configure(activeBank.limiterThresholdDb)
    }

    /** 切换输入 PCM 格式（重建输入解码/重采样状态并 reset DSP 状态；不改变预设与主音量）。 */
    fun configureInput(sampleRate: Int, channelCount: Int, encoding: Int) {
        val p = PcmInputProcessor(sampleRate, channelCount, encoding, outputSampleRate)
        inputProcessor = p
        maxOutputFrames = p.maxOutputFrames
        workChannels = Array(this.channelCount) { DoubleArray(maxOutputFrames) }
        outFrames = DoubleArray(maxOutputFrames * this.channelCount)
        reset()
    }

    /**
     * 控制线程：配置下一份 12 路处理条与全局参数（preamp / limiter / AutoEQ / 上混 / 分频），
     * 音频线程在块边界原子切换（10 ms 淡出→淡入）。
     */
    fun setPreset(preset: TuningPreset) {
        pendingBank.set(RenderBank(outputSampleRate, channelCount, preset))
    }

    /** 兼容旧调用：仅配置 FL/FR 两个通道条，其余通道与全局块用默认值（上混默认 off）。 */
    fun setPreset(left: ChannelParams, right: ChannelParams) {
        val channels = TuningPreset.defaultChannels().toMutableList()
        val li = left.index.coerceIn(0, channels.size - 1)
        val ri = right.index.coerceIn(0, channels.size - 1)
        channels[li] = left
        channels[ri] = right
        setPreset(TuningPreset(id = "legacy", channels = channels))
    }

    /** 控制线程：主音量 0..1，末级数字衰减，130 ms raised-cosine 平滑。 */
    fun setMasterVolume(volume: Float) {
        targetVolume = if (volume.isNaN()) 0f else volume.coerceIn(0f, 1f)
    }

    /** 清空 DSP 状态/计量/输入重采样（不改变预设与主音量目标）。 */
    fun reset() {
        activeBank.reset()
        limiter.reset()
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
        for (c in 0 until channelCount) {
            rmsByChannel[c] = -120.0
            peakByChannel[c] = -120.0
        }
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

    private fun applyBank(bank: RenderBank) {
        activeBank = bank
        limiter.configure(bank.limiterThresholdDb)
    }

    private fun renderBlock(srcL: DoubleArray, srcR: DoubleArray, frames: Int) {
        if (!hasProcessedAudio) {
            val pending = pendingBank.get()
            if (pending != null) {
                val next = pendingBank.getAndSet(null)
                if (next != null) applyBank(next)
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

        for (c in 0 until channelCount) {
            sumSqScratch[c] = 0.0
            peakScratch[c] = 0.0
        }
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
                    if (next != null) applyBank(next)
                    fadeState = FADE_IN
                    fadePos = 0
                } else {
                    fadeState = FADE_NONE
                    fadePos = 0
                }
                continue
            }

            renderSegment(activeBank, srcL, srcR, done, segLen)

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
                val base = (done + i) * channelCount
                for (c in 0 until channelCount) {
                    val v = workChannels[c][i] * g
                    outFrames[base + c] = if (v.isFinite()) v else 0.0
                }
                limiter.process(outFrames, base, channelCount)
                loudness.push(outFrames, base)
                for (c in 0 until channelCount) {
                    val v = outFrames[base + c]
                    sumSqScratch[c] += v * v
                    val a = if (v < 0.0) -v else v
                    if (a > peakScratch[c]) peakScratch[c] = a
                }
            }

            if (state == FADE_OUT && fadePos >= fadeSamples) {
                val next = pendingBank.getAndSet(null)
                if (next != null) applyBank(next)
                fadeState = FADE_IN
                fadePos = 0
            } else if (state == FADE_IN && fadePos >= fadeSamples) {
                fadeState = FADE_NONE
                fadePos = 0
            }
            done += segLen
        }

        val f = frames.toDouble()
        for (c in 0 until channelCount) {
            rmsByChannel[c] = if (sumSqScratch[c] > 0.0) 10.0 * log10(sumSqScratch[c] / f) else -120.0
            peakByChannel[c] = if (peakScratch[c] > 0.0) 20.0 * log10(peakScratch[c]) else -120.0
        }
        rmsDbLeft = rmsByChannel[0]
        rmsDbRight = if (channelCount > 1) rmsByChannel[1] else rmsByChannel[0]
        peakDbLeft = peakByChannel[0]
        peakDbRight = if (channelCount > 1) peakByChannel[1] else peakByChannel[0]
        lufsM = loudness.lufsM
        lufsS = loudness.lufsS
        lufsI = loudness.lufsI
        truePeakDb = loudness.truePeakDb
        framesProcessed += frames
    }

    /** 渲染一段输入到 [workChannels]（上混/分频/12 路 ChannelProcessor），零分配。 */
    private fun renderSegment(
        bank: RenderBank,
        srcL: DoubleArray,
        srcR: DoubleArray,
        offset: Int,
        frames: Int,
    ) {
        val ch = channelCount
        for (i in 0 until frames) {
            var l = srcL[offset + i]
            var r = srcR[offset + i]
            if (!l.isFinite()) l = 0.0
            if (!r.isFinite()) r = 0.0
            l *= bank.preampLin
            r *= bank.preampLin
            if (bank.autoEqActive) {
                l *= bank.autoEqPreampLin
                r *= bank.autoEqPreampLin
                val lf = bank.autoEqLeft
                for (k in lf.indices) l = lf[k].tick(l)
                val rf = bank.autoEqRight
                for (k in rf.indices) r = rf[k].tick(r)
            }

            if (bank.upmixSafe) {
                val mono = 0.5 * (l + r)
                val side = 0.5 * (l - r) * bank.widthLin
                val fl = mono + side
                val fr = mono - side
                val lp = 0.75 * l - 0.25 * r
                val rp = 0.75 * r - 0.25 * l
                val fc = 0.75 * mono
                val sl = 0.5 * (lp - 0.8 * rp)
                val sr = 0.5 * (rp - 0.8 * lp)
                var height = 0.0
                if (bank.heightActive) {
                    var h = mono
                    bank.heightHp?.let { h = it.tick(h) }
                    bank.heightLp?.let { h = it.tick(h) }
                    height = h * HEIGHT_LAYER_GAIN
                }
                for (c in 0 until ch) {
                    var v = when (c) {
                        0 -> fl
                        1 -> fr
                        2 -> fc
                        3 -> mono
                        4 -> sl
                        5 -> sr
                        6 -> sl
                        7 -> sr
                        8, 9, 10, 11 -> height
                        else -> 0.0
                    }
                    if (bank.crossoverActive) {
                        bank.highPasses[c]?.let { v = it.tick(v) }
                        bank.lowPasses[c]?.let { v = it.tick(v) }
                    }
                    workChannels[c][i] = v
                }
            } else {
                for (c in 0 until ch) {
                    var v = when (c) {
                        0 -> l
                        1 -> r
                        else -> 0.0
                    }
                    if (bank.crossoverActive) {
                        bank.highPasses[c]?.let { v = it.tick(v) }
                        bank.lowPasses[c]?.let { v = it.tick(v) }
                    }
                    workChannels[c][i] = v
                }
            }
        }
        for (c in 0 until ch) {
            bank.processors[c].process(workChannels[c], 0, frames, workChannels[c], 0)
        }
    }

    private companion object {
        const val FADE_NONE = 0
        const val FADE_OUT = 1
        const val FADE_IN = 2
        const val LFE_INDEX = 3
        const val MAX_WIDTH_DB = 3.0
        const val MIN_SATELLITE_LP_HZ = 20.0
        const val MAX_SATELLITE_LP_HZ = 20000.0
        const val HEIGHT_HP_HZ = 2000.0
        const val HEIGHT_LP_HZ = 6000.0
        /** 496 空间资产 mode3 高度层 2–6 kHz −16 dB。 */
        val HEIGHT_LAYER_GAIN: Double = 10.0.pow(-16.0 / 20.0)

        fun dbToLin(db: Double): Double = 10.0.pow(db / 20.0)

        fun clampCrossover(hz: Double): Double =
            if (hz.isFinite()) {
                hz.coerceIn(EngineSpec.MIN_CROSSOVER_HZ, EngineSpec.MAX_CROSSOVER_HZ)
            } else {
                EngineSpec.DEFAULT_CROSSOVER_HZ
            }

        fun buildBiquads(bands: List<PeqBand>, amount: Double, sampleRate: Int): Array<Biquad> =
            Array(bands.size) { i ->
                val b = bands[i]
                Biquad().apply {
                    val gain = if (b.gainDb.isFinite()) b.gainDb * amount else 0.0
                    set(b.type, sampleRate.toDouble(), b.fcHz, gain, b.q)
                }
            }
    }
}
