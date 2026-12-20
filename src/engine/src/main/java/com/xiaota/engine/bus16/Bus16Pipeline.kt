package com.xiaota.engine.bus16

import com.xiaota.engine.core.ThreeDaProtocol
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos

/**
 * 16ch 内部母线离线/实时渲染内核（纯 JVM，无 Android 依赖）：
 *
 * ```
 * PCM(2/6/8/12ch 任意采样率/位深) → 解码/重采样 48k → InputRouter → 16ch float32
 *   → 可选 7.2 上混 → 16 路 ChannelStripDsp（gain/polarity/fractional delay/PEQ，可旁路）
 *   → 7.1 氛围 AUX（ch12–ch15 湿声返回）→ 16→12 混合矩阵（默认单位阵、ch12–15 列为 0）
 *   → 7.3 等响补偿 → Master 增益 / 软限幅(-1 dBFS) → Packetizer12（现有 3DA 协议）
 * ```
 *
 * 实时约定：音频线程零分配、无锁；控制线程通过 [setConfig]/[setConfigSmooth] 提交配置，
 * 在 block 边界生效（平滑切换用 10 ms 淡出→淡入；氛围 A/B 自带 200 ms 平滑）。
 */
class Bus16Pipeline(config: Bus16Config = Bus16Config.default()) {
    val blockFrames: Int = config.blockFrames
    private val sampleRate = SAMPLE_RATE
    private val dither = config.dither
    private val ditherSeed = config.ditherSeed

    private val router = InputRouter()
    private val strips = Array(AudioBlock16.CHANNELS) { ChannelStripDsp(sampleRate, MAX_PEQ_BANDS, MAX_DELAY_SAMPLES) }
    private val upmix = StereoUpmixer(sampleRate)
    private val ambience = AmbienceProcessor(sampleRate)
    private val matrix = DownmixMatrix16to12()
    private val equalLoudness = EqualLoudnessCompensator(sampleRate)
    private val limiter = SoftLimiter(sampleRate)
    private val packetizer = Packetizer12(dither = dither, seed = ditherSeed)

    private val busBlock = AudioBlock16(blockFrames)
    private val outPlanes = Array(12) { FloatArray(blockFrames) }

    private val pendingConfig = AtomicReference<Bus16Config?>(null)
    private val pendingSmooth = AtomicReference<SmoothRequest?>(null)
    private var fadeState = FADE_NONE
    private var fadePos = 0
    private var fadeTotal = 0
    private var fadeTargetConfig: Bus16Config? = null

    private var input: MultiChannelPcmInput? = null
    private var framesInPacket = 0
    private var activeConfig: Bus16Config = config

    @Volatile
    var framesProcessed: Long = 0L
        private set

    val packetsBuilt: Long get() = packetizer.packetsBuilt
    val packetsDrained: Long get() = packetizer.packetsDrained
    val limitedSamples: Long get() = limiter.limitedSamples
    val outputPeak: Float get() = limiter.peakOut
    val ambienceWetPeak: Float get() = ambience.lastWetPeak
    val equalLoudnessLowGainDb: Double get() = equalLoudness.lowGainDb
    val equalLoudnessHighGainDb: Double get() = equalLoudness.highGainDb
    val upmixMixApplied: Double get() = upmix.mixApplied
    val framesInCurrentPacket: Int get() = framesInPacket

    init {
        require(blockFrames in 1..MAX_BLOCK_FRAMES) { "blockFrames must be in 1..$MAX_BLOCK_FRAMES" }
        require(config.matrix.size == 12 && config.matrix.all { it.size == 16 }) { "matrix must be 12x16" }
        router.configure(config.inputRoutes)
        matrix.configure(config.matrix)
        router.beginBlock()
        matrix.beginBlock()
        applyConfigInternal(config)
    }

    /** 控制线程：配置 PCM 输入格式（任意采样率/1–16ch/PCM16/float/24/32bit）。 */
    fun configureInput(sampleRate: Int, channelCount: Int, encoding: Int) {
        val p = MultiChannelPcmInput(sampleRate, channelCount, encoding, this.sampleRate, blockFrames)
        input = p
    }

    /** 控制线程：热更新配置；下一 block 边界原子生效（含矩阵/路由）。 */
    fun setConfig(config: Bus16Config) {
        validateConfig(config)
        router.configure(config.inputRoutes)
        matrix.configure(config.matrix)
        pendingConfig.set(config)
    }

    /** 控制线程：带淡出/淡入的配置切换（预设/切歌），默认 10 ms 过渡避免爆音。 */
    fun setConfigSmooth(config: Bus16Config, fadeMs: Int = 10) {
        validateConfig(config)
        router.configure(config.inputRoutes)
        matrix.configure(config.matrix)
        if (fadeMs <= 0) {
            pendingConfig.set(config)
        } else {
            pendingSmooth.set(SmoothRequest(config, (fadeMs * sampleRate / 1000).coerceAtLeast(1)))
        }
    }

    /** 跟随系统音量 0..1（7.3 等响补偿；大音量自动收敛为平直）。 */
    fun setSystemVolume(volume: Float) {
        equalLoudness.setVolume(volume.toDouble())
    }

    fun reset() {
        for (s in strips) s.reset()
        ambience.reset()
        upmix.reset()
        equalLoudness.reset()
        limiter.reset()
        packetizer.reset()
        framesInPacket = 0
        framesProcessed = 0L
        fadeState = FADE_NONE
        fadePos = 0
        fadeTargetConfig = null
        input?.reset()
    }

    /**
     * 消费输入 PCM（最多推进到下一个 3DA 包完成）；返回本次消费的输入字节数。
     * 有 pending 包时必须先 [drainPacket]；音频线程零分配。
     */
    fun processPcm(inputBuffer: ByteBuffer): Int {
        val inp = input ?: return 0
        val startPos = inputBuffer.position()
        while (inputBuffer.hasRemaining() && !packetizer.hasPending()) {
            val room = PAYLOAD_FRAMES - framesInPacket
            if (room <= 0) break
            val chunk = minOf(blockFrames, room)
            val n = inp.processNext(inputBuffer, chunk)
            if (n > 0) {
                processSource(inp.output, inp.channelCount, n)
            } else if (inputBuffer.position() == startPos && !inputBuffer.hasRemaining()) {
                break
            }
        }
        return inputBuffer.position() - startPos
    }

    /** 输入 EOS：吐出重采样尾样本；返回本次处理帧数（重复调用直到 0）。 */
    fun drainInputTail(): Int {
        val inp = input ?: return 0
        if (packetizer.hasPending()) return 0
        val room = PAYLOAD_FRAMES - framesInPacket
        if (room <= 0) return 0
        val chunk = minOf(blockFrames, room)
        val n = inp.drainTail(chunk)
        if (n > 0) processSource(inp.output, inp.channelCount, n)
        return n
    }

    /** 把不足 1024 帧的尾包补静音封包。 */
    fun padTail(): Boolean {
        val ok = packetizer.padTailToPacket()
        framesInPacket = 0
        return ok
    }

    /**
     * 离线/测试：直接注入 16ch 内部母线（绕过输入路由与上混；用于隔离测试与内部诊断）。
     * 调用方需在 packetizer 有 pending 包时先 drain；否则会抛 IllegalStateException。
     */
    fun processBus16Block(block: AudioBlock16) {
        var offset = 0
        val total = block.frames
        while (offset < total) {
            if (packetizer.hasPending()) throw IllegalStateException("drain pending packet before processing more")
            val room = PAYLOAD_FRAMES - framesInPacket
            val chunk = minOf(blockFrames, total - offset, room)
            for (c in 0 until AudioBlock16.CHANNELS) {
                System.arraycopy(block.planes[c], offset, busBlock.planes[c], 0, chunk)
            }
            processBus16Internal(chunk)
            offset += chunk
        }
    }

    /** 流式音频线程零分配入口：把已解码的 sourceChannels 路 48k float32 帧送入引擎。 */
    fun processSourceFrames(sourcePlanes: Array<FloatArray>, sourceChannels: Int, frames: Int) {
        var offset = 0
        while (offset < frames) {
            if (packetizer.hasPending()) throw IllegalStateException("drain pending packet before processing more")
            val room = PAYLOAD_FRAMES - framesInPacket
            val chunk = minOf(blockFrames, frames - offset, room)
            beginChunk()
            // 复制偏移段到临时平面（复用 busBlock 之前先路由：InputRouter 只支持 offset 0，故此处复制）
            for (c in 0 until minOf(sourceChannels, sourcePlanes.size)) {
                System.arraycopy(sourcePlanes[c], offset, sourceScratch[c], 0, chunk)
            }
            router.route(sourceScratch, sourceChannels, chunk, busBlock)
            upmix.process(busBlock, sourceChannels, chunk)
            processBus16Internal(chunk, alreadyRouted = true)
            offset += chunk
        }
    }

    private val sourceScratch: Array<FloatArray> = Array(AudioBlock16.CHANNELS) { FloatArray(blockFrames) }

    private fun processSource(srcPlanes: Array<FloatArray>, sourceChannels: Int, frames: Int) {
        beginChunk()
        router.route(srcPlanes, sourceChannels, frames, busBlock)
        upmix.process(busBlock, sourceChannels, frames)
        processBus16Internal(frames, alreadyRouted = true)
    }

    private fun processBus16Internal(frames: Int, alreadyRouted: Boolean = false) {
        if (!alreadyRouted) beginChunk()
        busBlock.setFrames(frames)
        for (c in 0 until AudioBlock16.CHANNELS) {
            strips[c].processInPlace(busBlock.planes[c], frames)
        }
        ambience.process(busBlock, frames)
        matrix.process(busBlock, frames, outPlanes)
        equalLoudness.process(outPlanes, 12, frames)
        limiter.process(outPlanes, 12, frames)
        emitOutput(frames)
        framesProcessed += frames
    }

    private fun beginChunk() {
        router.beginBlock()
        matrix.beginBlock()
        val imm = pendingConfig.getAndSet(null)
        if (imm != null) {
            pendingSmooth.set(null)
            applyConfigInternal(imm)
            matrix.beginBlock()
            fadeState = FADE_NONE
            fadePos = 0
            fadeTargetConfig = null
        } else if (fadeState == FADE_NONE) {
            val req = pendingSmooth.getAndSet(null)
            if (req != null) {
                fadeTargetConfig = req.config
                fadeTotal = req.fadeFrames
                fadePos = 0
                fadeState = FADE_OUT
            }
        }
    }

    private fun emitOutput(frames: Int) {
        var fade = fadeState
        var pos = fadePos
        val total = fadeTotal
        for (i in 0 until frames) {
            if (fade != FADE_NONE && total > 0) {
                val p = pos.toDouble() / total
                val scale = if (fade == FADE_OUT) {
                    (0.5 + 0.5 * cos(PI * p)).toFloat()
                } else {
                    (0.5 - 0.5 * cos(PI * p)).toFloat()
                }
                pos++
                if (scale != 1f) {
                    for (c in 0 until 12) outPlanes[c][i] *= scale
                }
                if (pos >= total) {
                    if (fade == FADE_OUT) {
                        val target = fadeTargetConfig
                        if (target != null) {
                            applyConfigInternal(target)
                            matrix.beginBlock()
                        }
                        fade = FADE_IN
                        pos = 0
                    } else {
                        fade = FADE_NONE
                        pos = 0
                        fadeTargetConfig = null
                    }
                }
            }
            packetizer.pushFramePlanes(outPlanes, i)
        }
        fadeState = fade
        fadePos = pos
        framesInPacket += frames
        if (framesInPacket >= PAYLOAD_FRAMES) framesInPacket = 0
    }

    private fun applyConfigInternal(cfg: Bus16Config) {
        for (c in 0 until AudioBlock16.CHANNELS) {
            var sc: ChannelStripConfig? = null
            for (ch in cfg.channels) {
                if (ch.index == c) {
                    sc = ch
                    break
                }
            }
            strips[c].applyConfig(sc ?: ChannelStripConfig(index = c))
        }
        ambience.applyConfig(cfg.ambience)
        upmix.applyConfig(cfg.upmix)
        equalLoudness.applyConfig(cfg.equalLoudness)
        limiter.applyConfig(cfg.limiter, cfg.masterGainDb)
        activeConfig = cfg
    }

    private fun validateConfig(cfg: Bus16Config) {
        require(cfg.blockFrames == blockFrames) {
            "blockFrames fixed at construction ($blockFrames), got ${cfg.blockFrames}"
        }
        require(cfg.dither == dither && cfg.ditherSeed == ditherSeed) {
            "dither/seed fixed at construction (dither=$dither, seed=$ditherSeed)"
        }
        require(cfg.matrix.size == 12 && cfg.matrix.all { it.size == 16 }) { "matrix must be 12x16" }
    }

    /** 当前 pending 包（只读，供 sink 非阻塞写）；无 pending 返回 null。 */
    fun pendingPacketBuffer(): ByteBuffer? = packetizer.pendingBuffer()

    /** 把当前 pending 包复制到 [dst]（可分批；写满后自动标记消费）。返回复制字节数。 */
    fun drainPacket(dst: ByteBuffer): Int {
        val p = packetizer.pendingBuffer() ?: return 0
        val n = minOf(p.remaining(), dst.remaining())
        if (n <= 0) return 0
        val oldLimit = p.limit()
        p.limit(p.position() + n)
        dst.put(p)
        p.limit(oldLimit)
        if (!p.hasRemaining()) packetizer.markPendingConsumed()
        return n
    }

    /** 消费完整 pending 包到 ByteArray（离线测试用）。 */
    fun drainPacketToArray(): ByteArray? {
        val p = packetizer.pendingBuffer() ?: return null
        val out = ByteArray(p.remaining())
        p.get(out)
        packetizer.markPendingConsumed()
        return out
    }

    fun hasPendingPacket(): Boolean = packetizer.hasPending()

    /** 当前生效配置（只读快照）。 */
    fun activeConfig(): Bus16Config = activeConfig

    private class SmoothRequest(val config: Bus16Config, val fadeFrames: Int)

    companion object {
        const val SAMPLE_RATE = 48000
        const val PAYLOAD_FRAMES = ThreeDaProtocol.PAYLOAD_FRAMES // 1024
        const val MAX_BLOCK_FRAMES = 4096
        private const val MAX_PEQ_BANDS = 16
        private const val MAX_DELAY_SAMPLES = 4096 // ≈85 ms @48k，覆盖 20 ms 调音延时
        private const val FADE_NONE = 0
        private const val FADE_OUT = 1
        private const val FADE_IN = 2

        /**
         * 离线渲染便捷入口：合成 PCM → 3DA 12ch 包字节（每包 44,472 B）。
         * 注意：此方法会分配输出 ByteArray，仅用于离线测试/回归；实时音频线程走 processPcm/drainPacket。
         */
        fun renderPcm(
            config: Bus16Config,
            input: ByteBuffer,
            sampleRate: Int,
            channelCount: Int,
            encoding: Int,
            padTail: Boolean = true,
        ): ByteArray {
            val pipeline = Bus16Pipeline(config)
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
    }
}
