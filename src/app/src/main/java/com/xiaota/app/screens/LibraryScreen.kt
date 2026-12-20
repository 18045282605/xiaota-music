package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.app.SearchUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 资料库页 = 三源搜索入口：输入关键词 → 并发搜网易云/QQ/酷狗 → 点一行即起播。
 * 单源失败只在该行提示，不影响其他源的结果（降级而不是整页报错）。
 */
@Composable
fun LibraryScreen(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    health: List<SourceHealth> = emptyList(),
) {
    val tracks = state.tracks
    val failed = state.outcomes.filter { it.error != null }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.sm),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("搜索歌曲 / 歌手") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
            Button(
                onClick = onSearch,
                modifier = Modifier.height(56.dp),
                enabled = !state.loading,
            ) {
                Text(text = if (state.loading) "搜索中…" else "搜索")
            }
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        Text(
            text = when {
                state.loading -> "正在并发搜索网易云 / QQ 音乐 / 酷狗…"
                state.outcomes.isEmpty() -> "未搜索：输入关键词后回车或点「搜索」"
                else -> state.outcomes.joinToString(" · ") { outcome ->
                    val head = if (outcome.error == null) "${outcome.tracks.size} 首" else "失败"
                    "${outcome.source.label} $head"
                }
            },
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
        )
        // 分源登录态一栏：三源统一搜索时也能一眼看到哪个源是游客态
        val loginLine = if (health.isEmpty()) {
            "分源登录态未刷新（到「音源」页点刷新状态）"
        } else {
            "分源登录态：" + health.joinToString(" · ") { h ->
                "${h.source.label} ${if (h.loggedIn) "已登录" else "游客"}"
            }
        }
        Text(
            text = loginLine,
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        failed.forEach { outcome ->
            Text(
                text = "${outcome.source.label}：${outcome.error}",
                style = AuroraType.caption,
                color = AuroraColors.Warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        state.error?.let { message ->
            Text(
                text = message,
                style = AuroraType.caption,
                color = AuroraColors.Warning,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(tracks, key = { _, track -> track.key }) { index, track ->
                TrackRow(track = track, onClick = { onPick(index) })
            }
        }
    }
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .clickable(onClick = onClick)
            .padding(horizontal = AuroraSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = AuroraType.title,
                color = AuroraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artistText.ifEmpty { track.source.label },
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(AuroraSpacing.sm))
        if (track.durationMs > 0L) {
            Text(
                text = formatDuration(track.durationMs),
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
        }
        StatusCapsule(text = track.source.label, showDot = false)
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
