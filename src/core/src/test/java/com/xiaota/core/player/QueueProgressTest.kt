package com.xiaota.core.player

import com.aurora06.source.Source
import com.aurora06.source.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueueProgressTest {

    private fun track(id: String) = Track(
        source = Source.KUGOU,
        id = id,
        title = "曲目$id",
        artists = listOf("测试歌手"),
        album = "测试专辑",
        durationMs = 200_000L,
    )

    @Test
    fun endedAdvancesToNextInLargeSearchQueue() {
        // 报告场景 1：酷狗 03:48，搜索全量队列 121
        assertEquals(1, endedNextIndex(121, 0))
        assertEquals(2, endedNextIndex(121, 1))
        assertEquals(120, endedNextIndex(121, 119))
    }

    @Test
    fun endedAdvancesThroughLocalQueueAndWrapsAtTail() {
        // 报告场景 2：本地 00:10，队列 3（晨光→晚霞→夜色）
        assertEquals(1, endedNextIndex(3, 0))
        assertEquals(2, endedNextIndex(3, 1))
        // 队尾回到队首循环，不停在末尾 paused
        assertEquals(0, endedNextIndex(3, 2))
    }

    @Test
    fun endedAtQueueTailWrapsToHead() {
        // 报告场景 3：咪咕 03:59，队列 4 尾部 → 回到队首
        assertEquals(0, endedNextIndex(4, 3))
    }

    @Test
    fun endedOnSingleTrackQueueRestartsTrackZero() {
        assertEquals(0, endedNextIndex(1, 0))
    }

    @Test
    fun endedWithEmptyOrInvalidQueueHasNoNext() {
        assertNull(endedNextIndex(0, 0))
        assertNull(endedNextIndex(3, -1))
        assertNull(endedNextIndex(3, 3))
    }

    @Test
    fun enqueuePlanSkipsDuplicatesAndReportsActualAddedCount() {
        val existing = listOf(track("a"), track("b"), track("c"))

        val dup = planEnqueue(existing, listOf(track("b")))
        assertEquals(0, dup.result.added)
        assertEquals(1, dup.result.skipped)
        assertTrue(dup.result.alreadyQueued)
        assertTrue(dup.append.isEmpty())

        val mixed = planEnqueue(existing, listOf(track("d"), track("b")))
        assertEquals(listOf("d"), mixed.append.map { it.id })
        assertEquals(1, mixed.result.added)
        assertEquals(1, mixed.result.skipped)
        assertFalse(mixed.result.alreadyQueued)

        val fresh = planEnqueue(existing, listOf(track("d"), track("e")))
        assertEquals(2, fresh.result.added)
        assertEquals(0, fresh.result.skipped)
    }
}
