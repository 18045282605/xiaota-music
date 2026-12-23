package com.xiaota.core.tuning

import com.xiaota.engine.api.AutoEqCfg
import com.xiaota.engine.api.AutoEqStrategy
import com.xiaota.engine.api.LimiterCfg
import com.xiaota.engine.api.PeqBand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PresetCompareTest {

    @Test
    fun presetDiffTableCoversPreampAutoEqChannelPeqAndLimiter() {
        val a = EnginePresets.FLAT
        val b = EnginePresets.BALANCED.copy(
            preampDb = -2.0,
            limiter = LimiterCfg(thresholdDb = -2.5),
            autoEq = AutoEqCfg(
                enabled = true,
                strategy = AutoEqStrategy.NATURAL,
                name = "cabin-auto",
                bands = listOf(PeqBand("PK", 1000.0, 2.0, 1.0), PeqBand("PK", 4000.0, -1.0, 1.0)),
                preampDb = -1.5,
                amount = 0.5,
            ),
        )
        val rows = PresetCompare.rows(a, b)
        assertEquals(listOf("Preamp", "AutoEQ", "通道 PEQ", "Limiter"), rows.map { it.field })

        val preamp = rows.first { it.field == "Preamp" }
        assertTrue(preamp.changed)
        assertEquals("+0.0 dB", preamp.a)
        assertEquals("-2.0 dB", preamp.b)
        assertEquals("-2.0 dB", preamp.diff)

        val autoEq = rows.first { it.field == "AutoEQ" }
        assertTrue(autoEq.changed)
        assertEquals("关", autoEq.a)
        assertTrue(autoEq.b.contains("开"))
        assertTrue(autoEq.b.contains("2 段"))
        assertTrue(autoEq.b.contains("50%"))
        assertEquals("不同", autoEq.diff)

        val peq = rows.first { it.field == "通道 PEQ" }
        assertTrue(peq.changed)
        assertTrue(peq.b.contains("12/12 路"))
        assertEquals("不同", peq.diff)

        val limiter = rows.first { it.field == "Limiter" }
        assertTrue(limiter.changed)
        assertEquals("-1.0 dBFS", limiter.a)
        assertEquals("-2.5 dBFS", limiter.b)
        assertEquals("-1.5 dB", limiter.diff)
    }

    @Test
    fun samePresetRowsAreNotChanged() {
        val rows = PresetCompare.rows(EnginePresets.BALANCED, EnginePresets.BALANCED)
        assertTrue(rows.none { it.changed })
        assertTrue(rows.all { it.diff == "0 dB" || it.diff == "同" })
        assertFalse(rows.first { it.field == "AutoEQ" }.b.contains("开"))
    }

    @Test
    fun presetCurveComparisonProducesDiffAndSummary() {
        val grid = StubResponseModel.sampleFrequencies(32)
        val cmp = PresetCompare.comparePresets(EnginePresets.FLAT, EnginePresets.BALANCED, grid)
        assertEquals("直通", cmp.labelA)
        assertEquals("座舱均衡", cmp.labelB)
        assertEquals(32, cmp.frequenciesHz.size)
        assertEquals(32, cmp.aDb.size)
        assertEquals(32, cmp.diffDb.size)
        // 直通全 0；座舱均衡有非零响应，差值 = B - A
        assertTrue(cmp.aDb.all { kotlin.math.abs(it) < 1e-6 })
        assertTrue(cmp.maxAbsDiffDb > 0.1)
        assertTrue(cmp.meanAbsDiffDb > 0.0)
        for (i in grid.indices) {
            assertEquals(cmp.bDb[i] - cmp.aDb[i], cmp.diffDb[i], 1e-9)
        }
    }

    @Test
    fun measurementCurveComparisonResamplesAndDiffs() {
        val before = listOf(CurvePoint(20.0, -3.0), CurvePoint(20_000.0, 1.0))
        val after = listOf(CurvePoint(20.0, -1.0), CurvePoint(20_000.0, 3.0))
        val grid = listOf(20.0, 1000.0, 20_000.0)
        val cmp = PresetCompare.compareCurves("前", before, "后", after, grid)
        assertEquals("前", cmp.labelA)
        assertEquals("后", cmp.labelB)
        assertEquals(3, cmp.diffDb.size)
        assertEquals(2.0, cmp.diffDb[0], 1e-9)
        assertEquals(2.0, cmp.diffDb[2], 1e-9)
        assertEquals(2.0, cmp.maxAbsDiffDb, 1e-9)
        assertEquals(2.0, cmp.meanAbsDiffDb, 1e-9)
    }
}
