package com.xiaota.core.tuning

import com.xiaota.engine.api.EngineSpec
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 调音工作台的本地草稿模型（规格见 docs/调音数据模型_v1.md）。
 *
 * 这里只表达工作台编辑中的候选参数，不代表已下发给引擎的预设，也不做 DSP 计算；
 * 与 [com.xiaota.engine.api.TuningPreset] 的对接由后续求解器/导出层完成（规格 §6）。
 */

/** 工作台骨架支持的 PEQ 段类型；HP/LP 暂不开放，避免与 CrossoverCfg 映射冲突（规格 §6.1）。 */
enum class PeqType(val label: String) {
    PK("PK"),
    LS("LS"),
    HS("HS"),
}

data class PeqBandDraft(
    val id: Int,
    val type: PeqType,
    val fcHz: Double,
    val gainDb: Double,
    val q: Double = EngineSpec.DEFAULT_PEAK_Q,
)

data class ChannelDraft(
    val index: Int,
    val name: String,
    val gainDb: Double = 0.0,
    /** 单位 ms，[0, 20]，落盘/展示前按 48 kHz 样本量化（规格 §3.10）。 */
    val delayMs: Double = 0.0,
    /** +1 同相 / -1 反相；现有样本未做极性测量，默认 +1 仅占位。 */
    val polarity: Int = 1,
    /** 额外 PEQ 段（可选，工作台主编辑区已改为 10 段 EQ；保留给导入/求解器扩展）。 */
    val peq: List<PeqBandDraft> = emptyList(),
    /** 座舱 10 段主 EQ 增益（dB），顺序与 [EngineSpec.CABIN10_HZ] 一致：0=LS 60Hz、9=HS 14k、其余 PK。 */
    val eq10: List<Double> = List(EngineSpec.CABIN10_HZ.size) { 0.0 },
) {
    val quantizedDelayMs: Double get() = quantizeDelayMs(delayMs)
    val delaySamples: Int get() = (quantizedDelayMs * EngineSpec.SAMPLE_RATE / 1000.0).roundToInt()
    val provisional: Boolean get() = true
    val eq10ActiveCount: Int get() = eq10.count { kotlin.math.abs(it) >= 0.05 }
}

data class TuningDraft(
    val channels: List<ChannelDraft>,
    val runId: String = "20261220-R597",
    val provisional: Boolean = true,
) {
    fun channel(index: Int): ChannelDraft =
        channels.firstOrNull { it.index == index } ?: channels.first()

    fun updateChannel(index: Int, transform: (ChannelDraft) -> ChannelDraft): TuningDraft =
        copy(channels = channels.map { if (it.index == index) transform(it) else it })

    companion object {
        /** 12 路通道占位草稿：增益/延时全 0，FL 带三段零增益示例 PEQ 用来看编辑骨架。 */
        fun default(): TuningDraft = TuningDraft(
            channels = EngineSpec.CHANNEL_NAMES.mapIndexed { index, name ->
                ChannelDraft(
                    index = index,
                    name = name,
                    peq = if (index == 0) {
                        listOf(
                            PeqBandDraft(id = 1, type = PeqType.LS, fcHz = 90.3, gainDb = 0.0),
                            PeqBandDraft(id = 2, type = PeqType.PK, fcHz = 480.0, gainDb = 0.0),
                            PeqBandDraft(id = 3, type = PeqType.HS, fcHz = 14000.0, gainDb = 0.0),
                        )
                    } else {
                        emptyList()
                    },
                )
            },
        )
    }
}

/** 延时量化到 48 kHz 样本：round(ms × 48) / 48，夹在契约范围 [0, 20] ms。 */
fun quantizeDelayMs(ms: Double): Double {
    val clamped = ms.coerceIn(0.0, 20.0)
    val samples = (clamped * EngineSpec.SAMPLE_RATE / 1000.0).roundToLong()
    return samples * 1000.0 / EngineSpec.SAMPLE_RATE
}

fun ChannelDraft.withDelayMs(ms: Double): ChannelDraft = copy(delayMs = quantizeDelayMs(ms))

fun ChannelDraft.withPolarity(polarity: Int): ChannelDraft =
    copy(polarity = if (polarity < 0) -1 else 1)

/** 增益建议范围 [-12, +6] dB，0.1 dB 步进（规格 §3.9 / §6.1）。 */
fun ChannelDraft.withGainDb(db: Double): ChannelDraft =
    copy(gainDb = db.coerceIn(-12.0, 6.0).roundToTenth())

fun ChannelDraft.withPeqGain(bandId: Int, gainDb: Double): ChannelDraft = copy(
    peq = peq.map {
        if (it.id == bandId) it.copy(gainDb = gainDb.coerceIn(-12.0, 12.0).roundToTenth()) else it
    },
)

fun ChannelDraft.withPeqFc(bandId: Int, fcHz: Double): ChannelDraft = copy(
    peq = peq.map { if (it.id == bandId) it.copy(fcHz = fcHz.coerceIn(20.0, 20000.0)) else it },
)

fun ChannelDraft.withPeqQ(bandId: Int, q: Double): ChannelDraft = copy(
    peq = peq.map { if (it.id == bandId) it.copy(q = q.coerceIn(0.3, 10.0)) else it },
)

/** 最多 6 段，避免骨架面板无限增长；新增段默认 1 kHz 峰值。 */
fun ChannelDraft.addPeqBand(): ChannelDraft {
    if (peq.size >= MAX_PEQ_BANDS) return this
    val nextId = (peq.maxOfOrNull { it.id } ?: 0) + 1
    return copy(peq = peq + PeqBandDraft(id = nextId, type = PeqType.PK, fcHz = 1000.0, gainDb = 0.0))
}

fun ChannelDraft.removePeqBand(bandId: Int): ChannelDraft =
    copy(peq = peq.filterNot { it.id == bandId })

/** 10 段主 EQ 单段增益，范围 [-12, +12] dB，0.1 dB 精度（守卫 cap_curve=8 dB 会再收正增益）。 */
fun ChannelDraft.withEq10Gain(bandIndex: Int, gainDb: Double): ChannelDraft {
    if (bandIndex !in EngineSpec.CABIN10_HZ.indices) return this
    return copy(
        eq10 = Cabin10.normalized(eq10).mapIndexed { i, g ->
            if (i == bandIndex) gainDb.coerceIn(Cabin10.MIN_GAIN_DB, Cabin10.MAX_GAIN_DB).roundToTenth() else g
        },
    )
}

fun ChannelDraft.withEq10Delta(bandIndex: Int, deltaDb: Double): ChannelDraft =
    withEq10Gain(bandIndex, Cabin10.normalized(eq10).getOrElse(bandIndex) { 0.0 } + deltaDb)

const val MAX_PEQ_BANDS: Int = 6

private fun Double.roundToTenth(): Double = (this * 10.0).roundToInt() / 10.0

/**
 * 频响 / 相位示意图模型：仅用于工作台可视化示意（占位模型），
 * 不是引擎 Biquad、也不是实测响应；真实曲线待测量数据接入后替换。
 */
object StubResponseModel {
    const val FREQ_MIN_HZ: Double = 20.0
    const val FREQ_MAX_HZ: Double = 20000.0

    fun sampleFrequencies(count: Int = 96): List<Double> {
        require(count >= 2)
        val logMin = ln(FREQ_MIN_HZ)
        val logMax = ln(FREQ_MAX_HZ)
        return List(count) { i ->
            exp(logMin + (logMax - logMin) * i / (count - 1))
        }
    }

    /** 示意幅频：对数频轴上的高斯/架式形状叠加，叠加 10 段 EQ 与 [ChannelDraft.peq] 的 gainDb。 */
    fun magnitudeDb(channel: ChannelDraft, freqHz: Double): Double {
        val bands = Cabin10.draftBands(channel.eq10) + channel.peq
        if (freqHz <= 0.0 || bands.isEmpty()) return 0.0
        val x = ln(freqHz)
        var sum = 0.0
        bands.forEach { band ->
            val center = ln(band.fcHz.coerceAtLeast(1.0))
            val width = 1.0 / band.q.coerceAtLeast(0.2)
            val shape = when (band.type) {
                PeqType.PK -> exp(-0.5 * ((x - center) / (width * 1.1)).pow(2))
                PeqType.LS -> 1.0 / (1.0 + exp((x - center) / (width * 0.45)))
                PeqType.HS -> 1.0 / (1.0 + exp(-(x - center) / (width * 0.45)))
            }
            sum += band.gainDb * shape
        }
        return sum
    }

    /** 示意相频：延时引入线性相移 + 反相极性 180°，折回 (-180, 180]。 */
    fun phaseDeg(channel: ChannelDraft, freqHz: Double): Double {
        val delayS = channel.quantizedDelayMs / 1000.0
        var deg = -360.0 * freqHz * delayS
        if (channel.polarity < 0) deg += 180.0
        deg %= 360.0
        if (deg <= -180.0) deg += 360.0
        if (deg > 180.0) deg -= 360.0
        return deg
    }
}
