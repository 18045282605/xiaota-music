package com.xiaota.engine.core

import com.xiaota.engine.api.GuardCfg
import com.xiaota.engine.api.PeqBand
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveGuardTest {
    private fun zeros() = DoubleArray(10)

    @Test
    fun flatBypassPassesAllGuards() {
        val rep = CurveGuard.report(zeros())
        assertTrue(rep.ok)
        assertEquals(0.0, rep.maxPeakDb, 1e-9)
        assertEquals(0.0, rep.modalMaxDb, 1e-9)
        assertEquals(0.0, rep.sideWorstDb, 1e-9)
    }

    @Test
    fun modalBoostBeyondSevenDbIsFlagged() {
        val g = zeros()
        g[1] = 12.0 // 90.3 Hz +12
        val rep = CurveGuard.report(g)
        assertFalse(rep.ok)
        assertTrue(rep.modalMaxDb > 7.0)
        assertTrue(rep.hits.any { it.contains("modal") })
        assertTrue(rep.hits.any { it.contains("peak") } || rep.maxPeakDb > 8.0)
    }

    @Test
    fun enforceBringsCurveBackInsideAllLimits() {
        val raw = doubleArrayOf(3.0, 12.0, 4.0, 6.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val safe = CurveGuard.enforce(raw)
        val rep = CurveGuard.report(safe)
        assertTrue("hits=${rep.hits}", rep.ok)
        assertTrue(rep.maxPeakDb <= CurveGuard.MAX_PEAK_DB + 1e-6)
        assertTrue(rep.modalMaxDb <= CurveGuard.MAX_MODAL_DB + 1e-6)
        // 原始曲线确实超限
        assertFalse(CurveGuard.report(raw).ok)
        // 全 0 原样返回
        assertTrue(CurveGuard.enforce(zeros()).all { it == 0.0 })
    }

    @Test
    fun deepCutAtSideBandIsFlagged() {
        val g = zeros()
        g[7] = -4.0 // 2000 Hz 切 4 dB → 侧段负偏差 > 2.5
        val rep = CurveGuard.report(g)
        assertFalse(rep.ok)
        assertTrue(rep.sideWorstDb < -2.5)
        assertTrue(rep.hits.any { it.startsWith("side_neg") })
        val soft = zeros()
        soft[7] = -1.6
        val repSoft = CurveGuard.report(soft)
        assertTrue(repSoft.softHits.any { it.startsWith("side_soft") })
    }

    @Test
    fun extraAutoEqBandsAreIncludedInCombinedCurve() {
        val g = zeros()
        g[1] = 3.0
        val extra = listOf(PeqBand("PK", 90.3, 5.0, 1.414))
        val rep = CurveGuard.report(g, extra)
        assertTrue(rep.modalMaxDb > 7.0)
        assertFalse(rep.ok)
    }

    @Test
    fun modalCapUsesBaselineRelativeCeilingWhenProvided() {
        val g = zeros()
        g[1] = 7.5 // 90.3 Hz +7.5：峰值 7.5 ≤ 8，但绝对模态上限 7.0 会超
        val raw = CurveGuard.report(g)
        assertFalse(raw.ok)
        assertTrue(raw.hits.any { it.contains("modal") })

        // 基线 8.0 → cap = max(7.0, 8.0 + 0.5) = 8.5，7.5 应通过
        val relPass = CurveGuard.report(g, baselineModalDb = 8.0)
        assertTrue("hits=${relPass.hits}", relPass.ok)
        assertEquals(7.5, relPass.modalMaxDb, 0.2)
        assertFalse(relPass.hits.any { it.contains("modal") })

        // 基线 6.8 → cap = max(7.0, 7.3) = 7.3，7.5 仍超限
        val relFail = CurveGuard.report(g, baselineModalDb = 6.8)
        assertFalse(relFail.ok)
        assertTrue(relFail.hits.any { it.contains("modal") })

        assertEquals(7.0, CurveGuard.modalCapDb(GuardCfg(), null), 0.0)
        assertEquals(7.0, CurveGuard.modalCapDb(GuardCfg(), 0.0), 0.0)
        assertEquals(7.3, CurveGuard.modalCapDb(GuardCfg(), 6.8), 0.0)
        assertEquals(8.5, CurveGuard.modalCapDb(GuardCfg(), 8.0), 0.0)
    }

    @Test
    fun enforceUsesBaselineRelativeCeiling() {
        val g = zeros()
        g[1] = 7.5
        val absolute = CurveGuard.enforce(g)
        assertTrue("absolute enforce should shrink modal", absolute[1] < g[1])
        assertTrue(CurveGuard.report(absolute).ok)

        val withBaseline = CurveGuard.enforce(g, baselineModalDb = 8.0)
        assertArrayEquals(g, withBaseline, 0.0)
        assertTrue(CurveGuard.report(withBaseline, baselineModalDb = 8.0).ok)
    }

    @Test
    fun modalShrinkOnlyTouchesPositiveGainsInProtectionWindows() {
        val raw = doubleArrayOf(
            1.0,  // 60 Hz 低架：保护窗（70.9–115 Hz 等）外，正增益不动
            7.2,  // 90.3 Hz 保护点：正增益应被削
            -0.5, // 118.3 Hz 保护点：负增益不动
            0.0,
            2.0,  // 230 Hz：保护窗外，正增益不动
            0.0, 0.0, 0.0, 0.0, 0.0,
        )
        assertTrue(CurveGuard.isInModalProtectionWindow(90.3))
        assertTrue(CurveGuard.isInModalProtectionWindow(118.3))
        assertTrue(CurveGuard.isInModalProtectionWindow(149.1))
        assertFalse(CurveGuard.isInModalProtectionWindow(60.0))
        assertFalse(CurveGuard.isInModalProtectionWindow(230.0))

        val rawReport = CurveGuard.report(raw)
        assertFalse("raw should violate modal guard: ${rawReport.hits}", rawReport.ok)
        assertTrue("expected modal-only violation, hits=${rawReport.hits}", rawReport.hits.all { it.contains("modal") })

        val safe = CurveGuard.enforce(raw)
        val rep = CurveGuard.report(safe)
        assertTrue("hits=${rep.hits}", rep.ok)
        assertTrue("modal=${rep.modalMaxDb}", rep.modalMaxDb <= CurveGuard.MAX_MODAL_DB + 1e-6)
        assertTrue("protected positive should be reduced: ${safe[1]}", safe[1] < raw[1])
        assertEquals("60 Hz out-of-window positive untouched", raw[0], safe[0], 0.0)
        assertEquals("protected negative untouched", raw[2], safe[2], 0.0)
        assertEquals("230 Hz out-of-window positive untouched", raw[4], safe[4], 0.0)
    }

    @Test
    fun compensationWeightsMatchVerifiedConstants() {
        assertEquals(1.0, CompensationWeights.SPEED_WEIGHTS[0], 0.0)
        assertEquals(0.35, CompensationWeights.SPEED_WEIGHTS[8], 0.0)
        assertEquals(0.0, CompensationWeights.SPEED_WEIGHTS[9], 0.0) // >=6.3k 权重为 0
        assertEquals(0, CompensationWeights.speedLevelForMasking(5.9))
        assertEquals(3, CompensationWeights.speedLevelForMasking(6.0))
        assertEquals(3, CompensationWeights.speedLevelForMasking(14.0))
        assertEquals(6, CompensationWeights.speedLevelForMasking(14.1))
        // 两层取 max 不相加：速度 3 dB 档 * 1.0 = 3，音量 9 档 60Hz=5.5 → 5.5
        val c = CompensationWeights.combine(3, CompensationWeights.VOLUME_9, true)
        assertEquals(5.5, c[0], 1e-9) // max(3*1.0, 5.5) = 5.5
        assertEquals(2.4, c[5], 1e-9) // max(3*0.8, 1.2) = 2.4
    }
}
