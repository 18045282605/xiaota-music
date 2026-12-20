package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.GuardCfg
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetGuardTest {

    @Test
    fun flatPresetPassesWithZeroCurve() {
        val r = PresetGuard.enforce(TuningPreset.default())
        assertTrue(r.report.ok)
        assertEquals(0.0, r.report.maxPeakDb, 1e-9)
        assertEquals(0.0, r.report.modalMaxDb, 1e-9)
        assertEquals(0.0, r.report.sideWorstDb, 1e-9)
        assertTrue(r.report.hits.isEmpty())
    }

    @Test
    fun overboostIsShrunkUntilCurveGuardPasses() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(
            peq = listOf(PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)),
        )
        val preset = TuningPreset(id = "hot", channels = channels)
        val raw = CurveGuard.report(DoubleArray(10), channels[0].peq)
        assertFalse("15 dB boost should exceed guard", raw.ok)

        val res = PresetGuard.enforce(preset)
        assertTrue("final report should pass after shrink", res.report.ok)
        assertTrue(res.report.maxPeakDb <= 8.0 + 1e-6)
        assertTrue(res.report.modalMaxDb <= 7.0 + 1e-6)
        val appliedGain = res.preset.channel(0).peq[0].gainDb
        assertTrue("applied gain should be reduced: $appliedGain", appliedGain < 15.0)
        // 其他通道保持不变
        assertEquals(preset.channel(1), res.preset.channel(1))
    }

    @Test
    fun sideCutIsClampedToGuardCaps() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[1] = channels[1].copy(
            peq = listOf(PeqBand(fcHz = 2000.0, gainDb = -8.0, q = 1.414)),
        )
        val res = PresetGuard.enforce(TuningPreset(channels = channels))
        assertTrue(res.report.ok)
        assertTrue(res.report.sideWorstDb >= -2.5 - 1e-6)
        assertTrue(res.preset.channel(1).peq[0].gainDb > -8.0)
    }

    @Test
    fun customGuardCapsAreHonored() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(
            peq = listOf(PeqBand(fcHz = 1000.0, gainDb = 6.0, q = 1.414)),
        )
        val preset = TuningPreset(channels = channels, guards = GuardCfg(capCurveDb = 4.0))
        val res = PresetGuard.enforce(preset)
        assertTrue(res.report.ok)
        assertTrue("maxPeak=${res.report.maxPeakDb}", res.report.maxPeakDb <= 4.0 + 1e-6)
    }
}
