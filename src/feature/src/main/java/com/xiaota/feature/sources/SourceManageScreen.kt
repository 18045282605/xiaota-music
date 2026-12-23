package com.xiaota.feature.sources

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.aurora06.source.Source
import com.xiaota.core.source.SourceHealthState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val SourceRowHeight = 42.dp
private val SourceRowGap = 3.dp

/** 音源管理页测试标识前缀：拖拽手柄 `sourceDragHandle_<SOURCE>`。 */
const val SOURCE_DRAG_HANDLE_PREFIX = "sourceDragHandle_"

/**
 * 音源管理页：
 * - 左栏：按用户优先级排列；拖拽手柄排序、置顶、启停、恢复默认；状态徽标显示健康/降级/冷却/半开与置顶；
 * - 右栏：静态能力声明、健康/冷却/最近错误与最近 20 条源日志；
 * - 顶栏：刷新状态、轻量探活（按需）、恢复默认、一键清除（风险二次确认）。
 * 不提供 Cookie 粘贴入口：账号登录统一在设置页扫码；启停与优先级持久化并实际过滤搜索/兜底。
 */
@Composable
fun SourceManageScreen(
    state: SourceManageUiState,
    onRefresh: () -> Unit,
    onSetEnabled: (Source, Boolean) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
    onMoveSource: (Int, Int) -> Unit = { _, _ -> },
    onPinSource: (Source) -> Unit = {},
    onRestoreDefaults: () -> Unit = {},
    onProbeSources: () -> Unit = {},
) {
    var confirmClear by remember { mutableStateOf(false) }
    var draggingSource by remember { mutableStateOf<Source?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }

    Column(modifier.fillMaxSize()) {
        // ---------- 顶栏 ----------
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "音源管理", style = AuroraType.title, color = AuroraColors.TextPrimary)
            Spacer(Modifier.width(AuroraSpacing.sm))
            StatusCapsule(text = "拖拽排序 · 置顶 · 熔断冷却", tone = StatusTone.Active, showDot = false)
            Spacer(Modifier.weight(1f))
            CompactButton(
                text = "刷新状态",
                onClick = onRefresh,
            )
            Spacer(Modifier.width(6.dp))
            CompactButton(
                text = if (state.probing) "探活中…" else "探活",
                enabled = !state.probing,
                onClick = onProbeSources,
            )
            Spacer(Modifier.width(6.dp))
            CompactButton(
                text = "恢复默认",
                onClick = onRestoreDefaults,
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(AuroraRadius.input))
                    .background(AuroraColors.Danger.copy(alpha = 0.16f))
                    .border(1.dp, AuroraColors.Danger.copy(alpha = 0.55f), RoundedCornerShape(AuroraRadius.input))
                    .clickable { confirmClear = true }
                    .padding(horizontal = AuroraSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "一键清除", style = AuroraType.caption, color = AuroraColors.Danger)
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
        ) {
            // ---------- 左栏：可拖拽的优先级列表 ----------
            Column(Modifier.weight(1.15f).fillMaxHeight()) {
                Text(
                    text = "拖左侧手柄排序 · 置顶移到队首 · 启停同时作用于搜索与跨源兜底（新源自动追加末尾）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                val density = LocalDensity.current
                val rowPitchPx = with(density) { (SourceRowHeight + SourceRowGap).toPx() }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(SourceRowGap),
                    userScrollEnabled = draggingSource == null,
                ) {
                    itemsIndexed(state.items, key = { _, item -> item.source.name }) { index, item ->
                        val dragging = draggingSource == item.source
                        var dragOffset by remember(item.source) { mutableFloatStateOf(0f) }
                        val shape = RoundedCornerShape(AuroraRadius.input)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SourceRowHeight)
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (dragging) dragOffset else 0f
                                }
                                .clip(shape)
                                .background(
                                    if (dragging) AuroraColors.Overlay
                                    else AuroraColors.Panel.copy(alpha = if (item.enabled) 0.72f else 0.35f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (dragging) AuroraColors.Accent.copy(alpha = 0.65f) else AuroraColors.Hairline,
                                    shape = shape,
                                )
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .fillMaxHeight()
                                    .testTag("$SOURCE_DRAG_HANDLE_PREFIX${item.source.name}")
                                    .pointerInput(item.source, index, state.items.size) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingSource = item.source
                                                dragOffset = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffset += dragAmount.y
                                            },
                                            onDragEnd = {
                                                val target = (index + (dragOffset / rowPitchPx).roundToInt())
                                                    .coerceIn(0, state.items.lastIndex.coerceAtLeast(0))
                                                if (target != index) onMoveSource(index, target)
                                                dragOffset = 0f
                                                draggingSource = null
                                            },
                                            onDragCancel = {
                                                dragOffset = 0f
                                                draggingSource = null
                                            },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "≡",
                                    style = AuroraType.title,
                                    color = AuroraColors.TextSecondary,
                                )
                            }
                            Text(
                                text = "%02d".format(index + 1),
                                style = AuroraType.caption,
                                color = AuroraColors.TextDecoration,
                                modifier = Modifier.width(22.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = item.source.label,
                                        style = AuroraType.label,
                                        color = if (item.enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration,
                                        maxLines = 1,
                                    )
                                    if (item.pinned) {
                                        StatusCapsule(text = "置顶", tone = StatusTone.Active, showDot = false)
                                    }
                                    HealthBadge(item = item, nowMs = nowMs)
                                }
                                val detail = buildString {
                                    append(item.capabilities.summary())
                                    if (item.loggedIn) {
                                        append(" · ")
                                        append(item.account.ifBlank { "已登录" })
                                    } else {
                                        append(" · 游客/未登录")
                                    }
                                    item.lastError?.takeIf { item.effectiveHealthState(nowMs) != SourceHealthState.HEALTHY }
                                        ?.let { append(" · 最近错误：${it.take(36)}") }
                                }
                                Text(
                                    text = detail,
                                    style = AuroraType.caption,
                                    color = if (item.lastError != null && item.effectiveHealthState(nowMs) != SourceHealthState.HEALTHY) {
                                        AuroraColors.Warning
                                    } else {
                                        AuroraColors.TextTertiary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            CompactChip(
                                text = if (item.pinned) "已置顶" else "置顶",
                                active = item.pinned,
                                enabled = !item.pinned,
                                onClick = { onPinSource(item.source) },
                                modifier = Modifier.testTag("sourcePin_${item.source.name}"),
                            )
                            Spacer(Modifier.width(4.dp))
                            CompactChip(
                                text = if (item.enabled) "已启用" else "已禁用",
                                active = item.enabled,
                                onClick = { onSetEnabled(item.source, !item.enabled) },
                                modifier = Modifier.testTag("sourceToggle_${item.source.name}"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                val footer = when {
                    state.healthError != null -> "状态刷新失败：${state.healthError}"
                    !state.healthChecked -> "尚未刷新登录态：点「刷新状态」读取各源账号"
                    else -> "登录态已刷新 · 启用 ${state.enabledSources.size}/${Source.online.size} 个源参与搜索与兜底"
                }
                Text(
                    text = state.lastAction?.let { "$it · $footer" } ?: footer,
                    style = AuroraType.caption,
                    color = if (state.healthError != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // ---------- 右栏：健康/冷却/最近错误 + 最近 20 条源日志 ----------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Text(
                    text = "健康 / 冷却 / 最近错误（静态能力 · 轻量探活 · 半开恢复）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.50f))
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column {
                        state.items.forEach { item ->
                            val stateLabel = item.healthLabel(nowMs)
                            val toneColor = when (item.effectiveHealthState(nowMs)) {
                                SourceHealthState.HEALTHY -> AuroraColors.Success
                                SourceHealthState.DEGRADED -> AuroraColors.Warning
                                else -> AuroraColors.Warning
                            }
                            Text(
                                text = "${item.source.label} · $stateLabel · 连续失败 ${item.consecutiveFailures} 次 · 累计失败 ${item.totalFailures}",
                                style = AuroraType.caption,
                                color = toneColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "  能力：${item.capabilities.summary()}" +
                                    (item.lastError?.let { " · 最近错误[${item.lastErrorReason?.name ?: "-"}] ${it.take(60)}" } ?: ""),
                                style = AuroraType.caption,
                                color = if (item.lastError != null) AuroraColors.TextSecondary else AuroraColors.TextTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "最近源日志（${state.logs.size}/20）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Deepest.copy(alpha = 0.45f))
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = if (state.logs.isEmpty()) {
                            "暂无源日志：失败、冷却、半开恢复与探活会记录在这里（最多保留 20 条）"
                        } else {
                            state.logs.asReversed().joinToString("\n") { log ->
                                "[${formatLogTime(log.atMs)}] ${log.level.label} ${log.source?.label ?: "系统"}：${log.message}"
                            }
                        },
                        style = AuroraType.caption,
                        color = AuroraColors.TextSecondary,
                    )
                }
            }
        }
    }

    // ---------- 一键清除风险二次确认 ----------
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = AuroraColors.Overlay,
            titleContentColor = AuroraColors.Warning,
            textContentColor = AuroraColors.TextSecondary,
            title = { Text(text = "风险确认 · 一键清除全部音源登录态", style = AuroraType.title) },
            text = {
                Text(
                    text = "将删除本机保存的网易云 / QQ 音乐 / 酷狗 Cookie 与 token（酷我 / 咪咕 / 哔哩哔哩 / 千千音乐为游客接口，无本地会话；设备标识保留），" +
                        "清除后需要重新扫码登录，未登录时 QQ / 酷狗多数曲目只能试听或受 VIP 限制。确认清除全部？",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        onClearAll()
                    },
                ) {
                    Text(text = "确认清除", color = AuroraColors.Warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(text = "取消", color = AuroraColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun HealthBadge(item: SourceManageItem, nowMs: Long) {
    val effective = item.effectiveHealthState(nowMs)
    val tone = when {
        !item.enabled -> StatusTone.Neutral
        effective == SourceHealthState.HEALTHY -> StatusTone.Active
        else -> StatusTone.Warning
    }
    StatusCapsule(text = item.healthLabel(nowMs), tone = tone, showDot = effective != SourceHealthState.HEALTHY)
}

@Composable
private fun CompactButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(32.dp),
        contentPadding = PaddingValues(horizontal = AuroraSpacing.sm, vertical = 0.dp),
    ) {
        Text(text = text, style = AuroraType.caption)
    }
}

@Composable
private fun CompactChip(
    text: String,
    active: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) AuroraColors.Accent.copy(alpha = 0.16f)
                else AuroraColors.Panel.copy(alpha = 0.55f)
            )
            .border(
                1.dp,
                if (active) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                RoundedCornerShape(8.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = AuroraType.caption,
            color = when {
                !enabled -> AuroraColors.TextDecoration
                active -> AuroraColors.Accent
                else -> AuroraColors.TextSecondary
            },
            maxLines = 1,
        )
    }
}

private fun formatLogTime(atMs: Long): String =
    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(atMs))
