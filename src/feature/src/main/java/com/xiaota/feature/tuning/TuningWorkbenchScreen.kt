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
import com.xiaota.core.tuning.ChannelDraft
import com.xiaota.core.tuning.MAX_PEQ_BANDS
import com.xiaota.core.tuning.MeasurementParseResult
import com.xiaota.core.tuning.PeqBandDraft
import com.xiaota.core.tuning.TuningDraft
import com.xiaota.core.tuning.addPeqBand
import com.xiaota.core.tuning.removePeqBand
import com.xiaota.core.tuning.withDelayMs
import com.xiaota.core.tuning.withGainDb
import com.xiaota.core.tuning.withPeqGain
import com.xiaota.core.tuning.withPolarity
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
 * 调音工作台（按 docs/调音数据模型_v1.md 的骨架）：
 * - 左：12 路通道列表；路由为 STEREO_2CH 时进入「2ch 回退态」（仅 FL/FR 可用，其余置灰、编辑只读）；
 * - 中：频响 / 相位示意图（占位模型，随 PEQ/延时/极性变化）；
 * - 右：PEQ / 延时 / 极性的本地草稿编辑骨架（未下发给引擎）；
 * - 顶：预设切换 + 引擎自检 + 测量文件导入与解析预览（解析器为 stub）。
 * 行车降级：编辑与自检锁死、导入入口置灰，仅保留预设切换。
 */
@Composable
fun TuningWorkbenchScreen(
    engine: EngineUiState,
    draft: TuningDraft,
    measurementImport: MeasurementImportUiState = MeasurementImportUiState(),
    onSelectPreset: (String) -> Unit = {},
    onRunSelfTest: () -> Unit = {},
    onDraftChange: (TuningDraft) -> Unit = {},
    onRequestMeasurementFile: () -> Unit = {},
    onDismissMeasurement: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedIndex by rememberSaveable { mutableStateOf(0) }
    // 12ch 主工作台 / 16ch 内部母线摘要（16ch 引擎未合入，本版只读占位；口径：驻车可编辑、行车只读锁定）
    var wideBus by rememberSaveable { mutableStateOf(false) }
    val channel = draft.channel(selectedIndex)
    val driving = engine.driving
    val fallback2ch = engine.status.route == OutputRoute.STEREO_2CH
    val editsLocked = driving || fallback2ch || !engine.ready
    val lockText = when {
        driving -> "行车锁定：调音编辑与自检已禁用，仅保留预设切换"
        !engine.ready -> "引擎未就绪：当前为只读草稿"
        fallback2ch -> "2ch 回退态：3DA 12 路未启用，12 路草稿只读展示"
        else -> null
    }
    val statusText = engine.selfTest?.let { report ->
        val head = "自检：${if (report.passed) "通过" else "未通过"}"
        val degraded = if (report.degraded) " · degraded" else ""
        "$head$degraded · ${report.details.firstOrNull().orEmpty()}"
    } ?: engine.degradedReason?.let { "降级：$it" }
        ?: "驻车时可自检；预设切换行车态也可用"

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

        // ---------- 预设 + 自检/降级摘要 ----------
        Row(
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

        // ---------- 主体：12ch 通道列表 / 曲线 / 编辑骨架，或 16ch 只读摘要 ----------
        if (wideBus) {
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
                    onDraftChange = onDraftChange,
                    draft = draft,
                    modifier = Modifier.width(298.dp).fillMaxHeight(),
                )
            }
        }

        // ---------- 测量文件导入预览条 ----------
        measurementImport.fileName?.let { fileName ->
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
                                    if (ch.peq.isNotEmpty()) {
                                        Text(
                                            text = "EQ${ch.peq.size}",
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
            StatusCapsule(text = "草稿 · 未下发", showDot = false)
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

            // PEQ
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PEQ · 峰值/架式",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${channel.peq.size}/$MAX_PEQ_BANDS",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AuroraColors.Panel.copy(alpha = 0.85f))
                        .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(8.dp))
                        .clickable(enabled = !editsLocked && channel.peq.size < MAX_PEQ_BANDS) {
                            onDraftChange(draft.updateChannel(channel.index) { it.addPeqBand() })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AuroraIcons.Plus,
                        contentDescription = "添加 PEQ 段",
                        tint = if (!editsLocked && channel.peq.size < MAX_PEQ_BANDS) AuroraColors.Accent
                        else AuroraColors.TextDecoration,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (channel.peq.isEmpty()) {
                Text(
                    text = "无 PEQ 段；点 + 添加（占位草稿，未下发给引擎）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            channel.peq.forEach { band ->
                PeqBandRow(
                    band = band,
                    enabled = !editsLocked,
                    onChangeGain = { delta ->
                        onDraftChange(
                            draft.updateChannel(channel.index) { it.withPeqGain(band.id, band.gainDb + delta) },
                        )
                    },
                    onRemove = {
                        onDraftChange(draft.updateChannel(channel.index) { it.removePeqBand(band.id) })
                    },
                )
            }
        }
    }
}

@Composable
private fun PeqBandRow(
    band: PeqBandDraft,
    enabled: Boolean,
    onChangeGain: (Double) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = band.type.label,
            style = AuroraType.caption,
            color = AuroraColors.Accent,
            modifier = Modifier.width(22.dp),
        )
        Text(
            text = "%.0f Hz".format(band.fcHz),
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            modifier = Modifier.width(56.dp),
        )
        StepButton(
            label = "−",
            enabled = enabled,
            onClick = { onChangeGain(-0.5) },
            modifier = Modifier.size(26.dp),
        )
        Text(
            text = "%+.1f".format(band.gainDb),
            style = AuroraType.caption,
            color = AuroraColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp),
        )
        StepButton(
            label = "+",
            enabled = enabled,
            onClick = { onChangeGain(0.5) },
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AuroraIcons.Remove,
                contentDescription = "删除 PEQ 段",
                tint = if (enabled) AuroraColors.TextTertiary else AuroraColors.TextDecoration,
                modifier = Modifier.size(12.dp),
            )
        }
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
