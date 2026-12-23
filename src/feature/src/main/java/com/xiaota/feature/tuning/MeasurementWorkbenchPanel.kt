package com.xiaota.feature.tuning

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.core.tuning.AbMode
import com.xiaota.core.tuning.BlindListeningState
import com.xiaota.core.tuning.BlindScoreRecord
import com.xiaota.core.tuning.CurveComparison
import com.xiaota.core.tuning.CurveProfile
import com.xiaota.core.tuning.CurveSlot
import com.xiaota.core.tuning.GateCheck
import com.xiaota.core.tuning.GateInput
import com.xiaota.core.tuning.GateStatus
import com.xiaota.core.tuning.MeasureWorkbench
import com.xiaota.core.tuning.MeasurementWorkbenchState
import com.xiaota.core.tuning.PresetDiffRow
import com.xiaota.core.tuning.TestSignalChannels
import com.xiaota.core.tuning.TestSignalKind
import com.xiaota.core.tuning.snrDb
import com.xiaota.engine.api.TuningPreset
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 测量工作台回调集合：状态由 AppGraph 持有，面板保持无状态。 */
data class MeasurementWorkbenchActions(
    val onSelectSignal: (TestSignalKind) -> Unit = {},
    val onSelectChannels: (TestSignalChannels) -> Unit = {},
    val onVolumeConfirmedChange: (Boolean) -> Unit = {},
    val onToggleSignal: () -> Unit = {},
    val onGateInputChange: (GateInput) -> Unit = {},
    val onRequestCalibrationFile: () -> Unit = {},
    val onSelectCalibration: (String) -> Unit = {},
    val onSelectAbMode: (AbMode) -> Unit = {},
    val onSelectPresetA: (String) -> Unit = {},
    val onSelectPresetB: (String) -> Unit = {},
    val onRequestBeforeCurve: () -> Unit = {},
    val onRequestAfterCurve: () -> Unit = {},
    val onStartBlind: (listener: String, track: String) -> Unit = { _, _ -> },
    val onSubmitBlindScore: (clarity: Int, bass: Int, imaging: Int, balance: Int, overall: Int) -> Unit =
        { _, _, _, _, _ -> },
    val onNextBlindSample: () -> Unit = {},
    val onResetBlind: () -> Unit = {},
    val onExportReport: () -> Unit = {},
)

/**
 * 测量工作台面板（协议 v1 + owner 裁决口径）：
 * 五类信号（48k/24bit 单/双通道）、G1–G7 门禁（G1–G3 关键作废；G4–G6 手动 provisional；
 * G7 NOT_AVAILABLE/provisional）、校准 CSV 2/6 列兼容、A/B 曲线差值 + 盲听流程与描述统计、
 * 预设对比表、报告/证据导出（缺真机证据强制 verified=false、结论 provisional）。
 * 所有 v1 建议阈值统一带「待验」徽标；不出现 verified/GO 结论。
 */
@Composable
fun MeasurementWorkbenchPanel(
    measurement: MeasurementWorkbenchState,
    presets: List<TuningPreset>,
    driving: Boolean,
    actions: MeasurementWorkbenchActions,
    modifier: Modifier = Modifier,
) {
    val gate = remember(measurement.gateInput, measurement.selectedCalibration, measurement.calibrations) {
        MeasureWorkbench.gate(measurement)
    }
    val ab = remember(
        measurement.abMode,
        measurement.presetAId,
        measurement.presetBId,
        measurement.beforeCurve,
        measurement.afterCurve,
        presets,
    ) {
        MeasureWorkbench.abComparison(measurement, presets)
    }
    val presetRows = remember(measurement.presetAId, measurement.presetBId, presets) {
        MeasureWorkbench.presetRows(measurement, presets)
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            SignalCard(measurement, driving, actions)
            GateCard(measurement, gate, actions)
            CalibrationCard(measurement, driving, actions)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            AbCard(measurement, presets, ab, presetRows, driving, actions)
            PresetCompareCard(measurement, presets, presetRows)
            BlindListeningCard(measurement, actions)
            ReportCard(measurement, driving, actions)
        }
    }
}

@Composable
private fun SignalCard(
    measurement: MeasurementWorkbenchState,
    driving: Boolean,
    actions: MeasurementWorkbenchActions,
) {
    val spec = measurement.signalSpec
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("测试信号", style = AuroraType.label, color = AuroraColors.TextPrimary)
            UnverifiedBadge()
            Text(
                "48k / 24bit · 锁 48kHz 单源（不提供 44.1k）",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        TestSignalKind.entries.chunked(3).forEach { rowKinds ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rowKinds.forEach { kind ->
                    Chip(
                        label = kind.label,
                        selected = measurement.signalKind == kind,
                        enabled = !driving,
                        onClick = { actions.onSelectSignal(kind) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowKinds.size < 3) Spacer(Modifier.weight((3 - rowKinds.size).toFloat()))
            }
            Spacer(Modifier.height(4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("声道", style = AuroraType.caption, color = AuroraColors.TextTertiary)
            TestSignalChannels.entries.forEach { channels ->
                Chip(
                    label = "${channels.label}（${channels.count}ch）",
                    selected = measurement.signalChannels == channels,
                    enabled = !driving,
                    onClick = { actions.onSelectChannels(channels) },
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "12ch 逐通道留 v1.1",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${spec.kind.description} · 时长 ${spec.durationMs} ms · 淡入 ${spec.fadeInMs} ms / 淡出 ${spec.fadeOutMs} ms",
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = spec.formatLabel,
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            UnverifiedBadge()
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "音量校准：播放前先将车机音量调至 ≤30% 并确认",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                modifier = Modifier.weight(1f),
            )
            Chip(
                label = if (measurement.volumeConfirmed) "已确认音量 ≤30%" else "确认音量 ≤30%",
                selected = measurement.volumeConfirmed,
                enabled = !driving,
                onClick = { actions.onVolumeConfirmedChange(!measurement.volumeConfirmed) },
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = actions.onToggleSignal,
                enabled = !driving && (measurement.signalPlaying || measurement.volumeConfirmed),
                modifier = Modifier.height(30.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                Text(
                    text = if (measurement.signalPlaying) "停止信号" else "播放信号",
                    style = AuroraType.caption,
                )
            }
            Text(
                text = when {
                    driving -> "行车中禁止播放测试信号"
                    measurement.signalPlaying -> "播放中…（${spec.durationMs} ms 后自动停止）"
                    !measurement.volumeConfirmed -> "需先确认音量校准"
                    else -> "48k/24bit PCM 直出（不经引擎 DSP）"
                },
                style = AuroraType.caption,
                color = if (driving) AuroraColors.Warning else AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        measurement.signalError?.let { err ->
            Text("信号错误：$err", style = AuroraType.caption, color = AuroraColors.Danger)
        }
        Text(
            "12ch 逐通道串行采集留 v1.1；AC-01 不宣称全过（仅 2ch 单/双通道）。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
        )
    }
}

@Composable
private fun GateCard(
    measurement: MeasurementWorkbenchState,
    gate: com.xiaota.core.tuning.MeasurementGateResult,
    actions: MeasurementWorkbenchActions,
) {
    val input = measurement.gateInput
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("测量门禁 G1–G7", style = AuroraType.label, color = AuroraColors.TextPrimary)
            UnverifiedBadge()
            ProvisionalBadge()
        }
        Spacer(Modifier.height(4.dp))
        // G1–G3 软件判定（关键：任一不过本组作废）
        ValueStepperRow(
            label = "G1 本底噪声（关信号 3s 静默 RMS）",
            valueText = "%.1f dBFS".format(input.noiseFloorDbfs),
            enabled = true,
            onMinus = { actions.onGateInputChange(input.copy(noiseFloorDbfs = input.noiseFloorDbfs - 0.5)) },
            onPlus = { actions.onGateInputChange(input.copy(noiseFloorDbfs = input.noiseFloorDbfs + 0.5)) },
            trailing = "≤ -55 dBFS",
        )
        ValueStepperRow(
            label = "G2 粉噪 RMS（同位置）",
            valueText = "%.1f dBFS".format(input.pinkRmsDbfs),
            enabled = true,
            onMinus = { actions.onGateInputChange(input.copy(pinkRmsDbfs = input.pinkRmsDbfs - 0.5)) },
            onPlus = { actions.onGateInputChange(input.copy(pinkRmsDbfs = input.pinkRmsDbfs + 0.5)) },
            trailing = "SNR %.1f dB · 要求 ≥ 30 dB".format(input.snrDb),
        )
        ValueStepperRow(
            label = "G3 采集峰值",
            valueText = "%.2f dBFS".format(input.peakDbfs),
            enabled = true,
            onMinus = { actions.onGateInputChange(input.copy(peakDbfs = input.peakDbfs - 0.5)) },
            onPlus = { actions.onGateInputChange(input.copy(peakDbfs = input.peakDbfs + 0.5)) },
            trailing = "< -0.3 dBFS",
        )
        // G5/G6 手动录入（provisional）
        ManualValueRow(
            label = "G5 1kHz 校验音回读偏差（手动录入）",
            value = input.g5DeviationDb,
            trailing = "≤ ±1.0 dB",
            onChange = { actions.onGateInputChange(input.copy(g5DeviationDb = it)) },
        )
        ManualValueRow(
            label = "G6 3 次重复性最大偏差（手动录入）",
            value = input.g6RepeatabilityDb,
            trailing = "≤ ±1.5 dB / 1/3 倍频程",
            onChange = { actions.onGateInputChange(input.copy(g6RepeatabilityDb = it)) },
        )
        // G7 手动确认（读回不可用）
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "G7 原厂态确认（读回不可用 · NOT_AVAILABLE/provisional）",
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Chip(
                label = if (input.factoryConfirmed) "已手动确认原厂态" else "手动确认原厂态",
                selected = input.factoryConfirmed,
                onClick = { actions.onGateInputChange(input.copy(factoryConfirmed = !input.factoryConfirmed)) },
            )
        }
        Text(
            "基线：CUSTOMIZE surround/9 段 EQ = [2,1,2,4,1,4,6,5,3]；仅手动确认，不阻塞导出，但报告不得写 verified/GO。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
        )
        Spacer(Modifier.height(4.dp))
        gate.checks.forEach { check -> GateCheckRow(check) }
        Spacer(Modifier.height(4.dp))
        if (gate.voided) {
            Text(
                text = "本组作废：${gate.conclusionBlockedReason ?: "G1/G2/G3 任一不过本组作废"}（不出结论）",
                style = AuroraType.caption,
                color = AuroraColors.Danger,
            )
        } else {
            Text(
                text = "provisional：G1–G3 通过；G4–G7 为手动录入/不可用（待验）；verified=false，不写 GO 结论。",
                style = AuroraType.caption,
                color = AuroraColors.AccentGold,
            )
        }
    }
}

@Composable
private fun GateCheckRow(check: GateCheck) {
    val tone = when (check.status) {
        GateStatus.PASS -> if (check.provisional) StatusTone.Warning else StatusTone.Active
        else -> StatusTone.Warning
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = check.label,
                style = AuroraType.caption,
                color = AuroraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(text = check.statusLabel, tone = tone, showDot = false)
            UnverifiedBadge()
        }
        Text(
            text = check.detail + (check.threshold?.let { " · 阈值 $it" } ?: ""),
            style = AuroraType.caption,
            color = when (check.status) {
                GateStatus.FAIL -> AuroraColors.Danger
                GateStatus.PASS -> AuroraColors.TextSecondary
                else -> AuroraColors.TextTertiary
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CalibrationCard(
    measurement: MeasurementWorkbenchState,
    driving: Boolean,
    actions: MeasurementWorkbenchActions,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("校准 CSV（2 列兼容 / 6 列协议）", style = AuroraType.label, color = AuroraColors.TextPrimary)
            ProvisionalBadge()
            Spacer(Modifier.weight(1f))
            Button(
                onClick = actions.onRequestCalibrationFile,
                enabled = !driving,
                modifier = Modifier.height(28.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("导入校准 CSV", style = AuroraType.caption)
            }
        }
        Text(
            "兼容 2 列 freq_hz,gain_db（旧名 frequency,gainDb）与 6 列 freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity；" +
                "有元数据用 cal_date，缺失不拒收 → uncalibrated/provisional；coherence < 0.6 标低可信。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 3,
        )
        measurement.calibrationError?.let { err ->
            Text("校准导入失败：$err", style = AuroraType.caption, color = AuroraColors.Danger)
        }
        if (measurement.calibrations.isEmpty()) {
            Text("尚未导入校准文件", style = AuroraType.caption, color = AuroraColors.TextTertiary)
        } else {
            measurement.calibrations.forEach { profile ->
                val selected = profile.name == measurement.selectedCalibration
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(
                            if (selected) AuroraColors.Accent.copy(alpha = 0.16f)
                            else AuroraColors.Panel.copy(alpha = 0.55f)
                        )
                        .border(
                            1.dp,
                            if (selected) AuroraColors.Accent.copy(alpha = 0.5f) else AuroraColors.Hairline,
                            RoundedCornerShape(AuroraRadius.input),
                        )
                        .clickable { actions.onSelectCalibration(profile.name) }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        profile.name,
                        style = AuroraType.caption,
                        color = if (selected) AuroraColors.Accent else AuroraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        profile.calibrationStatusLabel,
                        style = AuroraType.caption,
                        color = if (profile.uncalibrated) AuroraColors.Warning else AuroraColors.Success,
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
            measurement.selectedCalibrationProfile?.let { profile ->
                CalibrationDetail(profile)
            }
        }
    }
}

@Composable
private fun CalibrationDetail(profile: CurveProfile) {
    val formatLabel = if (profile.format == CurveProfile.FORMAT_SIX_COL) {
        "6 列协议（freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity）"
    } else {
        "2 列兼容（freq_hz,gain_db）"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Deepest.copy(alpha = 0.35f))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            "已选：${profile.name} · $formatLabel · ${profile.calibrationStatusLabel}",
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 2,
        )
        Text(
            "频点 ${profile.points.size} · %.0f–%.0f Hz · 增益 %.1f…%+.1f dB · 低可信 ${profile.lowConfidenceCount} · 异常剔除 ${profile.droppedAnomalies}".format(
                profile.minFrequencyHz,
                profile.maxFrequencyHz,
                profile.minGainDb,
                profile.maxGainDb,
            ),
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
        )
        profile.metadata?.let { meta ->
            val metaText = buildString {
                append("元数据：")
                append("mic=${meta.micModel ?: "-"}")
                append(" · serial=${meta.serial ?: "-"}")
                append(" · cal_date=${meta.calDate ?: "-"}")
                append(" · cert=${meta.certId ?: "-"}")
                append(" · fs=${meta.fsHz ?: "-"} / ${meta.bits ?: "-"}bit")
            }
            Text(metaText, style = AuroraType.caption, color = AuroraColors.TextTertiary, maxLines = 2)
        }
    }
}

@Composable
private fun AbCard(
    measurement: MeasurementWorkbenchState,
    presets: List<TuningPreset>,
    ab: CurveComparison?,
    presetRows: List<PresetDiffRow>,
    driving: Boolean,
    actions: MeasurementWorkbenchActions,
) {
    val effectivePresets = remember(presets) { MeasureWorkbench.effectivePresets(presets) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("A/B 对比（曲线 / 差值）", style = AuroraType.label, color = AuroraColors.TextPrimary)
            ProvisionalBadge()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AbMode.entries.forEach { mode ->
                Chip(
                    label = mode.label,
                    selected = measurement.abMode == mode,
                    enabled = !driving,
                    onClick = { actions.onSelectAbMode(mode) },
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "G7/LUFS 未就绪 → provisional",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
        }
        Spacer(Modifier.height(2.dp))
        when (measurement.abMode) {
            AbMode.PRESET -> {
                PresetSelectorRow(
                    title = "预设 A",
                    presets = effectivePresets,
                    selectedId = measurement.presetAId,
                    enabled = !driving,
                    onSelect = actions.onSelectPresetA,
                )
                Spacer(Modifier.height(2.dp))
                PresetSelectorRow(
                    title = "预设 B",
                    presets = effectivePresets,
                    selectedId = measurement.presetBId,
                    enabled = !driving,
                    onSelect = actions.onSelectPresetB,
                )
            }
            AbMode.MEASUREMENT -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = actions.onRequestBeforeCurve,
                        enabled = !driving,
                        modifier = Modifier.height(28.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("导入前测量 CSV", style = AuroraType.caption)
                    }
                    Button(
                        onClick = actions.onRequestAfterCurve,
                        enabled = !driving,
                        modifier = Modifier.height(28.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("导入后测量 CSV", style = AuroraType.caption)
                    }
                }
                Text(
                    "前：${measurement.beforeCurve?.name ?: "未导入"} · 后：${measurement.afterCurve?.name ?: "未导入"}",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                measurement.curveError?.let { err ->
                    Text("曲线导入失败：$err", style = AuroraType.caption, color = AuroraColors.Danger)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (ab == null) {
            Text("暂无对比曲线（测量前/后模式需同时导入两条曲线）", style = AuroraType.caption, color = AuroraColors.TextTertiary)
        } else {
            AbCurveChart(ab, modifier = Modifier.fillMaxWidth().height(96.dp))
            Spacer(Modifier.height(2.dp))
            Text(
                "A：${ab.labelA} · B：${ab.labelB}",
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "最大差值 %.2f dB · 平均差值 %.2f dB（B − A）· 仅曲线/差值，不作显著性/偏好结论".format(
                    ab.maxAbsDiffDb,
                    ab.meanAbsDiffDb,
                ),
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(4.dp))
        // 预设对比表（preamp / AutoEQ / 通道 PEQ / limiter）
        Text("预设对比表（A：${MeasureWorkbench.presetA(measurement, presets).meta.name} · B：${MeasureWorkbench.presetB(measurement, presets).meta.name}）", style = AuroraType.caption, color = AuroraColors.TextTertiary, maxLines = 1)
        PresetCompareTable(presetRows)
    }
}

@Composable
private fun PresetSelectorRow(
    title: String,
    presets: List<TuningPreset>,
    selectedId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = AuroraType.caption, color = AuroraColors.TextTertiary, modifier = Modifier.width(42.dp))
        presets.forEach { preset ->
            Chip(
                label = preset.meta.name.ifBlank { preset.id },
                selected = preset.id == selectedId,
                enabled = enabled,
                onClick = { onSelect(preset.id) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PresetCompareTable(rows: List<PresetDiffRow>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Deepest.copy(alpha = 0.35f))
            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("参数", style = AuroraType.caption, color = AuroraColors.TextTertiary, modifier = Modifier.width(62.dp))
            Text("预设 A", style = AuroraType.caption, color = AuroraColors.TextTertiary, modifier = Modifier.weight(1f))
            Text("预设 B", style = AuroraType.caption, color = AuroraColors.TextTertiary, modifier = Modifier.weight(1f))
            Text("差异", style = AuroraType.caption, color = AuroraColors.TextTertiary, modifier = Modifier.width(64.dp))
        }
        rows.forEach { row ->
            val highlight = row.changed
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    row.field,
                    style = AuroraType.caption,
                    color = if (highlight) AuroraColors.Warning else AuroraColors.TextSecondary,
                    modifier = Modifier.width(62.dp),
                )
                Text(
                    row.a,
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    row.b,
                    style = AuroraType.caption,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    row.diff,
                    style = AuroraType.caption,
                    color = if (highlight) AuroraColors.Warning else AuroraColors.TextTertiary,
                    maxLines = 1,
                    modifier = Modifier.width(64.dp),
                )
            }
        }
        Text(
            "差异 > 0.5 dB 高亮 · 曲线为 FL 通道 StubResponseModel + preamp 示意（不含 AutoEQ/limiter 实际响应）",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
        )
    }
}

@Composable
private fun PresetCompareCard(
    measurement: MeasurementWorkbenchState,
    presets: List<TuningPreset>,
    rows: List<PresetDiffRow>,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("预设对比", style = AuroraType.label, color = AuroraColors.TextPrimary)
            ProvisionalBadge()
            Text(
                "${MeasureWorkbench.presetA(measurement, presets).meta.name} vs ${MeasureWorkbench.presetB(measurement, presets).meta.name}",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        PresetCompareTable(rows)
    }
}

@Composable
private fun BlindListeningCard(
    measurement: MeasurementWorkbenchState,
    actions: MeasurementWorkbenchActions,
) {
    val blind = measurement.blind
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("盲听流程（评分记录 / 描述统计）", style = AuroraType.label, color = AuroraColors.TextPrimary)
            ProvisionalBadge()
        }
        Text(
            "每轮随机 A→B 或 B→A，顺序隐藏；提交评分后揭晓。G7/LUFS 未就绪：仅流程记录，不自动出显著性结论，不宣称 AC-06。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
        )
        if (!measurement.gateInput.factoryConfirmed) {
            Text(
                "G7 原厂态未手动确认：盲听仅作流程记录（provisional）",
                style = AuroraType.caption,
                color = AuroraColors.Warning,
            )
        }
        Spacer(Modifier.height(4.dp))
        if (!blind.active) {
            var listener by rememberSaveable { mutableStateOf(blind.listener) }
            var track by rememberSaveable { mutableStateOf(blind.track) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("听者", style = AuroraType.caption, color = AuroraColors.TextTertiary)
                SmallTextField(value = listener, onValueChange = { listener = it.take(12) }, modifier = Modifier.width(72.dp))
                Text("曲目", style = AuroraType.caption, color = AuroraColors.TextTertiary)
                SmallTextField(value = track, onValueChange = { track = it.take(24) }, modifier = Modifier.width(112.dp))
                Button(
                    onClick = { actions.onStartBlind(listener, track) },
                    modifier = Modifier.height(28.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("开始盲听（2 轮）", style = AuroraType.caption)
                }
            }
        } else {
            BlindActiveContent(blind, actions)
        }
        if (blind.scores.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            BlindSummaryBlock(blind)
        }
    }
}

@Composable
private fun BlindActiveContent(
    blind: BlindListeningState,
    actions: MeasurementWorkbenchActions,
) {
    Text(
        "第 ${blind.currentRound} 轮 · 样本 ${min(blind.currentIndex + 1, blind.totalSamples)}/${blind.totalSamples} · 听者 ${blind.listener} · 曲目 ${blind.track}",
        style = AuroraType.caption,
        color = AuroraColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    if (blind.completed) {
        Text(
            "全部样本已完成（${blind.scores.size} 条评分）",
            style = AuroraType.caption,
            color = AuroraColors.Success,
        )
    } else if (!blind.revealed) {
        Text("当前样本：顺序隐藏（提交评分后揭晓 A/B）", style = AuroraType.caption, color = AuroraColors.AccentGold)
        var clarity by remember(blind.currentIndex) { mutableStateOf(3) }
        var bass by remember(blind.currentIndex) { mutableStateOf(3) }
        var imaging by remember(blind.currentIndex) { mutableStateOf(3) }
        var balance by remember(blind.currentIndex) { mutableStateOf(3) }
        var overall by remember(blind.currentIndex) { mutableStateOf(3) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ScoreStepper("清晰", clarity, { clarity = it }, Modifier.weight(1f))
            ScoreStepper("低频", bass, { bass = it }, Modifier.weight(1f))
            ScoreStepper("声场", imaging, { imaging = it }, Modifier.weight(1f))
            ScoreStepper("均衡", balance, { balance = it }, Modifier.weight(1f))
            ScoreStepper("喜好", overall, { overall = it }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { actions.onSubmitBlindScore(clarity, bass, imaging, balance, overall) },
            modifier = Modifier.height(28.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text("提交评分并揭晓", style = AuroraType.caption)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "已揭晓：当前样本为 ${blind.revealedSlot}（不提前告知听者）",
                style = AuroraType.caption,
                color = AuroraColors.Accent,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = actions.onNextBlindSample,
                modifier = Modifier.height(28.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    if (blind.currentIndex + 1 >= blind.totalSamples) "完成样本" else "下一样本",
                    style = AuroraType.caption,
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Button(
        onClick = actions.onResetBlind,
        modifier = Modifier.height(26.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text("重置盲听", style = AuroraType.caption)
    }
}

@Composable
private fun BlindSummaryBlock(blind: BlindListeningState) {
    val summary = blind.summary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Deepest.copy(alpha = 0.35f))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            "评分记录 ${blind.scores.size} 条（A=${summary.aCount} / B=${summary.bCount}）· Overall 均值 A=${summary.meanOverallA?.let { "%.2f".format(it) } ?: "-"} / B=${summary.meanOverallB?.let { "%.2f".format(it) } ?: "-"} / 差=${summary.meanOverallDiff?.let { "%+.2f".format(it) } ?: "-"}",
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 2,
        )
        Text(
            "provisional=true · 不做显著性检验 · 不宣称 AC-06（${summary.note}）",
            style = AuroraType.caption,
            color = AuroraColors.Warning,
            maxLines = 3,
        )
        blind.scores.takeLast(12).forEach { record ->
            ScoreLine(record)
        }
    }
}

@Composable
private fun ScoreLine(record: BlindScoreRecord) {
    Text(
        "· ${record.listener} / ${record.track} / 第${record.round}轮 #${record.sampleIndexInRound + 1} / ${record.slot} / 清晰${record.clarity} 低频${record.bass} 声场${record.imaging} 均衡${record.balance} 喜好${record.overall}",
        style = AuroraType.caption,
        color = AuroraColors.TextTertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ReportCard(
    measurement: MeasurementWorkbenchState,
    driving: Boolean,
    actions: MeasurementWorkbenchActions,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("报告与证据导出", style = AuroraType.label, color = AuroraColors.TextPrimary)
            ProvisionalBadge()
        }
        Text(
            "导出生成：测试信号 WAV（48k/24bit）+ 校准/A-B CSV + report.json + report.md + evidence_manifest.json（全部含 path/bytes/sha256）；" +
                "缺真实声卡/真机采集证据 → verified=false、结论 provisional；AC-02/07/08/09 留真机。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 3,
        )
        Text(
            "路由块（静态 provisional）：THREE_DA_12CH · bus10_3da_out · 48000 Hz · 12ch · mapping_status=provisional · " +
                "speaker_layout_id=avtr_speaker_layout.json · 12ch→25 映射未验收（probe18 待做），延时全 0，禁止相位/延时调音",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 3,
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = actions.onExportReport,
                enabled = !driving,
                modifier = Modifier.height(30.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                Text("导出报告包（JSON + Markdown + manifest + sha256）", style = AuroraType.caption)
            }
            if (driving) {
                Text("行车中禁止导出", style = AuroraType.caption, color = AuroraColors.Warning)
            }
        }
        measurement.reportMessage?.let { msg ->
            Text(msg, style = AuroraType.caption, color = AuroraColors.Accent, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AbCurveChart(cmp: CurveComparison, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Deepest.copy(alpha = 0.45f))
            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
            .padding(4.dp),
    ) {
        if (cmp.frequenciesHz.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val all = cmp.aDb + cmp.bDb
        val maxAbs = max(1.0, max(abs(all.minOrNull() ?: 0.0), abs(all.maxOrNull() ?: 0.0)))
        fun xOf(i: Int): Float = w * i / (cmp.frequenciesHz.size - 1).toFloat()
        fun yOf(v: Double): Float = (h / 2f - (v / maxAbs).toFloat() * (h / 2f - 2f)).coerceIn(0f, h)
        drawLine(AuroraColors.HairlineStrong, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
        fun path(values: List<Double>): Path = Path().apply {
            values.forEachIndexed { i, v ->
                if (i == 0) moveTo(xOf(i), yOf(v)) else lineTo(xOf(i), yOf(v))
            }
        }
        drawPath(path(cmp.aDb), AuroraColors.Accent, style = Stroke(2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path(cmp.bDb), AuroraColors.AccentBlue, style = Stroke(2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = 0.55f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        content()
    }
}

@Composable
private fun UnverifiedBadge() {
    Badge(text = "待验", color = AuroraColors.Warning)
}

@Composable
private fun ProvisionalBadge() {
    Badge(text = "provisional", color = AuroraColors.AccentGold)
}

@Composable
private fun Badge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = AuroraType.caption, color = color, maxLines = 1)
    }
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(shape)
            .background(
                when {
                    selected -> AuroraColors.Accent.copy(alpha = 0.18f)
                    enabled -> AuroraColors.Panel.copy(alpha = 0.72f)
                    else -> AuroraColors.Panel.copy(alpha = 0.30f)
                }
            )
            .border(
                1.dp,
                if (selected) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AuroraType.caption,
            color = when {
                !enabled -> AuroraColors.TextDecoration
                selected -> AuroraColors.Accent
                else -> AuroraColors.TextSecondary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ValueStepperRow(
    label: String,
    valueText: String,
    enabled: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    trailing: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            label,
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(trailing, style = AuroraType.caption, color = AuroraColors.TextTertiary, maxLines = 1)
        SmallStep("−", enabled, onMinus)
        Text(valueText, style = AuroraType.caption, color = AuroraColors.TextPrimary, maxLines = 1)
        SmallStep("+", enabled, onPlus)
    }
}

@Composable
private fun ManualValueRow(
    label: String,
    value: Double?,
    trailing: String,
    onChange: (Double?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            label,
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(trailing, style = AuroraType.caption, color = AuroraColors.TextTertiary, maxLines = 1)
        if (value == null) {
            Text("未录入", style = AuroraType.caption, color = AuroraColors.Warning, maxLines = 1)
            Chip(label = "录入", selected = false, onClick = { onChange(0.0) })
        } else {
            SmallStep("−", true) { onChange(value - 0.1) }
            Text("%.2f dB".format(value), style = AuroraType.caption, color = AuroraColors.TextPrimary, maxLines = 1)
            SmallStep("+", true) { onChange(value + 0.1) }
            Chip(label = "清除", selected = false, onClick = { onChange(null) })
        }
    }
}

@Composable
private fun SmallStep(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .width(22.dp)
            .height(22.dp)
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = if (enabled) 0.9f else 0.3f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = AuroraType.caption,
            color = if (enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration,
        )
    }
}

@Composable
private fun ScoreStepper(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = AuroraType.caption, color = AuroraColors.TextTertiary, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SmallStep("−", value > 0) { onChange((value - 1).coerceAtLeast(0)) }
            Text("$value", style = AuroraType.label, color = AuroraColors.TextPrimary)
            SmallStep("+", value < 5) { onChange((value + 1).coerceAtMost(5)) }
        }
    }
}

@Composable
private fun SmallTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AuroraColors.Deepest.copy(alpha = 0.45f))
            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = AuroraType.caption.copy(color = AuroraColors.TextPrimary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
