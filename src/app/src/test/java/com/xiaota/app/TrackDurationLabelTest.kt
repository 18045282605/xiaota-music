package com.xiaota.app

import com.aurora06.source.Source
import com.xiaota.app.screens.trackDurationLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrackDurationLabelTest {

    @Test
    fun miguMissingDurationShowsPlaceholderInsteadOfBlank() {
        // OBS-C：咪咕搜索/收藏列表取不到时长时显示 --:--，不留空白
        assertEquals("--:--", trackDurationLabel(Source.MIGU, 0L))
    }

    @Test
    fun miguKnownDurationShowsFormattedTime() {
        assertEquals("03:02", trackDurationLabel(Source.MIGU, 182_000L))
        assertEquals("03:59", trackDurationLabel(Source.MIGU, 239_000L))
    }

    @Test
    fun otherSourcesKeepExistingBehaviorWhenDurationMissing() {
        assertNull(trackDurationLabel(Source.KUGOU, 0L))
        assertNull(trackDurationLabel(Source.QQ, 0L))
        assertEquals("04:05", trackDurationLabel(Source.KUGOU, 245_000L))
    }
}
