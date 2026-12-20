package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiaota.app.PlaceholderData
import com.xiaota.core.player.PlaybackState
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.engine.PresetEntry
import com.xiaota.feature.engine.SoundEffectEntry
import com.xiaota.ui.components.AuroraCoverPlaceholder
import com.xiaota.ui.components.GlassLevelSelector
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.GlassLevel

/**
 * Now Playing：左侧 36% 封面 + 曲目/音源/音质，右侧 64% 歌词舞台（仍为占位），
 * 底部通栏传输条。曲目与进度来自 [PlaybackState]（ExoPlayer + 三源取流）。
 */
@Composable
fun NowPlayingScreen(
    state: PlaybackState,
    glassLevel: GlassLevel,
    onGlassLevelChange: (GlassLevel) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    engine: EngineUiState,
    onToggleSoundEffect: () -> Unit,
    onNextPreset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.track ?: state.requested
    val subtitle = when {
        track == null -> "在资料库搜索后点歌"
        track.artistText.isNotEmpty() -> track.artistText
        else -> track.source.label
    }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xl),
        ) {
            Column(Modifier.weight(36f).fillMaxHeight()) {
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
                    text = track?.title ?: "未选择曲目",
                    style = AuroraType.headline,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = AuroraType.body,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(AuroraSpacing.xs))

                Row(horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs)) {
                    track?.let {
                        StatusCapsule(text = it.source.label, showDot = false)
                    }
                    if (state.quality.isNotEmpty()) {
                        StatusCapsule(text = state.quality, showDot = false)
                    }
                }

                // 换源/试听/解析中单独一行，最多三枚，左栏宽度内不会溢出
                if (state.usedFallback || state.trialSeconds > 0 || state.resolving) {
                    Spacer(Modifier.height(AuroraSpacing.xxs))
                    Row(horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs)) {
                        if (state.usedFallback) {
                            StatusCapsule(text = "已换源", tone = StatusTone.Warning, showDot = false)
                        }
                        if (state.trialSeconds > 0) {
                            StatusCapsule(
                                text = "试听 ${state.trialSeconds}s",
                                tone = StatusTone.Warning,
                                showDot = false,
                            )
                        }
                        if (state.resolving) {
                            StatusCapsule(text = "解析中…", tone = StatusTone.Active, showDot = false)
                        }
                    }
                }

                state.error?.let { message ->
                    Spacer(Modifier.height(AuroraSpacing.xs))
                    Text(
                        text = message,
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(AuroraSpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
                ) {
                    SoundEffectEntry(
                        enabled = engine.soundEffectEnabled,
                        active = engine.ready,
                        onToggle = onToggleSoundEffect,
                        modifier = Modifier.weight(1f),
                    )
                    PresetEntry(
                        presetName = engine.activePresetName,
                        active = engine.ready,
                        onNext = onNextPreset,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Column(Modifier.weight(64f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "歌词 · 占位",
                        style = AuroraType.caption,
                        color = AuroraColors.TextDecoration,
                    )
                    Spacer(Modifier.weight(1f))
                    GlassLevelSelector(
                        current = glassLevel,
                        onSelect = onGlassLevelChange,
                    )
                }

                Spacer(Modifier.height(AuroraSpacing.xs))
                LyricsStage(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        NowPlayingTransport(
            state = state,
            onPlayPause = onPlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onSeek = onSeek,
        )
    }
}

@Composable
private fun LyricsStage(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))
        PlaceholderData.lyrics.forEachIndexed { index, line ->
            val active = index == PlaceholderData.activeLyricIndex
            Row(
                modifier = Modifier.fillMaxWidth(),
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
            if (index != PlaceholderData.lyrics.lastIndex) {
                Spacer(Modifier.height(14.dp))
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun NowPlayingTransport(
    state: PlaybackState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val duration = state.durationMs
    val fraction = if (duration > 0L) {
        (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatMs(state.positionMs),
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            ProgressTrack(
                modifier = Modifier.weight(1f),
                progress = fraction,
                onSeekFraction = { tapped ->
                    if (duration > 0L) onSeek((duration * tapped).toLong())
                },
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(
                text = if (duration > 0L) formatMs(duration) else "--:--",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.xs))

        Row(verticalAlignment = Alignment.CenterVertically) {
            TransportIconButton(AuroraIcons.SkipPrevious, "上一首", onPrevious)
            Spacer(Modifier.width(AuroraSpacing.md))
            PlayPauseButton(isPlaying = state.isPlaying, onClick = onPlayPause)
            Spacer(Modifier.width(AuroraSpacing.md))
            TransportIconButton(AuroraIcons.SkipNext, "下一首", onNext)
            Spacer(Modifier.weight(1f))
            state.track?.let {
                StatusCapsule(text = "${it.source.label} · 直链", tone = StatusTone.Active)
            }
        }
    }
}

@Composable
private fun ProgressTrack(
    modifier: Modifier = Modifier,
    progress: Float,
    onSeekFraction: (Float) -> Unit,
) {
    Box(
        modifier = modifier
            .height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val width = size.width.toFloat()
                    if (width > 0f) onSeekFraction((offset.x / width).coerceIn(0f, 1f))
                }
            },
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
    icon: ImageVector,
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

private fun formatMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
