package com.xiaota.core.player

import com.aurora06.source.AudioQuality
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QualityPolicyTest {

    @Test fun rawLabelsAreNormalizedForDisplay() {
        assertEquals("极高 320k", QualityPolicy.displayLabel("exhigh"))
        assertEquals("无损", QualityPolicy.displayLabel("lossless"))
        assertEquals("Hi-Res / 母带", QualityPolicy.displayLabel("hires"))
        assertEquals("标准 128k", QualityPolicy.displayLabel("standard"))
        assertEquals("多声道", QualityPolicy.displayLabel("vivid"))
        // QQ/酷狗中文标签与 Q003 新标签原样保留，且不再出现 7.1.4 / 全景声
        assertEquals("5.1 核心/扩展", QualityPolicy.displayLabel("5.1 核心/扩展"))
        assertEquals("无损 SQ", QualityPolicy.displayLabel("无损 SQ"))
    }

    @Test fun downgradeHintFlagsLowerTier() {
        assertNull(QualityPolicy.downgradeHint(AudioQuality.EXHIGH, "极高 320k"))
        assertNull(QualityPolicy.downgradeHint(AudioQuality.EXHIGH, "exhigh"))
        assertNull(QualityPolicy.downgradeHint(AudioQuality.LOSSLESS, "无损 SQ"))
        val hint = QualityPolicy.downgradeHint(AudioQuality.LOSSLESS, "HQ 320k")
        assertNotNull(hint)
        assertTrue(hint.contains("无损") && hint.contains("320k"))
        assertNotNull(QualityPolicy.downgradeHint(AudioQuality.HIRES, "无损 SQ"))
        assertNotNull(QualityPolicy.downgradeHint(AudioQuality.EXHIGH, "标准 128k"))
    }

    @Test fun spatialRequestAcceptsMultichannelLabelsOnly() {
        assertNull(QualityPolicy.downgradeHint(AudioQuality.SPATIAL, "5.1 核心/扩展"))
        assertNull(QualityPolicy.downgradeHint(AudioQuality.SPATIAL, "全景声 5.1"))
        assertNull(QualityPolicy.downgradeHint(AudioQuality.SPATIAL, "全景声 4.0"))
        assertNotNull(QualityPolicy.downgradeHint(AudioQuality.SPATIAL, "无损 SQ"))
    }

    @Test fun trialAlwaysCountsAsDowngrade() {
        val hint = QualityPolicy.downgradeHint(AudioQuality.LOSSLESS, "无损 SQ", trial = true, trialSeconds = 30)
        assertNotNull(hint)
        assertTrue(hint.contains("试听 30s"))
    }
}
