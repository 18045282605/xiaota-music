package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.xiaota.engine.api.EngineSpec
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 设置页 = 引擎状态（含 degraded / degradedReason）+ 音源状态 + 逐源诊断。
 * 宽屏下左右分栏，避免音源列表把诊断输出框挤没；某源 Cookie 失效/被风控时这里能看到账号状态与失败原因。
 */
@Composable
fun SettingsScreen(
    health: List<SourceHealth>,
    diagnostics: DiagnosticsUiState,
    engine: EngineUiState,
    onRefreshHealth: () -> Unit,
    onRunDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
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
                Text(
                    text = "诊断输出（逐源搜索 → 取流验证）",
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
