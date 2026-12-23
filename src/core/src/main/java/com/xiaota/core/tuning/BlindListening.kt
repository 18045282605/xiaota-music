package com.xiaota.core.tuning

import kotlin.random.Random

/** 单次盲听评分记录（5 维 0–5；slot 在提交后揭晓并落记录）。 */
data class BlindScoreRecord(
    val listener: String,
    val track: String,
    val round: Int,
    val sampleIndexInRound: Int,
    val slot: String,
    val clarity: Int,
    val bass: Int,
    val imaging: Int,
    val balance: Int,
    val overall: Int,
)

/**
 * 盲听流程状态（协议 §4 的 UI/评分记录最小闭环）：
 * - 每轮随机 A→B 或 B→A；当前样本顺序隐藏，提交评分后才揭晓 slot；
 * - 不做 LUFS 对齐、不接真实预设切换音频、不做显著性检验（G7/LUFS 未就绪 → provisional）；
 * - 永不自动出「显著偏好」结论，不宣称 AC-06。
 */
data class BlindListeningState(
    val active: Boolean = false,
    val listener: String = "L1",
    val track: String = "晴天",
    val rounds: Int = 2,
    val sequence: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val revealed: Boolean = false,
    val revealedSlot: String? = null,
    val scores: List<BlindScoreRecord> = emptyList(),
) {
    val totalSamples: Int get() = sequence.size
    val currentRound: Int get() = (currentIndex / 2) + 1
    val currentHiddenSlot: String? get() = sequence.getOrNull(currentIndex)
    val completed: Boolean get() = active && currentIndex >= sequence.size
    val summary: BlindSummary get() = BlindListening.summary(scores)
}

data class BlindSummary(
    val totalScores: Int,
    val aCount: Int,
    val bCount: Int,
    val meanOverallA: Double?,
    val meanOverallB: Double?,
    val meanOverallDiff: Double?,
    /** 始终 true：G7/LUFS 未就绪、样本量未闭环。 */
    val provisional: Boolean = true,
    /** 不做显著性检验、不自动出显著性/偏好结论。 */
    val significanceTested: Boolean = false,
    val significanceClaimed: Boolean = false,
    val note: String = "provisional：G7/LUFS 未就绪，样本量未按协议闭环；仅展示描述统计，不自动出显著性/偏好结论，不宣称 AC-06",
)

object BlindListening {
    const val SLOT_A = "A"
    const val SLOT_B = "B"

    fun start(
        listener: String = "L1",
        track: String = "晴天",
        rounds: Int = 2,
        random: Random = Random.Default,
    ): BlindListeningState {
        val safeRounds = rounds.coerceIn(1, 8)
        val seq = (1..safeRounds).flatMap {
            if (random.nextBoolean()) listOf(SLOT_A, SLOT_B) else listOf(SLOT_B, SLOT_A)
        }
        return BlindListeningState(
            active = true,
            listener = listener.trim().ifEmpty { "L1" },
            track = track.trim().ifEmpty { "晴天" },
            rounds = safeRounds,
            sequence = seq,
            currentIndex = 0,
            revealed = false,
            revealedSlot = null,
            scores = emptyList(),
        )
    }

    fun submit(
        state: BlindListeningState,
        clarity: Int,
        bass: Int,
        imaging: Int,
        balance: Int,
        overall: Int,
    ): BlindListeningState {
        if (!state.active || state.revealed) return state
        val slot = state.currentHiddenSlot ?: return state
        val record = BlindScoreRecord(
            listener = state.listener,
            track = state.track,
            round = state.currentRound,
            sampleIndexInRound = state.currentIndex % 2,
            slot = slot,
            clarity = clarity.coerceIn(0, 5),
            bass = bass.coerceIn(0, 5),
            imaging = imaging.coerceIn(0, 5),
            balance = balance.coerceIn(0, 5),
            overall = overall.coerceIn(0, 5),
        )
        return state.copy(scores = state.scores + record, revealed = true, revealedSlot = slot)
    }

    /** 进入下一个隐藏样本；全部完成后 currentIndex == sequence.size（completed=true）。 */
    fun next(state: BlindListeningState): BlindListeningState {
        if (!state.active || !state.revealed) return state
        return state.copy(
            currentIndex = state.currentIndex + 1,
            revealed = false,
            revealedSlot = null,
        )
    }

    fun reset(): BlindListeningState = BlindListeningState()

    fun summary(scores: List<BlindScoreRecord>): BlindSummary {
        val a = scores.filter { it.slot == SLOT_A }
        val b = scores.filter { it.slot == SLOT_B }
        val meanA = a.takeIf { it.isNotEmpty() }?.map { it.overall }?.average()
        val meanB = b.takeIf { it.isNotEmpty() }?.map { it.overall }?.average()
        val diff = if (meanA != null && meanB != null) meanB - meanA else null
        return BlindSummary(
            totalScores = scores.size,
            aCount = a.size,
            bCount = b.size,
            meanOverallA = meanA,
            meanOverallB = meanB,
            meanOverallDiff = diff,
            provisional = true,
            significanceTested = false,
            significanceClaimed = false,
        )
    }
}
