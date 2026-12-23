package com.xiaota.core.tuning

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasureWorkbenchTest {

    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun importCalibrationReplacesSameNameAndSelects() {
        var state = MeasureWorkbench.importCalibration(
            MeasurementWorkbenchState(),
            "麦A.csv",
            "freq_hz,gain_db\n20,-1\n20000,2",
            1L,
        )
        assertNull(state.calibrationError)
        assertEquals("麦A.csv", state.selectedCalibration)
        assertEquals(1, state.calibrations.size)
        assertEquals("uncalibrated/provisional", state.selectedCalibrationProfile!!.calibrationStatusLabel)

        state = MeasureWorkbench.importCalibration(
            state,
            "麦A.csv",
            "freq_hz,gain_db\n20,-2\n20000,3",
            2L,
        )
        assertEquals(1, state.calibrations.size)
        assertEquals(-2.0, state.selectedCalibrationProfile!!.points.first().gainDb)

        state = MeasureWorkbench.importCalibration(
            state,
            "麦B.csv",
            "freq_hz,gain_db\n20,0\n20000,1",
            3L,
        )
        assertEquals(2, state.calibrations.size)
        assertEquals("麦B.csv", state.selectedCalibration)

        val selected = MeasureWorkbench.selectCalibration(state, "麦A.csv")
        assertEquals("麦A.csv", selected.selectedCalibration)
        assertNull(selected.calibrationError)
        val missing = MeasureWorkbench.selectCalibration(state, "不存在")
        assertEquals("麦B.csv", missing.selectedCalibration)
        assertNotNull(missing.calibrationError)
    }

    @Test
    fun importCurveSwitchesToMeasurementModeAndBadCsvKeepsState() {
        var state = MeasurementWorkbenchState()
        state = MeasureWorkbench.importCurve(state, CurveSlot.BEFORE, "前.csv", "freq_hz,gain_db\n20,-1\n20000,1", 1L)
        assertEquals(AbMode.MEASUREMENT, state.abMode)
        assertEquals("前.csv", state.beforeCurve!!.name)
        assertNull(state.afterCurve)
        // 只有一条曲线时 A/B 对比为空
        assertNull(MeasureWorkbench.abComparison(state, EnginePresets.all))

        state = MeasureWorkbench.importCurve(state, CurveSlot.AFTER, "后.csv", "freq_hz,gain_db\n20,0\n20000,2", 2L)
        val cmp = MeasureWorkbench.abComparison(state, EnginePresets.all)
        assertNotNull(cmp)
        assertEquals("前测量 · 前.csv", cmp.labelA)
        assertEquals("后测量 · 后.csv", cmp.labelB)
        assertEquals(1.0, cmp.maxAbsDiffDb, 0.01)

        val bad = MeasureWorkbench.importCurve(state, CurveSlot.AFTER, "坏.csv", "freq,gain\n1,2", 3L)
        assertEquals("后.csv", bad.afterCurve!!.name)
        assertNotNull(bad.curveError)
        assertTrue(bad.curveError!!.contains("后测量"))
    }

    @Test
    fun presetModeAbUsesSelectedPresetsAndFallsBackGracefully() {
        val state = MeasurementWorkbenchState(
            presetAId = EnginePresets.FLAT_ID,
            presetBId = EnginePresets.BALANCED_ID,
        )
        val a = MeasureWorkbench.presetA(state, EnginePresets.all)
        val b = MeasureWorkbench.presetB(state, EnginePresets.all)
        assertEquals(EnginePresets.FLAT_ID, a.id)
        assertEquals(EnginePresets.BALANCED_ID, b.id)
        val cmp = MeasureWorkbench.abComparison(state, emptyList())
        assertNotNull(cmp)
        assertEquals("直通", cmp.labelA)
        assertEquals("座舱均衡", cmp.labelB)
        assertTrue(cmp.maxAbsDiffDb > 0.1)

        val unknown = state.copy(presetAId = "nope", presetBId = "nope")
        val fallbackA = MeasureWorkbench.presetA(unknown, emptyList())
        val fallbackB = MeasureWorkbench.presetB(unknown, emptyList())
        assertEquals(EnginePresets.FLAT_ID, fallbackA.id)
        assertEquals(EnginePresets.BALANCED_ID, fallbackB.id)
    }

    @Test
    fun gateUsesSelectedCalibrationAndSignalSpecFollowsState() {
        var state = MeasurementWorkbenchState(signalKind = TestSignalKind.CHIRP, signalChannels = TestSignalChannels.DUAL)
        assertEquals(48_000, state.signalSpec.sampleRate)
        assertEquals(24, state.signalSpec.bitsPerSample)
        assertEquals(2_000, state.signalSpec.durationMs)
        assertEquals(2, state.signalSpec.channels.count)

        val before = MeasureWorkbench.gate(state, today)
        assertEquals(GateStatus.PROVISIONAL, before.checks.first { it.id == "G4" }.status)

        state = MeasureWorkbench.importCalibration(
            state,
            "麦.csv",
            """
            ---
            mic_model: "麦"
            cal_date: "2026-01-01"
            ---
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            20,-1,0,0.95,0,1
            20000,1,0,0.95,0,1
            """.trimIndent(),
            10L,
        )
        val after = MeasureWorkbench.gate(state, today)
        assertEquals(GateStatus.PASS, after.checks.first { it.id == "G4" }.status)
        assertTrue(after.checks.first { it.id == "G4" }.provisional)
    }

    @Test
    fun blindListeningFlowCanBeDrivenThroughStateCopy() {
        var blind = BlindListening.start("L1", "晴天", rounds = 2, random = Random(11))
        assertEquals(4, blind.totalSamples)
        blind = BlindListening.submit(blind, 4, 3, 4, 4, 4)
        assertEquals(1, blind.scores.size)
        assertTrue(blind.revealed)
        blind = BlindListening.next(blind)
        blind = BlindListening.submit(blind, 5, 5, 5, 5, 5)
        blind = BlindListening.next(blind)
        assertEquals(2, blind.scores.size)
        assertEquals(2, blind.currentRound)
        val state = MeasurementWorkbenchState(blind = blind)
        val report = MeasureWorkbench.buildReport(
            state = state,
            presets = EnginePresets.all,
            routeLabel = "12CH · 48K · 3DA",
            appVersion = "0.2.8",
            commit = "4f3631d",
            reportId = "MEA-20261223-09",
            timestamp = "2026-12-23T12:00:00Z",
            today = today,
        )
        assertNotNull(report.blind)
        assertEquals(2, report.blind!!.summary.totalScores)
        assertTrue(report.blind!!.summary.provisional)
        assertFalse(report.blind!!.summary.significanceClaimed)
        assertFalse(report.verified)
    }
}
