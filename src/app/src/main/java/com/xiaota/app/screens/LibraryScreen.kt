package com.xiaota.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.app.LocalAudioUiState
import com.xiaota.app.SearchUiState
import com.xiaota.core.local.LocalAudioGroup
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

/**
 * 资料库页 = 在线搜索（全部已接入音源并发）+ 本地音乐（MediaStore 扫描，按专辑/目录归组）。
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
    local: LocalAudioUiState = LocalAudioUiState(),
    onScanLocal: () -> Unit = {},
    onPlayLocal: (List<Track>, Int) -> Unit = { _, _ -> },
    onEnqueueLocal: (List<Track>) -> Unit = {},
) {
    var localTab by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryTab(
                text = "在线搜索",
                selected = !localTab,
                onClick = { localTab = false },
            )
            LibraryTab(
                text = "本地音乐" + if (local.trackCount > 0) "（${local.trackCount}）" else "",
                selected = localTab,
                onClick = { localTab = true },
            )
        }
        Spacer(Modifier.height(AuroraSpacing.xs))

        if (localTab) {
            LocalMusicContent(
                local = local,
                onScanLocal = onScanLocal,
                onPlayLocal = onPlayLocal,
                onEnqueueLocal = onEnqueueLocal,
                modifier = Modifier.weight(1f),
            )
        } else {
            OnlineSearchContent(
                state = state,
                health = health,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                onPick = onPick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LibraryTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(shape)
            .background(if (selected) AuroraColors.Accent.copy(alpha = 0.14f) else AuroraColors.Panel.copy(alpha = 0.65f))
            .border(1.dp, if (selected) AuroraColors.Accent.copy(alpha = 0.5f) else AuroraColors.Hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = AuroraType.label,
            color = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun OnlineSearchContent(
    state: SearchUiState,
    health: List<SourceHealth>,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tracks = state.tracks
    val failed = state.outcomes.filter { it.error != null }
    val onlineCount = Source.online.size

    Column(modifier.fillMaxWidth()) {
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
                state.loading -> "正在并发搜索 ${Source.online.joinToString(" / ") { it.label }}…"
                state.outcomes.isEmpty() -> "未搜索：输入关键词后回车或点「搜索」（并发 $onlineCount 个在线音源）"
                else -> state.outcomes.joinToString(" · ") { outcome ->
                    val head = if (outcome.error == null) "${outcome.tracks.size} 首" else "失败"
                    "${outcome.source.label} $head"
                }
            },
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // 分源登录态一栏：统一搜索时也能一眼看到哪个源是游客态
        val loginLine = if (health.isEmpty()) {
            "分源登录态未刷新（到「音源」页点刷新状态）"
        } else {
            "分源登录态：" + health.joinToString(" · ") { h ->
                "${h.source.label} ${if (h.loggedIn) "已登录" else "游客 / 试听 30s"}"
            }
        }
        Text(
            text = loginLine,
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 2,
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
private fun LocalMusicContent(
    local: LocalAudioUiState,
    onScanLocal: () -> Unit,
    onPlayLocal: (List<Track>, Int) -> Unit,
    onEnqueueLocal: (List<Track>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var groupByDir by rememberSaveable { mutableStateOf(false) }
    val groups: List<LocalAudioGroup> = if (groupByDir) local.byDirectory else local.byAlbum
    val allTracks = groups.flatMap { it.tracks }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onScanLocal,
                enabled = !local.scanning,
                modifier = Modifier.height(44.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            ) {
                Text(
                    text = when {
                        local.scanning -> "扫描中…"
                        local.scanned -> "重新扫描本地音乐"
                        else -> "扫描本地音乐"
                    },
                    style = AuroraType.label,
                )
            }
            LibraryTab(text = "按专辑", selected = !groupByDir, onClick = { groupByDir = false })
            LibraryTab(text = "按目录", selected = groupByDir, onClick = { groupByDir = true })
        }
        Spacer(Modifier.height(AuroraSpacing.xs))
        Text(
            text = local.error ?: when {
                local.scanning -> "正在通过 MediaStore 扫描设备音频…"
                !local.scanned -> "点「扫描本地音乐」读取设备音频（首次会请求音频读取权限，无需第三方库）"
                local.trackCount == 0 -> "未扫描到本地音频：确认设备里有音乐文件，或到系统设置授予音频读取权限"
                else -> "共 ${local.trackCount} 首 · 按专辑 ${local.byAlbum.size} 组 · 按目录 ${local.byDirectory.size} 组 · 点曲目即从所在组起播"
            },
            style = AuroraType.caption,
            color = if (local.error != null) AuroraColors.Warning else AuroraColors.TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (allTracks.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ActionText("播放全部（${allTracks.size} 首）", onClick = { onPlayLocal(allTracks, 0) })
                ActionText("全部加入队列", onClick = { onEnqueueLocal(allTracks) })
            }
        }
        Spacer(Modifier.height(AuroraSpacing.xs))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(groups, key = { _, group -> group.key }) { _, group ->
                LocalGroupCard(
                    group = group,
                    onPlayLocal = onPlayLocal,
                    onEnqueueLocal = onEnqueueLocal,
                )
            }
        }
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = AuroraType.caption,
        color = AuroraColors.Accent,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun LocalGroupCard(
    group: LocalAudioGroup,
    onPlayLocal: (List<Track>, Int) -> Unit,
    onEnqueueLocal: (List<Track>) -> Unit,
) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .border(1.dp, AuroraColors.Hairline, shape)
            .padding(horizontal = AuroraSpacing.md, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    style = AuroraType.title,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = group.subtitle,
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActionText("播放", onClick = { onPlayLocal(group.tracks, 0) })
            Spacer(Modifier.width(8.dp))
            ActionText("入队", onClick = { onEnqueueLocal(group.tracks) })
        }
        group.tracks.take(100).forEachIndexed { index, track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onPlayLocal(group.tracks, index) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = track.title,
                    style = AuroraType.caption,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = track.artistText,
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(120.dp),
                )
                if (track.durationMs > 0L) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatDuration(track.durationMs),
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                    )
                }
            }
        }
        if (group.tracks.size > 100) {
            Text(
                text = "… 组内共 ${group.tracks.size} 首，点「播放 / 入队」使用整组",
                style = AuroraType.caption,
                color = AuroraColors.TextDecoration,
            )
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
                text = track.artistText.ifEmpty { track.source.label } + if (track.album.isNotBlank()) " · ${track.album}" else "",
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
