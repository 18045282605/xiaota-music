package com.xiaota.core.tuning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CurveCsvTest {

    private class FakeStorage(var text: String? = null) : CalibrationStorage {
        override fun read(): String? = text
        override fun write(text: String) {
            this.text = text
        }
    }

    @Test
    fun parsesTwoColumnCompatCsvAndMarksUncalibratedProvisional() {
        val csv = """
            freq_hz,gain_db
            20000,+2.5
            20,-1.5
            1000,0.0
            100,-0.5
        """.trimIndent()
        val result = CurveCsv.parse("麦校准 A", csv, 123L)
        assertIs<CurveParseResult.Success>(result)
        val p = result.profile
        assertEquals("麦校准 A", p.name)
        assertEquals(listOf(20.0, 100.0, 1000.0, 20000.0), p.points.map { it.frequencyHz })
        assertEquals(-1.5, p.points.first().gainDb)
        assertEquals(123L, p.importedAtMs)
        assertEquals(CurveProfile.FORMAT_TWO_COL, p.format)
        assertTrue(p.uncalibrated)
        assertEquals("uncalibrated/provisional", p.calibrationStatusLabel)
        assertNull(p.metadata)
        assertTrue(p.summary.contains("4 点"))
    }

    @Test
    fun legacyFrequencyGainDbHeaderStillAccepted() {
        val legacy = CurveCsv.parse("旧格式", "frequency,gainDb\n20,-1\n1000,0\n20000,2", 1L)
        assertIs<CurveParseResult.Success>(legacy)
        assertEquals(3, legacy.profile.points.size)
        assertTrue(legacy.profile.uncalibrated)
    }

    @Test
    fun parsesSixColumnProtocolCsvWithYamlMetadata() {
        val csv = """
            ---
            mic_model: "校准麦 X"
            serial: "SN-001"
            cal_date: "2026-03-01"
            cert_id: "CERT-9"
            fs_hz: 48000
            bits: 24
            target_spl_ref: "relative"
            provenance: "lab"
            ---
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            20,-1.0,-15.0,0.95,0.0,1
            1000,0.0,0.0,0.98,0.0,1
            5000,1.5,,0.4,,
            20000,2.0,90.0,0.92,0.1,-1
        """.trimIndent()
        val result = CurveCsv.parse("协议校准.csv", csv, 456L)
        assertIs<CurveParseResult.Success>(result)
        val p = result.profile
        assertEquals(CurveProfile.FORMAT_SIX_COL, p.format)
        assertFalse(p.uncalibrated)
        assertEquals("calibrated", p.calibrationStatusLabel)
        val meta = assertNotNull(p.metadata)
        assertEquals("校准麦 X", meta.micModel)
        assertEquals("SN-001", meta.serial)
        assertEquals("2026-03-01", meta.calDate)
        assertEquals("CERT-9", meta.certId)
        assertEquals(48_000, meta.fsHz)
        assertEquals(24, meta.bits)
        assertEquals("relative", meta.targetSplRef)
        assertEquals("lab", meta.provenance)
        assertEquals(4, p.points.size)
        assertEquals(-15.0, p.points[0].phaseDeg)
        assertEquals(0.95, p.points[0].coherence)
        assertEquals(1, p.points[0].polarity)
        // 空 phase/delay 允许缺失；coherence 0.4 < 0.6 → 低可信
        assertNull(p.points[2].phaseDeg)
        assertNull(p.points[2].delayMs)
        assertTrue(p.points[2].lowConfidence)
        assertEquals(1, p.lowConfidenceCount)
        assertEquals(-1, p.points[3].polarity)
        assertFalse(p.points[3].lowConfidence)
    }

    @Test
    fun sixColumnWithoutMetadataIsAcceptedButUncalibratedProvisional() {
        val csv = """
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            20,-1.0,0,0.9,0,1
            20000,1.0,0,0.9,0,1
        """.trimIndent()
        val result = CurveCsv.parse("无头.csv", csv)
        assertIs<CurveParseResult.Success>(result)
        assertTrue(result.profile.uncalibrated)
        assertEquals("uncalibrated/provisional", result.profile.calibrationStatusLabel)
        assertNull(result.profile.metadata)
    }

    @Test
    fun metadataWithoutCalDateIsUncalibratedProvisional() {
        val csv = """
            ---
            mic_model: "校准麦 Y"
            serial: "SN-002"
            ---
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            20,-1.0,0,0.9,0,1
            20000,1.0,0,0.9,0,1
        """.trimIndent()
        val result = CurveCsv.parse("无日期.csv", csv)
        assertIs<CurveParseResult.Success>(result)
        assertEquals("校准麦 Y", result.profile.metadata?.micModel)
        assertTrue(result.profile.uncalibrated)
        assertEquals("uncalibrated/provisional", result.profile.calibrationStatusLabel)
    }

    @Test
    fun dropsAnomalousPointWithLowCoherenceAndLargeJumpButKeepsTrace() {
        val csv = """
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            100,0.0,0,0.95,,
            200,20.0,0,0.3,,
            400,1.0,0,0.95,,
            800,2.0,0,0.5,,
            1600,3.0,0,0.95,,
        """.trimIndent()
        val result = CurveCsv.parse("异常点.csv", csv)
        assertIs<CurveParseResult.Success>(result)
        val p = result.profile
        assertEquals(1, p.droppedAnomalies, "200Hz 跳变 20dB 且 coherence 0.3 → 剔除留痕")
        assertFalse(p.points.any { it.frequencyHz == 200.0 })
        // 800Hz coherence 0.5 低可信但跳变 1dB，保留并标 lowConfidence
        assertTrue(p.points.first { it.frequencyHz == 800.0 }.lowConfidence)
        assertEquals(1, p.lowConfidenceCount)
        assertEquals(4, p.points.size)
    }

    @Test
    fun rejectsBadHeaderOrDataWithReadableErrors() {
        val badHeader = CurveCsv.parse("x", "freq,gain\n20,0\n100,1")
        assertIs<CurveParseResult.Failure>(badHeader)
        assertTrue(badHeader.message.contains("表头"))

        val badNumber = CurveCsv.parse("x", "freq_hz,gain_db\n20,abc\n100,1")
        assertIs<CurveParseResult.Failure>(badNumber)
        assertTrue(badNumber.message.contains("第 2 行"))

        val freqTooHigh = CurveCsv.parse("x", "freq_hz,gain_db\n20,0\n25000,1")
        assertIs<CurveParseResult.Failure>(freqTooHigh)
        assertTrue(freqTooHigh.message.contains("频率无效"))

        val badCoherence = CurveCsv.parse(
            "x",
            "freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity\n20,0,0,1.5,,\n200,1,0,0.9,,",
        )
        assertIs<CurveParseResult.Failure>(badCoherence)
        assertTrue(badCoherence.message.contains("coherence"))

        val badPolarity = CurveCsv.parse(
            "x",
            "freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity\n20,0,0,0.9,,3\n200,1,0,0.9,,",
        )
        assertIs<CurveParseResult.Failure>(badPolarity)
        assertTrue(badPolarity.message.contains("polarity"))

        val tooFew = CurveCsv.parse("x", "freq_hz,gain_db\n20,0")
        assertIs<CurveParseResult.Failure>(tooFew)
        assertTrue(tooFew.message.contains("至少需要 2"))

        val duplicate = CurveCsv.parse("x", "freq_hz,gain_db\n100,0\n100,1")
        assertIs<CurveParseResult.Failure>(duplicate)
        assertTrue(duplicate.message.contains("重复"))

        val gainOut = CurveCsv.parse("x", "freq_hz,gain_db\n20,0\n100,121")
        assertIs<CurveParseResult.Failure>(gainOut)
        assertTrue(gainOut.message.contains("120"))
    }

    @Test
    fun interpolatesLogFrequencyWithClampedEdges() {
        val points = listOf(
            CurvePoint(20.0, -2.0),
            CurvePoint(200.0, 2.0),
            CurvePoint(2000.0, 4.0),
        )
        assertEquals(-2.0, CurveCsv.interpolateDb(points, 10.0), 1e-9)
        assertEquals(4.0, CurveCsv.interpolateDb(points, 20_000.0), 1e-9)
        assertEquals(-2.0, CurveCsv.interpolateDb(points, 20.0), 1e-9)
        // 20→200 对数中点 ≈ 63.25Hz，应为 0 dB
        assertEquals(0.0, CurveCsv.interpolateDb(points, 63.2456), 0.01)
        assertEquals(2.0, CurveCsv.interpolateDb(points, 200.0), 1e-9)
    }

    @Test
    fun interpolationSkipsLowConfidencePoints() {
        val points = listOf(
            CurvePoint(20.0, -2.0, coherence = 0.95),
            CurvePoint(200.0, 50.0, coherence = 0.3, lowConfidence = true),
            CurvePoint(2000.0, 4.0, coherence = 0.95),
        )
        // 低可信点不参与：200Hz 在 20→2000 对数中点为 1.0 dB
        assertEquals(1.0, CurveCsv.interpolateDb(points, 200.0), 1e-9)
    }

    @Test
    fun exportProtocolCsvRoundTripsThroughParser() {
        val parsed = CurveCsv.parse(
            "导出.csv",
            """
            ---
            mic_model: "麦"
            serial: "S1"
            cal_date: "2026-06-01"
            cert_id: "C1"
            fs_hz: 48000
            bits: 24
            target_spl_ref: "relative"
            provenance: "lab"
            ---
            freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity
            20,-1.0,-10,0.95,0.1,1
            20000,2.0,10,0.5,0.2,-1
            """.trimIndent(),
            9L,
        )
        assertIs<CurveParseResult.Success>(parsed)
        val exported = CurveCsv.exportProtocolCsv(parsed.profile)
        assertTrue(exported.contains(CurveCsv.HEADER_6COL))
        assertTrue(exported.contains("cal_date: \"2026-06-01\""))
        val reparsed = CurveCsv.parse("导出.csv", exported, 10L)
        assertIs<CurveParseResult.Success>(reparsed)
        assertEquals(parsed.profile.points, reparsed.profile.points)
        assertEquals("2026-06-01", reparsed.profile.metadata?.calDate)
        assertFalse(reparsed.profile.uncalibrated)
    }

    @Test
    fun calibrationStoreSavesSelectsOverwritesAndPersists() {
        val storage = FakeStorage()
        val store = CalibrationStore(storage)
        assertEquals(CalibrationState(), store.load())

        val a = CurveProfile("校准A", listOf(CurvePoint(20.0, -1.0), CurvePoint(1000.0, 0.0)))
        val b = CurveProfile("校准B", listOf(CurvePoint(20.0, 1.0), CurvePoint(2000.0, 2.0)))
        val s1 = store.save(a)
        assertEquals("校准A", s1.selectedName)
        val s2 = store.save(b)
        assertEquals(listOf("校准A", "校准B"), s2.profiles.map { it.name })
        assertEquals("校准B", s2.selectedName)

        val s3 = store.select("校准A")
        assertEquals("校准A", s3.selectedName)
        assertEquals("校准A", store.select("不存在").selectedName)

        // 同名覆盖 + 新实例从存储恢复
        val a2 = CurveProfile("校准A", listOf(CurvePoint(20.0, -2.0), CurvePoint(1000.0, 1.0)))
        store.save(a2)
        val reloaded = CalibrationStore(storage).load()
        assertEquals(2, reloaded.profiles.size)
        assertEquals("校准A", reloaded.selectedName)
        assertEquals(-2.0, reloaded.selected?.points?.first()?.gainDb)
    }
}
