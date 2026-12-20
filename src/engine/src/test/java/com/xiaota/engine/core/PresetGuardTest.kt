package com.xiaota.engine.core

import com.xiaota.engine.api.AutoEqCfg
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
    fun autoEqLayerIsGuardedAndShrunkWhenOverLimit() {
        val hotBand = PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)
        val preset = TuningPreset(
            id = "autoeq-hot",
            autoEq = AutoEqCfg(enabled = true, amount = 1.0, bands = listOf(hotBand)),
        )
        assertFalse("raw AutoEQ should exceed modal guard", CurveGuard.report(DoubleArray(10), listOf(hotBand)).ok)

        val res = PresetGuard.enforce(preset)
        assertTrue("final report should pass: ${res.report.hits}", res.report.ok)
        assertTrue("maxPeak=${res.report.maxPeakDb}", res.report.maxPeakDb <= 8.0 + 1e-6)
        assertTrue("modal=${res.report.modalMaxDb}", res.report.modalMaxDb <= 7.0 + 1e-6)
        val applied = res.preset.autoEq.bands[0].gainDb
        assertTrue("AutoEQ gain should shrink: $applied", applied < 15.0)
        assertEquals(1.0, res.preset.autoEq.amount, 0.0)
        assertEquals(preset.channel(0), res.preset.channel(0))
    }

    @Test
    fun autoEqGuardUsesAmountScaledEffectiveCurve() {
        // 15 dB 原始段在 amount=0.25 下有效增益仅 3.75 dB，应直接通过且不改写原段/amount
        val band = PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)
        val preset = TuningPreset(
            id = "autoeq-quarter",
            autoEq = AutoEqCfg(enabled = true, amount = 0.25, bands = listOf(band)),
        )
        val res = PresetGuard.enforce(preset)
        assertTrue("amount-scaled AutoEQ should pass: ${res.report.hits}", res.report.ok)
        assertTrue("maxPeak=${res.report.maxPeakDb}", res.report.maxPeakDb < 5.0)
        assertEquals(15.0, res.preset.autoEq.bands[0].gainDb, 0.0)
        assertEquals(0.25, res.preset.autoEq.amount, 0.0)
    }

    @Test
    fun disabledOrZeroAmountAutoEqIsNotGuardedOrModified() {
        val hotBand = PeqBand(fcHz = 90.3, gainDb = 15.0, q = 1.414)
        val disabled = TuningPreset(
            autoEq = AutoEqCfg(enabled = false, amount = 1.0, bands = listOf(hotBand)),
        )
        val r1 = PresetGuard.enforce(disabled)
        assertTrue(r1.report.ok)
        assertEquals(15.0, r1.preset.autoEq.bands[0].gainDb, 0.0)

        val zeroAmount = TuningPreset(
            autoEq = AutoEqCfg(enabled = true, amount = 0.0, bands = listOf(hotBand)),
        )
        val r2 = PresetGuard.enforce(zeroAmount)
        assertTrue(r2.report.ok)
        assertEquals(15.0, r2.preset.autoEq.bands[0].gainDb, 0.0)
        assertEquals(0.0, r2.preset.autoEq.amount, 0.0)
    }

    @Test
    fun combinedChannelPeqAndAutoEqCurveIsGuarded() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(peq = listOf(PeqBand(fcHz = 90.3, gainDb = 4.0, q = 1.414)))
        val preset = TuningPreset(
            id = "combined",
            channels = channels,
            autoEq = AutoEqCfg(
                enabled = true,
                amount = 1.0,
                bands = listOf(PeqBand(fcHz = 90.3, gainDb = 4.0, q = 1.414)),
            ),
        )
        // 单层各自 4 dB 都低于 7 dB，但合成约 8 dB 应触发守卫
        assertTrue(CurveGuard.report(DoubleArray(10), listOf(PeqBand(fcHz = 90.3, gainDb = 4.0, q = 1.414))).ok)
        val res = PresetGuard.enforce(preset)
        assertTrue("combined curve should pass: ${res.report.hits}", res.report.ok)
        assertTrue("modal=${res.report.modalMaxDb}", res.report.modalMaxDb <= 7.0 + 1e-6)
    }

    @Test
    fun presetGuardPassesBaselineToCurveGuard() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(peq = listOf(PeqBand(fcHz = 90.3, gainDb = 7.5, q = 1.414)))
        val preset = TuningPreset(id = "rel", channels = channels)

        val absolute = PresetGuard.enforce(preset)
        assertTrue(absolute.report.ok)
        assertTrue("absolute guard should shrink 7.5 dB", absolute.preset.channel(0).peq[0].gainDb < 7.5)

        val relative = PresetGuard.enforce(preset, baselineModalDb = 8.0)
        assertTrue("relative guard should pass: ${relative.report.hits}", relative.report.ok)
        assertEquals(7.5, relative.preset.channel(0).peq[0].gainDb, 0.0)
        assertTrue(relative.report.modalMaxDb <= 8.5 + 1e-6)
    }

    @Test
    fun presetGuardModalShrinkOnlyTouchesProtectedPositiveGains() {
        val channels = TuningPreset.defaultChannels().toMutableList()
        channels[0] = channels[0].copy(
            peq = listOf(
                PeqBand(fcHz = 90.3, gainDb = 7.2, q = 1.414),
                PeqBand(fcHz = 118.3, gainDb = -0.5, q = 1.414),
                PeqBand(fcHz = 230.0, gainDb = 2.0, q = 1.414),
            ),
        )
        val preset = TuningPreset(id = "modal-only", channels = channels)
        val rawReport = CurveGuard.report(DoubleArray(10), channels[0].peq)
        assertFalse("raw should fail modal guard: ${rawReport.hits}", rawReport.ok)
        assertTrue("expected modal-only violation: ${rawReport.hits}", rawReport.hits.all { it.contains("modal") })

        val res = PresetGuard.enforce(preset)
        assertTrue("hits=${res.report.hits}", res.report.ok)
        val peq = res.preset.channel(0).peq
        assertTrue("protected positive should shrink: ${peq[0].gainDb}", peq[0].gainDb < 7.2)
        assertEquals("protected negative untouched", -0.5, peq[1].gainDb, 0.0)
        assertEquals("out-of-window positive untouched", 2.0, peq[2].gainDb, 0.0)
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
