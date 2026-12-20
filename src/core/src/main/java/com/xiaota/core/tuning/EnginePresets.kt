package com.xiaota.core.tuning

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.PresetMeta
import com.xiaota.engine.api.TuningPreset

/**
 * 工作台内置真实预设（10 段 cabin10 网格，全部通道同一曲线；引擎当前只把 FL/FR 接入 DSP，
 * 其余通道参数保留在预设里，等引擎 12 路 DSP 完整链接入后自动生效）。
 *
 * - 直通 / 座舱均衡 / 人声清晰：曲线在守卫阈值内（raw ok）；
 * - 超限演示：故意把 60 Hz/480 Hz/2 kHz 推到 +10~+12 dB，用来在平板上验证「守卫回缩」展示。
 */
object EnginePresets {
    const val FLAT_ID = "flat"
    const val BALANCED_ID = "cabin-balanced"
    const val VOCAL_ID = "vocal-clarity"
    const val GUARD_DEMO_ID = "guard-demo"
    const val DRAFT_ID = "workbench-draft"

    private fun build(
        id: String,
        name: String,
        eq10: List<Double>,
        seat: String = "driver",
    ): TuningPreset = TuningPreset(
        id = id,
        channels = EngineSpec.CHANNEL_NAMES.mapIndexed { index, _ ->
            ChannelParams(
                index = index,
                gainDb = 0.0,
                delayMs = 0.0,
                polarity = 1,
                peq = Cabin10.toPeqBands(eq10),
            )
        },
        meta = PresetMeta(name = name, source = "aurora-workbench", seat = seat),
    )

    val FLAT: TuningPreset = build(FLAT_ID, "直通", Cabin10.normalized(emptyList()))

    /** 温和的座舱均衡：低频略抬、模态区略收、高频略抬，峰值远低于 8 dB。 */
    val BALANCED: TuningPreset = build(
        BALANCED_ID,
        "座舱均衡",
        listOf(2.0, -1.5, -1.5, -1.0, 0.5, 0.0, 0.5, 1.0, 1.0, 1.5),
    )

    /** 人声清晰：480 Hz 轻收（侧段软线内），中高频轻抬。 */
    val VOCAL: TuningPreset = build(
        VOCAL_ID,
        "人声清晰",
        listOf(1.0, -1.0, -1.0, 0.0, 0.0, -2.0, 1.0, 2.0, 1.5, 1.0),
    )

    /** 超限演示：会触发 cap_curve / cap_modal，由引擎 PresetGuard 逐轮减半回缩。 */
    val GUARD_DEMO: TuningPreset = build(
        GUARD_DEMO_ID,
        "超限演示",
        listOf(12.0, 0.0, 0.0, 0.0, 6.0, 10.0, 4.0, 10.0, 8.0, 9.0),
    )

    val all: List<TuningPreset> = listOf(FLAT, BALANCED, VOCAL, GUARD_DEMO)

    fun byId(id: String): TuningPreset? = all.firstOrNull { it.id == id }

    /** 预设 → 工作台草稿（10 段 EQ 回填，通道增益/延时/极性保留）。 */
    fun draftOf(preset: TuningPreset): TuningDraft = TuningDraft(
        channels = EngineSpec.CHANNEL_NAMES.mapIndexed { index, name ->
            val ch = preset.channel(index)
            ChannelDraft(
                index = index,
                name = name,
                gainDb = ch.gainDb,
                delayMs = ch.delayMs,
                polarity = if (ch.polarity < 0) -1 else 1,
                peq = emptyList(),
                eq10 = Cabin10.fromPeqBands(ch.peq),
            )
        },
    )

    /** 工作台草稿 → 引擎预设（10 段 EQ → PeqBand；延时按 48k 样本量化后下发）。 */
    fun toPreset(
        draft: TuningDraft,
        id: String = DRAFT_ID,
        name: String = "工作台草稿",
    ): TuningPreset = TuningPreset(
        id = id,
        channels = draft.channels.map { ch ->
            ChannelParams(
                index = ch.index,
                gainDb = ch.gainDb,
                delayMs = ch.quantizedDelayMs,
                polarity = if (ch.polarity < 0) -1 else 1,
                peq = Cabin10.toPeqBands(ch.eq10) + ch.peq.map {
                    com.xiaota.engine.api.PeqBand(it.type.label, it.fcHz, it.gainDb, it.q)
                },
            )
        },
        meta = PresetMeta(name = name, source = "aurora-workbench", seat = "driver"),
    )

    fun flatDraft(): TuningDraft = draftOf(FLAT)
}
