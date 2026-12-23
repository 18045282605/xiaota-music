package com.xiaota.core.tuning

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasurementReportTest {

    private val today = LocalDate.of(2026, 12, 23)

    private val twoColCsv = """
        freq_hz,gain_db
        20,-1.0
        1000,0.0
        20000,2.0
    """.trimIndent()

    private val sixColWithMetaCsv = """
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
        20,-1.0,-15,0.95,0,1
        1000,0.0,0,0.98,0,1
        20000,2.0,15,0.92,0.1,1
    """.trimIndent()

    private fun stateWithCalibration(csv: String = twoColCsv): MeasurementWorkbenchState {
        val imported = MeasureWorkbench.importCalibration(MeasurementWorkbenchState(), "测试麦.csv", csv, 100L)
        assertNull(imported.calibrationError)
        return imported.copy(volumeConfirmed = true)
    }

    private fun build(
        state: MeasurementWorkbenchState,
        timestamp: String = "2026-12-23T10:00:00Z",
    ): MeasurementReportData = MeasureWorkbench.buildReport(
        state = state,
        presets = EnginePresets.all,
        routeLabel = "12CH · 48K · 3DA",
        appVersion = "0.2.8",
        commit = "4f3631d",
        reportId = "MEA-20261223-01",
        timestamp = timestamp,
        today = today,
    )

    @Test
    fun criticalGateFailureVoidsGroupAndNeverCarriesConclusion() {
        val state = stateWithCalibration().copy(
            gateInput = GateInput(noiseFloorDbfs = -50.0),
        )
        val report = build(state)
        assertTrue(report.gates.voided)
        assertFalse(report.gates.criticalPassed)
        assertNull(report.conclusion)
        assertEquals("VOID", report.conclusionStatus)
        assertNotNull(report.conclusionBlockedReason)
        assertTrue(report.conclusionBlockedReason!!.contains("G1"))
        assertFalse(report.verified)
        assertEquals("provisional", report.routing.mappingStatus)
        assertEquals("THREE_DA_12CH", report.routing.route)
        assertEquals("bus10_3da_out", report.routing.deviceAddress)
        assertEquals(48_000, report.routing.sampleRateHz)
        assertEquals(12, report.routing.channels)
        assertEquals("avtr_speaker_layout.json", report.routing.speakerLayoutId)
        assertEquals("R3258H241597", report.vehicle.vin)
        assertEquals("Android 12", report.vehicle.os)
        assertFalse(report.vehicle.root)

        val json = Json.parseToJsonElement(MeasurementReportExporter.toJson(report)).jsonObject
        assertEquals("aurora06.measure-report.v1", json["schema"]!!.jsonPrimitive.content)
        assertEquals("MEA-20261223-01", json["report_id"]!!.jsonPrimitive.content)
        assertEquals("2026-12-23T10:00:00Z", json["timestamp"]!!.jsonPrimitive.content)
        assertFalse(json["verified"]!!.jsonPrimitive.boolean)
        assertEquals("VOID", json["conclusion_status"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, json["conclusion"])
        assertNotNull(json["conclusion_blocked_reason"])
        assertTrue(json["gates"]!!.jsonObject["voided"]!!.jsonPrimitive.boolean)
        assertEquals(
            "provisional",
            json["routing"]!!.jsonObject["mapping_status"]!!.jsonPrimitive.content,
        )
        val gateItems = json["gates"]!!.jsonObject["items"]!!.jsonArray
        assertEquals(7, gateItems.size)
        assertTrue(gateItems.all { it.jsonObject["threshold_unverified"]!!.jsonPrimitive.boolean })
        val g7 = gateItems.first { it.jsonObject["id"]!!.jsonPrimitive.content == "G7" }.jsonObject
        assertEquals("NOT_AVAILABLE", g7["status"]!!.jsonPrimitive.content)
        assertEquals("NOT_AVAILABLE/provisional", g7["status_label"]!!.jsonPrimitive.content)
        assertEquals(
            "uncalibrated/provisional",
            json["calibration"]!!.jsonObject["status"]!!.jsonPrimitive.content,
        )
        assertTrue(json["calibration"]!!.jsonObject["provisional"]!!.jsonPrimitive.boolean)

        val md = MeasurementReportExporter.toMarkdown(report)
        assertTrue(md.contains("# AURORA-06 测量工作台报告"))
        assertTrue(md.contains("未给出结论"))
        assertTrue(md.contains("12CH · 48K · 3DA"))
        assertTrue(md.contains("mapping_status：**provisional**"))
        assertTrue(md.contains("verified=false"))
        assertTrue(md.contains("待验"))
        assertTrue(md.contains("| G7 原厂态确认 |"))
        assertTrue(md.contains("NOT_AVAILABLE/provisional"))

        val csv = MeasurementReportExporter.toCurveCsv(report)
        assertTrue(csv.startsWith("frequency_hz,a_db,b_db,diff_b_minus_a_db,calibration_gain_db"))
        assertEquals(65, csv.trim().lines().size) // header + 64 grid points
    }

    @Test
    fun passedCriticalGatesStillProvisionalAndNeverVerifiedOrGo() {
        val state = stateWithCalibration(sixColWithMetaCsv).copy(
            signalKind = TestSignalKind.PINK_NOISE,
            signalChannels = TestSignalChannels.DUAL,
            gateInput = GateInput(
                noiseFloorDbfs = -60.0,
                pinkRmsDbfs = -24.0,
                peakDbfs = -3.0,
                g5DeviationDb = 0.4,
                g6RepeatabilityDb = 0.8,
                factoryConfirmed = true,
            ),
        )
        val report = build(state, "2026-12-23T10:05:00Z")
        assertTrue(report.gates.criticalPassed)
        assertFalse(report.gates.voided)
        assertNotNull(report.conclusion)
        assertEquals(MeasurementGate.PROVISIONAL_CONCLUSION, report.conclusion)
        assertEquals("PROVISIONAL", report.conclusionStatus)
        assertNull(report.conclusionBlockedReason)
        assertFalse(report.verified)
        assertTrue(report.conclusion!!.contains("provisional"))
        assertFalse(report.conclusion!!.contains("GO"))
        assertEquals("calibrated", report.calibration!!.status)
        assertTrue(report.calibration!!.provisional)
        assertEquals("粉噪", report.conditions.signal)
        assertEquals("双通道", report.conditions.channels)
        assertEquals(48_000, report.conditions.sampleRateHz)
        assertEquals(24, report.conditions.bitsPerSample)
        assertEquals(5_000, report.conditions.durationMs)
        assertEquals(-24.0, report.conditions.levelDbfs, 1e-9)
        assertEquals("RMS", report.conditions.levelMode)
        assertEquals(50, report.conditions.fadeInMs)
        assertEquals(100, report.conditions.fadeOutMs)
        assertTrue(report.conditions.volumeConfirmed)
        assertNotNull(report.ab)
        assertTrue(report.ab!!.provisional)
        assertEquals(4, report.presetRows.size)
        assertEquals(3, report.calibrationPoints.size)

        val json = Json.parseToJsonElement(MeasurementReportExporter.toJson(report)).jsonObject
        assertFalse(json["verified"]!!.jsonPrimitive.boolean)
        assertEquals("PROVISIONAL", json["conclusion_status"]!!.jsonPrimitive.content)
        assertTrue(json["conclusion"]!!.jsonPrimitive.content.contains("provisional"))
        assertEquals("calibrated", json["calibration"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        assertEquals(
            "2026-03-01",
            json["calibration"]!!.jsonObject["cal_date"]!!.jsonPrimitive.content,
        )
        assertEquals(3, json["calibration"]!!.jsonObject["points"]!!.jsonArray.size)
        val g4 = json["gates"]!!.jsonObject["items"]!!.jsonArray
            .first { it.jsonObject["id"]!!.jsonPrimitive.content == "G4" }.jsonObject
        assertEquals("PASS", g4["status"]!!.jsonPrimitive.content)
        assertTrue(g4["provisional"]!!.jsonPrimitive.boolean)
        val g5 = json["gates"]!!.jsonObject["items"]!!.jsonArray
            .first { it.jsonObject["id"]!!.jsonPrimitive.content == "G5" }.jsonObject
        assertEquals("PASS", g5["status"]!!.jsonPrimitive.content)
        assertTrue(g5["provisional"]!!.jsonPrimitive.boolean)
        assertNotNull(json["ab"]!!.jsonObject["diff_db"])
        assertEquals(4, json["preset_compare"]!!.jsonArray.size)
        assertEquals("PROVISIONAL", json["gates"]!!.jsonObject["status"]!!.jsonPrimitive.content)

        val md = MeasurementReportExporter.toMarkdown(report)
        assertTrue(md.contains("provisional"))
        assertTrue(md.contains("| Preamp |"))
        assertTrue(md.contains("| 频率 Hz | A dB | B dB | 差值(B-A) dB |"))
        assertTrue(md.contains("粉噪"))
        assertTrue(md.contains("双通道"))
        assertFalse(md.contains("未给出结论"))
        assertTrue(md.contains("verified=false"))
    }

    @Test
    fun measurementCurvesCanDriveAbCompareAndReport() {
        val beforeCsv = "freq_hz,gain_db\n20,-2\n20000,1"
        val afterCsv = "freq_hz,gain_db\n20,0\n20000,3"
        var state = stateWithCalibration()
        state = MeasureWorkbench.importCurve(state, CurveSlot.BEFORE, "前测.csv", beforeCsv, 1L)
        state = MeasureWorkbench.importCurve(state, CurveSlot.AFTER, "后测.csv", afterCsv, 2L)
        assertEquals(AbMode.MEASUREMENT, state.abMode)
        assertNull(state.curveError)
        val cmp = MeasureWorkbench.abComparison(state, EnginePresets.all)
        assertNotNull(cmp)
        assertEquals("前测量 · 前测.csv", cmp.labelA)
        assertEquals("后测量 · 后测.csv", cmp.labelB)
        assertEquals(2.0, cmp.maxAbsDiffDb, 0.01)
        val report = build(state, "2026-12-23T10:10:00Z")
        assertEquals("measurement", report.ab!!.mode)
        assertTrue(report.notes.any { it.contains("非实时采集") })
    }

    @Test
    fun badCalibrationCsvLeavesStateIntactWithError() {
        val state = MeasureWorkbench.importCalibration(MeasurementWorkbenchState(), "坏.csv", "freq,gain\n1,2", 1L)
        assertTrue(state.calibrations.isEmpty())
        assertNull(state.selectedCalibration)
        assertNotNull(state.calibrationError)
        assertTrue(state.calibrationError!!.contains("表头"))
    }

    @Test
    fun packagerWritesWavCsvReportManifestAndSha256WithVerifiedFalse() {
        val outRoot = Files.createTempDirectory("aurora-measure-pack").toFile()
        try {
            var state = stateWithCalibration(sixColWithMetaCsv).copy(
                gateInput = GateInput(
                    noiseFloorDbfs = -60.0,
                    pinkRmsDbfs = -24.0,
                    peakDbfs = -3.0,
                    g5DeviationDb = 0.5,
                    g6RepeatabilityDb = 1.0,
                    factoryConfirmed = true,
                ),
            )
            // 盲听记录也写入报告
            var blind = BlindListening.start("L1", "晴天", rounds = 1, random = kotlin.random.Random(3))
            blind = BlindListening.submit(blind, 4, 4, 4, 4, 4)
            blind = BlindListening.next(blind)
            blind = BlindListening.submit(blind, 5, 5, 5, 5, 5)
            state = state.copy(blind = blind)

            val now = Instant.parse("2026-12-23T10:20:00Z")
            val result = MeasurementReportPackager.export(
                outRoot = outRoot,
                state = state,
                presets = EnginePresets.all,
                routeLabel = "12CH · 48K · 3DA",
                appVersion = "0.2.8",
                commit = "4f3631d",
                now = now,
                today = today,
            )
            assertEquals("MEA-20261223-01", result.reportId)
            assertFalse(result.verified)
            assertEquals("PROVISIONAL", result.conclusionStatus)
            assertTrue(File(result.reportJsonPath).exists())
            assertTrue(File(result.reportMdPath).exists())
            assertTrue(File(result.manifestPath).exists())
            assertTrue(File(result.signalWavPath).exists())
            assertTrue(File(result.curveCsvPath!!).exists())
            val sigWav = File(result.signalWavPath)
            assertEquals("sig_ess_1ch_48k24.wav", sigWav.name)
            assertEquals(44L + 480_000L * 3, sigWav.length())
            assertTrue(File(result.directory, "curves.csv").exists())
            assertTrue(File(result.directory).listFiles()!!.any { it.name.startsWith("calibration_测试麦") })
            assertTrue(File(result.directory, "ab_curve.csv").exists())

            // manifest 列出全部产物且 path/bytes/sha256 与真实文件一致
            val manifestBytes = File(result.manifestPath).readBytes()
            assertEquals(manifestBytes.size.toLong(), result.manifestBytes)
            assertEquals(MeasurementReportPackager.sha256Hex(manifestBytes), result.manifestSha256)
            val manifest = Json.parseToJsonElement(manifestBytes.toString(Charsets.UTF_8)).jsonObject
            assertEquals("aurora06.measure-manifest.v1", manifest["schema"]!!.jsonPrimitive.content)
            assertEquals("MEA-20261223-01", manifest["report_id"]!!.jsonPrimitive.content)
            assertFalse(manifest["verified"]!!.jsonPrimitive.boolean)
            assertEquals("PROVISIONAL", manifest["conclusion_status"]!!.jsonPrimitive.content)
            val artifacts = manifest["artifacts"]!!.jsonArray
            assertTrue(artifacts.size >= 6)
            artifacts.forEach { el ->
                val obj = el.jsonObject
                val file = File(obj["path"]!!.jsonPrimitive.content)
                assertTrue(file.exists(), "manifest 产物不存在：${file.absolutePath}")
                assertEquals(file.length(), obj["bytes"]!!.jsonPrimitive.content.toLong())
                assertEquals(
                    MeasurementReportPackager.sha256Hex(file.readBytes()),
                    obj["sha256"]!!.jsonPrimitive.content,
                )
                assertTrue(obj["raw_log_or_screenshot"]!!.jsonPrimitive.content.isNotBlank())
            }
            val roles = artifacts.map { it.jsonObject["role"]!!.jsonPrimitive.content }
            assertTrue(roles.containsAll(listOf("signal_wav", "calibration_csv", "ab_curve_csv", "report_json", "report_markdown", "curves_csv")))

            // 报告 JSON 强制 verified=false，结论 provisional，路由/门禁口径一致
            val reportJson = Json.parseToJsonElement(File(result.reportJsonPath).readText()).jsonObject
            assertFalse(reportJson["verified"]!!.jsonPrimitive.boolean)
            assertEquals("PROVISIONAL", reportJson["conclusion_status"]!!.jsonPrimitive.content)
            assertEquals(
                "provisional",
                reportJson["routing"]!!.jsonObject["mapping_status"]!!.jsonPrimitive.content,
            )
            assertNotNull(reportJson["blind_listening"])
            assertEquals(
                2,
                reportJson["blind_listening"]!!.jsonObject["scores"]!!.jsonArray.size,
            )
            assertFalse(
                reportJson["blind_listening"]!!.jsonObject["significance_claimed"]!!.jsonPrimitive.boolean,
            )

            // 同一天第二次导出序号递增
            val second = MeasurementReportPackager.export(
                outRoot = outRoot,
                state = state,
                presets = EnginePresets.all,
                routeLabel = "12CH · 48K · 3DA",
                appVersion = "0.2.8",
                commit = "4f3631d",
                now = now,
                today = today,
            )
            assertEquals("MEA-20261223-02", second.reportId)
        } finally {
            outRoot.deleteRecursively()
        }
    }

    @Test
    fun packagerVoidedGroupHasNullConclusionAndVerifiedFalse() {
        val outRoot = Files.createTempDirectory("aurora-measure-void").toFile()
        try {
            val state = stateWithCalibration().copy(gateInput = GateInput(noiseFloorDbfs = -40.0))
            val result = MeasurementReportPackager.export(
                outRoot = outRoot,
                state = state,
                presets = EnginePresets.all,
                routeLabel = "STEREO FALLBACK",
                appVersion = "0.2.8",
                commit = "4f3631d",
                now = Instant.parse("2026-12-23T11:00:00Z"),
                today = today,
            )
            assertEquals("VOID", result.conclusionStatus)
            assertFalse(result.verified)
            val reportJson = Json.parseToJsonElement(File(result.reportJsonPath).readText()).jsonObject
            assertEquals(JsonNull, reportJson["conclusion"])
            assertEquals(
                "STEREO_2CH",
                reportJson["routing"]!!.jsonObject["route"]!!.jsonPrimitive.content,
            )
            assertNotNull(reportJson["conclusion_blocked_reason"])
        } finally {
            outRoot.deleteRecursively()
        }
    }
}
