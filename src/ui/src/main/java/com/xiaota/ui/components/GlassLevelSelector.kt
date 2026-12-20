package com.xiaota.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.GlassLevel

/**
 * 玻璃三档选择器（驻车 / 行车 / 关）。驻车档同时代表驻车观感，
 * 行车档触发降级（关模糊、锁定深度调音）。
 */
@Composable
fun GlassLevelSelector(
    current: GlassLevel,
    onSelect: (GlassLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(AuroraColors.Overlay.copy(alpha = 0.55f))
            .border(1.dp, AuroraColors.Hairline, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassLevel.entries.forEach { level ->
            val selected = level == current
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (selected) AuroraColors.Accent.copy(alpha = 0.18f) else Color.Transparent
                    )
                    .clickable { onSelect(level) }
                    .padding(horizontal = AuroraSpacing.sm, vertical = 9.dp),
            ) {
                Text(
                    text = label(level),
                    style = AuroraType.caption,
                    color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun label(level: GlassLevel): String = when (level) {
    GlassLevel.Parking -> "驻车"
    GlassLevel.Driving -> "行车"
    GlassLevel.Off -> "关"
}
