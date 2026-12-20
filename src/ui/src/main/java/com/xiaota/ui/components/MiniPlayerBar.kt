package com.xiaota.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.GlassLevel
import com.xiaota.ui.design.GlassSurface

/**
 * 迷你播放条展示模型。由播放核心（后续 :core）映射，不在此层依赖引擎/播放器类型。
 */
@Immutable
data class MiniPlayerUiState(
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean,
)

/**
 * 迷你播放条：封面 56 dp、歌名一行、播放/暂停、下一首；点击封面或标题展开播放页。
 * 玻璃材质与迷你播放器的交互节奏参考 QsMusic（MIT），实现为独立编写，未拷贝其源码，
 * 声明见模块内 NOTICE-QsMusic.md。
 */
@Composable
fun MiniPlayerBar(
    state: MiniPlayerUiState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    glassLevel: GlassLevel = GlassLevel.Parking,
    driving: Boolean = false,
) {
    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .height(CarMetrics.miniPlayerHeight),
        level = glassLevel,
        shape = RoundedCornerShape(AuroraRadius.card),
        contentPadding = PaddingValues(horizontal = AuroraSpacing.sm),
        driving = driving,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuroraCoverPlaceholder(
                modifier = Modifier
                    .size(56.dp)
                    .clickable(onClick = onExpand),
                shape = RoundedCornerShape(AuroraRadius.image),
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onExpand),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = state.title,
                    style = AuroraType.title,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.subtitle,
                    style = AuroraType.label,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(CarMetrics.touchTarget),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) AuroraIcons.Pause else AuroraIcons.Play,
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    tint = AuroraColors.TextPrimary,
                )
            }
            IconButton(
                onClick = onNext,
                modifier = Modifier.size(CarMetrics.touchTarget),
            ) {
                Icon(
                    imageVector = AuroraIcons.SkipNext,
                    contentDescription = "下一首",
                    tint = AuroraColors.TextPrimary,
                )
            }
        }
    }
}
