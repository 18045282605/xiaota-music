package com.xiaota.core.tuning

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class ReportFormat(val label: String, val extension: String, val mime: String) {
    JSON("JSON", "json", "application/json"),
    MARKDOWN("Markdown", "md", "text/markdown"),
    CSV("曲线 CSV", "csv", "text/csv"),
}

data class VehicleInfo(
    val vin: String = "R3258H241597",
    val os: String = "Android 12",
    val root: Boolean = false,
)

/** 协议 §5.2 路由块：12ch→25 映射未闭环前恒为 provisional。 */
data class RoutingBlock(
    val route: String = "THREE_DA_12CH",
    val routeLabel: String = "12CH · 48K · 3DA",
    val deviceAddress: String = "bus10_3da_out",
    val sampleRateHz: Int = 48_000,
    val channels: Int = 12,
    val mappingStatus: String = "provisional",
    val mappingNote: String = "12ch→25 喇叭映射未验收（probe18 待做），延时全 0，禁止相位/延时调音",
    val speakerLayoutId: String = "avtr_speaker_layout.json",
)

data class SignalConditionSummary(
    val signal: String,
    val channels: String,
    val sampleRateHz: Int,
    val bitsPerSample: Int,
    val durationMs: Int,
    val levelDbfs: Double,
    val levelMode: String,
    val fadeInMs: Int,
    val fadeOutMs: Int,
    val volumeConfirmed: Boolean,
    val thresholdNote: String = "v1 建议值，待验",
)

data class CalibrationReport(
    val name: String,
    val format: String,
    val micModel: String?,
    val serial: String?,
    val calDate: String?,
    val certId: String?,
    val provenance: String?,
    /** "calibrated" 或 "uncalibrated/provisional"。 */
    val status: String,
    val provisional: Boolean,
    val pointCount: Int,
    val lowConfidenceCount: Int,
    val droppedAnomalies: Int,
)

data class EvidenceItem(
    val role: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
    val rawLogOrScreenshot: String,
)

data class CurveReport(
    val name: String,
    val role: String,
    val channel: String,
    val position: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
    val lowConfidenceCount: Int = 0,
)

data class ReportAbSummary(
    val mode: String,
    val labelA: String,
    val labelB: String,
    val frequenciesHz: List<Double>,
    val aDb: List<Double>,
    val bDb: List<Double>,
    val diffDb: List<Double>,
    val maxAbsDiffDb: Double,
    val meanAbsDiffDb: Double,
    val provisional: Boolean = true,
    val note: String = "G7/LUFS 未就绪：仅曲线/差值，不作显著性/偏好结论（provisional）",
)

data class BlindReport(
    val summary: BlindSummary,
    val scores: List<BlindScoreRecord>,
)

data class TrueValueSummary(
    val noiseFloorDbfs: Double,
    val snrDb: Double,
    val peakDbfs: Double,
    val g5DeviationDb: Double?,
    val g6RepeatabilityDb: Double?,
    val calibrationStatus: String,
)

data class MeasurementReportData(
    val reportId: String,
    val timestamp: String,
    val appVersion: String,
    val commit: String,
    val vehicle: VehicleInfo,
    val routing: RoutingBlock,
    val conditions: SignalConditionSummary,
    val calibration: CalibrationReport?,
    val calibrationPoints: List<CurvePoint> = emptyList(),
    val gates: MeasurementGateResult,
    val ab: ReportAbSummary?,
    val presetAName: String?,
    val presetBName: String?,
    val presetRows: List<PresetDiffRow>,
    val curves: List<CurveReport>,
    val evidence: List<EvidenceItem>,
    val blind: BlindReport?,
    val conclusion: String?,
    val conclusionStatus: String,
    val conclusionBlockedReason: String?,
    /** 缺真实声卡/真机采集证据：恒为 false。 */
    val verified: Boolean = false,
    val noiseFloorDbfs: Double,
    val trueValue: TrueValueSummary,
    val notes: List<String>,
)

object MeasurementReportExporter {
    const val SCHEMA = "aurora06.measure-report.v1"

    fun toJson(report: MeasurementReportData): String = buildJsonObject {
        put("schema", SCHEMA)
        put("report_id", report.reportId)
        put("timestamp", report.timestamp)
        putJsonObject("app") {
            put("version", report.appVersion)
            put("commit", report.commit)
        }
        putJsonObject("vehicle") {
            put("vin", report.vehicle.vin)
            put("os", report.vehicle.os)
            put("root", report.vehicle.root)
        }
        putJsonObject("routing") {
            put("route", report.routing.route)
            put("route_label", report.routing.routeLabel)
            put("device_address", report.routing.deviceAddress)
            put("sample_rate_hz", report.routing.sampleRateHz)
            put("channels", report.routing.channels)
            put("mapping_status", report.routing.mappingStatus)
            put("mapping_note", report.routing.mappingNote)
            put("speaker_layout_id", report.routing.speakerLayoutId)
        }
        putJsonObject("conditions") {
            put("signal", report.conditions.signal)
            put("channels", report.conditions.channels)
            put("sample_rate_hz", report.conditions.sampleRateHz)
            put("bits_per_sample", report.conditions.bitsPerSample)
            put("duration_ms", report.conditions.durationMs)
            put("level_dbfs", report.conditions.levelDbfs)
            put("level_mode", report.conditions.levelMode)
            put("fade_in_ms", report.conditions.fadeInMs)
            put("fade_out_ms", report.conditions.fadeOutMs)
            put("volume_confirmed", report.conditions.volumeConfirmed)
            put("threshold_note", report.conditions.thresholdNote)
        }
        if (report.calibration == null) {
            put("calibration", JsonNull)
        } else {
            putJsonObject("calibration") {
                put("name", report.calibration.name)
                put("format", report.calibration.format)
                put("mic_model", report.calibration.micModel)
                put("serial", report.calibration.serial)
                put("cal_date", report.calibration.calDate)
                put("cert_id", report.calibration.certId)
                put("provenance", report.calibration.provenance)
                put("status", report.calibration.status)
                put("provisional", report.calibration.provisional)
                put("point_count", report.calibration.pointCount)
                put("low_confidence_count", report.calibration.lowConfidenceCount)
                put("dropped_anomalies", report.calibration.droppedAnomalies)
                put("points", buildJsonArray {
                    report.calibrationPoints.forEach { p ->
                        addJsonObject {
                            put("frequency_hz", p.frequencyHz)
                            put("gain_db", p.gainDb)
                            put("coherence", p.coherence)
                            put("low_confidence", p.lowConfidence)
                        }
                    }
                })
            }
        }
        putJsonObject("gates") {
            put("critical_passed", report.gates.criticalPassed)
            put("voided", report.gates.voided)
            put("status", report.gates.conclusionStatus)
            put("summary", report.gates.summary)
            put("threshold_note", "v1 建议阈值均待验")
            put("items", buildJsonArray {
                report.gates.checks.forEach { c ->
                    addJsonObject {
                        put("id", c.id)
                        put("label", c.label)
                        put("status", c.status.name)
                        put("status_label", c.statusLabel)
                        put("critical", c.critical)
                        put("passed", c.passed)
                        put("provisional", c.provisional)
                        put("detail", c.detail)
                        put("threshold", c.threshold)
                        put("threshold_unverified", c.thresholdUnverified)
                    }
                }
            })
        }
        put("noise_floor", report.noiseFloorDbfs)
        putJsonObject("true_value") {
            put("noise_floor_dbfs", report.trueValue.noiseFloorDbfs)
            put("snr_db", report.trueValue.snrDb)
            put("peak_dbfs", report.trueValue.peakDbfs)
            put("g5_deviation_db", report.trueValue.g5DeviationDb)
            put("g6_repeatability_db", report.trueValue.g6RepeatabilityDb)
            put("calibration_status", report.trueValue.calibrationStatus)
        }
        if (report.ab == null) {
            put("ab", JsonNull)
        } else {
            putJsonObject("ab") {
                put("mode", report.ab.mode)
                put("label_a", report.ab.labelA)
                put("label_b", report.ab.labelB)
                put("provisional", report.ab.provisional)
                put("note", report.ab.note)
                put("frequencies_hz", buildJsonArray { report.ab.frequenciesHz.forEach { add(JsonPrimitive(it)) } })
                put("a_db", buildJsonArray { report.ab.aDb.forEach { add(JsonPrimitive(it)) } })
                put("b_db", buildJsonArray { report.ab.bDb.forEach { add(JsonPrimitive(it)) } })
                put("diff_db", buildJsonArray { report.ab.diffDb.forEach { add(JsonPrimitive(it)) } })
                put("max_abs_diff_db", report.ab.maxAbsDiffDb)
                put("mean_abs_diff_db", report.ab.meanAbsDiffDb)
            }
        }
        putJsonArray("curves") {
            report.curves.forEach { c ->
                addJsonObject {
                    put("name", c.name)
                    put("role", c.role)
                    put("channel", c.channel)
                    put("position", c.position)
                    put("path", c.path)
                    put("bytes", c.bytes)
                    put("sha256", c.sha256)
                    put("low_confidence_count", c.lowConfidenceCount)
                }
            }
        }
        putJsonArray("preset_compare") {
            report.presetRows.forEach { r ->
                addJsonObject {
                    put("field", r.field)
                    put("a", r.a)
                    put("b", r.b)
                    put("diff", r.diff)
                    put("changed", r.changed)
                }
            }
        }
        put("preset_a", report.presetAName)
        put("preset_b", report.presetBName)
        if (report.blind == null) {
            put("blind_listening", JsonNull)
        } else {
            putJsonObject("blind_listening") {
                put("total_scores", report.blind.summary.totalScores)
                put("a_count", report.blind.summary.aCount)
                put("b_count", report.blind.summary.bCount)
                put("mean_overall_a", report.blind.summary.meanOverallA)
                put("mean_overall_b", report.blind.summary.meanOverallB)
                put("mean_overall_diff", report.blind.summary.meanOverallDiff)
                put("provisional", report.blind.summary.provisional)
                put("significance_tested", report.blind.summary.significanceTested)
                put("significance_claimed", report.blind.summary.significanceClaimed)
                put("note", report.blind.summary.note)
                put("scores", buildJsonArray {
                    report.blind.scores.forEach { s ->
                        addJsonObject {
                            put("listener", s.listener)
                            put("track", s.track)
                            put("round", s.round)
                            put("sample_index_in_round", s.sampleIndexInRound)
                            put("slot", s.slot)
                            put("clarity", s.clarity)
                            put("bass", s.bass)
                            put("imaging", s.imaging)
                            put("balance", s.balance)
                            put("overall", s.overall)
                        }
                    }
                })
            }
        }
        putJsonArray("evidence") {
            report.evidence.forEach { e ->
                addJsonObject {
                    put("role", e.role)
                    put("path", e.path)
                    put("bytes", e.bytes)
                    put("sha256", e.sha256)
                    put("raw_log_or_screenshot", e.rawLogOrScreenshot)
                }
            }
        }
        put("verified", report.verified)
        put("conclusion_status", report.conclusionStatus)
        if (report.conclusion == null) {
            put("conclusion", JsonNull)
        } else {
            put("conclusion", report.conclusion)
        }
        if (report.conclusionBlockedReason == null) {
            put("conclusion_blocked_reason", JsonNull)
        } else {
            put("conclusion_blocked_reason", report.conclusionBlockedReason)
        }
        put("notes", buildJsonArray { report.notes.forEach { add(JsonPrimitive(it)) } })
    }.toString()

    fun toMarkdown(report: MeasurementReportData): String = buildString {
        appendLine("# AURORA-06 测量工作台报告")
        appendLine()
        appendLine("- report_id：`${report.reportId}`")
        appendLine("- 时间戳：${report.timestamp}")
        appendLine("- 应用版本：${report.appVersion} · commit `${report.commit}`")
        appendLine("- 车辆：VIN ${report.vehicle.vin} · ${report.vehicle.os} · root=${report.vehicle.root}")
        appendLine("- 验证状态：verified=${report.verified} · 结论状态：${report.conclusionStatus}")
        appendLine("- 口径：所有 v1 建议阈值均为**待验**；缺真实声卡/真机采集证据，结论仅 provisional，不作验收结论。")
        appendLine()
        appendLine("## 路由（provisional）")
        appendLine("- route：${report.routing.route}（${report.routing.routeLabel}）")
        appendLine("- device_address：${report.routing.deviceAddress} · ${report.routing.sampleRateHz} Hz · ${report.routing.channels} ch")
        appendLine("- mapping_status：**${report.routing.mappingStatus}** · ${report.routing.mappingNote}")
        appendLine("- speaker_layout_id：${report.routing.speakerLayoutId}")
        appendLine()
        appendLine("## 测试信号条件")
        appendLine("- 信号：${report.conditions.signal} · ${report.conditions.channels} · ${report.conditions.sampleRateHz} Hz / ${report.conditions.bitsPerSample} bit · ${report.conditions.durationMs} ms")
        appendLine("- 电平：${report.conditions.levelMode} ${report.conditions.levelDbfs} dBFS（${report.conditions.thresholdNote}）· 淡入 ${report.conditions.fadeInMs} ms / 淡出 ${report.conditions.fadeOutMs} ms")
        appendLine("- 音量校准确认：${if (report.conditions.volumeConfirmed) "已确认（≤30%）" else "未确认"}")
        appendLine()
        appendLine("## 校准")
        if (report.calibration == null) {
            appendLine("- 未选择校准 CSV")
        } else {
            appendLine("- 名称：${report.calibration.name} · 格式：${report.calibration.format} · 状态：**${report.calibration.status}**（provisional=${report.calibration.provisional}）")
            appendLine("- 麦型号：${report.calibration.micModel ?: "-"} · 序列号：${report.calibration.serial ?: "-"} · 证书日期：${report.calibration.calDate ?: "-"} · 证书编号：${report.calibration.certId ?: "-"}")
            appendLine("- 频点：${report.calibration.pointCount} · 低可信点（coherence<0.6）：${report.calibration.lowConfidenceCount} · 异常剔除：${report.calibration.droppedAnomalies}")
        }
        appendLine()
        appendLine("## 测量门禁（G1–G7）")
        appendLine()
        appendLine("| 门禁 | 级别 | 状态 | 实测/说明 | 阈值（待验） |")
        appendLine("|---|---|---|---|---|")
        report.gates.checks.forEach { c ->
            appendLine("| ${c.label} | ${if (c.critical) "关键" else "警告/记录"} | ${c.statusLabel} | ${c.detail} | ${c.threshold ?: "-"} |")
        }
        appendLine()
        appendLine("- 门禁结论：${report.gates.summary}")
        appendLine()
        appendLine("## A/B 曲线对比（provisional）")
        if (report.ab == null) {
            appendLine("- 未选择 A/B 数据")
        } else {
            appendLine("- 模式：${report.ab.mode} · A：${report.ab.labelA} · B：${report.ab.labelB}")
            appendLine("- 最大绝对差值：${"%.2f".format(report.ab.maxAbsDiffDb)} dB · 平均绝对差值：${"%.2f".format(report.ab.meanAbsDiffDb)} dB")
            appendLine("- 说明：${report.ab.note}")
            appendLine()
            appendLine("| 频率 Hz | A dB | B dB | 差值(B-A) dB |")
            appendLine("|---:|---:|---:|---:|")
            report.ab.frequenciesHz.forEachIndexed { i, f ->
                appendLine("| ${"%.1f".format(f)} | ${"%.2f".format(report.ab.aDb[i])} | ${"%.2f".format(report.ab.bDb[i])} | ${"%.2f".format(report.ab.diffDb[i])} |")
            }
        }
        appendLine()
        appendLine("## 盲听流程记录（provisional）")
        if (report.blind == null) {
            appendLine("- 未记录盲听评分")
        } else {
            val s = report.blind.summary
            appendLine("- 样本评分 ${s.totalScores} 条（A=${s.aCount} / B=${s.bCount}）；Overall 均值 A=${s.meanOverallA?.let { "%.2f".format(it) } ?: "-"} / B=${s.meanOverallB?.let { "%.2f".format(it) } ?: "-"} / 差=${s.meanOverallDiff?.let { "%+.2f".format(it) } ?: "-"}")
            appendLine("- provisional=${s.provisional} · significance_tested=${s.significanceTested} · significance_claimed=${s.significanceClaimed}")
            appendLine("- 说明：${s.note}")
            appendLine()
            appendLine("| 听者 | 曲目 | 轮 | 样本 | 揭晓 | 清晰 | 低频 | 声场 | 均衡 | 喜好 |")
            appendLine("|---|---|---:|---:|---|---:|---:|---:|---:|---:|")
            report.blind.scores.forEach { r ->
                appendLine("| ${r.listener} | ${r.track} | ${r.round} | ${r.sampleIndexInRound + 1} | ${r.slot} | ${r.clarity} | ${r.bass} | ${r.imaging} | ${r.balance} | ${r.overall} |")
            }
        }
        appendLine()
        appendLine("## 预设对比表")
        appendLine()
        appendLine("- 预设 A：${report.presetAName ?: "-"} · 预设 B：${report.presetBName ?: "-"}")
        appendLine()
        appendLine("| 参数类别 | 预设 A | 预设 B | 差异 | 是否不同 |")
        appendLine("|---|---|---|---|---|")
        report.presetRows.forEach { r ->
            appendLine("| ${r.field} | ${r.a} | ${r.b} | ${r.diff} | ${if (r.changed) "是" else "否"} |")
        }
        appendLine()
        appendLine("## 曲线与证据")
        if (report.curves.isEmpty() && report.evidence.isEmpty()) {
            appendLine("- 无导出产物")
        }
        report.curves.forEach { c ->
            appendLine("- 曲线 ${c.role}（${c.name}，${c.channel}，${c.position}）：`${c.path}` · ${c.bytes} B · sha256 `${c.sha256}` · 低可信 ${c.lowConfidenceCount}")
        }
        report.evidence.forEach { e ->
            appendLine("- 证据 ${e.role}：`${e.path}` · ${e.bytes} B · sha256 `${e.sha256}` · 原始日志/截图：${e.rawLogOrScreenshot}")
        }
        appendLine()
        appendLine("## 结论")
        if (report.conclusion != null) {
            appendLine("- ${report.conclusion}")
        } else {
            appendLine("- **未给出结论**：${report.conclusionBlockedReason ?: "G1/G2/G3 门禁未通过，本组作废"}")
        }
        appendLine("- verified=${report.verified}（缺真实声卡/真机采集证据；AC-02/07/08/09 留真机）")
        if (report.notes.isNotEmpty()) {
            appendLine()
            appendLine("## 备注")
            report.notes.forEach { appendLine("- $it") }
        }
    }

    /** 机读曲线 CSV：每行一个频点，含 A/B/差值/校准增益。 */
    fun toCurveCsv(report: MeasurementReportData): String = buildString {
        appendLine("frequency_hz,a_db,b_db,diff_b_minus_a_db,calibration_gain_db")
        val ab = report.ab ?: return@buildString
        ab.frequenciesHz.forEachIndexed { i, f ->
            val calGain = if (report.calibrationPoints.isNotEmpty()) {
                "%.3f".format(CurveCsv.interpolateDb(report.calibrationPoints, f))
            } else {
                ""
            }
            appendLine(
                listOf(
                    "%.2f".format(f),
                    "%.3f".format(ab.aDb[i]),
                    "%.3f".format(ab.bDb[i]),
                    "%.3f".format(ab.diffDb[i]),
                    calGain,
                ).joinToString(",")
            )
        }
    }
}

data class ReportExportResult(
    val reportId: String,
    val directory: String,
    val reportJsonPath: String,
    val reportMdPath: String,
    val manifestPath: String,
    val signalWavPath: String,
    val curveCsvPath: String?,
    val artifacts: List<EvidenceItem>,
    val verified: Boolean,
    val conclusionStatus: String,
    val manifestBytes: Long,
    val manifestSha256: String,
)

/** 报告打包：生成 WAV/CSV/报告 JSON+Markdown+manifest 并自动算 sha256；缺真实证据强制 verified=false。 */
object MeasurementReportPackager {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun export(
        outRoot: File,
        state: MeasurementWorkbenchState,
        presets: List<com.xiaota.engine.api.TuningPreset>,
        routeLabel: String,
        appVersion: String,
        commit: String,
        now: Instant = Instant.now(),
        today: LocalDate = LocalDate.now(),
    ): ReportExportResult {
        outRoot.mkdirs()
        val dateStr = now.atZone(ZoneOffset.UTC).toLocalDate().format(dateFmt)
        val prefix = "MEA-$dateStr-"
        val seq = (outRoot.listFiles { f -> f.isDirectory && f.name.startsWith(prefix) } ?: emptyArray())
            .mapNotNull { it.name.removePrefix(prefix).toIntOrNull() }
            .maxOrNull()
            ?.plus(1) ?: 1
        val reportId = "%s%02d".format(prefix, seq)
        val dir = File(outRoot, reportId).apply { mkdirs() }
        val artifacts = ArrayList<EvidenceItem>()
        val curves = ArrayList<CurveReport>()

        // 1) 测试信号 WAV（48k/24bit PCM）
        val spec = state.signalSpec
        val wavBytes = TestSignalGenerator.wav24(spec)
        val chTag = if (spec.channels == TestSignalChannels.DUAL) "2ch" else "1ch"
        val wavFile = File(dir, "sig_${spec.kind.shortCode}_${chTag}_48k24.wav")
        wavFile.writeBytes(wavBytes)
        val wavSha = sha256Hex(wavBytes)
        artifacts += EvidenceItem(
            role = "signal_wav",
            path = wavFile.absolutePath,
            bytes = wavBytes.size.toLong(),
            sha256 = wavSha,
            rawLogOrScreenshot = "N/A（合成信号，无真机采集日志）",
        )

        // 2) 校准曲线 CSV（若已选）
        val calibration = state.selectedCalibrationProfile
        if (calibration != null) {
            val csv = CurveCsv.exportProtocolCsv(calibration)
            val bytes = csv.toByteArray(Charsets.UTF_8)
            val file = File(dir, "calibration_${safeName(calibration.name)}.csv")
            file.writeBytes(bytes)
            val sha = sha256Hex(bytes)
            artifacts += EvidenceItem(
                role = "calibration_csv",
                path = file.absolutePath,
                bytes = bytes.size.toLong(),
                sha256 = sha,
                rawLogOrScreenshot = "N/A（导出校准曲线，无真机采集日志）",
            )
            curves += CurveReport(
                name = calibration.name,
                role = "calibration",
                channel = "mic",
                position = "headrest/manual",
                path = file.absolutePath,
                bytes = bytes.size.toLong(),
                sha256 = sha,
                lowConfidenceCount = calibration.lowConfidenceCount,
            )
        }

        // 3) A/B 曲线 CSV（若有）
        val abCmp = MeasureWorkbench.abComparison(state, presets)
        var abCsvPath: String? = null
        if (abCmp != null) {
            val csv = buildString {
                appendLine("frequency_hz,a_db,b_db,diff_b_minus_a_db")
                abCmp.frequenciesHz.forEachIndexed { i, f ->
                    appendLine(
                        listOf(
                            "%.2f".format(f),
                            "%.3f".format(abCmp.aDb[i]),
                            "%.3f".format(abCmp.bDb[i]),
                            "%.3f".format(abCmp.diffDb[i]),
                        ).joinToString(",")
                    )
                }
            }
            val bytes = csv.toByteArray(Charsets.UTF_8)
            val file = File(dir, "ab_curve.csv")
            file.writeBytes(bytes)
            val sha = sha256Hex(bytes)
            abCsvPath = file.absolutePath
            artifacts += EvidenceItem(
                role = "ab_curve_csv",
                path = file.absolutePath,
                bytes = bytes.size.toLong(),
                sha256 = sha,
                rawLogOrScreenshot = "N/A（导出对比曲线，无真机采集日志）",
            )
            curves += CurveReport(
                name = "${abCmp.labelA} vs ${abCmp.labelB}",
                role = "ab_compare",
                channel = "FL",
                position = "headrest/manual",
                path = file.absolutePath,
                bytes = bytes.size.toLong(),
                sha256 = sha,
            )
        }

        // 4) 报告 JSON / Markdown / 曲线 CSV
        val report = MeasureWorkbench.buildReport(
            state = state,
            presets = presets,
            routeLabel = routeLabel,
            appVersion = appVersion,
            commit = commit,
            reportId = reportId,
            timestamp = now.toString(),
            today = today,
            evidence = artifacts.toList(),
            curves = curves.toList(),
        )
        val jsonText = MeasurementReportExporter.toJson(report)
        val mdText = MeasurementReportExporter.toMarkdown(report)
        val curveCsvText = MeasurementReportExporter.toCurveCsv(report)
        val jsonFile = File(dir, "report.json").apply { writeText(jsonText) }
        val mdFile = File(dir, "report.md").apply { writeText(mdText) }
        val curveCsvFile = File(dir, "curves.csv").apply { writeText(curveCsvText) }

        val reportArtifacts = listOf(
            EvidenceItem("report_json", jsonFile.absolutePath, jsonFile.length(), sha256Hex(jsonFile.readBytes()), "N/A（结构化报告）"),
            EvidenceItem("report_markdown", mdFile.absolutePath, mdFile.length(), sha256Hex(mdFile.readBytes()), "N/A（人读报告）"),
            EvidenceItem("curves_csv", curveCsvFile.absolutePath, curveCsvFile.length(), sha256Hex(curveCsvFile.readBytes()), "N/A（导出曲线 CSV）"),
        )
        val allArtifacts = artifacts + reportArtifacts

        // 5) evidence_manifest.json（列出全部产物 path + bytes + sha256）
        val manifestText = buildJsonObject {
            put("schema", "aurora06.measure-manifest.v1")
            put("report_id", reportId)
            put("timestamp", now.toString())
            put("verified", false)
            put("conclusion_status", report.conclusionStatus)
            putJsonArray("artifacts") {
                allArtifacts.forEach { a ->
                    addJsonObject {
                        put("role", a.role)
                        put("path", a.path)
                        put("bytes", a.bytes)
                        put("sha256", a.sha256)
                        put("raw_log_or_screenshot", a.rawLogOrScreenshot)
                    }
                }
            }
        }.toString()
        val manifestFile = File(dir, "evidence_manifest.json").apply { writeText(manifestText) }
        val manifestBytes = manifestFile.readBytes()
        return ReportExportResult(
            reportId = reportId,
            directory = dir.absolutePath,
            reportJsonPath = jsonFile.absolutePath,
            reportMdPath = mdFile.absolutePath,
            manifestPath = manifestFile.absolutePath,
            signalWavPath = wavFile.absolutePath,
            curveCsvPath = abCsvPath ?: curveCsvFile.absolutePath,
            artifacts = allArtifacts,
            verified = false,
            conclusionStatus = report.conclusionStatus,
            manifestBytes = manifestBytes.size.toLong(),
            manifestSha256 = sha256Hex(manifestBytes),
        )
    }

    private fun safeName(raw: String): String =
        raw.trim().ifEmpty { "cal" }.replace(Regex("[^A-Za-z0-9_\\-\\u4e00-\\u9fa5]"), "_").take(32)
}
