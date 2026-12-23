package com.xiaota.core.tuning

import com.xiaota.engine.api.TuningPreset
import java.time.LocalDate

enum class AbMode(val label: String) {
    PRESET("预设 A/B"),
    MEASUREMENT("测量前/后"),
}

enum class CurveSlot(val label: String) {
    BEFORE("前测量"),
    AFTER("后测量"),
}

/** 测量工作台状态（AppGraph 持有；UI 只读 + 回调）。 */
data class MeasurementWorkbenchState(
    val signalKind: TestSignalKind = TestSignalKind.ESS,
    val signalChannels: TestSignalChannels = TestSignalChannels.MONO,
    val signalPlaying: Boolean = false,
    val volumeConfirmed: Boolean = false,
    val signalError: String? = null,
    val gateInput: GateInput = GateInput(),
    val calibrations: List<CurveProfile> = emptyList(),
    val selectedCalibration: String? = null,
    val calibrationError: String? = null,
    val abMode: AbMode = AbMode.PRESET,
    val presetAId: String = EnginePresets.FLAT_ID,
    val presetBId: String = EnginePresets.BALANCED_ID,
    val beforeCurve: CurveProfile? = null,
    val afterCurve: CurveProfile? = null,
    val curveError: String? = null,
    val blind: BlindListeningState = BlindListeningState(),
    val reportMessage: String? = null,
) {
    val selectedCalibrationProfile: CurveProfile?
        get() = calibrations.firstOrNull { it.name == selectedCalibration }

    val signalSpec: TestSignalSpec
        get() = TestSignalGenerator.spec(signalKind, signalChannels)
}

/** 工作台派生计算与报告构建：UI 与导出共用，纯 Kotlin 可测。 */
object MeasureWorkbench {
    val GRID_HZ: List<Double> = StubResponseModel.sampleFrequencies(64)

    fun effectivePresets(presets: List<TuningPreset>): List<TuningPreset> =
        presets.ifEmpty { EnginePresets.all }

    fun presetA(state: MeasurementWorkbenchState, presets: List<TuningPreset>): TuningPreset {
        val list = effectivePresets(presets)
        return list.firstOrNull { it.id == state.presetAId } ?: list.first()
    }

    fun presetB(state: MeasurementWorkbenchState, presets: List<TuningPreset>): TuningPreset {
        val list = effectivePresets(presets)
        return list.firstOrNull { it.id == state.presetBId }
            ?: list.getOrElse(if (list.size > 1) 1 else 0) { list.first() }
    }

    fun gate(
        state: MeasurementWorkbenchState,
        today: LocalDate = LocalDate.now(),
    ): MeasurementGateResult = MeasurementGate.evaluate(
        input = state.gateInput,
        calibration = state.selectedCalibrationProfile,
        today = today,
    )

    fun abComparison(
        state: MeasurementWorkbenchState,
        presets: List<TuningPreset>,
    ): CurveComparison? = when (state.abMode) {
        AbMode.PRESET -> PresetCompare.comparePresets(
            a = presetA(state, presets),
            b = presetB(state, presets),
            gridFrequenciesHz = GRID_HZ,
        )
        AbMode.MEASUREMENT -> {
            val before = state.beforeCurve
            val after = state.afterCurve
            if (before == null || after == null) {
                null
            } else {
                PresetCompare.compareCurves(
                    labelA = "前测量 · ${before.name}",
                    pointsA = before.points,
                    labelB = "后测量 · ${after.name}",
                    pointsB = after.points,
                    gridFrequenciesHz = GRID_HZ,
                )
            }
        }
    }

    fun presetRows(state: MeasurementWorkbenchState, presets: List<TuningPreset>): List<PresetDiffRow> =
        PresetCompare.rows(presetA(state, presets), presetB(state, presets))

    fun importCalibration(
        state: MeasurementWorkbenchState,
        name: String,
        content: String,
        nowMs: Long,
    ): MeasurementWorkbenchState = when (val parsed = CurveCsv.parse(name, content, nowMs)) {
        is CurveParseResult.Success -> state.copy(
            calibrations = state.calibrations.filterNot { it.name == parsed.profile.name } + parsed.profile,
            selectedCalibration = parsed.profile.name,
            calibrationError = null,
        )
        is CurveParseResult.Failure -> state.copy(calibrationError = parsed.message)
    }

    fun selectCalibration(state: MeasurementWorkbenchState, name: String): MeasurementWorkbenchState =
        if (state.calibrations.any { it.name == name }) {
            state.copy(selectedCalibration = name, calibrationError = null)
        } else {
            state.copy(calibrationError = "未找到校准：$name")
        }

    fun importCurve(
        state: MeasurementWorkbenchState,
        slot: CurveSlot,
        name: String,
        content: String,
        nowMs: Long,
    ): MeasurementWorkbenchState = when (val parsed = CurveCsv.parse(name.ifBlank { slot.label }, content, nowMs)) {
        is CurveParseResult.Success -> when (slot) {
            CurveSlot.BEFORE -> state.copy(beforeCurve = parsed.profile, curveError = null, abMode = AbMode.MEASUREMENT)
            CurveSlot.AFTER -> state.copy(afterCurve = parsed.profile, curveError = null, abMode = AbMode.MEASUREMENT)
        }
        is CurveParseResult.Failure -> state.copy(curveError = "${slot.label}：${parsed.message}")
    }

    fun buildReport(
        state: MeasurementWorkbenchState,
        presets: List<TuningPreset>,
        routeLabel: String,
        appVersion: String,
        commit: String,
        reportId: String,
        timestamp: String,
        today: LocalDate = LocalDate.now(),
        evidence: List<EvidenceItem> = emptyList(),
        curves: List<CurveReport> = emptyList(),
    ): MeasurementReportData {
        val gate = gate(state, today)
        val ab = abComparison(state, presets)
        val spec = state.signalSpec
        val conditions = SignalConditionSummary(
            signal = spec.kind.label,
            channels = spec.channels.label,
            sampleRateHz = spec.sampleRate,
            bitsPerSample = spec.bitsPerSample,
            durationMs = spec.durationMs,
            levelDbfs = spec.kind.levelDbfs,
            levelMode = spec.kind.levelMode,
            fadeInMs = spec.fadeInMs,
            fadeOutMs = spec.fadeOutMs,
            volumeConfirmed = state.volumeConfirmed,
        )
        val calibrationProfile = state.selectedCalibrationProfile
        val calibrationReport = calibrationProfile?.let { p ->
            CalibrationReport(
                name = p.name,
                format = p.format,
                micModel = p.metadata?.micModel,
                serial = p.metadata?.serial,
                calDate = p.metadata?.calDate,
                certId = p.metadata?.certId,
                provenance = p.metadata?.provenance,
                status = p.calibrationStatusLabel,
                provisional = true,
                pointCount = p.points.size,
                lowConfidenceCount = p.lowConfidenceCount,
                droppedAnomalies = p.droppedAnomalies,
            )
        }
        val routeEnum = when {
            routeLabel.contains("12CH", ignoreCase = true) -> "THREE_DA_12CH"
            routeLabel.contains("STEREO", ignoreCase = true) -> "STEREO_2CH"
            else -> routeLabel
        }
        val presetA = presetA(state, presets)
        val presetB = presetB(state, presets)
        val rows = PresetCompare.rows(presetA, presetB)
        val blindReport = state.blind.scores.takeIf { it.isNotEmpty() }?.let {
            BlindReport(summary = BlindListening.summary(it), scores = it)
        }
        val notes = buildList {
            add("所有 v1 建议阈值（信号电平/淡入淡出、G1–G7 阈值）均为待验，不得当作已验证结论。")
            add("缺少真实声卡/真机采集证据：报告强制 verified=false，结论仅 provisional；AC-02/07/08/09 留真机闭环。")
            add("12ch→25 喇叭映射 provisional（probe18 待做），延时全 0，禁止相位/延时调音结论。")
            add("G7 原厂态读回不可用（NOT_AVAILABLE/provisional），仅手动确认；G7/LUFS 未就绪，A/B 与盲听仅作流程记录。")
            add("预设 A/B 曲线基于 FL 通道 StubResponseModel + preamp 示意，不含 AutoEQ 独立层与 limiter 实际响应。")
            if (state.abMode == AbMode.MEASUREMENT) {
                add("测量前/后曲线来自导入的 CSV 插值对比，非实时采集。")
            }
            if (gate.voided) add("G1/G2/G3 任一不过本组作废：未给出结论。")
        }
        return MeasurementReportData(
            reportId = reportId,
            timestamp = timestamp,
            appVersion = appVersion,
            commit = commit,
            vehicle = VehicleInfo(),
            routing = RoutingBlock(route = routeEnum, routeLabel = routeLabel),
            conditions = conditions,
            calibration = calibrationReport,
            calibrationPoints = calibrationProfile?.points.orEmpty(),
            gates = gate,
            ab = ab?.let {
                ReportAbSummary(
                    mode = state.abMode.name.lowercase(),
                    labelA = it.labelA,
                    labelB = it.labelB,
                    frequenciesHz = it.frequenciesHz,
                    aDb = it.aDb,
                    bDb = it.bDb,
                    diffDb = it.diffDb,
                    maxAbsDiffDb = it.maxAbsDiffDb,
                    meanAbsDiffDb = it.meanAbsDiffDb,
                )
            },
            presetAName = presetA.meta.name.ifBlank { presetA.id },
            presetBName = presetB.meta.name.ifBlank { presetB.id },
            presetRows = rows,
            curves = curves,
            evidence = evidence,
            blind = blindReport,
            conclusion = gate.conclusion,
            conclusionStatus = gate.conclusionStatus,
            conclusionBlockedReason = gate.conclusionBlockedReason,
            verified = false,
            noiseFloorDbfs = state.gateInput.noiseFloorDbfs,
            trueValue = TrueValueSummary(
                noiseFloorDbfs = state.gateInput.noiseFloorDbfs,
                snrDb = state.gateInput.snrDb,
                peakDbfs = state.gateInput.peakDbfs,
                g5DeviationDb = state.gateInput.g5DeviationDb,
                g6RepeatabilityDb = state.gateInput.g6RepeatabilityDb,
                calibrationStatus = calibrationProfile?.calibrationStatusLabel ?: "未选择校准",
            ),
            notes = notes,
        )
    }
}
