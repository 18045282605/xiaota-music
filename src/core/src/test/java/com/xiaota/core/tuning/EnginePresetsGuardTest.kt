package com.xiaota.core.tuning

import com.xiaota.engine.api.EngineSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EnginePresetsGuardTest {

    @Test fun builtInPresetsAreOnCabin10Grid() {
        assertEquals(10, Cabin10.BAND_COUNT)
        assertEquals(EngineSpec.CABIN10_HZ.toList(), Cabin10.HZ)
        EnginePresets.all.forEach { preset ->
            assertEquals(EngineSpec.OUT_CHANNELS, preset.channels.size, preset.id)
            val gains = Cabin10.fromPeqBands(preset.channel(0).peq)
            assertEquals(10, gains.size)
        }
    }

    @Test fun safePresetsPassGuardWithoutShrink() {
        listOf(EnginePresets.FLAT, EnginePresets.BALANCED, EnginePresets.VOCAL).forEach { preset ->
            val info = GuardPreview.guard(preset)
            assertTrue(info.rawOk, "${preset.id} 应不触发守卫: ${info.rawReport.hits}")
            assertTrue(info.shrink.isEmpty(), "${preset.id} 不应回缩")
            assertEquals("守卫通过", info.label)
        }
    }

    @Test fun guardDemoIsShrunkToSafeCurve() {
        val info = GuardPreview.guard(EnginePresets.GUARD_DEMO)
        assertFalse(info.rawOk)
        assertTrue(info.shrink.isNotEmpty())
        assertTrue(info.appliedReport.ok)
        assertTrue(info.appliedReport.maxPeakDb <= 8.0 + 1e-6)
        assertTrue(info.label.startsWith("守卫回缩"))
        // 60 Hz 低架请求 +12 dB，回缩后应明显小于 12
        val applied60 = info.appliedGain(0, 0)
        assertNotNull(applied60)
        assertTrue(applied60 < 12.0)
    }

    @Test fun draftRoundTripKeepsTenBandGains() {
        val draft = EnginePresets.flatDraft()
            .updateChannel(0) { it.withEq10Delta(2, -3.0).withEq10Delta(7, 2.5).withGainDb(-1.5).withDelayMs(1.2).withPolarity(-1) }
        val preset = EnginePresets.toPreset(draft)
        val ch0 = preset.channel(0)
        assertEquals(-3.0, Cabin10.fromPeqBands(ch0.peq)[2], 1e-6)
        assertEquals(2.5, Cabin10.fromPeqBands(ch0.peq)[7], 1e-6)
        assertEquals(-1.5, ch0.gainDb, 1e-6)
        assertEquals(quantizeDelayMs(1.2), ch0.delayMs, 1e-6)
        assertEquals(-1, ch0.polarity)

        val back = EnginePresets.draftOf(preset)
        assertEquals(draft.channels[0].eq10, back.channels[0].eq10)
        assertEquals(-1, back.channels[0].polarity)
    }

    @Test fun gainIsClampedAndPrecisionIsTenth() {
        val ch = EnginePresets.flatDraft().channel(0)
            .withEq10Gain(0, 30.0)
            .withEq10Gain(1, -30.0)
            .withEq10Gain(2, 1.234)
        assertEquals(12.0, ch.eq10[0], 1e-9)
        assertEquals(-12.0, ch.eq10[1], 1e-9)
        assertEquals(1.2, ch.eq10[2], 1e-9)
    }
}
