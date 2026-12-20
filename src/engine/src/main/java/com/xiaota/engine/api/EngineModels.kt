package com.xiaota.engine.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * 小塔音乐 · 声学引擎（AURORA Audio Engine）对外常量。
 *
 * 契约版本：docs/引擎契约_v1.md（v1.2）。这里的数值是契约口径，改动需同步升 API_VERSION。
 */
object EngineSpec {
    /** 引擎 API 契约版本（与 TuningPreset.schemaVersion 独立；v1.2 增补 preamp/limiter/AutoEQ/VocalRider 字段，升到 3）。 */
    const val API_VERSION: Int = 3
    const val PRESET_SCHEMA_VERSION: Int = 1

    /** 内部处理固定 48 kHz。 */
    const val SAMPLE_RATE: Int = 48000

    /** 阿维塔 06 3DA 直出固定 12 通道，顺序与 mask bit 升序一致。 */
    const val OUT_CHANNELS: Int = 12
    val CHANNEL_NAMES: List<String> = listOf(
        "FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR",
    )

    /** Media3/ExoPlayer 实测可稳定解码的上限：12ch Vorbis 为 1ch 静音、12ch WAV 报 Invalid audio buffer size。 */
    const val MAX_INPUT_CHANNELS: Int = 8

    /** 座舱 10 段调音网格（Hz）。0=低架 60、9=高架 14k、其余 peak Q=1.414。 */
    val CABIN10_HZ: DoubleArray = doubleArrayOf(
        60.0, 90.3, 118.3, 149.1, 230.0, 480.0, 910.0, 2000.0, 3600.0, 14000.0,
    )
    const val DEFAULT_PEAK_Q: Double = 1.4142135623730951
    const val BUTTERWORTH_Q: Double = 0.7071067811865476

    /** 一阶车舱模态（Hz）。 */
    val MODAL_HZ: DoubleArray = doubleArrayOf(90.3, 118.3, 149.1)
    /** Schroeder 分界（Hz）。 */
    const val SCHROEDER_HZ: Double = 480.0
    /** 分频点夹紧范围与默认值（Hz）。 */
    const val MIN_CROSSOVER_HZ: Double = 60.0
    const val MAX_CROSSOVER_HZ: Double = 200.0
    const val DEFAULT_CROSSOVER_HZ: Double = 120.0
}

/** 输出路由：12ch 3DA 直出 / 2ch 立体声回退。 */
enum class OutputRoute { THREE_DA_12CH, STEREO_2CH }

/** 路由偏好。AUTO：优先 3DA，失败自动回退 2ch，本进程生命周期内不再重试 3DA。 */
enum class RoutingMode { AUTO, THREE_DA, STEREO_2CH }

/**
 * 与原厂 DSP 的关系（方案 §4.5，裁决 2026-12-20 待拍板 #3）。
 *
 * 默认模式为 [HYBRID]：引擎启动时显式 pin 原厂后级（9 段全 0 写回读 + 写定 surround 写回读
 * + 其余开关快照），退出/崩溃恢复原厂快照；自研 DSP 全权处理调音。
 * [ENGINE_ONLY] / [FACTORY_BASE] / [FACTORY_COARSE] 保留为可选项，默认不再是 ENGINE_ONLY。
 */
enum class EngineMode {
    ENGINE_ONLY,
    FACTORY_BASE,
    FACTORY_COARSE,
    HYBRID;

    companion object {
        /** 默认模式（裁决 2026-12-20：HYBRID / FACTORY_IN_CHAIN）。 */
        val DEFAULT: EngineMode = HYBRID
    }
}

/** 路由 / 引擎实时状态快照。UI 顶栏胶囊（`12CH · 48K · 7.1.4` / `STEREO FALLBACK`）读这里。 */
data class EngineStatus(
    val opened: Boolean = false,
    val route: OutputRoute? = null,
    val routingMode: RoutingMode = RoutingMode.AUTO,
    val engineMode: EngineMode = EngineMode.DEFAULT,
    val sampleRate: Int = EngineSpec.SAMPLE_RATE,
    val outChannels: Int = EngineSpec.OUT_CHANNELS,
    val activePresetId: String? = null,
    val packetsWritten: Long = 0,
    val packetsDrained: Long = 0,
    val underruns: Long = 0,
    val shortWrites: Long = 0,
    val fallbackReason: String? = null,
    val lastError: String? = null,
    /** 原厂 `com.huawei.hmsauto.audiocontrol` 在当前设备是否可反射到；平板为 false，真车为 true。 */
    val factorySdkAvailable: Boolean? = null,
)

/** 计量快照（12 路 RMS/Peak + BS.1770-4 + 输出计数）。dB 值无信号时为 -120。 */
data class MeterSnapshot(
    val rmsDb: DoubleArray = DoubleArray(EngineSpec.OUT_CHANNELS) { -120.0 },
    val peakDb: DoubleArray = DoubleArray(EngineSpec.OUT_CHANNELS) { -120.0 },
    val lufsM: Double = -120.0,
    val lufsS: Double = -120.0,
    val lufsI: Double = -120.0,
    val truePeakDb: Double = -120.0,
    val packetsWritten: Long = 0,
    val underruns: Long = 0,
    val shortWrites: Long = 0,
    val cpuLoadEstimate: Double = 0.0,
)

/** 三道曲线守卫报告（cap_curve / cap_side / cap_modal）。 */
data class GuardReport(
    val ok: Boolean,
    val maxPeakDb: Double,
    val modalMaxDb: Double,
    val sideWorstDb: Double,
    val hits: List<String> = emptyList(),
    val softHits: List<String> = emptyList(),
)

/**
 * 启动自检（驻车）：150 包连续写 + 回采校验。
 *
 * 按当前生效路由判定：
 *  - `STEREO_2CH` 已打开（含 3DA 不可用后回退到 2ch 的合法降级态）：`passed = true`；
 *    若为回退/降级，`degraded = true` 且 `degradedReason` 写明原因（不影响通过）。
 *  - 12ch/3DA 未就绪、打开失败，或 2ch 输出未打开/建轨失败：`passed = false`，`details` 写明原因。
 */
data class SelfTestReport(
    val passed: Boolean,
    val route: OutputRoute?,
    val packetsWritten: Int,
    val underrunCount: Long,
    val durationMs: Long,
    val details: List<String> = emptyList(),
    /** 2ch 合法降级态（如 3DA 打开失败/运行期回退）为 true；正常 2ch 与失败态为 false。 */
    val degraded: Boolean = false,
    /** 合法降级态的降级原因；非降级为 null。 */
    val degradedReason: String? = null,
)

// ---------------------------------------------------------------------------
// TuningPreset（schemaVersion = 1）
// JSON 字段名与 docs/引擎契约_v1.md §4 一致；未知字段忽略，缺省字段用默认值。
// ---------------------------------------------------------------------------

@Serializable
data class PeqBand(
    /** PK（峰值）/ LS（低架）/ HS（高架）/ HP / LP。 */
    val type: String = "PK",
    val fcHz: Double,
    val gainDb: Double = 0.0,
    val q: Double = EngineSpec.DEFAULT_PEAK_Q,
)

@Serializable
data class ChannelParams(
    /** 0..11，顺序见 EngineSpec.CHANNEL_NAMES。 */
    val index: Int,
    val gainDb: Double = 0.0,
    val delayMs: Double = 0.0,
    /** +1 同相 / -1 反相。 */
    val polarity: Int = 1,
    val mute: Boolean = false,
    val peq: List<PeqBand> = emptyList(),
)

@Serializable
data class CrossoverCfg(
    val type: String = "LR24",
    val hpHz: Double = EngineSpec.MIN_CROSSOVER_HZ,
    val lpHz: Double = EngineSpec.DEFAULT_CROSSOVER_HZ,
    val lfeLpHz: Double = EngineSpec.DEFAULT_CROSSOVER_HZ,
    val satellitesLpHz: Double? = null,
)

@Serializable
data class UpmixCfg(
    /** off / safe。默认关闭。 */
    val mode: String = "off",
    /** 0..+3 dB（mid/side 宽度上限 +3 dB）。 */
    val widthDb: Double = 0.0,
    /** off / decorrelated。默认关闭，先测再定系数。 */
    val heightMode: String = "off",
)

@Serializable
data class CompensationCfg(
    val enable: Boolean = false,
    /** 0 / 3 / 6 dB 三档，禁止插值。 */
    val speedLevel: Int = 0,
    val volumeCompEnabled: Boolean = true,
)

@Serializable
data class GuardCfg(
    val capCurveDb: Double = 8.0,
    val capSideHardDb: Double = 2.5,
    val capSideSoftDb: Double = 1.2,
    val capModalDb: Double = 7.0,
)

/** 主 limiter 配置（v1.2 新增；阈值口径对齐 496 `cabin` 资产 -1.0 dBFS）。 */
@Serializable
data class LimiterCfg(
    /** 输出峰值上限（dBFS，≤0）；0 dBFS = 1.0 满幅。 */
    val thresholdDb: Double = -1.0,
)

/** AutoEQ 策略枚举；JSON 线格式保持旧字符串 `exact` / `natural` / `grid`。 */
@Serializable(with = AutoEqStrategySerializer::class)
enum class AutoEqStrategy {
    EXACT,
    NATURAL,
    GRID;

    companion object {
        val DEFAULT: AutoEqStrategy = NATURAL

        /** 兼容旧字符串解析：大小写/首尾空白不敏感；未知或空串回退默认 `natural`。 */
        fun parse(raw: String?): AutoEqStrategy = when (raw?.trim()?.lowercase()) {
            "exact" -> EXACT
            "natural" -> NATURAL
            "grid" -> GRID
            else -> DEFAULT
        }
    }
}

/** `AutoEqStrategy` 的向后兼容序列化器：旧 JSON 字符串可直接解析，新输出保持小写字符串。 */
object AutoEqStrategySerializer : KSerializer<AutoEqStrategy> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.xiaota.engine.api.AutoEqStrategy", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: AutoEqStrategy) {
        encoder.encodeString(
            when (value) {
                AutoEqStrategy.EXACT -> "exact"
                AutoEqStrategy.NATURAL -> "natural"
                AutoEqStrategy.GRID -> "grid"
            },
        )
    }

    override fun deserialize(decoder: Decoder): AutoEqStrategy = AutoEqStrategy.parse(decoder.decodeString())
}

/**
 * AutoEQ 独立层（v1.2 新增；与 `channels[].peq` 主 EQ 分离，默认关闭）。
 * 字段对齐 496 AutoEq：enabled / strategy / name / bands / preamp / amount；`amount = 0` 必须逐位等价于旁路。
 * `bands` 增益与 `preampDb` 使用同一 `amount` 缩放系数；`strategy` 为求解/选择档位元数据，DSP 层直接应用 `bands`。
 */
@Serializable
data class AutoEqCfg(
    val enabled: Boolean = false,
    /**
     * 策略枚举：`exact` / `natural` / `grid`。
     * 默认 `natural`（496 默认档；若 496 源码确认不同仅调整默认值，不改字段结构）。
     */
    val strategy: AutoEqStrategy = AutoEqStrategy.DEFAULT,
    /** 资产或显示标识（如 496 `eq_auto_name`）；不用于编码策略档位。 */
    val name: String = "",
    val bands: List<PeqBand> = emptyList(),
    /** AutoEQ 层独立前级（dB）；随 `amount` 同比例缩放（与 bands 同一缩放系数）。 */
    val preampDb: Double = 0.0,
    /** 0..1 强度；0 = 逐位旁路，1 = 全量；bands 增益与 preampDb 同乘 amount。 */
    val amount: Double = 1.0,
)

/**
 * VocalRider 人声平衡字段（v1.2 新增）。
 * v1 只保留 enabled/amount：**仅契约与 JSON 透传，不影响音频**，不得表述为已生效；
 * 默认 `enabled = false`。
 */
@Serializable
data class VocalRiderCfg(
    val enabled: Boolean = false,
    /** 0..1 强度；v1 仅透传，不参与 DSP。 */
    val amount: Double = 0.0,
)

@Serializable
data class PresetMeta(
    val name: String = "",
    val source: String = "",
    val seat: String = "driver",
    val createdAt: String = "",
    val factoryBaselineHash: String = "",
)

@Serializable
data class TuningPreset(
    val schemaVersion: Int = EngineSpec.PRESET_SCHEMA_VERSION,
    val id: String = "default",
    val channels: List<ChannelParams> = defaultChannels(),
    val crossover: CrossoverCfg = CrossoverCfg(),
    val upmix: UpmixCfg = UpmixCfg(),
    val compensation: CompensationCfg = CompensationCfg(),
    val guards: GuardCfg = GuardCfg(),
    /** 全局前级（dB，所有通道与 AutoEQ 之前）；默认 0 dB 直通。 */
    val preampDb: Double = 0.0,
    /** 主 limiter 阈值（默认 -1.0 dBFS，对齐 496 cabin 资产）。 */
    val limiter: LimiterCfg = LimiterCfg(),
    /** AutoEQ 独立层（默认关闭）。 */
    val autoEq: AutoEqCfg = AutoEqCfg(),
    /** VocalRider 人声平衡（默认关闭）。 */
    val vocalRider: VocalRiderCfg = VocalRiderCfg(),
    val meta: PresetMeta = PresetMeta(),
) {
    /** 按 index 取通道；越界回退为默认通道。 */
    fun channel(index: Int): ChannelParams = channels.firstOrNull { it.index == index } ?: ChannelParams(index)

    companion object {
        fun defaultChannels(): List<ChannelParams> = (0 until EngineSpec.OUT_CHANNELS).map { ChannelParams(index = it) }
        fun default(): TuningPreset = TuningPreset()
    }
}
