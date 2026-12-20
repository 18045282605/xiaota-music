package com.xiaota.app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaota.app.PlaceholderData
import com.xiaota.app.screens.LibraryScreen
import com.xiaota.app.screens.NowPlayingScreen
import com.xiaota.app.screens.SettingsScreen
import com.xiaota.app.screens.TuningScreen
import com.xiaota.ui.components.MiniPlayerBar
import com.xiaota.ui.components.MiniPlayerUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.GlassLevel

/** 一级导航：播放 / 资料库 / 调音 / 设置（首页与队列在 M3 后续迭代补）。 */
enum class AuroraDestination(val label: String, val icon: ImageVector) {
    NowPlaying("播放", AuroraIcons.Play),
    Library("资料库", AuroraIcons.Library),
    Tuning("调音", AuroraIcons.Tuning),
    Settings("设置", AuroraIcons.Settings),
}

/**
 * 车机壳：左侧窄导航栏 + 内容区 + 底部迷你播放条，全部落在 WindowInsets 安全区内。
 * 布局用 weight 自适应，目标屏 2560×1440 上内容净高正好是 128–983 px 换算来的 321 dp。
 */
@Composable
fun AuroraShell() {
    var destinationKey by rememberSaveable { mutableStateOf(AuroraDestination.NowPlaying.name) }
    var glassKey by rememberSaveable { mutableStateOf(GlassLevel.Parking.name) }
    var isPlaying by rememberSaveable { mutableStateOf(true) }

    val destination = AuroraDestination.valueOf(destinationKey)
    val glassLevel = GlassLevel.valueOf(glassKey)
    val track = PlaceholderData.track
    val miniState = remember(isPlaying) {
        MiniPlayerUiState(
            title = track.title,
            subtitle = track.artist,
            isPlaying = isPlaying,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(AuroraColors.Deepest, AuroraColors.Page),
                )
            )
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            AuroraNavRail(
                current = destination,
                onSelect = { destinationKey = it.name },
            )

            Column(Modifier.weight(1f).fillMaxHeight()) {
                AuroraTopBar(
                    destination = destination,
                    glassLevel = glassLevel,
                    onGlassLevelChange = { glassKey = it.name },
                )

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = CarMetrics.screenHorizontalPadding)
                ) {
                    when (destination) {
                        AuroraDestination.NowPlaying -> NowPlayingScreen(
                            track = track,
                            isPlaying = isPlaying,
                            onPlayPause = { isPlaying = !isPlaying },
                            onNext = { isPlaying = true },
                            onPrevious = {},
                        )

                        AuroraDestination.Library -> LibraryScreen(glassLevel = glassLevel)
                        AuroraDestination.Tuning -> TuningScreen(
                            glassLevel = glassLevel,
                            driving = glassLevel == GlassLevel.Driving,
                        )

                        AuroraDestination.Settings -> SettingsScreen(glassLevel = glassLevel)
                    }
                }

                // 播放页自带通栏传输条，其余页显示迷你播放条（方案 §6.4）。
                if (destination != AuroraDestination.NowPlaying) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(CarMetrics.miniPlayerBandHeight)
                            .padding(horizontal = CarMetrics.screenHorizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        MiniPlayerBar(
                            state = miniState,
                            onPlayPause = { isPlaying = !isPlaying },
                            onNext = { isPlaying = true },
                            onExpand = { destinationKey = AuroraDestination.NowPlaying.name },
                            glassLevel = glassLevel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuroraNavRail(
    current: AuroraDestination,
    onSelect: (AuroraDestination) -> Unit,
) {
    Column(
        Modifier
            .width(CarMetrics.navRailWidth)
            .fillMaxHeight()
            .background(AuroraColors.Deepest.copy(alpha = 0.60f))
            .padding(vertical = AuroraSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(AuroraRadius.image))
                .background(
                    Brush.linearGradient(
                        colors = listOf(AuroraColors.Accent, AuroraColors.AccentBlue),
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "A6",
                style = AuroraType.label.copy(fontSize = 12.sp),
                color = AuroraColors.Deepest,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.lg))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            AuroraDestination.entries.forEach { destination ->
                NavRailItem(
                    destination = destination,
                    selected = destination == current,
                    onClick = { onSelect(destination) },
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Text(
            text = "v0",
            style = AuroraType.caption,
            color = AuroraColors.TextDecoration,
        )
    }
}

@Composable
private fun NavRailItem(
    destination: AuroraDestination,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary
    val background = if (selected) AuroraColors.Accent.copy(alpha = 0.14f) else Color.Transparent

    Column(
        Modifier
            .size(CarMetrics.navRailItemSize)
            .clip(RoundedCornerShape(AuroraRadius.panel))
            .background(background)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = destination.label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(AuroraSpacing.xxs))
        Text(
            text = destination.label,
            style = AuroraType.caption,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun AuroraTopBar(
    destination: AuroraDestination,
    glassLevel: GlassLevel,
    onGlassLevelChange: (GlassLevel) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(CarMetrics.topBarHeight)
            .padding(horizontal = CarMetrics.screenHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = destination.label,
            style = AuroraType.headline,
            color = AuroraColors.TextPrimary,
        )
        Spacer(Modifier.weight(1f))
        // 占位：真正路由状态由引擎侧诊断提供（M1b 后接入）
        StatusCapsule(text = "12CH · 48K · 7.1.4", tone = StatusTone.Active)
        Spacer(Modifier.width(AuroraSpacing.sm))
        GlassLevelSwitch(current = glassLevel, onChange = onGlassLevelChange)
    }
}

/** 三档玻璃开关：同时代表驻车/行车观感，行车档触发降级（关模糊）。 */
@Composable
private fun GlassLevelSwitch(
    current: GlassLevel,
    onChange: (GlassLevel) -> Unit,
) {
    Row(
        Modifier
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
                Modifier
                    .clip(CircleShape)
                    .background(
                        if (selected) AuroraColors.Accent.copy(alpha = 0.18f) else Color.Transparent
                    )
                    .clickable { onChange(level) }
                    .padding(horizontal = AuroraSpacing.sm, vertical = 5.dp),
            ) {
                Text(
                    text = glassLabel(level),
                    style = AuroraType.caption,
                    color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun glassLabel(level: GlassLevel): String = when (level) {
    GlassLevel.Parking -> "驻车"
    GlassLevel.Driving -> "行车"
    GlassLevel.Off -> "关"
}
