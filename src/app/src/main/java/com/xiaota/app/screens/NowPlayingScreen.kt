package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.app.PlaceholderData
import com.xiaota.app.PlaceholderTrack
import com.xiaota.ui.components.AuroraCoverPlaceholder
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics

/**
 * Now Playing 静态壳：左侧 42% 封面 + 曲目信息，右侧 58% 歌词舞台，底部通栏传输条。
 * 布局全部按可用高度自适应（42/58 权重 + BoxWithConstraints 取方形封面），
 * 在 2560×1440 安全带内不溢出。
 */
@Composable
fun NowPlayingScreen(
    track: PlaceholderTrack,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xl),
        ) {
            Column(Modifier.weight(42f).fillMaxHeight()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val side = minOf(maxWidth, maxHeight)
                    AuroraCoverPlaceholder(
                        modifier = Modifier
                            .size(side)
                            .align(Alignment.CenterStart),
                        shape = RoundedCornerShape(AuroraRadius.card),
                    )
                }

                Spacer(Modifier.height(AuroraSpacing.sm))
                Text(
                    text = track.title,
                    style = AuroraType.headline,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.artist,
                        style = AuroraType.body,
                        color = AuroraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(AuroraSpacing.xs))
                    StatusCapsule(text = track.source, showDot = false)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs)) {
                    StatusCapsule(text = track.quality, showDot = false)
                    StatusCapsule(text = track.album, showDot = false)
                }
            }

            LyricsPlaceholder(Modifier.weight(58f).fillMaxHeight())
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        NowPlayingTransport(
            isPlaying = isPlaying,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
        )
    }
}

@Composable
private fun LyricsPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PlaceholderData.lyrics.forEachIndexed { index, line ->
                val active = index == PlaceholderData.activeLyricIndex
                Text(
                    text = line,
                    style = if (active) AuroraType.title else AuroraType.body,
                    color = if (active) {
                        AuroraColors.TextPrimary
                    } else {
                        AuroraColors.TextPrimary.copy(alpha = 0.45f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        StatusCapsule(text = "歌词占位 · LRC/TTML 待接入", showDot = false)
    }
}

@Composable
private fun NowPlayingTransport(
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "01:12", style = AuroraType.caption, color = AuroraColors.TextTertiary)
            Spacer(Modifier.width(AuroraSpacing.sm))
            ProgressTrack(
                modifier = Modifier.weight(1f),
                progress = 0.38f,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(text = "-02:31", style = AuroraType.caption, color = AuroraColors.TextTertiary)
        }

        Spacer(Modifier.height(AuroraSpacing.xs))

        Row(verticalAlignment = Alignment.CenterVertically) {
            TransportIconButton(AuroraIcons.SkipPrevious, "上一首", onPrevious)
            Spacer(Modifier.width(AuroraSpacing.md))
            PlayPauseButton(isPlaying = isPlaying, onClick = onPlayPause)
            Spacer(Modifier.width(AuroraSpacing.md))
            TransportIconButton(AuroraIcons.SkipNext, "下一首", onNext)
            Spacer(Modifier.weight(1f))
            StatusCapsule(text = "12CH · 48K · 7.1.4", tone = StatusTone.Active)
        }
    }
}

@Composable
private fun ProgressTrack(modifier: Modifier = Modifier, progress: Float) {
    Box(
        modifier = modifier.height(16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        )
        Row(
            modifier = Modifier.fillMaxWidth(progress),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(AuroraColors.Accent)
            )
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(AuroraColors.TextPrimary)
            )
        }
    }
}

@Composable
private fun PlayPauseButton(isPlaying: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(CarMetrics.primaryControlSize)
            .clip(CircleShape)
            .background(AuroraColors.Accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) AuroraIcons.Pause else AuroraIcons.Play,
            contentDescription = if (isPlaying) "暂停" else "播放",
            tint = AuroraColors.Deepest,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun TransportIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(CarMetrics.touchTarget),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = AuroraColors.TextPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}
