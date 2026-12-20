package com.xiaota.feature.tuning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.engine.api.EngineSpec
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.GlassLevel

/**
 * 调音工作台骨架：预设选择 + 12ch 输出（只读）+ 16ch 内部母线（置灰、不暴露输入）+ 引擎自检。
 * 行车降级：自检与深度编辑入口锁死，只保留预设切换；引擎没开起来时全部入口置灰并显示回退原因。
 */
@Composable
fun TuningWorkbenchScreen(
    engine: EngineUiState,
    glassLevel: GlassLevel,
    onSelectPreset: (String) -> Unit,
    onRunSelfTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val driving = engine.driving || glassLevel == GlassLevel.Driving

    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "12ch 输出 · 预设 / 自检 · 占位",
                style = AuroraType.body,
                color = AuroraColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(
                text = engine.routeLabel,
                tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
            )
            Spacer(Modifier.width(AuroraSpacing.xs))
            StatusCapsule(
                text = if (driving) "行车锁定" else "驻车可编辑",
                tone = if (driving) StatusTone.Warning else StatusTone.Neutral,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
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

        Spacer(Modifier.height(AuroraSpacing.xs))
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            ChannelPanel(
                title = "12ch 输出 · 只读",
                names = EngineSpec.CHANNEL_NAMES,
                perRow = 6,
                dimmed = false,
                modifier = Modifier.weight(1f),
            )
            ChannelPanel(
                title = "16ch 内部母线 · 未开放输入",
                names = List(16) { "CH%02d".format(it + 1) },
                perRow = 8,
                dimmed = true,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onRunSelfTest,
                enabled = engine.ready && !driving,
                modifier = Modifier.height(44.dp),
            ) {
                Text(text = if (driving) "自检需驻车" else "引擎自检")
            }
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(
                text = engine.selfTest?.let { report ->
                    "自检：${if (report.passed) "通过" else "未通过"} · ${report.details.firstOrNull().orEmpty()}"
                } ?: engine.status.fallbackReason?.let { "回退：$it" }
                    ?: "驻车时可运行自检；预设切换行车态也可用",
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 通道面板：纯展示，不接收输入；[dimmed] 用于 16ch 内部母线置灰。 */
@Composable
private fun ChannelPanel(
    title: String,
    names: List<String>,
    perRow: Int,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = AuroraType.caption,
            color = if (dimmed) AuroraColors.TextDecoration else AuroraColors.TextTertiary,
        )
        names.chunked(perRow).forEach { row ->
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.forEach { name ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(AuroraRadius.input))
                            .background(AuroraColors.Panel.copy(alpha = if (dimmed) 0.35f else 0.72f))
                            .border(1.dp, AuroraColors.Hairline, RoundedCornerShape(AuroraRadius.input)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = name,
                            style = AuroraType.caption,
                            color = if (dimmed) AuroraColors.TextDecoration else AuroraColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
