package com.xiaota.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiaota.core.tuning.EnginePresets
import com.xiaota.core.tuning.MeasurementWorkbenchState
import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.tuning.TuningWorkbenchScreen
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraTheme
import com.xiaota.ui.design.CarMetrics
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 测量工作台 UI 冒烟（Robolectric + Compose，JVM 渲染）：
 * - 调音 tab 保留 10 段 EQ 与延时/极性 provisional 提示；
 * - 测量 tab 呈现协议五类信号、G1–G7 门禁（含「待验」徽标与 NOT_AVAILABLE/provisional）、
 *   校准 CSV 2/6 列说明、A/B 曲线 + 盲听流程、预设对比与报告导出入口。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w961dp-h540dp-426dpi")
class MeasurementWorkbenchUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setWorkbench(driving: Boolean = false, measurement: MeasurementWorkbenchState = MeasurementWorkbenchState()) {
        val engine = EngineUiState(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.THREE_DA_12CH,
                factorySdkAvailable = true,
            ),
            soundEffectEnabled = true,
            activePresetId = EnginePresets.FLAT_ID,
            presets = EnginePresets.all,
            driving = driving,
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
                    TuningWorkbenchScreen(
                        engine = engine,
                        draft = EnginePresets.flatDraft(),
                        measurement = measurement,
                    )
                }
            }
        }
    }

    @Test
    fun tuningTabKeepsEq10AndShowsDelayPolarityProvisionalHint() {
        setWorkbench()
        composeRule.onNodeWithText("10 段 EQ · cabin10（0/10 非零）").assertExists()
        composeRule.onNodeWithText("延时/极性回显 provisional").assertExists()
        composeRule.onNodeWithText("禁止用于相位/延时结论").assertExists()
        composeRule.onNodeWithText("调音", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("测量工作台").assertIsDisplayed()
    }

    @Test
    fun measurementTabShowsSignalsGatesCalibrationAbBlindAndReport() {
        setWorkbench()
        composeRule.onNodeWithText("测量工作台").performClick()
        composeRule.waitForIdle()

        // 测试信号五类 + 48k/24bit + 音量校准 + AC-01 口径
        composeRule.onNodeWithText("测试信号").assertExists()
        composeRule.onNodeWithText("ESS 指数扫频").assertExists()
        composeRule.onNodeWithText("线性 Chirp").assertExists()
        composeRule.onNodeWithText("粉噪").assertExists()
        composeRule.onNodeWithText("短音 Short Tick").assertExists()
        composeRule.onNodeWithText("1kHz 校验音").assertExists()
        composeRule.onNodeWithText("12ch 逐通道留 v1.1", substring = true).assertExists()
        composeRule.onNodeWithText("12ch 逐通道串行采集留 v1.1；AC-01 不宣称全过", substring = true).assertExists()
        composeRule.onNodeWithText("音量校准：播放前先将车机音量调至 ≤30% 并确认").assertExists()

        // 门禁 G1–G7：关键作废口径、G7 NOT_AVAILABLE/provisional、待验徽标、verified=false
        composeRule.onNodeWithText("测量门禁 G1–G7").assertExists()
        composeRule.onNodeWithText("G7 原厂态确认（读回不可用 · NOT_AVAILABLE/provisional）").assertExists()
        composeRule.onNodeWithText("NOT_AVAILABLE/provisional").assertExists()
        composeRule.onNodeWithText("provisional：G1–G3 通过；G4–G7 为手动录入/不可用（待验）；verified=false，不写 GO 结论。").assertExists()
        composeRule.onNodeWithText("G1 本底噪声（关信号 3s 静默 RMS）").assertExists()
        composeRule.onNodeWithText("G5 1kHz 校验音回读偏差（手动录入）").assertExists()
        composeRule.onNodeWithText("G6 3 次重复性最大偏差（手动录入）").assertExists()
        composeRule.onAllNodesWithText("待验").fetchSemanticsNodes().let { nodes ->
            check(nodes.isNotEmpty()) { "测量工作台必须为 v1 阈值显示「待验」徽标" }
        }

        // 校准 CSV 2/6 列兼容
        composeRule.onNodeWithText("校准 CSV（2 列兼容 / 6 列协议）").assertExists()
        composeRule.onNodeWithText("导入校准 CSV").assertExists()
        composeRule.onNodeWithText("coherence < 0.6", substring = true).assertExists()

        // A/B 曲线 + 预设对比 + 盲听流程
        composeRule.onNodeWithText("A/B 对比（曲线 / 差值）").assertExists()
        composeRule.onNodeWithText("盲听流程（评分记录 / 描述统计）").assertExists()
        composeRule.onNodeWithText("开始盲听（2 轮）").assertExists()
        composeRule.onNodeWithText("预设对比").assertExists()
        composeRule.onNodeWithText("A：直通 · B：座舱均衡").assertExists()
        composeRule.onNodeWithText("不作显著性/偏好结论", substring = true).assertExists()

        // 报告/证据导出 + 路由块 provisional
        composeRule.onNodeWithText("报告与证据导出").assertExists()
        composeRule.onNodeWithText("导出报告包", substring = true).assertExists()
        composeRule.onNodeWithText("mapping_status=provisional", substring = true).assertExists()
        composeRule.onNodeWithText("AC-02/07/08/09 留真机", substring = true).assertExists()
    }

    @Test
    fun drivingLocksTestSignalAndExport() {
        setWorkbench(driving = true)
        composeRule.onNodeWithText("测量工作台").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("行车中禁止播放测试信号").assertExists()
        composeRule.onNodeWithText("行车中禁止导出").assertExists()
    }

    @Test
    fun failedCriticalGateShowsVoidBannerWithoutConclusion() {
        setWorkbench(
            measurement = MeasurementWorkbenchState(
                gateInput = com.xiaota.core.tuning.GateInput(noiseFloorDbfs = -40.0),
            ),
        )
        composeRule.onNodeWithText("测量工作台").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("本组作废：", substring = true).assertExists()
        composeRule.onNodeWithText("不出结论", substring = true).assertExists()
    }
}
