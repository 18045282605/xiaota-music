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
import com.xiaota.ui.design.DriveMode

/**
 * 行车 / 驻车切换（模拟入口，真实车速/挡位信号接入后替换）。
 * 切到行车会触发降级：默认关玻璃、关模糊与重动效、禁横滑；切回驻车恢复驻车玻璃。
 */
@Composable
fun DriveModeToggle(
    current: DriveMode,
    onSelect: (DriveMode) -> Unit,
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
        DriveMode.entries.forEach { mode ->
            val selected = mode == current
            val activeColor = if (mode == DriveMode.Driving) AuroraColors.Warning else AuroraColors.Accent
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (selected) activeColor.copy(alpha = 0.18f) else Color.Transparent
                    )
                    .clickable { onSelect(mode) }
                    .padding(horizontal = AuroraSpacing.sm, vertical = 9.dp),
            ) {
                Text(
                    text = if (mode == DriveMode.Driving) "行车" else "驻车",
                    style = AuroraType.caption,
                    color = if (selected) activeColor else AuroraColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}
