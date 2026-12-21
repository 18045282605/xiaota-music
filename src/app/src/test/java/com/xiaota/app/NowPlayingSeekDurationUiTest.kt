package com.xiaota.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aurora06.source.AudioQuality
import com.aurora06.source.Source
import com.aurora06.source.Track
import com.xiaota.app.screens.NOW_PLAYING_PROGRESS_TAG
import com.xiaota.app.screens.NowPlayingScreen
import com.xiaota.core.player.PlaybackState
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraTheme
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.DriveMode
import com.xiaota.ui.design.GlassLevel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * OBS-B 回归：切源/换曲后进度条按「新时长」映射 seek，不再拿旧 duration 的闭包。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class NowPlayingSeekDurationUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun track(id: String, source: Source, durationMs: Long) = Track(
        source = source,
        id = id,
        title = "曲目$id",
        artists = listOf("测试歌手"),
        album = "测试专辑",
        durationMs = durationMs,
    )

    @Test
    fun seekUsesNewDurationAfterSourceSwitch() {
        val trackA = track("a", Source.KUGOU, 180_000L)
        val trackB = track("b", Source.QQ, 240_000L)
        val state = mutableStateOf(
            PlaybackState(
                queue = listOf(trackA, trackB),
                index = 0,
                requested = trackA,
                track = trackA,
                isPlaying = true,
                positionMs = 0L,
                durationMs = 180_000L,
                quality = "标准 128k",
                requestedQuality = AudioQuality.STANDARD,
            ),
        )
        val seeks = mutableListOf<Long>()
        val engine = EngineUiState(
            status = EngineStatus(opened = true, route = OutputRoute.STEREO_2CH),
        )
        composeRule.setContent {
            AuroraTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(AuroraColors.Deepest)
                        .padding(horizontal = CarMetrics.screenHorizontalPadding, vertical = 8.dp)
                ) {
                    NowPlayingScreen(
                        state = state.value,
                        glassLevel = GlassLevel.Parking,
                        onGlassLevelChange = {},
                        driveMode = DriveMode.Parking,
                        onDriveModeChange = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = { seeks += it },
                        onPickQueue = {},
                        engine = engine,
                        onToggleSoundEffect = {},
                        onNextPreset = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 初始 180s：点进度条中点 → 约 90s
        composeRule.onNodeWithTag(NOW_PLAYING_PROGRESS_TAG).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(1, seeks.size)
        assertTrue(abs(seeks.last() - 90_000L) <= 1_500L, "初始 180s 中点应 seek≈90s，实际=${seeks.last()}")

        // 模拟切源保进度：新曲时长 240s
        composeRule.runOnIdle {
            state.value = state.value.copy(
                track = trackB,
                requested = trackB,
                durationMs = 240_000L,
                positionMs = 90_000L,
                quality = "极高 320k",
            )
        }
        composeRule.waitForIdle()

        // 新时长 240s：同一点击位置（中点）→ 约 120s（修复前会沿用旧 180s 得到 90s）
        composeRule.onNodeWithTag(NOW_PLAYING_PROGRESS_TAG).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(2, seeks.size)
        assertTrue(
            abs(seeks.last() - 120_000L) <= 1_500L,
            "切源后应按新时长 240s 映射到 ≈120s，实际=${seeks.last()}",
        )
    }
}
