package com.xiaota.feature.tuning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.core.tuning.Cabin10
import com.xiaota.core.tuning.ChannelDraft
import com.xiaota.core.tuning.GuardUiInfo
import com.xiaota.core.tuning.MeasurementParseResult
import com.xiaota.core.tuning.MeasurementWorkbenchState
import com.xiaota.core.tuning.TuningDraft
import com.xiaota.core.tuning.withDelayMs
import com.xiaota.core.tuning.withEq10Delta
import com.xiaota.core.tuning.withGainDb
import com.xiaota.core.tuning.withPolarity
import kotlin.math.abs
import com.xiaota.engine.api.OutputRoute
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 调音工作台（接真实引擎）：
 * - 左：12 路通道列表（2ch 回退态标出仅 FL/FR 出声）；
 * - 中：频响 / 相位示意图（占位模型，随 10 段 EQ/延时/极性变化）；
 * - 右：10 段 cabin10 EQ / 延时 / 极性草稿编辑 +「应用到引擎」+ 守卫回缩展示；
 * - 顶：真实预设切换 + 引擎自检 + 测量文件导入与解析预览（解析器为 stub）。
 * 行车降级：编辑与自检锁死、导入入口置灰，仅保留预设切换。
 */
@Composable
fun TuningWorkbenchScreen(
    engine: EngineUiState,
    draft: TuningDraft,
    measurementImport: MeasurementImportUiState = MeasurementImportUiState(),
    measurement: MeasurementWorkbenchState = MeasurementWorkbenchState(),
    measurementActions: MeasurementWorkbenchActions = MeasurementWorkbenchActions(),
    guardInfo: GuardUiInfo? = null,
    draftApplied: Boolean = false,
    onSelectPreset: (String) -> Unit = {},
    onRunSelfTest: () -> Unit = {},
    onDraftChange: (TuningDraft) -> Unit = {},
    onApplyDraft: () -> Unit = {},
    onResetDraft: () -> Unit = {},
    onRequestMeasurementFile: () -> Unit = {},
    onDismissMeasurement: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedIndex by rememberSaveable { mutableStateOf(0) }
    // 0 = 调音（既有 10 段 EQ / 预设 / 自检），1 = 测量工作台（协议 v1 最小闭环）
    var workbenchTab by rememberSaveable { mutableStateOf(0) }
    // 12ch 主工作台 / 16ch 内部母线摘要（16ch 引擎未合入，本版只读占位；口径：驻车可编辑、行车只读锁定）
    var wideBus by rememberSaveable { mutableStateOf(false) }
    val channel = draft.channel(selectedIndex)
    val driving = engine.driving
    val fallback2ch = engine.status.route == OutputRoute.STEREO_2CH
    // 2ch 回退态不再锁死编辑：平板上仍可改 10 段 EQ 并应用到引擎（引擎当前仅 FL/FR 进入 DSP）
    val editsLocked = driving || !engine.ready
    val lockText = when {
        driving -> "行车锁定：调音编辑与自检已禁用，仅保留预设切换"
        !engine.ready -> "引擎未就绪：当前为只读草稿"
        fallback2ch -> "2ch 回退态：可编辑/应用预设；引擎当前仅 FL/FR 进入 DSP"
        else -> null
    }
    val statusText = buildString {
        engine.selfTest?.let { report ->
            append("自检：").append(if (report.passed) "通过" else "未通过")
            if (report.degraded) append(" · degraded")
            report.details.firstOrNull()?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        }
        if (engine.degraded && !engine.degradedReason.isNullOrBlank()) {
            if (isNotEmpty()) append(" · ")
            append("降级：").append(engine.degradedReason)
        }
        if (isEmpty()) append("驻车时可自检；预设切换行车态也可用")
    }

    Column(modifier.fillMaxSize()) {
        // ---------- 顶栏：标题 + 状态 + 导入/自检 ----------
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "调音工作台",
                style = AuroraType.title,
                color = AuroraColors.TextPrimary,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(AuroraRadius.input))
                    .background(AuroraColors.Overlay.copy(alpha = 0.55f))
                    .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BusTab(
                    label = "调音",
                    selected = workbenchTab == 0,
                    onClick = { workbenchTab = 0 },
                )
                BusTab(
                    label = "测量工作台",
                    selected = workbenchTab == 1,
                    onClick = { workbenchTab = 1 },
                )
            }
            Spacer(Modifier.width(AuroraSpacing.sm))
            StatusCapsule(
                text = engine.routeLabel,
                tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
            )
            Spacer(Modifier.width(AuroraSpacing.xs))
            StatusCapsule(
                text = if (driving) "行车锁定" else "驻车可编辑",
                tone = if (driving) StatusTone.Warning else StatusTone.Neutral,
                showDot = false,
            )
            Spacer(Modifier.width(AuroraSpacing.xs))
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(AuroraRadius.input))
                    .background(AuroraColors.Overlay.copy(alpha = 0.55f))
                    .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BusTab(
                    label = "12ch",
                    selected = !wideBus,
                    onClick = { wideBus = false },
                )
                BusTab(
                    label = "16ch 摘要",
                    selected = wideBus,
                    onClick = { wideBus = true },
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onRequestMeasurementFile,
                enabled = !driving,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = AuroraSpacing.sm, vertical = 0.dp),
            ) {
                Icon(
                    imageVector = AuroraIcons.Import,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(text = "导入测量文件", style = AuroraType.label)
            }
            Spacer(Modifier.width(AuroraSpacing.xs))
            Button(
                onClick = onRunSelfTest,
                enabled = engine.ready && !driving,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = AuroraSpacing.sm, vertical = 0.dp),
            ) {
                Text(
                    text = if (driving) "自检需驻车" else "引擎自检",
                    style = AuroraType.label,
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        // ---------- 预设 + 自检/降级摘要（仅调音 tab） ----------
        if (workbenchTab == 0) Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                engine.presets.forEach { preset ->
                    val selected = preset.id == engine.activePresetId
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(AuroraRadius.input))
                            .background(
                                if (selected) AuroraColors.Accent.copy(alpha = 0.18f)
                                else AuroraColors.Panel.copy(alpha = 0.72f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                                shape = RoundedCornerShape(AuroraRadius.input),
                            )
                            .clickable(enabled = engine.ready) { onSelectPreset(preset.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.meta.name,
                            style = AuroraType.label,
                            color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(
                text = statusText,
                style = AuroraType.caption,
                color = when {
                    engine.selfTest?.passed == false -> AuroraColors.Warning
                    engine.degraded -> AuroraColors.Warning
                    else -> AuroraColors.TextSecondary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.9f),
            )
        }

        Spacer(Modifier.height(6.dp))

        // ---------- 主体：测量工作台 tab 或 调音（12ch 通道列表 / 曲线 / 编辑骨架 / 16ch 只读摘要） ----------
        if (workbenchTab == 1) {
            MeasurementWorkbenchPanel(
                measurement = measurement,
                presets = engine.presets,
                driving = driving,
                actions = measurementActions,
                modifier = Modifier.weight(1f),
            )
        } else if (wideBus) {
            SixteenChSummaryPanel(
                driving = driving,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
            ) {
                ChannelDraftPanel(
                    draft = draft,
                    selectedIndex = selectedIndex,
                    fallback2ch = fallback2ch,
                    onSelect = { selectedIndex = it },
                    modifier = Modifier.width(248.dp).fillMaxHeight(),
                )

                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FrequencyResponseChart(channel = channel, modifier = Modifier.weight(1f))
                    PhaseResponseChart(channel = channel, modifier = Modifier.weight(1f))
                }

                TuningEditPanel(
                    channel = channel,
                    editsLocked = editsLocked,
                    lockText = lockText,
                    draftApplied = draftApplied,
                    guardInfo = guardInfo,
                    onApplyDraft = onApplyDraft,
                    onResetDraft = onResetDraft,
                    onDraftChange = onDraftChange,
                    draft = draft,
                    modifier = Modifier.width(298.dp).fillMaxHeight(),
                )
            }
        }

        // ---------- 守卫回缩结果条（真实引擎 PresetGuard 同口径） ----------
        guardInfo?.takeIf { workbenchTab == 0 }?.let { info ->
            Spacer(Modifier.height(4.dp))
            GuardStrip(info = info, driving = driving)
        }

        // ---------- 测量文件导入预览条 ----------
        measurementImport.fileName?.takeIf { workbenchTab == 0 }?.let { fileName ->
            Spacer(Modifier.height(4.dp))
            MeasurementStrip(
                fileName = fileName,
                state = measurementImport,
                onDismiss = onDismissMeasurement,
            )
        }
    }
}

@Composable
private fun ChannelDraftPanel(
    draft: TuningDraft,
    selectedIndex: Int,
    fallback2ch: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "通道 · 12 路",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (fallback2ch) "2CH 回退态" else "3DA 12ch",
                style = AuroraType.caption,
                color = if (fallback2ch) AuroraColors.Warning else AuroraColors.Accent,
            )
        }
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            draft.channels.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pair.forEach { ch ->
                        val selected = ch.index == selectedIndex
                        val unavailable = fallback2ch && ch.index > 1
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(AuroraRadius.input))
                                .background(
                                    when {
                                        selected -> AuroraColors.Accent.copy(alpha = 0.16f)
                                        unavailable -> AuroraColors.Panel.copy(alpha = 0.30f)
                                        else -> AuroraColors.Panel.copy(alpha = 0.72f)
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                                    shape = RoundedCornerShape(AuroraRadius.input),
                                )
                                .clickable { onSelect(ch.index) }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "%02d".format(ch.index),
                                    style = AuroraType.caption,
                                    color = if (selected) AuroraColors.Accent else AuroraColors.TextDecoration,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = ch.name,
                                    style = AuroraType.label,
                                    color = when {
                                        unavailable -> AuroraColors.TextDecoration
                                        selected -> AuroraColors.TextPrimary
                                        else -> AuroraColors.TextSecondary
                                    },
                                    maxLines = 1,
                                )
                                Spacer(Modifier.weight(1f))
                                if (unavailable) {
                                    Text(text = "—", style = AuroraType.caption, color = AuroraColors.TextDecoration)
                                } else {
                                    if (ch.polarity < 0) {
                                        Text(text = "Ø", style = AuroraType.caption, color = AuroraColors.Warning)
                                        Spacer(Modifier.width(3.dp))
                                    }
                                    if (ch.eq10ActiveCount > 0) {
                                        Text(
                                            text = "EQ${ch.eq10ActiveCount}",
                                            style = AuroraType.caption,
                                            color = AuroraColors.TextTertiary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "12 路存在性已验证（p22 scan）；150 包 / 12ch 回采 / 30min 长稳未做",
            style = AuroraType.caption,
            color = AuroraColors.TextDecoration,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BusTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AuroraColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AuroraType.caption,
            color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
            maxLines = 1,
        )
    }
}

/**
 * 16ch 内部母线只读摘要（占位）：16 路 = 12 路主母线 B0–B11 + 4 路扩展 O0–O3。
 * 16ch 引擎尚未合入本包（主输出仍为 12ch 3DA）；口径已定「驻车可编辑、行车只读锁定」，
 * 本版按只读占位呈现，不提供任何可写控件。
 */
@Composable
private fun SixteenChSummaryPanel(
    driving: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AuroraRadius.panel)
    val buses = listOf(
        "B0" to "FL", "B1" to "FR", "B2" to "FC", "B3" to "LFE",
        "B4" to "BL", "B5" to "BR", "B6" to "SL", "B7" to "SR",
        "B8" to "TFL", "B9" to "TFR", "B10" to "TBL", "B11" to "TBR",
        "O0" to "上混扩展", "O1" to "上混扩展", "O2" to "上混扩展", "O3" to "上混扩展",
    )
    Column(
        modifier = modifier
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = 0.55f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .padding(AuroraSpacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "16ch 内部母线 · 只读摘要",
                style = AuroraType.title,
                color = AuroraColors.TextPrimary,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            StatusCapsule(text = "16ch 引擎未合入 · 只读占位", tone = StatusTone.Warning, showDot = false)
            Spacer(Modifier.width(AuroraSpacing.xs))
            StatusCapsule(
                text = if (driving) "行车锁定" else "驻车可编辑（待合入）",
                tone = if (driving) StatusTone.Warning else StatusTone.Neutral,
                showDot = false,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "主输出始终 12ch 3DA · 16ch 仅内部研究母线",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (driving) {
                "行车锁定：16ch 仅只读摘要，不提供编辑；16ch 引擎合入前保持占位。"
            } else {
                "驻车可编辑（已定口径）：16ch 引擎尚未合入本包，当前只读占位；合入后再开放母线编辑与 SpatialPreset。"
            },
            style = AuroraType.caption,
            color = if (driving) AuroraColors.Warning else AuroraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            buses.chunked(8).forEach { rowBuses ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowBuses.forEach { (bus, name) ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(AuroraRadius.input))
                                .background(AuroraColors.Deepest.copy(alpha = 0.45f))
                                .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(text = bus, style = AuroraType.label, color = AuroraColors.TextSecondary)
                            Text(
                                text = name,
                                style = AuroraType.caption,
                                color = AuroraColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(text = "— · 待接入", style = AuroraType.caption, color = AuroraColors.TextDecoration)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TuningEditPanel(
    channel: ChannelDraft,
    editsLocked: Boolean,
    lockText: String?,
    draftApplied: Boolean,
    guardInfo: GuardUiInfo?,
    onApplyDraft: () -> Unit,
    onResetDraft: () -> Unit,
    draft: TuningDraft,
    onDraftChange: (TuningDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    Column(
        modifier = modifier
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = 0.55f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "通道 %02d · ${channel.name}".format(channel.index),
                style = AuroraType.label,
                color = AuroraColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(
                text = if (draftApplied) "已下发" else "草稿 · 未下发",
                tone = if (draftApplied) StatusTone.Active else StatusTone.Neutral,
                showDot = false,
            )
        }
        if (lockText != null) {
            Text(
                text = lockText,
                style = AuroraType.caption,
                color = if (lockText.startsWith("行车")) AuroraColors.Warning else AuroraColors.TextTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(4.dp))
        // 路由/延时/极性回显 provisional：保留编辑功能，但禁止作为相位/延时结论
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatusCapsule(
                text = "延时/极性回显 provisional",
                tone = StatusTone.Warning,
                showDot = false,
            )
            Text(
                text = "禁止用于相位/延时结论",
                style = AuroraType.caption,
                color = AuroraColors.Warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = onApplyDraft,
                enabled = !editsLocked && !draftApplied,
                modifier = Modifier.weight(1f).height(32.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = if (draftApplied) "已应用到引擎" else "应用到引擎",
                    style = AuroraType.caption,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(AuroraRadius.input))
                    .background(AuroraColors.Panel.copy(alpha = 0.85f))
                    .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input))
                    .clickable(enabled = !editsLocked) { onResetDraft() }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "重置",
                    style = AuroraType.caption,
                    color = if (editsLocked) AuroraColors.TextDecoration else AuroraColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        ) {
            // 极性
            Row(
                modifier = Modifier.fillMaxWidth().height(30.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(text = "极性", style = AuroraType.caption, color = AuroraColors.TextTertiary)
                PolarityChip(
                    label = "+1 同相",
                    selected = channel.polarity >= 0,
                    enabled = !editsLocked,
                    onClick = {
                        onDraftChange(draft.updateChannel(channel.index) { it.withPolarity(1) })
                    },
                    modifier = Modifier.weight(1f),
                )
                PolarityChip(
                    label = "−1 反相",
                    selected = channel.polarity < 0,
                    enabled = !editsLocked,
                    onClick = {
                        onDraftChange(draft.updateChannel(channel.index) { it.withPolarity(-1) })
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // 延时
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "延时", style = AuroraType.caption, color = AuroraColors.TextTertiary)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "%.2f ms · %d samp @48k".format(channel.quantizedDelayMs, channel.delaySamples),
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton(
                    label = "−",
                    enabled = !editsLocked && channel.quantizedDelayMs > 0.0,
                    onClick = {
                        onDraftChange(
                            draft.updateChannel(channel.index) { it.withDelayMs(it.quantizedDelayMs - 0.5) },
                        )
                    },
                )
                CompactSlider(
                    value = channel.quantizedDelayMs.toFloat(),
                    range = 0f..20f,
                    enabled = !editsLocked,
                    onChange = { value ->
                        onDraftChange(draft.updateChannel(channel.index) { it.withDelayMs(value.toDouble()) })
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                StepButton(
                    label = "+",
                    enabled = !editsLocked && channel.quantizedDelayMs < 20.0,
                    onClick = {
                        onDraftChange(
                            draft.updateChannel(channel.index) { it.withDelayMs(it.quantizedDelayMs + 0.5) },
                        )
                    },
                )
            }

            // 增益
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "增益", style = AuroraType.caption, color = AuroraColors.TextTertiary)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "%+.1f dB".format(channel.gainDb),
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton(
                    label = "−",
                    enabled = !editsLocked && channel.gainDb > -12.0,
                    onClick = {
                        onDraftChange(draft.updateChannel(channel.index) { it.withGainDb(it.gainDb - 0.5) })
                    },
                )
                CompactSlider(
                    value = channel.gainDb.toFloat(),
                    range = -12f..6f,
                    enabled = !editsLocked,
                    onChange = { value ->
                        onDraftChange(draft.updateChannel(channel.index) { it.withGainDb(value.toDouble()) })
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                StepButton(
                    label = "+",
                    enabled = !editsLocked && channel.gainDb < 6.0,
                    onClick = {
                        onDraftChange(draft.updateChannel(channel.index) { it.withGainDb(it.gainDb + 0.5) })
                    },
                )
            }

            // 10 段 cabin10 主 EQ（与引擎 CurveResponse.cabin10Bands / PresetGuard 同口径）
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "10 段 EQ · cabin10（${channel.eq10ActiveCount}/10 非零）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "±0.5 dB",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                )
            }
            Cabin10.HZ.indices.forEach { bandIndex ->
                val gains = Cabin10.normalized(channel.eq10)
                val requested = gains[bandIndex]
                val applied = guardInfo?.appliedGain(channel.index, bandIndex)
                Eq10BandRow(
                    bandIndex = bandIndex,
                    hz = Cabin10.HZ[bandIndex],
                    type = Cabin10.typeLabel(bandIndex),
                    gainDb = requested,
                    appliedDb = applied?.takeIf { draftApplied && abs(it - requested) > 1e-6 },
                    enabled = !editsLocked,
                    onChange = { delta ->
                        onDraftChange(
                            draft.updateChannel(channel.index) { it.withEq10Delta(bandIndex, delta) },
                        )
                    },
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "引擎当前仅 FL/FR 进入 DSP；其余通道参数随预设下发保留",
                style = AuroraType.caption,
                color = AuroraColors.TextDecoration,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun Eq10BandRow(
    bandIndex: Int,
    hz: Double,
    type: String,
    gainDb: Double,
    appliedDb: Double?,
    enabled: Boolean,
    onChange: (Double) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = type,
            style = AuroraType.caption,
            color = AuroraColors.Accent,
            modifier = Modifier.width(20.dp),
        )
        Text(
            text = Cabin10.freqLabel(hz),
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            modifier = Modifier.width(40.dp),
        )
        StepButton(
            label = "−",
            enabled = enabled && gainDb > Cabin10.MIN_GAIN_DB,
            onClick = { onChange(-0.5) },
            modifier = Modifier.size(24.dp),
        )
        if (appliedDb != null) {
            Text(
                text = "%+.1f→%+.1f".format(gainDb, appliedDb),
                style = AuroraType.caption,
                color = AuroraColors.Warning,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                text = "%+.1f".format(gainDb),
                style = AuroraType.caption,
                color = if (abs(gainDb) < 0.05) AuroraColors.TextTertiary else AuroraColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        }
        StepButton(
            label = "+",
            enabled = enabled && gainDb < Cabin10.MAX_GAIN_DB,
            onClick = { onChange(0.5) },
            modifier = Modifier.size(24.dp),
        )
    }
}

/** 守卫回缩结果条：通过时显示峰值/模态/侧段；回缩时列出原始命中与第一段回缩前后增益。 */
@Composable
private fun GuardStrip(
    info: GuardUiInfo,
    driving: Boolean,
) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    val okTone = info.rawOk && !driving
    val firstShrink = info.shrink.firstOrNull()
    val detail = buildString {
        append("峰值 %+.1f · 模态 %+.1f · 侧段 %+.1f dB".format(
            info.appliedReport.maxPeakDb,
            info.appliedReport.modalMaxDb,
            info.appliedReport.sideWorstDb,
        ))
        if (!info.rawOk) {
            append(" · 原始命中：").append(info.rawReport.hits.take(2).joinToString("；").ifBlank { "超限" })
            if (firstShrink != null) {
                append(" · 回缩示例：ch%02d %s %+.1f→%+.1f".format(
                    firstShrink.channelIndex,
                    Cabin10.freqLabel(firstShrink.freqHz),
                    firstShrink.requestedDb,
                    firstShrink.appliedDb,
                ))
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(shape)
            .background(
                if (okTone) AuroraColors.Panel.copy(alpha = 0.55f)
                else AuroraColors.Warning.copy(alpha = 0.10f)
            )
            .border(
                1.dp,
                if (okTone) AuroraColors.Hairline else AuroraColors.Warning.copy(alpha = 0.35f),
                shape,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusCapsule(
            text = info.label,
            tone = if (okTone) StatusTone.Active else StatusTone.Warning,
            showDot = false,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "${info.presetName} · $detail",
            style = AuroraType.caption,
            color = if (okTone) AuroraColors.TextSecondary else AuroraColors.Warning,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PolarityChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(
                if (selected) AuroraColors.Accent.copy(alpha = 0.18f) else AuroraColors.Panel.copy(alpha = 0.72f)
            )
            .border(
                1.dp,
                if (selected) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AuroraType.caption,
            color = when {
                !enabled && !selected -> AuroraColors.TextDecoration
                selected -> AuroraColors.Accent
                else -> AuroraColors.TextSecondary
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun StepButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = if (enabled) 0.90f else 0.30f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AuroraType.label,
            color = if (enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration,
        )
    }
}

/** 紧凑滑条：点按轨道即可设值，避免 Material3 Slider 的 48 dp 最小热区把面板撑高。 */
@Composable
private fun CompactSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(24.dp)
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val width = size.width.toFloat()
                    if (width > 0f) {
                        val f = (offset.x / width).coerceIn(0f, 1f)
                        onChange(range.start + span * f)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (enabled) 0.14f else 0.06f))
        )
        if (fraction > 0.002f) {
            Row(
                modifier = Modifier.fillMaxWidth(fraction),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (enabled) AuroraColors.Accent else AuroraColors.TextDecoration)
                )
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration)
                )
            }
        } else {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration)
            )
        }
    }
}

@Composable
private fun MeasurementStrip(
    fileName: String,
    state: MeasurementImportUiState,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    val result = state.result
    val preview = (result as? MeasurementParseResult.Preview)?.preview
    val failed = result as? MeasurementParseResult.Failed
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = 0.60f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = AuroraIcons.Import,
            contentDescription = null,
            tint = AuroraColors.Accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = fileName,
            style = AuroraType.caption,
            color = AuroraColors.TextPrimary,
            maxLines = 1,
        )
        Spacer(Modifier.width(AuroraSpacing.sm))
        val summary = when {
            state.loading -> "解析中…"
            preview != null -> preview.summary + " · " + (preview.issues.firstOrNull() ?: "无告警")
            failed != null -> "解析失败：${failed.message}"
            state.fileName == null -> "未选择文件"
            else -> "未解析"
        }
        Text(
            text = summary,
            style = AuroraType.caption,
            color = if (failed != null) AuroraColors.Warning else AuroraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (preview != null && preview.issues.size > 1) {
            Spacer(Modifier.width(6.dp))
            StatusCapsule(
                text = "${preview.issues.size} 条提示",
                tone = StatusTone.Warning,
                showDot = false,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "关闭",
            style = AuroraType.caption,
            color = AuroraColors.Accent,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}
