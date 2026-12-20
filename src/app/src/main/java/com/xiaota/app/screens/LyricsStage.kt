package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.core.player.TimedLyricLine
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.MotionSpec

/**
 * 行级歌词舞台：按播放进度整行高亮（不做逐字扫光），并保持当前行在视口内。
 * 驻车用滚动动画定位；行车态重动效归零（[MotionSpec.effectiveDuration]），瞬时定位。
 */
@Composable
fun LyricsStage(
    lines: List<TimedLyricLine>,
    positionMs: Long,
    driving: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeIndex = remember(lines, positionMs) {
        lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    val animateScroll = MotionSpec.effectiveDuration(MotionSpec.local, driving) > 0

    LaunchedEffect(activeIndex, animateScroll) {
        if (lines.isEmpty()) return@LaunchedEffect
        val target = (activeIndex - 2).coerceAtLeast(0)
        if (animateScroll) listState.animateScrollToItem(target) else listState.scrollToItem(target)
    }

    if (lines.isEmpty()) {
        Text(
            text = "暂无歌词（音源未返回 LRC）",
            style = AuroraType.body,
            color = AuroraColors.TextTertiary,
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = AuroraSpacing.sm),
    ) {
        itemsIndexed(lines) { index, line ->
            val active = index == activeIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(22.dp)
                        .clip(CircleShape)
                        .background(if (active) AuroraColors.Accent else Color.Transparent)
                )
                Spacer(Modifier.width(AuroraSpacing.sm))
                Text(
                    text = line.text,
                    style = if (active) AuroraType.title else AuroraType.body,
                    color = if (active) AuroraColors.TextPrimary else AuroraColors.TextPrimary.copy(alpha = 0.45f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
