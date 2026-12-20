package com.xiaota.app.screens

import androidx.compose.foundation.layout.Arrangement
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
import com.xiaota.ui.components.AuroraCoverPlaceholder
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.GlassLevel
import com.xiaota.ui.design.GlassSurface

/** 资料库占位页：本地曲库 / 歌单 / 专辑 / 艺人四个入口，暂不接数据。 */
@Composable
fun LibraryScreen(
    glassLevel: GlassLevel,
    modifier: Modifier = Modifier,
) {
    val sections = listOf("本地曲库", "歌单", "专辑", "艺人")

    Column(modifier.fillMaxSize()) {
        Text(
            text = "统一搜索 · 来源筛选 · 占位数据（未接曲库）",
            style = AuroraType.body,
            color = AuroraColors.TextSecondary,
        )
        Spacer(Modifier.height(AuroraSpacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "浏览",
                style = AuroraType.label,
                color = AuroraColors.TextTertiary,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "4 个入口 · 待接入",
                style = AuroraType.caption,
                color = AuroraColors.TextDecoration,
            )
        }
        Spacer(Modifier.height(AuroraSpacing.xs))

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.gutter),
        ) {
            sections.forEach { name ->
                GlassSurface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    level = glassLevel,
                    contentPadding = PaddingValues(AuroraSpacing.md),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        AuroraCoverPlaceholder(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(AuroraRadius.image),
                        )
                        Spacer(Modifier.height(AuroraSpacing.sm))
                        Text(
                            text = name,
                            style = AuroraType.title,
                            color = AuroraColors.TextPrimary,
                        )
                        Text(
                            text = "占位 · 待接入",
                            style = AuroraType.caption,
                            color = AuroraColors.TextTertiary,
                        )
                    }
                }
            }
        }
    }
}
