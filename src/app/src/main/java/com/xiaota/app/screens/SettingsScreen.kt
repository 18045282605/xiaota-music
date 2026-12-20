package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.GlassLevel

/** 设置占位页：外观 / 音源 / 路由诊断 / 许可证，全部为静态文案。 */
@Composable
fun SettingsScreen(
    glassLevel: GlassLevel,
    modifier: Modifier = Modifier,
) {
    val rows = listOf(
        "外观 · 玻璃档位" to "驻车 / 行车 / 关（v0 近似材质）",
        "音源管理" to "本地与三音源统一入口 · 占位",
        "音频路由诊断" to "12CH 3DA / STEREO FALLBACK · 占位",
        "关于与许可证" to "参考 QsMusic（MIT）；不引入 GPL/AGPL",
    )

    Column(modifier.fillMaxSize()) {
        Text(
            text = "外观 / 音源 / 诊断 / 许可证 · 占位",
            style = AuroraType.body,
            color = AuroraColors.TextSecondary,
        )
        Spacer(Modifier.height(AuroraSpacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            rows.forEach { (title, description) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = if (glassLevel == GlassLevel.Off) 1f else 0.72f))
                        .padding(horizontal = AuroraSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = AuroraType.title,
                        color = AuroraColors.TextPrimary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(AuroraSpacing.md))
                    Text(
                        text = description,
                        style = AuroraType.label,
                        color = AuroraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Text(
            text = "v0 · 未接播放核心与引擎，所有状态为占位",
            style = AuroraType.caption,
            color = AuroraColors.TextDecoration,
        )
    }
}
