package com.xiaota.core.tuning

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasurementGateTest {

    private val today = LocalDate.of(2026, 12, 23)

    private fun profileWithCalDate(calDate: String?) = CurveProfile(
        name = "测试麦",
        points = listOf(CurvePoint(20.0, -1.0), CurvePoint(20_000.0, 1.0)),
        metadata = CalibrationMetadata(micModel = "ECM8000", calDate = calDate),
        uncalibrated = calDate.isNullOrBlank(),
    )

    @Test
    fun defaultInputPassesCriticalGatesWithProvisionalConclusion() {
        val result = MeasurementGate.evaluate(GateInput(), calibration = null, today = today)
        assertEquals(7, result.checks.size)
        assertEquals(listOf("G1", "G2", "G3", "G4", "G5", "G6", "G7"), result.checks.map { it.id })
        assertTrue(result.criticalPassed)
        assertFalse(result.voided)
        assertNotNull(result.conclusion)
        assertEquals(MeasurementGate.PROVISIONAL_CONCLUSION, result.conclusion)
        assertEquals("PROVISIONAL", result.conclusionStatus)
        assertNull(result.conclusionBlockedReason)
        assertFalse(result.verified, "缺真实声卡/真机证据，verified 恒为 false")
        assertTrue(result.conclusion!!.contains("provisional"))
        assertFalse(result.conclusion!!.contains("GO"))

        val g1 = result.checks.first { it.id == "G1" }
        val g2 = result.checks.first { it.id == "G2" }
        val g3 = result.checks.first { it.id == "G3" }
        assertEquals(GateStatus.PASS, g1.status)
        assertEquals(GateStatus.PASS, g2.status)
        assertEquals(GateStatus.PASS, g3.status)
        assertTrue(g1.critical && g2.critical && g3.critical)
        assertTrue(result.checks.all { it.thresholdUnverified }, "v1 阈值全部待验")

        // G4 无校准 → provisional；G5/G6 未录入 → provisional；G7 恒 NOT_AVAILABLE/provisional
        assertEquals(GateStatus.PROVISIONAL, result.checks.first { it.id == "G4" }.status)
        assertEquals(GateStatus.PROVISIONAL, result.checks.first { it.id == "G5" }.status)
        assertEquals(GateStatus.PROVISIONAL, result.checks.first { it.id == "G6" }.status)
        val g7 = result.checks.first { it.id == "G7" }
        assertEquals(GateStatus.NOT_AVAILABLE, g7.status)
        assertEquals("NOT_AVAILABLE/provisional", g7.statusLabel)
        assertTrue(g7.provisional)
        assertTrue(g7.detail.contains("未确认"))
        assertEquals(34.0, GateInput().snrDb, 1e-9)
    }

    @Test
    fun g1FailVoidsGroupAndGivesNoConclusion() {
        val result = MeasurementGate.evaluate(GateInput(noiseFloorDbfs = -50.0), null, today)
        assertFalse(result.criticalPassed)
        assertTrue(result.voided)
        assertNull(result.conclusion, "G1 不过本组作废，不给结论")
        assertEquals("VOID", result.conclusionStatus)
        assertEquals(GateStatus.FAIL, result.checks.first { it.id == "G1" }.status)
        assertNotNull(result.conclusionBlockedReason)
        assertTrue(result.conclusionBlockedReason!!.contains("G1"))
        assertTrue(result.summary.contains("本组作废"))
    }

    @Test
    fun g2FailVoidsGroup() {
        // 本底 -58，粉噪 -32 → SNR 26 dB < 30
        val result = MeasurementGate.evaluate(GateInput(noiseFloorDbfs = -58.0, pinkRmsDbfs = -32.0), null, today)
        assertTrue(result.voided)
        assertNull(result.conclusion)
        assertEquals(GateStatus.FAIL, result.checks.first { it.id == "G2" }.status)
        assertTrue(result.conclusionBlockedReason!!.contains("G2"))
    }

    @Test
    fun g3FailVoidsGroupAtBoundary() {
        // 要求峰值 < -0.3 dBFS：-0.3 本身即 FAIL，-0.31 通过
        val fail = MeasurementGate.evaluate(GateInput(peakDbfs = -0.3), null, today)
        assertTrue(fail.voided)
        assertNull(fail.conclusion)
        assertEquals(GateStatus.FAIL, fail.checks.first { it.id == "G3" }.status)

        val pass = MeasurementGate.evaluate(GateInput(peakDbfs = -0.31), null, today)
        assertFalse(pass.voided)
        assertNotNull(pass.conclusion)
        assertEquals(GateStatus.PASS, pass.checks.first { it.id == "G3" }.status)
    }

    @Test
    fun g4UsesCalDateWithinTwelveMonthsAndExpires() {
        val valid = MeasurementGate.evaluate(GateInput(), profileWithCalDate("2026-01-15"), today)
        val g4Valid = valid.checks.first { it.id == "G4" }
        assertEquals(GateStatus.PASS, g4Valid.status)
        assertTrue(g4Valid.provisional)

        val expired = MeasurementGate.evaluate(GateInput(), profileWithCalDate("2024-01-15"), today)
        val g4Expired = expired.checks.first { it.id == "G4" }
        assertEquals(GateStatus.FAIL, g4Expired.status)
        assertTrue(g4Expired.provisional)
        // G4 非关键：不阻塞导出、不作废本组
        assertFalse(expired.voided)
        assertNotNull(expired.conclusion)

        val missingDate = MeasurementGate.evaluate(GateInput(), profileWithCalDate(null), today)
        assertEquals(GateStatus.PROVISIONAL, missingDate.checks.first { it.id == "G4" }.status)

        val badDate = MeasurementGate.evaluate(GateInput(), profileWithCalDate("2026/01/15"), today)
        assertEquals(GateStatus.PROVISIONAL, badDate.checks.first { it.id == "G4" }.status)
    }

    @Test
    fun g5AndG6ManualEntriesAreProvisionalAndNonBlocking() {
        val pass = MeasurementGate.evaluate(
            GateInput(g5DeviationDb = 0.8, g6RepeatabilityDb = 1.4),
            null,
            today,
        )
        assertEquals(GateStatus.PASS, pass.checks.first { it.id == "G5" }.status)
        assertEquals(GateStatus.PASS, pass.checks.first { it.id == "G6" }.status)
        assertTrue(pass.checks.first { it.id == "G5" }.provisional)
        assertTrue(pass.checks.first { it.id == "G6" }.provisional)
        assertFalse(pass.voided)

        val fail = MeasurementGate.evaluate(
            GateInput(g5DeviationDb = -1.1, g6RepeatabilityDb = 1.6),
            null,
            today,
        )
        assertEquals(GateStatus.FAIL, fail.checks.first { it.id == "G5" }.status)
        assertEquals(GateStatus.FAIL, fail.checks.first { it.id == "G6" }.status)
        assertFalse(fail.voided, "G4–G6 非关键，不阻塞导出/不作废")
        assertNotNull(fail.conclusion)
        assertEquals("PROVISIONAL", fail.conclusionStatus)
    }

    @Test
    fun g7ManualConfirmationNeverBlocksExportButNeverVerified() {
        val unconfirmed = MeasurementGate.evaluate(GateInput(factoryConfirmed = false), null, today)
        val confirmed = MeasurementGate.evaluate(GateInput(factoryConfirmed = true), null, today)
        assertTrue(unconfirmed.checks.first { it.id == "G7" }.detail.contains("未确认"))
        assertTrue(confirmed.checks.first { it.id == "G7" }.detail.contains("已确认"))
        listOf(unconfirmed, confirmed).forEach { r ->
            val g7 = r.checks.first { it.id == "G7" }
            assertEquals(GateStatus.NOT_AVAILABLE, g7.status)
            assertEquals("NOT_AVAILABLE/provisional", g7.statusLabel)
            assertFalse(r.voided)
            assertNotNull(r.conclusion)
            assertEquals("PROVISIONAL", r.conclusionStatus)
            assertFalse(r.verified)
            assertFalse(r.conclusion!!.contains("GO"))
        }
    }

    @Test
    fun multipleCriticalFailuresAreListedTogether() {
        val result = MeasurementGate.evaluate(
            GateInput(noiseFloorDbfs = -40.0, pinkRmsDbfs = -50.0, peakDbfs = 0.0),
            null,
            today,
        )
        assertTrue(result.voided)
        assertNull(result.conclusion)
        assertEquals(3, result.failedChecks.size)
        assertTrue(result.summary.contains("G1"))
        assertTrue(result.summary.contains("G2"))
        assertTrue(result.summary.contains("G3"))
    }
}
