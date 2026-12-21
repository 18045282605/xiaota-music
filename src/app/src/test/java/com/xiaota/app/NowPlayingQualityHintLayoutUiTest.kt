package com.xiaota.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aurora06.source.AudioQuality
import com.aurora06.source.Source
import com.aurora06.source.Track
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
import kotlin.test.assertTrue

/**
 * 回归 OBS-05：「音质回落」提示行出现后，整排档位按钮不得上移/跳动。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class NowPlayingQualityHintLayoutUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun qualityButtonsDoNotShiftWhenFallbackHintAppears() {
        val demoTrack = Track(
            source = Source.KUWO,
            id = "amani-1993",
            title = "Amani",
            artists = listOf("BEYOND"),
            album = "1993 马来西亚演唱会",
            durationMs = 243_000L,
        )
        val baseState = PlaybackState(
            queue = listOf(demoTrack),
            index = 0,
            requested = demoTrack,
            track = demoTrack,
            isPlaying = true,
            positionMs = 16_000L,
            durationMs = 243_000L,
            quality = "标准 128k",
            requestedQuality = AudioQuality.STANDARD,
        )
        val hint = mutableStateOf<String?>(null)
        val engine = EngineUiState(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.STEREO_2CH,
                fallbackReason = "未找到 bus10_3da_out，已回退 2ch",
            ),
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
                        state = baseState.copy(qualityHint = hint.value),
                        glassLevel = GlassLevel.Parking,
                        onGlassLevelChange = {},
                        driveMode = DriveMode.Parking,
                        onDriveModeChange = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onPickQueue = {},
                        engine = engine,
                        onToggleSoundEffect = {},
                        onNextPreset = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val before = composeRule.onNodeWithText("标准").getUnclippedBoundsInRoot()

        val fallbackText = "音质回落：请求「无损」，实际「标准 128k」"
        composeRule.runOnIdle { hint.value = fallbackText }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fallbackText).assertIsDisplayed()
        val after = composeRule.onNodeWithText("标准").getUnclippedBoundsInRoot()

        assertTrue(
            abs(before.top.value - after.top.value) < 0.01f,
            "音质回落提示出现后档位按钮上移/跳动了：before=${before.top} after=${after.top}",
        )
    }
}
