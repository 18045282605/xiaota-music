package com.xiaota.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aurora06.source.Source
import com.aurora06.source.Track
import com.xiaota.app.screens.NowPlayingScreen
import com.xiaota.core.player.PlaybackState
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraTheme
import com.xiaota.ui.design.DriveMode
import com.xiaota.ui.design.GlassLevel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class QueueSourceLabelUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun queueRowsShowSourceBadge() {
        val first = Track(Source.NETEASE, "1", "晴天", listOf("周杰伦"), durationMs = 269_000L)
        val second = Track(Source.QQ, "2", "七里香", listOf("周杰伦"), durationMs = 299_000L)
        val state = PlaybackState(
            queue = listOf(first, second),
            index = 0,
            requested = first,
            track = first,
            isPlaying = true,
            positionMs = 10_000L,
            durationMs = 269_000L,
        )
        composeRule.setContent {
            AuroraTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(AuroraColors.Deepest)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    NowPlayingScreen(
                        state = state,
                        glassLevel = GlassLevel.Parking,
                        onGlassLevelChange = {},
                        driveMode = DriveMode.Parking,
                        onDriveModeChange = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onPickQueue = {},
                        engine = EngineUiState(
                            status = EngineStatus(opened = true, route = OutputRoute.STEREO_2CH),
                        ),
                        onToggleSoundEffect = {},
                        onNextPreset = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("队列 2").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("QQ 音乐").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("网易云").fetchSemanticsNodes().isNotEmpty())
    }
}
