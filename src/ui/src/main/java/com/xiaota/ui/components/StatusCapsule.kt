package com.xiaota.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/** 状态语义：Neutral 辅助信息、Active 有效链路、Warning 降级/异常。 */
enum class StatusTone {
    Neutral,
    Active,
    Warning,
}

/**
 * 状态胶囊：输出路由（`12CH · 48K · 7.1.4` / `STEREO FALLBACK`）、
 * 音源 badge、行车锁提示等共用。语义色只给圆点与文字，不刷色块。
 */
@Composable
fun StatusCapsule(
    text: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.Neutral,
    showDot: Boolean = true,
) {
    val tint: Color = when (tone) {
        StatusTone.Neutral -> AuroraColors.TextSecondary
        StatusTone.Active -> AuroraColors.Accent
        StatusTone.Warning -> AuroraColors.Warning
    }

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.12f))
            .border(1.dp, AuroraColors.Hairline, CircleShape)
            .padding(horizontal = AuroraSpacing.sm, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showDot) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
        Text(
            text = text,
            style = AuroraType.caption,
            color = tint,
            maxLines = 1,
        )
    }
}
