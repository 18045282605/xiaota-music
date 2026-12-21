package com.xiaota.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aurora06.source.AudioQuality
import com.aurora06.source.Source
import com.aurora06.source.Track
import com.xiaota.app.screens.NOW_PLAYING_ROUTE_CAPSULE_TAG
import com.xiaota.app.screens.NowPlayingScreen
import com.xiaota.core.player.PlaybackState
import com.xiaota.core.player.TimedLyricLine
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
import java.io.File

/**
 * RC-106 UI 回归（Robolectric + Compose，JVM 渲染，无需真机）：
 * 播放页顶部必须显示与 engine.status().route 一致的路由胶囊；
 * 平板 2ch 回退显示 STEREO FALLBACK，真车 3DA 显示 12CH · 48K · 3DA。
 * 同时输出 2560×1440 基准的截图供回归对比。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class NowPlayingRouteCapsuleUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoTrack = Track(
        source = Source.NETEASE,
        id = "186016",
        title = "晴天",
        artists = listOf("周杰伦"),
        album = "叶惠美",
        durationMs = 269_000L,
    )

    private val demoState = PlaybackState(
        queue = listOf(demoTrack),
        index = 0,
        requested = demoTrack,
        track = demoTrack,
        isPlaying = true,
        positionMs = 42_000L,
        durationMs = 269_000L,
        quality = "极高 320k",
        requestedQuality = AudioQuality.EXHIGH,
        lyrics = listOf(
            TimedLyricLine(0L, "故事的小黄花"),
            TimedLyricLine(12_000L, "从出生那年就飘着"),
            TimedLyricLine(24_000L, "童年的荡秋千"),
            TimedLyricLine(36_000L, "随记忆一直晃到现在"),
        ),
    )

    @Test
    fun tabletFallbackShowsStereoFallbackRouteCapsuleAtNowPlayingTop() {
        setNowPlaying(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.STEREO_2CH,
                fallbackReason = "未找到 bus10_3da_out，已回退 2ch",
            ),
        )
        composeRule.onNodeWithTag(NOW_PLAYING_ROUTE_CAPSULE_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("STEREO FALLBACK").assertIsDisplayed()
        captureScreenshot("now-playing-0.2.3-tablet-stereo-fallback.png")
    }

    @Test
    fun realCar3daShows12ch48k3daRouteCapsuleAtNowPlayingTop() {
        setNowPlaying(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.THREE_DA_12CH,
                factorySdkAvailable = true,
            ),
        )
        composeRule.onNodeWithTag(NOW_PLAYING_ROUTE_CAPSULE_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("12CH · 48K · 3DA").assertIsDisplayed()
        captureScreenshot("now-playing-0.2.3-car-12ch-3da.png")
    }

    private fun setNowPlaying(status: EngineStatus) {
        val engine = EngineUiState(
            status = status,
            soundEffectEnabled = true,
            activePresetId = "flat",
            driving = false,
            inCall = false,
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
                        state = demoState,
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
    }

    private fun captureScreenshot(fileName: String) {
        composeRule.waitForIdle()
        val view = composeRule.activity.window.decorView
        require(view.width > 0 && view.height > 0) { "decorView 尚未完成布局: ${view.width}x${view.height}" }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val out = File("build/outputs/ui-screenshots/$fileName")
        out.parentFile?.mkdirs()
        out.outputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
    }
}
