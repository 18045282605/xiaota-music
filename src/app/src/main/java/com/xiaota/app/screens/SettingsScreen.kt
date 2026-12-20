package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.SourceHealth
import com.xiaota.app.DiagnosticsUiState
import com.xiaota.app.EngineDiagnosticsUiState
import com.xiaota.engine.api.EngineSpec
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 设置页 = 引擎状态（当前路由 / degraded / degradedReason / diagnosticsJson）+ 音源状态 + 逐源诊断。
 * 宽屏下左右分栏：左侧音源登录态与诊断入口，右侧直接露出引擎 diagnosticsJson 原文与逐源诊断输出。
 */
@Composable
fun SettingsScreen(
    health: List<SourceHealth>,
    diagnostics: DiagnosticsUiState,
    engine: EngineUiState,
    onRefreshHealth: () -> Unit,
    onRunDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    engineDiagnostics: EngineDiagnosticsUiState = EngineDiagnosticsUiState(),
    onRefreshEngineDiagnostics: () -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(AuroraRadius.input))
                .background(AuroraColors.Panel.copy(alpha = 0.72f))
                .padding(horizontal = AuroraSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "引擎", style = AuroraType.title, color = AuroraColors.TextPrimary)
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(
                text = "API v${EngineSpec.API_VERSION} · ${engine.activePresetName} · " +
                    (engine.selfTest?.let { if (it.passed) "自检通过" else "自检未通过" } ?: "未自检") +
                    if (engine.degraded) " · degraded" else "",
                style = AuroraType.caption,
                color = if (engine.degraded) AuroraColors.Warning else AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(
                text = engine.routeLabel,
                tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
            )
        }

        if (engine.degraded) {
            Spacer(Modifier.height(AuroraSpacing.xs))
            DegradedBanner(engine)
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.md),
        ) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
                ) {
                    Text(
                        text = "音源状态",
                        style = AuroraType.body,
                        color = AuroraColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onRefreshHealth, modifier = Modifier.height(38.dp)) {
                        Text(text = "刷新")
                    }
                    Button(
                        onClick = onRunDiagnostics,
                        modifier = Modifier.height(38.dp),
                        enabled = !diagnostics.running,
                    ) {
                        Text(text = if (diagnostics.running) "诊断中…" else "诊断")
                    }
                }

                Spacer(Modifier.height(6.dp))
                if (health.isEmpty()) {
                    Text(
                        text = "未检测：点「刷新」读取各音源登录态",
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                    )
                } else {
                    health.forEach { item -> HealthRow(item) }
                }
            }

            Column(Modifier.weight(1.35f).fillMaxHeight()) {
                // ---------- 引擎诊断：当前路由 / 降级原因 / diagnosticsJson 原文 ----------
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "引擎诊断（diagnosticsJson）",
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (engineDiagnostics.running) "读取中…" else "刷新",
                        style = AuroraType.caption,
                        color = if (engineDiagnostics.running) AuroraColors.TextDecoration else AuroraColors.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !engineDiagnostics.running, onClick = onRefreshEngineDiagnostics)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                val selfTestReport = engine.selfTest
                val engineText = buildString {
                    append("当前路由：").append(engine.routeLabel)
                    append("（").append(engine.status.route?.name ?: "未打开").append("）")
                    append(" · 模式 ").append(engine.status.routingMode.name).append('\n')
                    append("降级原因：").append(engine.degradedReason ?: "无").append('\n')
                    append("原厂 SDK：").append(
                        when (engine.status.factorySdkAvailable) {
                            true -> "可用"
                            false -> "不可用（平板/无 HMS 车控）"
                            null -> "未知"
                        },
                    ).append(" · 预设：").append(engine.activePresetId.ifEmpty { "—" }).append('\n')
                    append("自检：").append(
                        when {
                            selfTestReport == null -> "未自检"
                            selfTestReport.passed && selfTestReport.degraded -> "通过（降级）"
                            selfTestReport.passed -> "通过"
                            else -> "未通过"
                        },
                    ).append(" · 未写满/短写：").append(engine.status.underruns)
                        .append('/').append(engine.status.shortWrites).append("\n\n")
                    append(
                        engineDiagnostics.error
                            ?: engineDiagnostics.text.ifEmpty {
                                if (engineDiagnostics.running) "读取中…" else "点右上角「刷新」读取 engine.diagnosticsJson()"
                            },
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.50f))
                        .padding(AuroraSpacing.sm)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = engineText,
                        style = AuroraType.caption,
                        color = if (engineDiagnostics.error != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "音源诊断输出（逐源搜索 → 取流验证）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.50f))
                        .padding(AuroraSpacing.sm)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = diagnostics.error
                            ?: diagnostics.text.ifEmpty { "点「诊断」运行逐源搜索 + 取流，结果显示在这里。" },
                        style = AuroraType.caption,
                        color = if (diagnostics.error != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "QQ / 酷狗未登录只有 128k 试听；登录态失效可能被风控，建议重新扫码。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DegradedBanner(engine: EngineUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Warning.copy(alpha = 0.10f))
            .border(1.dp, AuroraColors.Warning.copy(alpha = 0.35f), RoundedCornerShape(AuroraRadius.input))
            .padding(horizontal = AuroraSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
    ) {
        StatusCapsule(
            text = "degraded",
            tone = StatusTone.Warning,
            showDot = false,
        )
        Text(
            text = "${engine.degradedLabel} · 降级原因：${engine.degradedReason ?: "未提供"}",
            style = AuroraType.caption,
            color = AuroraColors.Warning,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HealthRow(item: SourceHealth) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .padding(horizontal = AuroraSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.source.label,
            style = AuroraType.title,
            color = AuroraColors.TextPrimary,
        )
        Spacer(Modifier.width(AuroraSpacing.sm))
        Text(
            text = item.account.ifEmpty { "未登录" },
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        StatusCapsule(
            text = if (item.loggedIn) "已登录" else "游客",
            tone = if (item.loggedIn) StatusTone.Active else StatusTone.Neutral,
        )
    }
    Spacer(Modifier.height(6.dp))
}
