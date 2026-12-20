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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * [AudioEngine] 的最小可运行骨架（契约 v1.1 / docs/引擎契约_v1.md §3、§6）。
 *
 * 目的：给 `:app` 一个可以直接依赖的实现，按契约方法签名与生命周期（open → 调参/状态 → close）
 * 联调 UI；尚未接入 AudioTrack / Media3 AudioSink / 12 路 DSP / 原厂反射，因此：
 *  - `open(STEREO_2CH)` 成功并维护完整 [EngineStatus]；
 *  - `open(THREE_DA_12CH)` 明确失败（`fallbackReason` 非空），平板/无 3DA 设备时由调用方回退 2ch；
 *  - 回调注册 / 路由状态迁移 / HYBRID 默认模式与诊断 JSON 已按契约工作，UI 可直接联调；
 *  - M1b 在 `android/` 内替换为真实 `Avtr3daAudioSink` / `RoutingAudioSink` 实现，接口不变。
 *
 * 所有公开方法线程安全（控制线程调用）；回调在触发线程（M1b 为播放线程）执行且异常被隔离。
 */
class EngineImpl @JvmOverloads constructor(
    @Suppress("UNUSED_PARAMETER") context: Context? = null,
) : AudioEngine {

    private val lock = Any()

    private var opened: Boolean = false
    private var route: OutputRoute? = null
    private var routingMode: RoutingMode = RoutingMode.AUTO
    private var engineMode: EngineMode = EngineMode.DEFAULT
    private var sampleRate: Int = EngineSpec.SAMPLE_RATE
    private var activePresetId: String? = null
    private var packetsWritten: Long = 0
    private var packetsDrained: Long = 0
    private var underruns: Long = 0
    private var shortWrites: Long = 0
    private var fallbackReason: String? = null
    private var lastError: String? = null
    @Suppress("unused")
    private var masterVolume: Float = 1.0f
    private var threeDaLockedToStereo: Boolean = false
    private var callbacks: EngineCallbacks? = null

    /** 骨架阶段无法探测原厂 SDK，按“不可用”返回（平板口径）。M1b 接原厂反射后替换。 */
    private val factorySdkAvailable: Boolean = false

    override fun open(route: OutputRoute, sampleRate: Int): Boolean {
        val effectiveRate = if (sampleRate > 0) sampleRate else EngineSpec.SAMPLE_RATE
        val before: EngineStatus
        val after: EngineStatus
        val ok: Boolean
        synchronized(lock) {
            before = statusLocked()
            packetsWritten = 0
            packetsDrained = 0
            underruns = 0
            shortWrites = 0
            this.sampleRate = effectiveRate
            when (route) {
                OutputRoute.STEREO_2CH -> {
                    opened = true
                    this.route = OutputRoute.STEREO_2CH
                    fallbackReason = null
                    lastError = null
                    ok = true
                }

                OutputRoute.THREE_DA_12CH -> {
                    opened = false
                    this.route = null
                    val reason = if (routingMode == RoutingMode.AUTO && threeDaLockedToStereo) {
                        "3DA locked to stereo for this process after an earlier failure: $fallbackReason"
                    } else {
                        "3DA output unavailable: EngineImpl skeleton has no AudioTrack/3DA sink yet (M1b)"
                    }
                    fallbackReason = reason
                    lastError = reason
                    threeDaLockedToStereo = true
                    ok = false
                }
            }
            after = statusLocked()
        }
        if (after != before) dispatchRouteChanged(after)
        return ok
    }

    override fun close() {
        val before: EngineStatus
        val after: EngineStatus
        synchronized(lock) {
            before = statusLocked()
            opened = false
            route = null
            fallbackReason = null
            after = statusLocked()
        }
        if (after != before) dispatchRouteChanged(after)
    }

    override fun setRoutingMode(mode: RoutingMode) {
        synchronized(lock) {
            routingMode = mode
            // 显式切路由清本次进程的 3DA 失败锁（PND-AUDIO-014 三规则之一）；AUTO 不主动清锁。
            if (mode == RoutingMode.THREE_DA || mode == RoutingMode.STEREO_2CH) {
                threeDaLockedToStereo = false
            }
        }
    }

    override fun applyPreset(preset: TuningPreset): GuardReport {
        synchronized(lock) {
            activePresetId = preset.id
        }
        // 骨架尚未接 12 路 DSP，先返回直通报告；M1b 接 CurveGuard 后按预设实际回缩。
        return GuardReport(
            ok = true,
            maxPeakDb = 0.0,
            modalMaxDb = 0.0,
            sideWorstDb = 0.0,
        )
    }

    override fun setMasterVolume(volume: Float) {
        synchronized(lock) {
            masterVolume = volume.coerceIn(0f, 1f)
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
        MeterSnapshot(
            packetsWritten = packetsWritten,
            underruns = underruns,
            shortWrites = shortWrites,
        )
    }

    override fun selfTest(): SelfTestReport = synchronized(lock) {
        SelfTestReport(
            passed = false,
            route = route,
            packetsWritten = 0,
            underrunCount = underruns,
            durationMs = 0,
            details = listOf(
                "EngineImpl skeleton: no 3DA AudioTrack backend yet; selfTest needs 150 packets on device (M1b)",
                "opened=$opened route=${route?.name ?: "null"} engineMode=${engineMode.name}",
            ),
        )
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
     * 运行期 3DA 失败后自动回退 2ch 的最小状态迁移（M1b 由 RoutingAudioSink/看门狗调用）。
     * 锁定本次进程为 2ch，并依次触发 onRouteChanged、onFallbackResync。
     */
    internal fun fallbackToStereo(reason: String, failedPositionUs: Long) {
        val after: EngineStatus
        val cb: EngineCallbacks?
        synchronized(lock) {
            opened = true
            route = OutputRoute.STEREO_2CH
            fallbackReason = reason
            lastError = reason
            threeDaLockedToStereo = true
            after = statusLocked()
            cb = callbacks
        }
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

    private fun statusLocked(): EngineStatus = EngineStatus(
        opened = opened,
        route = route,
        routingMode = routingMode,
        engineMode = engineMode,
        sampleRate = sampleRate,
        outChannels = EngineSpec.OUT_CHANNELS,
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
