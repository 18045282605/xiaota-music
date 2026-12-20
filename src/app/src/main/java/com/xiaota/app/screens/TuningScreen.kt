package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.GlassLevel
import com.xiaota.ui.design.GlassSurface

/**
 * 调音工作台占位页：12 通道名 + 三个入口卡片，
 * 通道条 / EQ 曲线 / 自动调音 / 测量向导由后续迭代（或可视化人力）承接。
 */
@Composable
fun TuningScreen(
    glassLevel: GlassLevel,
    driving: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "12 通道 · 预设 / 测量 / A-B · 占位",
                style = AuroraType.body,
                color = AuroraColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(
                text = if (driving) "行车锁定" else "驻车可编辑",
                tone = if (driving) StatusTone.Warning else StatusTone.Active,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.sm))
        ChannelMatrix(Modifier.fillMaxWidth())
        Spacer(Modifier.height(AuroraSpacing.sm))

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.md),
        ) {
            TuningEntry(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                level = glassLevel,
                title = "预设",
                caption = if (driving) "行车可切换已保存预设" else "预设切换 · 占位",
                warning = false,
            )
            TuningEntry(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                level = glassLevel,
                title = "测量",
                caption = if (driving) "深度编辑需驻车" else "逐通道测试音 · 占位",
                warning = driving,
            )
            TuningEntry(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                level = glassLevel,
                title = "A-B",
                caption = if (driving) "深度编辑需驻车" else "等响对比 · 占位",
                warning = driving,
            )
        }
    }
}

@Composable
private fun TuningEntry(
    modifier: Modifier,
    level: GlassLevel,
    title: String,
    caption: String,
    warning: Boolean,
) {
    GlassSurface(
        modifier = modifier,
        level = level,
        contentPadding = PaddingValues(AuroraSpacing.md),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text(
                text = title,
                style = AuroraType.title,
                color = AuroraColors.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = caption,
                style = AuroraType.caption,
                color = if (warning) AuroraColors.Warning else AuroraColors.TextTertiary,
            )
        }
    }
}

@Composable
private fun ChannelMatrix(modifier: Modifier = Modifier) {
    // 通道顺序按已验证的 12ch mask bit 升序（docs §2.2）
    val channels = listOf("FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR")

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        channels.chunked(6).forEach { rowChannels ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
            ) {
                rowChannels.forEach { channel ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(AuroraRadius.input))
                            .background(AuroraColors.Panel)
                            .border(
                                width = 1.dp,
                                color = AuroraColors.Hairline,
                                shape = RoundedCornerShape(AuroraRadius.input),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = channel,
                            style = AuroraType.label,
                            color = AuroraColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}
