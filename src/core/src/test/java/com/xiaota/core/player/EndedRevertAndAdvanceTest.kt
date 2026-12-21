package com.xiaota.core.player

import androidx.media3.common.Player
import com.aurora06.source.Source
import com.aurora06.source.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EndedRevertAndAdvanceTest {

    private fun track(id: String, title: String = "曲目$id") = Track(
        source = Source.KUGOU,
        id = id,
        title = title,
        artists = listOf("测试歌手"),
        album = "测试专辑",
        durationMs = 200_000L,
    )

    @Test
    fun playPressed68msAfterEndedRevertsToPreviousTrackFromZero() {
        var now = 10_000L
        val gate = EndedRevertGate { now }
        val queue = listOf(track("a", "上一首"), track("b", "下一首"), track("c"))
        // 自然播完：记录刚播完位置，自动切歌已启动（resolving=true, track=null）
        gate.onEnded(queue, previousIndex = 0)
        assertTrue(gate.isPending)
        now += 68L

        assertEquals(68L, gate.elapsedMs(now))
        val action = toggleAction(
            resolving = true,
            hasTrack = false,
            isPlaying = false,
            playbackState = Player.STATE_IDLE,
            hasPendingEndedRevert = gate.isPending,
        )
        assertEquals(ToggleAction.REVERT_AFTER_ENDED, action)

        val revert = gate.takeRevert()
        assertNotNull(revert)
        assertEquals(0, revert.previousIndex)
        assertEquals("a", revert.previousTrack.id)
        assertEquals("上一首", revert.previousTrack.title)
        // 回退目标从 0 起播（调用侧固定 startPositionMs = 0L），且只消费一次
        assertFalse(gate.isPending)
        assertEquals(
            ToggleAction.IGNORE,
            toggleAction(
                resolving = true,
                hasTrack = false,
                isPlaying = false,
                playbackState = Player.STATE_IDLE,
                hasPendingEndedRevert = gate.isPending,
            ),
        )
    }

    @Test
    fun resolvingWithoutEndedRevertKeepsIgnoringToggle() {
        // 初次起播/手动切歌/切源解析中（没有刚 ENDED 的回退目标）仍忽略按播放
        assertEquals(
            ToggleAction.IGNORE,
            toggleAction(
                resolving = true,
                hasTrack = false,
                isPlaying = false,
                playbackState = Player.STATE_IDLE,
                hasPendingEndedRevert = false,
            ),
        )
        // 正常播放态语义不变
        assertEquals(
            ToggleAction.PAUSE,
            toggleAction(resolving = false, hasTrack = true, isPlaying = true, playbackState = Player.STATE_READY, hasPendingEndedRevert = false),
        )
        assertEquals(
            ToggleAction.REPLAY,
            toggleAction(false, true, false, Player.STATE_ENDED, false),
        )
        assertEquals(
            ToggleAction.PLAY,
            toggleAction(false, true, false, Player.STATE_READY, false),
        )
    }

    @Test
    fun endedRevertGateClearsOnResolveOrUserActionAndQueueCopyIsStable() {
        val gate = EndedRevertGate { 1_000L }
        val queue = ArrayList(listOf(track("a"), track("b")))
        gate.onEnded(queue, previousIndex = 1)
        // 入队/替换队列后仍回到记录时的上一首
        queue += track("c")
        val revert = gate.takeRevert()
        assertNotNull(revert)
        assertEquals(1, revert.previousIndex)
        assertEquals("b", revert.previousTrack.id)
        assertEquals(2, revert.queue.size)

        gate.onEnded(queue, previousIndex = 0)
        gate.clear()
        assertFalse(gate.isPending)
        assertNull(gate.takeRevert())
        assertEquals(0L, gate.elapsedMs(2_000L))

        gate.onEnded(emptyList(), previousIndex = 0)
        assertFalse(gate.isPending)
    }

    @Test
    fun endedToNextSlowDiagnosticOnlyRecordsOver5sOncePerEnded() {
        var now = 20_000L
        val tracker = EndedAdvanceTracker { now }

        // 4999ms / 恰好 5000ms 都不算「超过 5s」
        tracker.onEnded("上一首", "下一首")
        now += 4_999L
        assertNull(tracker.onNextStarted())

        tracker.onEnded("上一首", "下一首")
        now += 5_000L
        assertNull(tracker.onNextStarted())

        // 6280ms 超过 5s：记一条，且同一次 ENDED 只结算一次
        tracker.onEnded("夜曲", "晴天")
        now += 6_280L
        val first = tracker.onNextStarted()
        assertNotNull(first)
        assertTrue(first.contains("6280ms"), "诊断应包含耗时：$first")
        assertTrue(first.contains("夜曲 → 晴天"), "诊断应包含切歌上下文：$first")
        assertTrue(first.contains(">5000ms"), "诊断应包含阈值：$first")
        assertNull(tracker.onNextStarted(), "同一次 ENDED 只记一条")

        // 取消自动切歌（如 68ms 内按播放回退）后不应再记
        tracker.onEnded("A", "B")
        now += 9_000L
        tracker.clear()
        assertNull(tracker.onNextStarted())

        // 直接验证纯函数边界
        assertNull(endedAdvanceSlowDiagnostic("A", "B", 5_000L))
        assertNotNull(endedAdvanceSlowDiagnostic("A", "B", 5_001L))
    }
}
