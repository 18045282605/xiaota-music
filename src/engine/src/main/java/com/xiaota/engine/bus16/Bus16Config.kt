package com.xiaota.engine.bus16

import com.xiaota.engine.api.PeqBand
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 16ch 内部母线统一配置（矩阵、增益、延时、PEQ、氛围 AUX、等响、限幅、钩子）。
 *
 * 硬口径（docs/引擎_16ch内部母线_v1.md）：
 *  - 16ch 只在引擎内部存在；3DA 硬件输出始终 12ch，协议不变。
 *  - 默认 `matrix` 为 12×16 单位阵（j=0..11 直通，ch12–15 列为 0）；ch12–15 只有显式给系数才进输出。
 *  - 所有通道 `delayMs` 默认 0.0；不包含任何 12 路→25 喇叭 physical/delay_ms 猜测表。
 *  - `default()` 带 -1 dBFS 软限幅保护；做逐字节直通回归请用 [passthrough]（限幅也旁路）。
 */
@Serializable
data class Bus16Config(
    val schemaVersion: Int = 1,
    /** 内部处理 block 帧数（48 kHz 下 256 帧 ≈ 5.33 ms；构造 pipeline 时固定）。 */
    val blockFrames: Int = 256,
    /** 12 行 × 16 列；行=12ch 输出 FL..TBR，列=16ch 内部母线 ch0..ch15。 */
    val matrix: List<List<Double>> = defaultMatrix(),
    /** 16 路独立通道条（ch0–ch11 主母线，ch12–ch15 扩展/AUX 母线）。 */
    val channels: List<ChannelStripConfig> = defaultChannels(),
    /** 输入通道数 → 16ch 内部母线映射规则；默认 2/6/8/12ch 标准顺序。 */
    val inputRoutes: List<InputRouteRule> = defaultInputRoutes(),
    val masterGainDb: Double = 0.0,
    val limiter: LimiterConfig = LimiterConfig(),
    val ambience: AmbienceConfig = AmbienceConfig(),
    val equalLoudness: EqualLoudnessConfig = EqualLoudnessConfig(),
    val upmix: UpmixConfig16 = UpmixConfig16(),
    /** 输出量化 TPDF dither；默认关闭，与现有 12ch 直通量化逐字节一致。 */
    val dither: Boolean = false,
    val ditherSeed: Int = 0x5EED1234,
    /** 7.5 自适应钩子：默认全部关闭。 */
    val adaptive: AdaptiveHooksConfig = AdaptiveHooksConfig(),
) {
    companion object {
        fun defaultMatrix(): List<List<Double>> =
            (0 until 12).map { j ->
                (0 until 16).map { i -> if (j == i) 1.0 else 0.0 }
            }

        fun defaultChannels(): List<ChannelStripConfig> =
            (0 until 16).map { ChannelStripConfig(index = it) }

        fun defaultInputRoutes(): List<InputRouteRule> = listOf(
            InputRouteRule(2, listOf(0, 1)), // FL FR
            InputRouteRule(6, listOf(0, 1, 2, 3, 4, 5)), // FL FR FC LFE BL BR
            InputRouteRule(8, listOf(0, 1, 2, 3, 4, 5, 6, 7)), // 7.1: FL FR FC LFE BL BR SL SR
            InputRouteRule(12, (0 until 12).toList()), // FL..TBR
        )

        /** 默认配置：矩阵单位阵、DSP 旁路、氛围关；软限幅开启（-1 dBFS）。 */
        fun default(): Bus16Config = Bus16Config()

        /**
         * 逐字节直通回归配置：矩阵单位阵、16 路 DSP 旁路、氛围关、等响关、软限幅旁路、dither 关。
         * 输出与现有 12ch ThreeDaPacketizer(dither=false) 逐字节一致。
         */
        fun passthrough(): Bus16Config = Bus16Config(
            limiter = LimiterConfig(enabled = false),
            equalLoudness = EqualLoudnessConfig(enabled = false),
        )
    }
}

@Serializable
data class ChannelStripConfig(
    /** 0..15（0–11 主母线 FL..TBR，12–15 AUX1..AUX4）。 */
    val index: Int,
    /** 整条旁路（true 时逐位直通）。 */
    val bypass: Boolean = false,
    val gainDb: Double = 0.0,
    /** +1 同相 / -1 反相。 */
    val polarity: Int = 1,
    /** 分数延时（ms），默认 0.0；严禁在此猜测填写喇叭物理延时表。 */
    val delayMs: Double = 0.0,
    val delayBypass: Boolean = false,
    val peq: List<PeqBand> = emptyList(),
    val peqBypass: Boolean = false,
)

@Serializable
data class InputRouteRule(
    val sourceChannels: Int,
    val targetBuses: List<Int>,
)

@Serializable
data class LimiterConfig(
    val enabled: Boolean = true,
    /** 输出峰值上限（dBFS），默认 -1.0 dBFS。 */
    val ceilingDb: Double = -1.0,
    /** 软拐点起始比例（相对 ceiling），0..1。 */
    val kneeRatio: Double = 0.8,
    /** 主增益变化平滑时间（ms）。 */
    val masterRampMs: Int = 130,
)

@Serializable
data class EqualLoudnessConfig(
    /** 音量相关等响补偿；音量=1.0 时自动收敛为 0 dB（逐位直通）。 */
    val enabled: Boolean = true,
    /** 系统音量 0..1；小音量温和补低频/高频空气感，大音量收敛。 */
    val volume: Double = 1.0,
    val lowShelfHz: Double = 120.0,
    val lowShelfMaxDb: Double = 2.5,
    val highShelfHz: Double = 8000.0,
    val highShelfMaxDb: Double = 1.5,
    /** 高于该音量不再补偿。 */
    val kneeVolume: Double = 0.85,
    /** 参数插值时间常数（ms），慢速平滑避免泵动。 */
    val smoothMs: Int = 1500,
)

@Serializable
data class UpmixConfig16(
    /** 默认关闭；7.2 立体声上混到 7.1.4。 */
    val enabled: Boolean = false,
    val mode: String = "off", // off / safe
    /** M/S 展宽 0..+3 dB。 */
    val widthDb: Double = 0.0,
    val centerGainDb: Double = -3.0,
    val surroundGainDb: Double = -6.0,
    val topGainDb: Double = -12.0,
    /** 0..1 前/后比例。 */
    val frontBackRatio: Double = 0.5,
    val ceilingGainDb: Double = -12.0,
    /** 该频率以下保持单声道，不往后场/顶棚送低频。 */
    val lowMonoHz: Double = 120.0,
    /** 干声/氛围 A/B 过渡时间（ms），建议 150–300 ms。 */
    val blendMs: Int = 200,
)

@Serializable
data class AdaptiveHooksConfig(
    /** 7.5：车速/路噪补偿只留接口，验证前默认关闭。 */
    val speedCompensationEnabled: Boolean = false,
    val roadNoiseCompensationEnabled: Boolean = false,
    /** 任何占麦功能必须通过音频焦点/隐私验证，默认关闭。 */
    val noiseReductionEnabled: Boolean = false,
    val conversationModeEnabled: Boolean = false,
    val micPrivacyVerified: Boolean = false,
)

@Serializable
data class AuxBusConfig(
    /** 0..3 → 内部扩展母线 O0..O3（ch12..ch15）。 */
    val index: Int,
    val name: String = defaultName(index),
    val enabled: Boolean = false,
    /** 发送量（dB，相对主母线干声）。 */
    val sendDb: Double = 0.0,
    /** 返回量（dB）；默认 -18 dB，湿声比主声低 15–25 dB。 */
    val returnDb: Double = -18.0,
    /** 预延时（ms，0..40）。 */
    val preDelayMs: Double = 0.0,
    /** 宽度/扩散深度 0..1（控制全通去相关深度，不做长混响）。 */
    val width: Double = 0.5,
    /** 发送源主母线索引（ch0–ch11）。 */
    val sourceBuses: List<Int> = defaultSources(index),
    /** 稀疏早期反射时间（ms，10–40 ms 量级）。 */
    val tapsMs: List<Double> = defaultTaps(index),
    /** 各反射抽头增益（dB）。 */
    val tapGainsDb: List<Double> = defaultTapGains(index),
    val allpassG: Double = 0.5,
    val allpassStages: Int = 2,
    val lowPassHz: Double? = defaultLowPassHz(index),
    val highPassHz: Double? = null,
) {
    companion object {
        fun defaultName(index: Int): String = when (index) {
            0 -> "O0_AUX1_FRONT"
            1 -> "O1_AUX2_REAR"
            2 -> "O2_AUX3_CEILING"
            3 -> "O3_AUX4_LOW_FILL"
            else -> "O${index}_AUX${index + 1}"
        }

        fun defaultSources(index: Int): List<Int> = when (index) {
            0 -> listOf(0, 1, 2) // 前场 FL/FR/FC
            1 -> listOf(4, 5, 6, 7) // 后场 BL/BR/SL/SR
            2 -> listOf(0, 1, 8, 9, 10, 11) // 顶棚/高度
            3 -> listOf(3, 0, 1) // 低频/填充 LFE/FL/FR
            else -> listOf(0, 1)
        }

        fun defaultTaps(index: Int): List<Double> = when (index) {
            0 -> listOf(11.0, 17.0, 23.0, 31.0)
            1 -> listOf(13.0, 19.0, 27.0, 37.0)
            2 -> listOf(15.0, 21.0, 29.0, 39.0)
            3 -> listOf(10.0, 16.0, 24.0, 34.0)
            else -> listOf(12.0, 19.0, 27.0, 35.0)
        }

        fun defaultTapGains(index: Int): List<Double> =
            listOf(-6.0, -10.0, -14.0, -18.0)

        fun defaultLowPassHz(index: Int): Double? = if (index == 3) 250.0 else null
    }
}

@Serializable
data class AmbienceConfig(
    /** 氛围总开关；关闭时整个氛围级旁路（逐位直通）。 */
    val enabled: Boolean = false,
    val aux: List<AuxBusConfig> = defaultAuxBuses(),
    /** 开关/参数切换平滑时间（ms），建议 150–300 ms。 */
    val crossfadeMs: Int = 200,
) {
    companion object {
        fun defaultAuxBuses(): List<AuxBusConfig> = (0 until 4).map { AuxBusConfig(index = it) }
    }
}

object Bus16ConfigJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(config: Bus16Config): String = json.encodeToString(config)

    fun decode(text: String): Bus16Config = json.decodeFromString(text)
}

/**
 * 7.3 调音预设：目标曲线平直耐听为基准，不做固定 V 型轰头；每个预设用于等响 A/B。
 * 所有预设 masterGainDb 按参考粉噪/1 kHz 信号标定到约同一 LUFS（差 ≤1 LU）。
 */
object Bus16Presets {
    fun natural(): Bus16Config = Bus16Config(
        masterGainDb = 0.0,
        equalLoudness = EqualLoudnessConfig(enabled = true, volume = 1.0),
        channels = Bus16Config.defaultChannels(),
    )

    fun live(): Bus16Config = Bus16Config(
        masterGainDb = -0.6,
        equalLoudness = EqualLoudnessConfig(enabled = true, volume = 1.0),
        channels = Bus16Config.defaultChannels().map { ch ->
            when (ch.index) {
                0, 1 -> ch.copy(peq = listOf(PeqBand("HS", 8000.0, 1.0, 0.7071067811865476)))
                2 -> ch.copy(peq = listOf(PeqBand("PK", 3000.0, 0.8, 1.4)))
                else -> ch
            }
        },
    )

    fun surround(): Bus16Config = Bus16Config(
        masterGainDb = -1.0,
        equalLoudness = EqualLoudnessConfig(enabled = true, volume = 1.0),
        upmix = UpmixConfig16(enabled = true, mode = "safe", widthDb = 2.0, topGainDb = -14.0),
        ambience = AmbienceConfig(
            enabled = true,
            aux = AmbienceConfig.defaultAuxBuses().map { it.copy(enabled = it.index == 0 || it.index == 2) },
        ),
        channels = Bus16Config.defaultChannels(),
    )

    fun night(): Bus16Config = Bus16Config(
        masterGainDb = -0.3,
        equalLoudness = EqualLoudnessConfig(enabled = true, volume = 0.45, lowShelfMaxDb = 2.0, highShelfMaxDb = 0.8),
        channels = Bus16Config.defaultChannels().map { ch ->
            when (ch.index) {
                0, 1 -> ch.copy(peq = listOf(PeqBand("LS", 160.0, -1.2, 0.7071067811865476)))
                else -> ch
            }
        },
    )

    fun private(): Bus16Config = Bus16Config(
        masterGainDb = -0.4,
        equalLoudness = EqualLoudnessConfig(enabled = true, volume = 0.65),
        channels = Bus16Config.defaultChannels().map { ch ->
            when (ch.index) {
                2 -> ch.copy(peq = listOf(PeqBand("PK", 3000.0, 1.0, 1.4142135623730951)))
                else -> ch
            }
        },
    )

    fun all(): List<Pair<String, Bus16Config>> = listOf(
        "natural" to natural(),
        "live" to live(),
        "surround" to surround(),
        "night" to night(),
        "private" to private(),
    )
}
