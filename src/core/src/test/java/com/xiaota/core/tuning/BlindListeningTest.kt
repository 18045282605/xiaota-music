package com.xiaota.core.tuning

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlindListeningTest {

    @Test
    fun startBuildsRandomizedCompleteSequencePerRound() {
        val state = BlindListening.start("L1", "晴天", rounds = 3, random = Random(42))
        assertTrue(state.active)
        assertEquals("L1", state.listener)
        assertEquals("晴天", state.track)
        assertEquals(6, state.totalSamples)
        assertEquals(0, state.currentIndex)
        assertFalse(state.revealed)
        assertNull(state.revealedSlot)
        // 每轮必为 A/B 各一次
        state.sequence.chunked(2).forEach { round ->
            assertEquals(setOf("A", "B"), round.toSet())
        }
    }

    @Test
    fun submitRevealsSlotThenNextAdvancesUntilCompleted() {
        var state = BlindListening.start("L2", "稻香", rounds = 1, random = Random(7))
        val hidden = state.currentHiddenSlot
        assertNotNull(hidden)

        // 未提交前 next 不生效
        assertEquals(state, BlindListening.next(state))

        state = BlindListening.submit(state, clarity = 4, bass = 3, imaging = 5, balance = 4, overall = 4)
        assertTrue(state.revealed)
        assertEquals(hidden, state.revealedSlot)
        assertEquals(1, state.scores.size)
        val record = state.scores.first()
        assertEquals("L2", record.listener)
        assertEquals("稻香", record.track)
        assertEquals(1, record.round)
        assertEquals(0, record.sampleIndexInRound)
        assertEquals(hidden, record.slot)
        assertEquals(4, record.overall)

        // 已揭晓状态下重复提交被忽略
        assertEquals(state, BlindListening.submit(state, 0, 0, 0, 0, 0))

        state = BlindListening.next(state)
        assertFalse(state.revealed)
        assertNull(state.revealedSlot)
        assertEquals(1, state.currentIndex)
        assertEquals(1, state.currentRound)

        state = BlindListening.submit(state, 3, 3, 3, 3, 3)
        assertEquals(2, state.scores.size)
        assertEquals(1, state.scores.last().sampleIndexInRound)
        state = BlindListening.next(state)
        assertTrue(state.completed)
        assertEquals(2, state.scores.size)
    }

    @Test
    fun scoresAreClampedToZeroToFive() {
        var state = BlindListening.start("L1", "晴天", rounds = 1, random = Random(1))
        state = BlindListening.submit(state, 9, -3, 5, 4, 6)
        val r = state.scores.first()
        assertEquals(5, r.clarity)
        assertEquals(0, r.bass)
        assertEquals(5, r.overall)
    }

    @Test
    fun summaryIsDescriptiveOnlyNeverClaimsSignificance() {
        val records = listOf(
            BlindScoreRecord("L1", "晴天", 1, 0, "A", 4, 3, 4, 4, 4),
            BlindScoreRecord("L1", "晴天", 1, 1, "B", 5, 4, 5, 5, 5),
            BlindScoreRecord("L2", "晴天", 1, 0, "B", 4, 4, 4, 4, 4),
            BlindScoreRecord("L2", "晴天", 1, 1, "A", 2, 2, 2, 2, 2),
        )
        val s = BlindListening.summary(records)
        assertEquals(4, s.totalScores)
        assertEquals(2, s.aCount)
        assertEquals(2, s.bCount)
        assertEquals(3.0, s.meanOverallA!!, 1e-9)
        assertEquals(4.5, s.meanOverallB!!, 1e-9)
        assertEquals(1.5, s.meanOverallDiff!!, 1e-9)
        assertTrue(s.provisional, "G7/LUFS 未就绪 → provisional")
        assertFalse(s.significanceTested, "不自动做显著性检验")
        assertFalse(s.significanceClaimed, "不自动出显著性/偏好结论，不宣称 AC-06")
        assertTrue(s.note.contains("AC-06"))
        assertTrue(s.note.contains("provisional"))
    }

    @Test
    fun resetReturnsInitialState() {
        val reset = BlindListening.reset()
        assertFalse(reset.active)
        assertTrue(reset.scores.isEmpty())
        assertFalse(reset.completed)
    }
}
