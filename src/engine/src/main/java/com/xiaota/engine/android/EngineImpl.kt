package com.xiaota.engine.android

import android.content.Context
import com.xiaota.engine.api.AudioEngine
import com.xiaota.engine.api.EngineCallbacks
import com.xiaota.engine.api.EngineMode
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.GuardReport
import com.xiaota.engine.api.MeterSnapshot
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import com.xiaota.engine.api.SelfTestReport
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.core.PcmEncoding
import com.xiaota.engine.core.PresetGuard
import com.xiaota.engine.core.StereoRenderPipeline
import com.xiaota.engine.core.ThreeDaPacketizer
import com.xiaota.engine.core.ThreeDaProtocol
import com.xiaota.engine.core.ThreeDaRenderPipeline
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * [AudioEngine] 的 2ch 真实输出实现（契约 v1.1 / docs/引擎契约_v1.md §3、§4、§6、§7）。
 *
 * M1b-2ch-render 范围：
 *  - `open(STEREO_2CH)` 打开真实 2ch AudioTrack：48 kHz / PCM16 / STEREO（[StereoRenderPipeline] 内部固定 48 kHz），
 *    `AudioTrack.volume` 恒 1.0f，用户音量由 `setMasterVolume` 在引擎末级做 130 ms 数字衰减；
 *  - `applyPreset` 跑 [PresetGuard]（CurveGuard 三道守卫 + 曲线域回缩），把守卫后的 FL/FR 通道参数接到
 *    `ChannelProcessor`（增益/PEQ/延时/极性/静音），块边界原子切换；
 *  - 末级挂 `LoudnessMeter`，`meter()`/`diagnosticsJson()` 输出真实计量；
 *  - `submitPcm` 提供 PCM 直推入口（测量/自检/本地 PCM 回放）；Media3 播放本地文件走
 *    [EngineRenderersFactory] / [EngineAudioSink]（共用同一套 DSP 与 AudioTrack 输出代码）；
 *  - 回调 v1.1 语义：open/close/手动切路由/运行期回退触发 onRouteChanged，自动回退随后触发 onFallbackResync。
 *
 * M1c 增量：`open(THREE_DA_12CH)` 走真实 12ch 3DA 输出路径（按 `AudioDeviceInfo.address` 含
 * `bus10_3da_out` 选设备，[ThreeDaPacketizer] 组 44,472 B 包，AudioTrack.volume 恒 1.0f）；
 * 打开失败仍返回 false 并锁本次进程 2ch，由调用方按契约 `open(STEREO_2CH)`；写失败/看门狗回退
 * 语义由 [Avtr3daAudioSink] / [RoutingAudioSink] 承载。原厂 pin/restore 不在本类范围。
 * 控制方法线程安全；音频线程（Media3 playback 线程 / 直推调用线程）零分配、无锁。
 */
class EngineImpl @JvmOverloads constructor(
    context: Context? = null,
) : AudioEngine {

    private var outputFactory: AudioOutputFactory = DefaultAudioOutputFactory(context)
    private val pipeline = StereoRenderPipeline(EngineSpec.SAMPLE_RATE)
    private val threeDaPipeline = ThreeDaRenderPipeline(EngineSpec.SAMPLE_RATE)
    private var packetizerFactory: () -> ThreeDaPacketizer = { ThreeDaPacketizer() }
    private var packetizer: ThreeDaPacketizer = packetizerFactory()

    internal constructor(context: Context?, outputFactory: AudioOutputFactory) : this(context) {
        this.outputFactory = outputFactory
    }

    internal constructor(
        context: Context?,
        outputFactory: AudioOutputFactory,
        packetizerFactory: () -> ThreeDaPacketizer,
    ) : this(context, outputFactory) {
        this.packetizerFactory = packetizerFactory
        this.packetizer = packetizerFactory()
    }

    private val lock = Any()

    private var opened: Boolean = false
    @Volatile
    private var route: OutputRoute? = null
    private var routingMode: RoutingMode = RoutingMode.AUTO
    private var engineMode: EngineMode = EngineMode.DEFAULT
    private var sampleRate: Int = EngineSpec.SAMPLE_RATE
    private var activePresetId: String? = null
    @Volatile
    private var packetsWritten: Long = 0
    @Volatile
    private var packetsDrained: Long = 0
    @Volatile
    private var underruns: Long = 0
    @Volatile
    private var shortWrites: Long = 0
    private var fallbackReason: String? = null
    @Volatile
    private var lastError: String? = null
    private var masterVolume: Float = 1.0f
    private var threeDaLockedToStereo: Boolean = false
    private var inCall: Boolean = false
    private var transientCallFallback: Boolean = false
    private var callbacks: EngineCallbacks? = null

    /** 原厂 SDK 反射不在本次范围（由原厂系统集成工程师负责），保持平板口径 false。M1b 接原厂反射后替换。 */
    private val factorySdkAvailable: Boolean = false

    @Volatile
    private var output: AudioOutput? = null

    // 直推 PCM 的输入格式跟踪与输出暂存（仅在 submitPcm 调用线程使用，音频循环内零分配）。
    private var inputSampleRate: Int = -1
    private var inputChannels: Int = 0
    private var inputEncoding: Int = 0
    private var pcmScratch: ByteBuffer? = null

    override fun open(route: OutputRoute, sampleRate: Int): Boolean {
        val before: EngineStatus
        val after: EngineStatus
        val ok: Boolean
        // 契约 §7：内部处理与输出固定 48 kHz；参数保留用于 API 兼容，输出始终按 EngineSpec.SAMPLE_RATE 建轨。
        val effectiveRate = EngineSpec.SAMPLE_RATE
        synchronized(lock) {
            before = statusLocked()
            output?.release()
            output = null
            resetStreamStateLocked()
            this.sampleRate = effectiveRate
            when (route) {
                OutputRoute.STEREO_2CH -> {
                    // 3DA 打开失败或运行期回退后，调用方按契约回退 open(STEREO_2CH)：
                    // 保留降级原因供 status/回调/selfTest 标注，但 2ch 已就绪本身是合法结果。
                    val priorDegradedReason = if (threeDaLockedToStereo || transientCallFallback) fallbackReason else null
                    val created = try {
                        outputFactory.open(effectiveRate, null, 0)
                    } catch (t: Throwable) {
                        null
                    }
                    if (created != null && created.play()) {
                        output = created
                        opened = true
                        this.route = OutputRoute.STEREO_2CH
                        fallbackReason = priorDegradedReason
                        lastError = null
                        ok = true
                    } else {
                        created?.release()
                        opened = false
                        this.route = null
                        val reason = "2ch AudioTrack open failed (sampleRate=$effectiveRate, pcm16, stereo)"
                        fallbackReason = reason
                        lastError = reason
                        ok = false
                    }
                }

                OutputRoute.THREE_DA_12CH -> {
                    opened = false
                    this.route = null
                    if (routingMode == RoutingMode.AUTO && threeDaLockedToStereo) {
                        val reason = "3DA locked to stereo for this process after an earlier failure: $fallbackReason"
                        fallbackReason = reason
                        lastError = reason
                        ok = false
                    } else {
                        val created = try {
                            outputFactory.openThreeDa(effectiveRate, null, 0)
                        } catch (t: Throwable) {
                            null
                        }
                        if (created != null && created.play()) {
                            output = created
                            opened = true
                            this.route = OutputRoute.THREE_DA_12CH
                            fallbackReason = null
                            lastError = null
                            threeDaLockedToStereo = false
                            transientCallFallback = false
                            ok = true
                        } else {
                            created?.release()
                            val baseReason = "3DA output unavailable: no output device with address containing " +
                                "${ThreeDaProtocol.DEVICE_ADDRESS_HINT} or AudioTrack(" +
                                "ENC=${ThreeDaProtocol.ENCODING_3DA_16BIT}, ${ThreeDaProtocol.SAMPLE_RATE}, " +
                                "${ThreeDaProtocol.CHANNELS}ch) open failed"
                            if (inCall) {
                                // 486：蓝牙通话态 AudioPolicy 拒绝 direct output（status -38）；487：瞬态回退不锁
                                transientCallFallback = true
                                threeDaLockedToStereo = false
                                val reason = "$baseReason (in call, transient fallback; no failedThisBoot lock)"
                                fallbackReason = reason
                                lastError = reason
                            } else {
                                fallbackReason = baseReason
                                lastError = baseReason
                                threeDaLockedToStereo = true
                            }
                            ok = false
                        }
                    }
                }
            }
            after = statusLocked()
        }
        if (after != before) dispatchRouteChanged(after)
        return ok
    }

    private fun resetStreamStateLocked() {
        pcmScratch = null
        inputSampleRate = -1
        inputChannels = 0
        inputEncoding = 0
        pipeline.reset()
        threeDaPipeline.reset()
        packetizer = packetizerFactory()
        packetizer.reset()
        packetsWritten = 0
        packetsDrained = 0
        underruns = 0
        shortWrites = 0
    }

    override fun close() {
        val before: EngineStatus
        val after: EngineStatus
        val old: AudioOutput?
        synchronized(lock) {
            before = statusLocked()
            old = output
            output = null
            opened = false
            route = null
            fallbackReason = null
            resetStreamStateLocked()
            after = statusLocked()
        }
        old?.release()
        if (after != before) dispatchRouteChanged(after)
    }

    override fun setRoutingMode(mode: RoutingMode) {
        val before: EngineStatus
        val after: EngineStatus
        synchronized(lock) {
            before = statusLocked()
            routingMode = mode
            // 显式切路由清本次进程的 3DA 失败锁（PND-AUDIO-014 三规则之一）；AUTO 不主动清锁。
            if (mode == RoutingMode.THREE_DA || mode == RoutingMode.STEREO_2CH) {
                threeDaLockedToStereo = false
                transientCallFallback = false
            }
            after = statusLocked()
        }
        if (after != before) dispatchRouteChanged(after)
    }

    /**
     * 通话态钩子：通话中 3DA 被拒按瞬态回退（不锁 failedThisBoot）；挂断后触发
     * [EngineCallbacks.onRouteReallowed] 让上层重新加载当前曲并重新选择路由，不自动续播。
     */
    override fun onCallStateChanged(inCall: Boolean) {
        val was = this.inCall
        this.inCall = inCall
        if (was && !inCall && transientCallFallback) {
            transientCallFallback = false
            val cb = synchronized(lock) { callbacks }
            try {
                cb?.onRouteReallowed()
            } catch (_: Throwable) {
                // 回调异常不得影响引擎状态
            }
        }
    }

    override fun applyPreset(preset: TuningPreset): GuardReport {
        val guarded = PresetGuard.enforce(preset)
        val applied = guarded.preset
        pipeline.setPreset(applied.channel(0), applied.channel(1))
        threeDaPipeline.setPreset(applied)
        synchronized(lock) {
            activePresetId = applied.id
        }
        return guarded.report
    }

    override fun setMasterVolume(volume: Float) {
        val v = if (volume.isNaN()) 0f else volume.coerceIn(0f, 1f)
        pipeline.setMasterVolume(v)
        threeDaPipeline.setMasterVolume(v)
        synchronized(lock) {
            masterVolume = v
        }
    }

    override fun setEngineMode(mode: EngineMode) {
        synchronized(lock) {
            engineMode = mode
        }
    }

    override fun setCallbacks(callbacks: EngineCallbacks?) {
        synchronized(lock) {
            this.callbacks = callbacks
        }
    }

    override fun status(): EngineStatus = synchronized(lock) { statusLocked() }

    override fun meter(): MeterSnapshot = synchronized(lock) {
        syncUnderrunsLocked()
        val rms = DoubleArray(EngineSpec.OUT_CHANNELS) { -120.0 }
        val peak = DoubleArray(EngineSpec.OUT_CHANNELS) { -120.0 }
        val isThreeDa = route == OutputRoute.THREE_DA_12CH
        if (isThreeDa) {
            val r = threeDaPipeline.rmsDb
            val p = threeDaPipeline.peakDb
            for (c in 0 until minOf(EngineSpec.OUT_CHANNELS, r.size, p.size)) {
                rms[c] = r[c]
                peak[c] = p[c]
            }
        } else {
            rms[0] = pipeline.rmsDbLeft
            rms[1] = pipeline.rmsDbRight
            peak[0] = pipeline.peakDbLeft
            peak[1] = pipeline.peakDbRight
        }
        MeterSnapshot(
            rmsDb = rms,
            peakDb = peak,
            lufsM = if (isThreeDa) threeDaPipeline.lufsM else pipeline.lufsM,
            lufsS = if (isThreeDa) threeDaPipeline.lufsS else pipeline.lufsS,
            lufsI = if (isThreeDa) threeDaPipeline.lufsI else pipeline.lufsI,
            truePeakDb = if (isThreeDa) threeDaPipeline.truePeakDb else pipeline.truePeakDb,
            packetsWritten = packetsWritten,
            underruns = underruns,
            shortWrites = shortWrites,
            cpuLoadEstimate = if (isThreeDa) threeDaPipeline.cpuLoadEstimate else pipeline.cpuLoadEstimate,
        )
    }

    override fun selfTest(): SelfTestReport = synchronized(lock) {
        val s = statusLocked()
        val fallback = s.fallbackReason
        if (s.opened && s.route == OutputRoute.STEREO_2CH) {
            // 2ch 是合法输出/回退路由：就绪即通过；3DA 失败后的 2ch 回退用 degraded 标注原因，不判失败。
            val degraded = !fallback.isNullOrBlank()
            val details = ArrayList<String>(3)
            details.add(
                "route=STEREO_2CH: 2ch PCM16 output is ready; 2ch (including 3DA fallback) is a legal route, " +
                    "3DA 150-packet selfTest is not applicable",
            )
            if (degraded) details.add("degraded=true degradedReason=$fallback")
            details.add(
                "opened=true route=STEREO_2CH sampleRate=${s.sampleRate} outChannels=${s.outChannels}",
            )
            SelfTestReport(
                passed = true,
                route = OutputRoute.STEREO_2CH,
                packetsWritten = 0,
                underrunCount = s.underruns,
                durationMs = 0,
                details = details,
                degraded = degraded,
                degradedReason = if (degraded) fallback else null,
            )
        } else if (s.opened && s.route == OutputRoute.THREE_DA_12CH) {
            selfTestThreeDaLocked()
        } else {
            val reason = fallback ?: s.lastError ?: when {
                !s.opened -> "output not opened"
                else -> "12ch/3DA 150-packet selfTest is not available for route=${s.route}"
            }
            SelfTestReport(
                passed = false,
                route = s.route,
                packetsWritten = 0,
                underrunCount = s.underruns,
                durationMs = 0,
                details = listOf(
                    "selfTest failed: 12ch/3DA route is not ready (${s.route?.name ?: "null"})",
                    "reason=$reason",
                    "opened=${s.opened} route=${s.route?.name ?: "null"} " +
                        "sampleRate=${s.sampleRate} outChannels=${s.outChannels}",
                ),
            )
        }
    }

    private data class ThreeDaSelfTestAttempt(
        val error: String?,
        val shortWrites: Long,
        val underrunsAfter: Long,
        val durationMs: Long,
        val packetsWritten: Int,
    )

    /**
     * 3DA 路由启动自检（契约 §5）：连续写 150 个 3DA16 包（≈3.13 s）并统计 underrun / 短写。
     * 使用独立打包器写静音包，不扰动当前播放流与主 packetizer。仅在 [selfTest] 的锁内调用。
     *
     * REALCAR-001 ISSUE-02：冷启轨道若已被 AudioFlinger 摘除（-1003），首测必然失败；
     * 首测失败后重建 3DA 轨并重试一次，重建失败只记 lastError，不锁 failedThisBoot。
     * 注意：12ch 回采与合法包样本 sha 尚未在实车验证（仅 JVM/离线验证）。
     */
    private fun selfTestThreeDaLocked(): SelfTestReport {
        val details = ArrayList<String>(8)
        var attempt = runThreeDaSelfTestAttemptLocked(output)
        var passed = attempt.error == null && attempt.underrunsAfter == 0L && attempt.shortWrites == 0L
        var retryNote: String? = null
        if (!passed) {
            val firstFailure = attempt.error
                ?: "underruns=${attempt.underrunsAfter} shortWrites=${attempt.shortWrites}"
            val rebuilt = rebuildThreeDaOutputLocked()
            if (rebuilt != null) {
                attempt = runThreeDaSelfTestAttemptLocked(rebuilt)
                passed = attempt.error == null && attempt.underrunsAfter == 0L && attempt.shortWrites == 0L
                retryNote = if (passed) {
                    "selfTest first attempt failed ($firstFailure); rebuilt 3DA track and retried once: passed"
                } else {
                    val secondFailure = attempt.error
                        ?: "underruns=${attempt.underrunsAfter} shortWrites=${attempt.shortWrites}"
                    "selfTest first attempt failed ($firstFailure); rebuilt 3DA track and retried once: " +
                        "still failed ($secondFailure)"
                }
            } else {
                retryNote = "selfTest first attempt failed ($firstFailure); 3DA track rebuild failed " +
                    "(no failedThisBoot lock; next attempt will retry)"
            }
        }
        underruns = maxOf(underruns, attempt.underrunsAfter)
        lastError = if (passed) null else (retryNote ?: attempt.error)
        val current = statusLocked()
        val durationMs = attempt.durationMs
        details.add(
            "route=THREE_DA_12CH: 12ch 3DA16 output ready " +
                "(ENC=${ThreeDaProtocol.ENCODING_3DA_16BIT}, ${ThreeDaProtocol.SAMPLE_RATE}, " +
                "${ThreeDaProtocol.CHANNELS}ch, packet=${ThreeDaProtocol.PACKET_BYTES}B)",
        )
        details.add(
            "selfTest wrote ${attempt.packetsWritten} packets " +
                "(${attempt.packetsWritten * ThreeDaProtocol.PAYLOAD_FRAMES} frames) " +
                "durationMs=$durationMs underruns=${attempt.underrunsAfter} shortWrites=${attempt.shortWrites}",
        )
        if (retryNote != null) details.add(retryNote)
        details.add(
            "opened=${current.opened} route=${current.route} " +
                "sampleRate=${current.sampleRate} outChannels=${current.outChannels}",
        )
        details.add(
            "12ch capture / legal packet sha not verified on real car; " +
                "true-car output pending probe18 (JVM/offline only)",
        )
        if (attempt.error != null) details.add("reason=${attempt.error}")
        return SelfTestReport(
            passed = passed,
            route = OutputRoute.THREE_DA_12CH,
            packetsWritten = attempt.packetsWritten,
            underrunCount = attempt.underrunsAfter,
            durationMs = durationMs,
            details = details,
        )
    }

    private fun runThreeDaSelfTestAttemptLocked(out: AudioOutput?): ThreeDaSelfTestAttempt {
        val t0 = System.nanoTime()
        var short = 0L
        var error: String? = null
        var underrunsAfter = underruns
        var packets = 0
        if (out == null) {
            error = "3DA output is null"
        } else {
            val testPacketizer = try {
                packetizerFactory()
            } catch (t: Throwable) {
                error = "3DA packetizer init failed: ${t.message ?: t.javaClass.simpleName}"
                null
            }
            if (testPacketizer != null) {
                try {
                    val frames = DoubleArray(testPacketizer.channels)
                    val perPacket = testPacketizer.payloadFrames
                    var p = 0
                    while (p < SELF_TEST_PACKETS && error == null) {
                        var f = 0
                        while (f < perPacket) {
                            testPacketizer.pushFrame(frames, 0)
                            f++
                        }
                        val pending = testPacketizer.pendingBuffer()
                        if (pending == null) {
                            error = "3DA packetizer produced no pending packet at #$p"
                            break
                        }
                        while (pending.hasRemaining()) {
                            val remaining = pending.remaining()
                            val w = out.writeBlocking(pending, remaining)
                            if (w <= 0) {
                                error = "3DA selfTest write failed ($w) at packet #$p"
                                break
                            }
                            if (w < remaining) short++
                        }
                        if (error == null) {
                            testPacketizer.markPendingConsumed()
                            packets++
                        }
                        p++
                    }
                    underrunsAfter = maxOf(underrunsAfter, out.underrunCount.toLong())
                } catch (t: Throwable) {
                    error = "3DA selfTest write threw: ${t.message ?: t.javaClass.simpleName}"
                }
            }
        }
        val durationMs = (System.nanoTime() - t0) / 1_000_000L
        return ThreeDaSelfTestAttempt(error, short, underrunsAfter, durationMs, packets)
    }

    /**
     * 重建 3DA 输出（首测失败后的自愈路径）：新建轨成功后替换旧轨并重置流状态；
     * 重建失败保持原路由状态，不设置 threeDaLockedToStereo，不破坏通话态瞬态回退标记。
     */
    private fun rebuildThreeDaOutputLocked(): AudioOutput? {
        val created = try {
            outputFactory.openThreeDa(EngineSpec.SAMPLE_RATE, null, 0)
        } catch (_: Throwable) {
            null
        } ?: return null
        val started = try {
            created.play()
        } catch (_: Throwable) {
            false
        }
        if (!started) {
            created.release()
            return null
        }
        val old = output
        output = created
        opened = true
        route = OutputRoute.THREE_DA_12CH
        fallbackReason = null
        lastError = null
        pipeline.reset()
        threeDaPipeline.reset()
        packetizer = packetizerFactory()
        pcmScratch = null
        inputSampleRate = -1
        inputChannels = 0
        inputEncoding = 0
        old?.release()
        return created
    }

    override fun diagnosticsJson(): String {
        val s = status()
        val m = meter()
        val json = buildJsonObject {
            put("apiVersion", apiVersion)
            if (s.route != null) put("route", s.route.name) else put("route", JsonNull)
            put("routingMode", s.routingMode.name)
            put("engineMode", s.engineMode.name)
            put("sampleRate", s.sampleRate)
            put("packetsWritten", s.packetsWritten)
            put("underruns", s.underruns)
            put("shortWrites", s.shortWrites)
            put("lufs", m.lufsM)
            put("truePeakDb", m.truePeakDb)
            if (s.factorySdkAvailable != null) {
                put("factorySdkAvailable", s.factorySdkAvailable)
            } else {
                put("factorySdkAvailable", JsonNull)
            }
            if (s.activePresetId != null) put("activePresetId", s.activePresetId) else put("activePresetId", JsonNull)
            if (s.lastError != null) put("lastError", s.lastError) else put("lastError", JsonNull)
        }
        return json.toString()
    }

    /**
     * Android 扩展：向已打开的引擎直推 PCM（测量 / 自检 / 本地 PCM 回放验证用）。
     *
     * 支持 PCM16 / float / 24bit / 32bit、1–8ch、任意输入采样率（内部重采样到 48 kHz）；
     * 阻塞写满所有渲染输出后返回。2ch 路由输出 PCM16 到 2ch AudioTrack；3DA 路由经
     * [ThreeDaPacketizer] 组成 44,472 B 包写 12ch AudioTrack。未打开时返回 0。
     * Media3 播放本地文件不需要调用本方法，走 [EngineRenderersFactory]。
     */
    @JvmOverloads
    fun submitPcm(
        input: ByteBuffer,
        sampleRate: Int = EngineSpec.SAMPLE_RATE,
        channelCount: Int = 2,
        encoding: Int = PcmEncoding.PCM_16BIT,
        endOfStream: Boolean = false,
    ): Int {
        val out = output ?: return 0
        if (sampleRate <= 0 || channelCount < 1 || channelCount > EngineSpec.MAX_INPUT_CHANNELS ||
            !PcmEncoding.isSupported(encoding)
        ) {
            lastError = "unsupported submitPcm input: channels=$channelCount sampleRate=$sampleRate encoding=$encoding"
            return 0
        }
        val isThreeDa = route == OutputRoute.THREE_DA_12CH
        val totalIn = input.remaining()
        if (inputSampleRate != sampleRate || inputChannels != channelCount || inputEncoding != encoding) {
            if (isThreeDa) {
                threeDaPipeline.configureInput(sampleRate, channelCount, encoding)
            } else {
                pipeline.configureInput(sampleRate, channelCount, encoding)
                pcmScratch = ByteBuffer.allocateDirect(pipeline.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
            }
            inputSampleRate = sampleRate
            inputChannels = channelCount
            inputEncoding = encoding
        }
        if (isThreeDa) {
            return submitPcmThreeDa(out, input, sampleRate, channelCount, encoding, endOfStream)
        }
        val scratch = pcmScratch ?: return 0
        while (input.hasRemaining()) {
            scratch.clear()
            val n = pipeline.processNext(input, scratch)
            if (n > 0) {
                scratch.flip()
                writeAllBlocking(out, scratch)
                updatePacketCounters()
            }
        }
        if (endOfStream) {
            while (true) {
                scratch.clear()
                val n = pipeline.drainTail(scratch)
                if (n <= 0) break
                scratch.flip()
                writeAllBlocking(out, scratch)
                updatePacketCounters()
            }
            packetsDrained = packetsWritten
            pipeline.resetInputStage()
        }
        return totalIn - input.remaining()
    }

    private fun submitPcmThreeDa(
        out: AudioOutput,
        input: ByteBuffer,
        @Suppress("UNUSED_PARAMETER") sampleRate: Int,
        @Suppress("UNUSED_PARAMETER") channelCount: Int,
        @Suppress("UNUSED_PARAMETER") encoding: Int,
        endOfStream: Boolean,
    ): Int {
        val totalIn = input.remaining()
        val p = threeDaPipeline
        val pk = packetizer
        val stride = p.channelCount
        var failed = false

        fun pushFrames(frames: Int): Boolean {
            var i = 0
            while (i < frames) {
                if (pk.hasPending() && !writePendingPacketBlocking(out)) {
                    failed = true
                    return false
                }
                val complete = pk.pushFrame(p.outFrames, i * stride)
                i++
                if (complete && !writePendingPacketBlocking(out)) {
                    failed = true
                    return false
                }
            }
            return true
        }

        while (input.hasRemaining()) {
            val n = p.processNext(input)
            if (n > 0) {
                if (!pushFrames(n)) break
                updateThreeDaCounters()
            }
        }
        if (endOfStream && !failed) {
            while (true) {
                val n = p.drainTail()
                if (n <= 0) break
                if (!pushFrames(n)) break
            }
            if (!failed) {
                if (pk.hasPending() && !writePendingPacketBlocking(out)) failed = true
                if (!failed && pk.hasPartial()) {
                    pk.padTailToPacket()
                    if (!writePendingPacketBlocking(out)) failed = true
                }
                if (!failed) {
                    p.resetInputStage()
                    updateThreeDaCounters()
                }
            }
        }
        updateThreeDaCounters()
        return totalIn - input.remaining()
    }

    private fun writePendingPacketBlocking(out: AudioOutput): Boolean {
        val pk = packetizer
        val pending = pk.pendingBuffer() ?: return true
        while (pending.hasRemaining()) {
            val remaining = pending.remaining()
            val w = out.writeBlocking(pending, remaining)
            if (w <= 0) {
                val reason = "3DA write failed ($w)"
                val posUs = threeDaPositionUs()
                fallbackToStereo(reason, posUs)
                return false
            }
            if (w < remaining) shortWrites++
        }
        pk.markPendingConsumed()
        if (pk.packetsDrained > packetsDrained) packetsDrained = pk.packetsDrained
        return true
    }

    private fun updateThreeDaCounters() {
        val built = packetizer.packetsBuilt
        if (built > packetsWritten) packetsWritten = built
        val drained = packetizer.packetsDrained
        if (drained > packetsDrained) packetsDrained = drained
    }

    private fun threeDaPositionUs(): Long =
        threeDaPipeline.framesProcessed * 1_000_000L / EngineSpec.SAMPLE_RATE

    private fun updatePacketCounters() {
        val p = pipeline.framesProcessed / 1024L
        if (p > packetsWritten) {
            packetsWritten = p
            if (p > packetsDrained) packetsDrained = p
        }
    }

    private fun writeAllBlocking(out: AudioOutput, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            val remaining = buffer.remaining()
            val w = out.writeBlocking(buffer, remaining)
            if (w <= 0) {
                lastError = "2ch AudioTrack write failed ($w)"
                return
            }
            if (w < remaining) shortWrites++
        }
    }

    /**
     * 运行期 3DA 失败后自动回退 2ch 的状态迁移（写失败 / 6 s 看门狗）。
     * 锁定本次进程为 2ch；若当前是 3DA 路由则释放 3DA 输出并按 2ch 重建 AudioTrack，
     * 随后依次触发 onRouteChanged、onFallbackResync。
     */
    internal fun fallbackToStereo(reason: String, failedPositionUs: Long) {
        val after: EngineStatus
        val cb: EngineCallbacks?
        var old: AudioOutput? = null
        synchronized(lock) {
            val wasThreeDa = route == OutputRoute.THREE_DA_12CH
            if (wasThreeDa) {
                old = output
                output = null
                val created = try {
                    outputFactory.open(EngineSpec.SAMPLE_RATE, null, 0)
                } catch (t: Throwable) {
                    null
                }
                if (created != null && created.play()) {
                    output = created
                    opened = true
                    pipeline.reset()
                    threeDaPipeline.reset()
                    packetizer = packetizerFactory()
                    pcmScratch = null
                    inputSampleRate = -1
                    inputChannels = 0
                    inputEncoding = 0
                } else {
                    created?.release()
                    opened = false
                }
            } else {
                opened = true
            }
            route = OutputRoute.STEREO_2CH
            fallbackReason = reason
            lastError = reason
            if (inCall) {
                // 通话态瞬态回退：不锁 failedThisBoot，挂断后 onRouteReallowed 重载当前曲
                transientCallFallback = true
                threeDaLockedToStereo = false
            } else {
                threeDaLockedToStereo = true
            }
            after = statusLocked()
            cb = callbacks
        }
        old?.release()
        if (cb == null) return
        try {
            cb.onRouteChanged(after)
        } catch (_: Throwable) {
            // 回调异常不得影响引擎状态/输出
        }
        try {
            cb.onFallbackResync(failedPositionUs)
        } catch (_: Throwable) {
            // 同上
        }
    }

    private fun dispatchRouteChanged(status: EngineStatus) {
        val cb = synchronized(lock) { callbacks } ?: return
        try {
            cb.onRouteChanged(status)
        } catch (_: Throwable) {
            // 回调异常不得影响引擎状态/输出
        }
    }

    private fun syncUnderrunsLocked() {
        val live = output?.underrunCount?.toLong() ?: 0L
        if (live > underruns) underruns = live
    }

    private fun statusLocked(): EngineStatus {
        syncUnderrunsLocked()
        return EngineStatus(
            opened = opened,
            route = route,
            routingMode = routingMode,
            engineMode = engineMode,
            sampleRate = sampleRate,
            outChannels = if (opened && route == OutputRoute.STEREO_2CH) 2 else EngineSpec.OUT_CHANNELS,
            activePresetId = activePresetId,
            packetsWritten = packetsWritten,
            packetsDrained = packetsDrained,
            underruns = underruns,
            shortWrites = shortWrites,
            fallbackReason = fallbackReason,
            lastError = lastError,
            factorySdkAvailable = factorySdkAvailable,
        )
    }

    private companion object {
        const val SELF_TEST_PACKETS = 150
    }
}
