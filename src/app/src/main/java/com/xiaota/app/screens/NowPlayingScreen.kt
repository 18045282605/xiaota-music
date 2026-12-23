package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.AudioQuality
import com.aurora06.source.Track
import com.xiaota.core.player.PlaybackState
import com.xiaota.core.player.QualityPolicy
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.engine.PresetEntry
import com.xiaota.feature.engine.SoundEffectEntry
import com.xiaota.ui.components.AuroraCoverPlaceholder
import com.xiaota.ui.components.DriveModeToggle
import com.xiaota.ui.components.GlassLevelSelector
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.DriveMode
import com.xiaota.ui.design.GlassLevel

/** 播放页顶栏路由胶囊的测试标识（与 `engine.routeLabel` / `status().route` 一致）。 */
const val NOW_PLAYING_ROUTE_CAPSULE_TAG = "nowPlayingRouteCapsule"

/** 播放页进度条测试标识（用于验证切源/换曲后按新时长映射 seek）。 */
const val NOW_PLAYING_PROGRESS_TAG = "nowPlayingProgressTrack"

/** 右栏面板：歌词（真实 LRC 行级高亮）/ 队列。点按切换，不做横滑（行车态禁横滑，驻车也不引入）。 */
private enum class NowPlayingPanel {
    Lyrics,
    Queue,
}

/**
 * Now Playing 横屏双栏：左 40% 封面 + 曲目信息 + 音效/预设入口 + 播放控制；
 * 右 60% 歌词（真实 LRC 行级高亮）/ 队列，顶部切换。数据来自 [PlaybackState]（ExoPlayer + 三源取流）。
 */
@Composable
fun NowPlayingScreen(
    state: PlaybackState,
    glassLevel: GlassLevel,
    onGlassLevelChange: (GlassLevel) -> Unit,
    driveMode: DriveMode,
    onDriveModeChange: (DriveMode) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onPickQueue: (Int) -> Unit,
    engine: EngineUiState,
    onToggleSoundEffect: () -> Unit,
    onNextPreset: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectQuality: (AudioQuality) -> Unit = {},
    onSwitchSource: () -> Unit = {},
    bookmarked: Boolean = false,
    onToggleBookmark: () -> Unit = {},
) {
    val driving = driveMode == DriveMode.Driving
    val track = state.track ?: state.requested
    val subtitle = when {
        track == null -> "在资料库搜索后点歌"
        track.artistText.isNotEmpty() -> track.artistText
        else -> track.source.label
    }
    var panelKey by rememberSaveable { mutableStateOf(NowPlayingPanel.Lyrics.name) }
    val panel = NowPlayingPanel.valueOf(panelKey)

    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xl),
    ) {
        // ---------- 左栏：封面 + 曲目 + 引擎入口 + 播放控制 ----------
        Column(Modifier.weight(40f).fillMaxHeight()) {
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

            // 引擎降级（如 3DA 不可用 → 2ch 合法回退）：明确标出降级与原因，不静默隐藏
            if (engine.degraded) {
                Spacer(Modifier.height(AuroraSpacing.xxs))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
                ) {
                    StatusCapsule(
                        text = engine.degradedLabel,
                        tone = StatusTone.Warning,
                        showDot = false,
                    )
                    Text(
                        text = "degraded · ${engine.routeLabel}",
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                engine.degradedReason?.let { reason ->
                    Text(
                        text = "降级原因：$reason",
                        style = AuroraType.caption,
                        color = AuroraColors.Warning.copy(alpha = 0.88f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 切档即时重载（保进度）+ 切源保进度 + 书签；档位标签跟随实际取流结果
            Spacer(Modifier.height(AuroraSpacing.xxs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                AudioQuality.entries.forEach { quality ->
                    val selected = state.requestedQuality == quality
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) AuroraColors.Accent.copy(alpha = 0.18f)
                                else AuroraColors.Panel.copy(alpha = 0.72f)
                            )
                            .border(
                                1.dp,
                                if (selected) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                                RoundedCornerShape(8.dp),
                            )
                            .clickable(enabled = track != null) { onSelectQuality(quality) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = QualityPolicy.shortLabel(quality),
                            style = AuroraType.caption,
                            color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            // 音质回落提示行固定占位：提示出现/消失不改变左栏高度，避免整排档位按钮上下跳动
            Spacer(Modifier.height(AuroraSpacing.xxs))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                state.qualityHint?.let { hint ->
                    Text(
                        text = hint,
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(AuroraSpacing.xxs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionChip(
                    label = if (state.resolving) "换源中…" else "切源保进度",
                    enabled = track != null && !state.resolving,
                    onClick = onSwitchSource,
                )
                ActionChip(
                    label = if (bookmarked) "已收藏" else "加入收藏",
                    enabled = track != null,
                    active = bookmarked,
                    onClick = onToggleBookmark,
                )
                if (state.note.isNotBlank()) {
                    Text(
                        text = state.note,
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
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

            Spacer(Modifier.height(AuroraSpacing.xs))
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

            Spacer(Modifier.height(AuroraSpacing.xs))
            NowPlayingTransport(
                state = state,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onSeek = onSeek,
            )
        }

        // ---------- 右栏：歌词 / 队列 ----------
        Column(Modifier.weight(60f).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AuroraColors.Overlay.copy(alpha = 0.55f))
                        .border(1.dp, AuroraColors.Hairline, CircleShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PanelTab(
                        label = "歌词",
                        selected = panel == NowPlayingPanel.Lyrics,
                        onClick = { panelKey = NowPlayingPanel.Lyrics.name },
                    )
                    PanelTab(
                        label = if (state.queue.isEmpty()) "队列" else "队列 ${state.queue.size}",
                        selected = panel == NowPlayingPanel.Queue,
                        onClick = { panelKey = NowPlayingPanel.Queue.name },
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(AuroraSpacing.xxs))

            // 恢复播放页路由胶囊（RC-106）：与 AuroraTopBar / status().route 同源，平板回退显示 STEREO FALLBACK。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
            ) {
                Spacer(Modifier.weight(1f))
                StatusCapsule(
                    text = engine.routeLabel,
                    tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
                    modifier = Modifier.testTag(NOW_PLAYING_ROUTE_CAPSULE_TAG),
                )
                DriveModeToggle(
                    current = driveMode,
                    onSelect = onDriveModeChange,
                )
                GlassLevelSelector(
                    current = glassLevel,
                    onSelect = onGlassLevelChange,
                )
            }

            Spacer(Modifier.height(AuroraSpacing.xs))
            when (panel) {
                NowPlayingPanel.Lyrics -> LyricsStage(
                    lines = state.lyrics,
                    positionMs = state.positionMs,
                    driving = driving,
                    modifier = Modifier.weight(1f),
                )

                NowPlayingPanel.Queue -> QueueStage(
                    queue = state.queue,
                    currentIndex = state.index,
                    isPlaying = state.isPlaying,
                    onPick = onPickQueue,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ActionChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    active: Boolean = false,
) {
    val tint = when {
        !enabled -> AuroraColors.TextDecoration
        active -> AuroraColors.Accent
        else -> AuroraColors.TextSecondary
    }
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(ClusterChipShape)
            .background(if (active) AuroraColors.Accent.copy(alpha = 0.16f) else AuroraColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, if (active) AuroraColors.Accent.copy(alpha = 0.45f) else AuroraColors.Hairline, ClusterChipShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = AuroraType.caption, color = tint, maxLines = 1)
    }
}

private val ClusterChipShape = RoundedCornerShape(8.dp)

@Composable
private fun PanelTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AuroraColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = AuroraSpacing.sm, vertical = 9.dp),
    ) {
        Text(
            text = label,
            style = AuroraType.caption,
            color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
            maxLines = 1,
        )
    }
}

/** 队列列表：当前曲目高亮，点按切歌（复用播放器整队列起播）。 */
@Composable
private fun QueueStage(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (queue.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "队列为空 · 在资料库搜索后点歌",
                style = AuroraType.body,
                color = AuroraColors.TextTertiary,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(queue) { index, item ->
            val current = index == currentIndex
            val shape = RoundedCornerShape(AuroraRadius.input)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(shape)
                    .background(AuroraColors.Panel.copy(alpha = if (current) 0.92f else 0.55f))
                    .border(
                        width = 1.dp,
                        color = if (current) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                        shape = shape,
                    )
                    .clickable { onPick(index) }
                    .padding(horizontal = AuroraSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "%02d".format(index + 1),
                    style = AuroraType.caption,
                    color = if (current) AuroraColors.Accent else AuroraColors.TextDecoration,
                )
                Spacer(Modifier.width(AuroraSpacing.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = AuroraType.label,
                        color = if (current) AuroraColors.TextPrimary else AuroraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.artistText.ifEmpty { item.source.label },
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusCapsule(text = item.source.label, showDot = false)
                if (current) {
                    Spacer(Modifier.width(4.dp))
                    StatusCapsule(
                        text = if (isPlaying) "播放中" else "已选",
                        tone = StatusTone.Active,
                        showDot = false,
                    )
                }
            }
        }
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
            Spacer(Modifier.width(AuroraSpacing.xs))
            ProgressTrack(
                modifier = Modifier.weight(1f),
                progress = fraction,
                durationMs = duration,
                onSeekFraction = { tapped ->
                    if (duration > 0L) onSeek((duration * tapped).toLong())
                },
            )
            Spacer(Modifier.width(AuroraSpacing.xs))
            Text(
                text = if (duration > 0L) formatMs(duration) else "--:--",
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportIconButton(AuroraIcons.SkipPrevious, "上一首", onPrevious)
            Spacer(Modifier.weight(1f))
            PlayPauseButton(isPlaying = state.isPlaying, onClick = onPlayPause)
            Spacer(Modifier.weight(1f))
            TransportIconButton(AuroraIcons.SkipNext, "下一首", onNext)
        }
    }
}

@Composable
private fun ProgressTrack(
    modifier: Modifier = Modifier,
    progress: Float,
    durationMs: Long,
    onSeekFraction: (Float) -> Unit,
) {
    // 切源/换曲后时长变化：pointerInput 以 durationMs 为 key 重建，并用最新回调避免旧时长闭包
    val currentOnSeekFraction by rememberUpdatedState(onSeekFraction)
    Box(
        modifier = modifier
            .height(24.dp)
            .testTag(NOW_PLAYING_PROGRESS_TAG)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val width = size.width.toFloat()
                    if (width > 0f) currentOnSeekFraction((offset.x / width).coerceIn(0f, 1f))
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
