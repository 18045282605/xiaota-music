package com.xiaota.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aurora06.source.FailureReason
import com.aurora06.source.Source
import com.xiaota.core.source.SourceHealthState
import com.xiaota.core.source.SourceLogEntry
import com.xiaota.core.source.SourceLogLevel
import com.xiaota.feature.sources.SOURCE_DRAG_HANDLE_PREFIX
import com.xiaota.feature.sources.SourceManageItem
import com.xiaota.feature.sources.SourceManageScreen
import com.xiaota.feature.sources.SourceManageUiState
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class SourceManageScreenUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun demoState(): SourceManageUiState {
        val now = System.currentTimeMillis()
        val base = Source.online.mapIndexed { index, source ->
            SourceManageItem(
                source = source,
                enabled = true,
                loggedIn = source == Source.QQ,
                account = if (source == Source.QQ) "QQ 1234" else "",
                priority = index,
            )
        }.toMutableList()
        // 置顶、冷却、降级、禁用几种状态都覆盖
        base[0] = base[0].copy(pinned = true)
        base[1] = base[1].copy(
            healthState = SourceHealthState.COOLING_DOWN,
            consecutiveFailures = 3,
            totalFailures = 5,
            cooldownUntilMs = now + 60_000L,
            lastError = "network timeout",
            lastErrorReason = FailureReason.NETWORK,
        )
        base[2] = base[2].copy(
            enabled = false,
            healthState = SourceHealthState.DEGRADED,
            consecutiveFailures = 2,
            totalFailures = 2,
            lastError = "http 502",
            lastErrorReason = FailureReason.INVALID_RESPONSE,
        )
        return SourceManageUiState(
            items = base,
            lastAction = "测试状态",
            healthChecked = true,
            logs = listOf(
                SourceLogEntry(now - 2_000L, Source.QQ, SourceLogLevel.ERROR, "熔断触发：QQ 音乐 冷却 30s"),
                SourceLogEntry(now - 1_000L, Source.NETEASE, SourceLogLevel.WARN, "请求失败（2/3）：网易云"),
            ),
            probing = false,
        )
    }

    @Test
    fun showsPriorityHealthBadgesAndInvokesManagementCallbacks() {
        var movedFrom = -1
        var movedTo = -1
        var pinned: Source? = null
        var toggled: Pair<Source, Boolean>? = null
        var restored = 0
        var probed = 0
        var refreshed = 0
        val state = demoState()

        composeRule.setContent {
            AuroraTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(AuroraColors.Deepest)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SourceManageScreen(
                        state = state,
                        onRefresh = { refreshed++ },
                        onSetEnabled = { source, enabled -> toggled = source to enabled },
                        onClearAll = {},
                        onMoveSource = { from, to ->
                            movedFrom = from
                            movedTo = to
                        },
                        onPinSource = { pinned = it },
                        onRestoreDefaults = { restored++ },
                        onProbeSources = { probed++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 置顶 / 冷却 / 降级 / 禁用 + 能力与最近错误
        composeRule.onNodeWithText("已置顶").assertIsDisplayed()
        val coolingNodes = composeRule.onAllNodesWithText("冷却", substring = true).fetchSemanticsNodes()
        assertTrue(coolingNodes.isNotEmpty(), "应显示冷却状态徽标")
        val degradedNodes = composeRule.onAllNodesWithText("降级", substring = true).fetchSemanticsNodes()
        assertTrue(degradedNodes.isNotEmpty(), "应显示降级状态徽标")
        assertTrue(
            composeRule.onAllNodesWithText("最近错误", substring = true).fetchSemanticsNodes().isNotEmpty(),
            "诊断栏应显示最近错误",
        )
        assertTrue(
            composeRule.onAllNodesWithText("熔断触发", substring = true).fetchSemanticsNodes().isNotEmpty(),
            "应显示最近源日志",
        )

        composeRule.onNodeWithTag("sourcePin_QQ").performClick()
        assertEquals(Source.QQ, pinned)

        composeRule.onNodeWithTag("sourceToggle_KUGOU").performClick()
        assertEquals(Source.KUGOU to true, toggled)

        composeRule.onNodeWithText("恢复默认").performClick()
        assertEquals(1, restored)
        composeRule.onNodeWithText("探活").performClick()
        assertEquals(1, probed)
        composeRule.onNodeWithText("刷新状态").performClick()
        assertEquals(1, refreshed)
    }

    @Test
    fun dragHandleReordersSourceByPriority() {
        var movedFrom = -1
        var movedTo = -1
        val state = demoState()
        composeRule.setContent {
            AuroraTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(AuroraColors.Deepest)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SourceManageScreen(
                        state = state,
                        onRefresh = {},
                        onSetEnabled = { _, _ -> },
                        onClearAll = {},
                        onMoveSource = { from, to ->
                            movedFrom = from
                            movedTo = to
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val density = composeRule.activity.resources.displayMetrics.density
        val twoRowsPx = 45f * density * 2f
        composeRule.onNodeWithTag("${SOURCE_DRAG_HANDLE_PREFIX}${Source.NETEASE.name}")
            .performTouchInput {
                swipe(
                    start = center,
                    end = Offset(center.x, center.y + twoRowsPx),
                    durationMillis = 400L,
                )
            }
        composeRule.waitForIdle()
        assertEquals(0, movedFrom)
        assertEquals(2, movedTo)
    }
}
