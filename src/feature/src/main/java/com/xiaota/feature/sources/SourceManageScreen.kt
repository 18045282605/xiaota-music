package com.xiaota.feature.sources

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.Source
import com.xiaota.core.source.SourceImportKind
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

private sealed interface RiskAction {
    data class ImportCredentials(val source: Source, val payload: String) : RiskAction
    data object ClearAll : RiskAction
}

/**
 * 音源管理页：三源源列表、导入入口（风险二次确认）、启用/禁用、失败状态、一键清除（风险二次确认）。
 *
 * 执行层现状（明示在页面上）：导入/登录执行层尚未接入，走 :core 的 StubSourceCredentialImporter，
 * 只校验入参并返回失败，不写 Cookie/token；启用/禁用是本地工作态并实际过滤搜索请求；
 * 一键清除调用各音源的 logout() 清掉本机会话。
 */
@Composable
fun SourceManageScreen(
    state: SourceManageUiState,
    onRefresh: () -> Unit,
    onSetEnabled: (Source, Boolean) -> Unit,
    onImport: (Source, String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var importTarget by remember { mutableStateOf<Source?>(null) }
    var importPayload by remember { mutableStateOf("") }
    var pendingRisk by remember { mutableStateOf<RiskAction?>(null) }

    Column(modifier.fillMaxSize()) {
        // ---------- 顶栏 ----------
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "音源管理", style = AuroraType.title, color = AuroraColors.TextPrimary)
            Spacer(Modifier.width(AuroraSpacing.sm))
            StatusCapsule(text = "Cookie 导入已接入 · 酷狗请扫码", tone = StatusTone.Active, showDot = false)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onRefresh,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = AuroraSpacing.sm, vertical = 0.dp),
            ) {
                Text(text = "刷新状态", style = AuroraType.label)
            }
            Spacer(Modifier.width(AuroraSpacing.xs))
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(AuroraRadius.input))
                    .background(AuroraColors.Danger.copy(alpha = 0.16f))
                    .border(1.dp, AuroraColors.Danger.copy(alpha = 0.55f), RoundedCornerShape(AuroraRadius.input))
                    .clickable { pendingRisk = RiskAction.ClearAll }
                    .padding(horizontal = AuroraSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "一键清除", style = AuroraType.label, color = AuroraColors.Danger)
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = "导入入口支持 QQ / 网易云 Cookie 真实校验并写入本机会话（酷狗请到设置页扫码登录）；启停仅过滤搜索请求；清除会调用各源 logout()。",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(6.dp))

        // ---------- 在线音源卡片：按 3 列 × 2 行排（网易 / QQ / 酷狗 / 酷我 / 咪咕 / 哔哩哔哩） ----------
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
        ) {
            Source.online.chunked(3).forEach { rowSources ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
                ) {
                    rowSources.forEach { source ->
                        SourceCard(
                            item = state.item(source),
                            onToggleEnabled = { onSetEnabled(source, !state.item(source).enabled) },
                            onOpenImport = {
                                importTarget = source
                                importPayload = ""
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    repeat(3 - rowSources.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val footer = when {
                state.healthError != null -> "状态刷新失败：${state.healthError}"
                !state.healthChecked -> "尚未刷新登录态：点「刷新状态」读取各源账号"
                else -> "登录态已刷新 · 启用 ${state.enabledSources.size}/${Source.online.size} 个源参与搜索"
            }
            Text(
                text = state.lastAction?.let { "$it · $footer" } ?: footer,
                style = AuroraType.caption,
                color = if (state.healthError != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }

    // ---------- 导入输入弹层 ----------
    importTarget?.let { source ->
        AlertDialog(
            onDismissRequest = { importTarget = null },
            containerColor = AuroraColors.Overlay,
            titleContentColor = AuroraColors.TextPrimary,
            textContentColor = AuroraColors.TextSecondary,
            title = { Text(text = "导入 ${source.label} 登录态", style = AuroraType.title) },
            text = {
                Column {
                    Text(
                        text = "方式：${SourceImportKind.COOKIE_TEXT.label}。QQ 需含 uin + qm_keyst（或 qqmusic_key；电脑浏览器登录 y.qq.com → F12 → Network/Application → Cookies 复制）；网易云需含 MUSIC_U；酷狗请到设置页扫码登录。",
                        style = AuroraType.caption,
                        color = AuroraColors.TextSecondary,
                    )
                    Spacer(Modifier.height(AuroraSpacing.xs))
                    OutlinedTextField(
                        value = importPayload,
                        onValueChange = { importPayload = it },
                        modifier = Modifier.fillMaxWidth().height(104.dp),
                        placeholder = { Text("粘贴 Cookie / 会话文本", style = AuroraType.caption) },
                        singleLine = false,
                        maxLines = 4,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val payload = importPayload.trim()
                        importTarget = null
                        pendingRisk = RiskAction.ImportCredentials(source, payload)
                    },
                ) {
                    Text(text = "下一步", color = AuroraColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { importTarget = null }) {
                    Text(text = "取消", color = AuroraColors.TextSecondary)
                }
            },
        )
    }

    // ---------- 风险二次确认 ----------
    pendingRisk?.let { action ->
        val (title, body, confirmLabel) = when (action) {
            is RiskAction.ImportCredentials -> Triple(
                "风险确认 · 导入 ${action.source.label} 登录态",
                "粘贴的 Cookie / token 可能来自共享或第三方来源，存在账号被风控、登录态失效或凭据泄露风险；" +
                    "确认后会校验并写入本机私有存储（SharedPreferences），失败会保留失败原因；退出登录或一键清除可删除。",
                "确认导入",
            )

            RiskAction.ClearAll -> Triple(
                "风险确认 · 一键清除全部音源登录态",
                "将删除本机保存的网易云 / QQ 音乐 / 酷狗 Cookie 与 token（酷我 / 咪咕 / 哔哩哔哩为游客接口，无本地会话；设备标识保留），" +
                    "清除后需要重新登录，未登录时 QQ / 酷狗多数曲目只能试听或受 VIP 限制。确认清除全部？",
                "确认清除",
            )
        }
        AlertDialog(
            onDismissRequest = { pendingRisk = null },
            containerColor = AuroraColors.Overlay,
            titleContentColor = AuroraColors.Warning,
            textContentColor = AuroraColors.TextSecondary,
            title = { Text(text = title, style = AuroraType.title) },
            text = {
                Text(text = body, style = AuroraType.caption, color = AuroraColors.TextSecondary)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (action) {
                            is RiskAction.ImportCredentials -> onImport(action.source, action.payload)
                            RiskAction.ClearAll -> onClearAll()
                        }
                        pendingRisk = null
                    },
                ) {
                    Text(text = confirmLabel, color = AuroraColors.Warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRisk = null }) {
                    Text(text = "取消", color = AuroraColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun SourceCard(
    item: SourceManageItem,
    onToggleEnabled: () -> Unit,
    onOpenImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AuroraRadius.panel)
    val enabled = item.enabled
    Column(
        modifier = modifier
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = if (enabled) 0.72f else 0.35f))
            .border(
                width = 1.dp,
                color = if (item.failure != null) AuroraColors.Warning.copy(alpha = 0.45f) else AuroraColors.Hairline,
                shape = shape,
            )
            .padding(AuroraSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.source.label,
                style = AuroraType.title,
                color = if (enabled) AuroraColors.TextPrimary else AuroraColors.TextDecoration,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (enabled) AuroraColors.Accent.copy(alpha = 0.16f)
                        else AuroraColors.Panel.copy(alpha = 0.55f)
                    )
                    .border(
                        1.dp,
                        if (enabled) AuroraColors.Accent.copy(alpha = 0.50f) else AuroraColors.Hairline,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable(onClick = onToggleEnabled)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (enabled) "已启用" else "已禁用",
                    style = AuroraType.caption,
                    color = if (enabled) AuroraColors.Accent else AuroraColors.TextTertiary,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.account.ifEmpty { "未登录 · 游客 / 试听 30s" },
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            StatusCapsule(
                text = if (item.loggedIn) "已登录" else "游客",
                tone = if (item.loggedIn) StatusTone.Active else StatusTone.Neutral,
            )
        }

        Spacer(Modifier.height(6.dp))
        // 分源歌单 / 收藏（本地收藏/我的歌单见资料库「我的歌单」；在线歌单源 API 未接，只展示占位，不伪造内容）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.playlistNote,
                style = AuroraType.caption,
                color = AuroraColors.TextDecoration,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "收藏 ${item.bookmarkCount}",
                style = AuroraType.caption,
                color = if (item.bookmarkCount > 0) AuroraColors.Accent else AuroraColors.TextTertiary,
                maxLines = 1,
            )
        }

        Spacer(Modifier.height(6.dp))
        // 失败状态 / 启停说明
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(AuroraRadius.input))
                .background(AuroraColors.Deepest.copy(alpha = 0.45f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            when {
                item.failure != null -> {
                    StatusCapsule(text = "失败", tone = StatusTone.Warning)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.failure,
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                !enabled -> Text(
                    text = "已禁用：搜索与跨源兜底都不会请求该源",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )

                else -> Text(
                    text = if (item.loggedIn) "状态正常：登录态可用" else "游客 / 试听 30s：未登录可用免费曲，VIP 曲受限",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onOpenImport,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(36.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text(text = "导入登录态", style = AuroraType.label)
        }
    }
}
