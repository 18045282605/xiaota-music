package com.xiaota.core.player

import androidx.media3.common.Player
import com.aurora06.source.AudioQuality
import com.aurora06.source.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackStateTest {

    @Test
    fun endedStateReplaysFromStartOnPlayPause() {
        assertEquals(
            PlayPauseAction.REPLAY,
            playPauseAction(isPlaying = false, playbackState = Player.STATE_ENDED),
        )
        assertEquals(
            PlayPauseAction.PAUSE,
            playPauseAction(isPlaying = true, playbackState = Player.STATE_READY),
        )
        assertEquals(
            PlayPauseAction.PLAY,
            playPauseAction(isPlaying = false, playbackState = Player.STATE_READY),
        )
        assertEquals(
            PlayPauseAction.PLAY,
            playPauseAction(isPlaying = false, playbackState = Player.STATE_BUFFERING),
        )
    }

    @Test
    fun headerNoteKeepsPriorityWhenRouteFallbackArrives() {
        val switched = PlaybackState(
            headerNote = "切源保进度：网易云 → QQ 音乐（60s）",
            routeNote = "3DA 12ch 输出异常，已自动回退 2ch",
        )
        assertTrue(switched.note.startsWith("切源保进度：网易云 → QQ 音乐（60s）"))
        assertEquals(
            "切源保进度：网易云 → QQ 音乐（60s） · 3DA 12ch 输出异常，已自动回退 2ch",
            switched.note,
        )
        // 路由回退只更新 routeNote，不清掉用户主动操作提示
        val updated = switched.copy(routeNote = "3DA 不可用，已回退 2ch：bus10_3da_out missing")
        assertEquals("切源保进度：网易云 → QQ 音乐（60s）", updated.headerNote)
        assertTrue(updated.note.startsWith("切源保进度：网易云 → QQ 音乐（60s）"))
        // 没有用户提示时，路由提示照常展示
        assertEquals("3DA 已回退 2ch", PlaybackState(routeNote = "3DA 已回退 2ch").note)
    }

    @Test
    fun sameSourceQualityDowngradeOnlyShowsQualityHintNotSourceSwitchedCapsule() {
        assertFalse(sourceSwitched(Source.NETEASE, Source.NETEASE, explicitSwitch = false))
        assertTrue(sourceSwitched(Source.NETEASE, Source.QQ, explicitSwitch = false))
        assertTrue(sourceSwitched(Source.KUGOU, Source.NETEASE, explicitSwitch = true))

        // 同源请求无损实际极高 320k / 128k：usedFallback 不应置位，只保留音质回落提示
        val hint = QualityPolicy.downgradeHint(AudioQuality.LOSSLESS, "exhigh")
        assertNotNull(hint)
        val state = PlaybackState(
            requestedQuality = AudioQuality.LOSSLESS,
            quality = QualityPolicy.displayLabel("exhigh"),
            qualityHint = hint,
            usedFallback = sourceSwitched(Source.NETEASE, Source.NETEASE, explicitSwitch = false),
        )
        assertFalse(state.usedFallback)
        assertNotNull(state.qualityHint)
        assertTrue(state.qualityHint!!.contains("音质回落"))

        // 跨源兜底（主源失败/试听→其它源）才显示「已换源」
        val cross = PlaybackState(
            usedFallback = sourceSwitched(Source.KUGOU, Source.NETEASE, explicitSwitch = false),
        )
        assertTrue(cross.usedFallback)
        assertNull(PlaybackState().qualityHint)
    }
}
