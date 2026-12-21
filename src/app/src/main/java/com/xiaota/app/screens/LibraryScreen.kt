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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.app.LocalAudioUiState
import com.xiaota.app.SearchUiState
import com.xiaota.core.library.LibraryData
import com.xiaota.core.library.UserPlaylist
import com.xiaota.core.local.LocalAudioGroup
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType

private enum class LibraryPane { Search, Local, Playlists }

private const val COLLECTION_FAVORITES = "lib:favorites"
private const val COLLECTION_RECENT = "lib:recent"

/**
 * 资料库页 = 在线搜索（全部已接入音源并发）+ 本地音乐（MediaStore 扫描，按专辑/目录归组）
 * + 我的歌单（收藏 / 最近播放 / 自建歌单，全部本机持久化）。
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
    library: LibraryData = LibraryData(),
    onPlayLibrary: (List<Track>, Int) -> Unit = { _, _ -> },
    onEnqueueLibrary: (List<Track>) -> Unit = {},
    onToggleFavorite: (Track) -> Unit = {},
    onRemoveFavorite: (String) -> Unit = {},
    onClearRecent: () -> Unit = {},
    onCreatePlaylist: (String) -> Unit = {},
    onRenamePlaylist: (String, String) -> Unit = { _, _ -> },
    onDeletePlaylist: (String) -> Unit = {},
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onRemoveFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onMoveTrackInPlaylist: (String, String, Int) -> Unit = { _, _, _ -> },
    onMovePlaylist: (String, Int) -> Unit = { _, _ -> },
) {
    var paneKey by rememberSaveable { mutableStateOf(LibraryPane.Search.name) }
    val pane = LibraryPane.valueOf(paneKey)
    var addTarget by remember { mutableStateOf<Track?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryTab(
                text = "在线搜索",
                selected = pane == LibraryPane.Search,
                onClick = { paneKey = LibraryPane.Search.name },
            )
            LibraryTab(
                text = "本地音乐" + if (local.trackCount > 0) "（${local.trackCount}）" else "",
                selected = pane == LibraryPane.Local,
                onClick = { paneKey = LibraryPane.Local.name },
            )
            LibraryTab(
                text = "我的歌单" + if (library.playlists.isNotEmpty()) "（${library.playlists.size}）" else "",
                selected = pane == LibraryPane.Playlists,
                onClick = { paneKey = LibraryPane.Playlists.name },
            )
        }
        Spacer(Modifier.height(AuroraSpacing.xs))

        when (pane) {
            LibraryPane.Local -> LocalMusicContent(
                local = local,
                onScanLocal = onScanLocal,
                onPlayLocal = onPlayLocal,
                onEnqueueLocal = onEnqueueLocal,
                modifier = Modifier.weight(1f),
            )

            LibraryPane.Search -> OnlineSearchContent(
                state = state,
                health = health,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                onPick = onPick,
                favorites = library.favorites,
                onToggleFavorite = onToggleFavorite,
                onRequestAddToPlaylist = { addTarget = it },
                modifier = Modifier.weight(1f),
            )

            LibraryPane.Playlists -> MyPlaylistsContent(
                library = library,
                onPlayLibrary = onPlayLibrary,
                onEnqueueLibrary = onEnqueueLibrary,
                onToggleFavorite = onToggleFavorite,
                onRemoveFavorite = onRemoveFavorite,
                onClearRecent = onClearRecent,
                onCreatePlaylist = onCreatePlaylist,
                onRenamePlaylist = onRenamePlaylist,
                onDeletePlaylist = onDeletePlaylist,
                onAddToPlaylist = onAddToPlaylist,
                onRemoveFromPlaylist = onRemoveFromPlaylist,
                onMoveTrackInPlaylist = onMoveTrackInPlaylist,
                onMovePlaylist = onMovePlaylist,
                modifier = Modifier.weight(1f),
            )
        }
    }

    addTarget?.let { track ->
        AddToPlaylistDialog(
            track = track,
            playlists = library.playlists,
            onPick = { playlistId ->
                onAddToPlaylist(playlistId, track)
                addTarget = null
            },
            onDismiss = { addTarget = null },
        )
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
    favorites: List<Track>,
    onToggleFavorite: (Track) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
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
                TrackRow(
                    track = track,
                    onClick = { onPick(index) },
                    favorite = favorites.any { it.key == track.key },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onAddToPlaylist = { onRequestAddToPlaylist(track) },
                )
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
private fun ActionText(
    text: String,
    onClick: () -> Unit,
    color: Color = AuroraColors.Accent,
    enabled: Boolean = true,
) {
    Text(
        text = text,
        style = AuroraType.caption,
        color = if (enabled) color else AuroraColors.TextDecoration,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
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
private fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
) {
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
        trackDurationLabel(track.source, track.durationMs)?.let { durationText ->
            Text(
                text = durationText,
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
            Spacer(Modifier.width(AuroraSpacing.sm))
        }
        StatusCapsule(text = track.source.label, showDot = false)
        if (onToggleFavorite != null) {
            Spacer(Modifier.width(4.dp))
            ActionText(
                text = if (favorite) "已收藏" else "收藏",
                onClick = onToggleFavorite,
                color = if (favorite) AuroraColors.Warning else AuroraColors.Accent,
            )
        }
        if (onAddToPlaylist != null) {
            Spacer(Modifier.width(2.dp))
            ActionText(text = "加歌单", onClick = onAddToPlaylist)
        }
    }
}

@Composable
private fun MyPlaylistsContent(
    library: LibraryData,
    onPlayLibrary: (List<Track>, Int) -> Unit,
    onEnqueueLibrary: (List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onClearRecent: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddToPlaylist: (String, Track) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onMoveTrackInPlaylist: (String, String, Int) -> Unit,
    onMovePlaylist: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedKey by rememberSaveable { mutableStateOf(COLLECTION_FAVORITES) }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<UserPlaylist?>(null) }
    var deleteTarget by remember { mutableStateOf<UserPlaylist?>(null) }
    var addTarget by remember { mutableStateOf<Track?>(null) }

    val selectedPlaylist = library.playlists.firstOrNull { it.id == selectedKey }
    val effectiveKey = when {
        selectedKey == COLLECTION_FAVORITES || selectedKey == COLLECTION_RECENT -> selectedKey
        selectedPlaylist != null -> selectedKey
        else -> COLLECTION_FAVORITES
    }
    val tracks = when (effectiveKey) {
        COLLECTION_FAVORITES -> library.favorites
        COLLECTION_RECENT -> library.recent
        else -> selectedPlaylist?.tracks.orEmpty()
    }
    val isCustom = effectiveKey != COLLECTION_FAVORITES && effectiveKey != COLLECTION_RECENT
    val title = when (effectiveKey) {
        COLLECTION_FAVORITES -> "收藏"
        COLLECTION_RECENT -> "最近播放"
        else -> selectedPlaylist?.name ?: "我的歌单"
    }
    val emptyHint = when (effectiveKey) {
        COLLECTION_FAVORITES -> "暂无收藏：在播放页点「加入收藏」，或在搜索/歌单列表点「收藏」"
        COLLECTION_RECENT -> "暂无最近播放：成功起播一首歌后会自动记录（最多保留 100 首）"
        else -> "歌单为空：在搜索、收藏或最近播放列表点「加歌单」加入歌曲"
    }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // 左侧：收藏 / 最近播放 / 自建歌单
        Column(Modifier.width(220.dp).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "我的歌单", style = AuroraType.title, color = AuroraColors.TextPrimary)
                Spacer(Modifier.weight(1f))
                ActionText(text = "＋ 新建", onClick = { showCreate = true })
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = COLLECTION_FAVORITES) {
                    CollectionRow(
                        title = "收藏",
                        countText = "${library.favorites.size} 首",
                        selected = effectiveKey == COLLECTION_FAVORITES,
                        onClick = { selectedKey = COLLECTION_FAVORITES },
                    )
                }
                item(key = COLLECTION_RECENT) {
                    CollectionRow(
                        title = "最近播放",
                        countText = "${library.recent.size} 首",
                        selected = effectiveKey == COLLECTION_RECENT,
                        onClick = { selectedKey = COLLECTION_RECENT },
                    )
                }
                itemsIndexed(library.playlists, key = { _, p -> p.id }) { _, playlist ->
                    CollectionRow(
                        title = playlist.name,
                        countText = "${playlist.tracks.size} 首",
                        selected = effectiveKey == playlist.id,
                        onClick = { selectedKey = playlist.id },
                    )
                }
            }
        }

        // 右侧：当前集合的曲目与操作
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = AuroraType.title,
                    color = AuroraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                StatusCapsule(text = "${tracks.size} 首", showDot = false)
                Spacer(Modifier.weight(1f))
                if (tracks.isNotEmpty()) {
                    ActionText(text = "播放全部", onClick = { onPlayLibrary(tracks, 0) })
                    ActionText(text = "全部入队", onClick = { onEnqueueLibrary(tracks) })
                }
                if (effectiveKey == COLLECTION_RECENT && tracks.isNotEmpty()) {
                    ActionText(text = "清空", onClick = onClearRecent, color = AuroraColors.Danger)
                }
                if (isCustom && selectedPlaylist != null) {
                    ActionText(text = "↑歌单", onClick = { onMovePlaylist(selectedPlaylist.id, -1) })
                    ActionText(text = "↓歌单", onClick = { onMovePlaylist(selectedPlaylist.id, +1) })
                    ActionText(text = "重命名", onClick = { renameTarget = selectedPlaylist })
                    ActionText(text = "删除歌单", onClick = { deleteTarget = selectedPlaylist }, color = AuroraColors.Danger)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    isCustom -> "自建歌单 · 点曲目从该处起播 · ↑/↓ 调整歌曲顺序 · 移出删歌 · 重启后保留"
                    effectiveKey == COLLECTION_RECENT -> "最近播放 · 实际起播自动记录（去重置顶，最多 100 首）· 重启后保留"
                    else -> "收藏 · 加入后持久化在本机，可在任意在线/本地曲目收藏 · 重启后保留"
                },
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            if (tracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = emptyHint,
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.key }) { index, track ->
                        PlaylistTrackRow(
                            track = track,
                            favorite = library.favorites.any { it.key == track.key },
                            index = index,
                            isCustom = isCustom,
                            canMoveUp = index > 0,
                            canMoveDown = index < tracks.lastIndex,
                            onPlay = { onPlayLibrary(tracks, index) },
                            onEnqueue = { onEnqueueLibrary(listOf(track)) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { addTarget = track },
                            onMoveUp = { onMoveTrackInPlaylist(effectiveKey, track.key, -1) },
                            onMoveDown = { onMoveTrackInPlaylist(effectiveKey, track.key, +1) },
                            onRemove = {
                                if (effectiveKey == COLLECTION_FAVORITES) {
                                    onRemoveFavorite(track.key)
                                } else if (isCustom) {
                                    onRemoveFromPlaylist(effectiveKey, track.key)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        PlaylistNameDialog(
            title = "新建歌单",
            initial = "",
            confirmLabel = "新建",
            hint = "歌单名称（例如：通勤 / 夜间）",
            onConfirm = { name ->
                onCreatePlaylist(name)
                showCreate = false
            },
            onDismiss = { showCreate = false },
        )
    }
    renameTarget?.let { playlist ->
        PlaylistNameDialog(
            title = "重命名歌单",
            initial = playlist.name,
            confirmLabel = "保存",
            hint = "新的歌单名称",
            onConfirm = { name ->
                onRenamePlaylist(playlist.id, name)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }
    deleteTarget?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(text = "删除歌单", style = AuroraType.title) },
            text = {
                Text(
                    text = "确认删除自建歌单「${playlist.name}」？其中 ${playlist.tracks.size} 首歌的引用会移除，但收藏与最近播放不受影响。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePlaylist(playlist.id)
                    deleteTarget = null
                }) { Text(text = "删除", color = AuroraColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(text = "取消") }
            },
        )
    }
    addTarget?.let { track ->
        AddToPlaylistDialog(
            track = track,
            playlists = library.playlists,
            onPick = { playlistId ->
                onAddToPlaylist(playlistId, track)
                addTarget = null
            },
            onDismiss = { addTarget = null },
        )
    }
}

@Composable
private fun CollectionRow(title: String, countText: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(AuroraRadius.input)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(if (selected) AuroraColors.Accent.copy(alpha = 0.14f) else AuroraColors.Panel.copy(alpha = 0.55f))
            .border(1.dp, if (selected) AuroraColors.Accent.copy(alpha = 0.5f) else AuroraColors.Hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = AuroraType.label,
            color = if (selected) AuroraColors.Accent else AuroraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = countText,
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlaylistTrackRow(
    track: Track,
    favorite: Boolean,
    index: Int,
    isCustom: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .padding(horizontal = AuroraSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "%02d".format(index + 1),
            style = AuroraType.caption,
            color = AuroraColors.TextDecoration,
            modifier = Modifier.width(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = AuroraType.label,
                color = AuroraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artistText.ifEmpty { "未知歌手" } + if (track.album.isNotBlank()) " · ${track.album}" else "",
                style = AuroraType.caption,
                color = AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        trackDurationLabel(track.source, track.durationMs)?.let { durationText ->
            Text(
                text = durationText,
                style = AuroraType.caption,
                color = AuroraColors.TextTertiary,
            )
            Spacer(Modifier.width(6.dp))
        }
        StatusCapsule(text = track.source.label, showDot = false)
        Spacer(Modifier.width(4.dp))
        ActionText(text = "播放", onClick = onPlay)
        ActionText(text = "入队", onClick = onEnqueue)
        if (isCustom) {
            ActionText(text = "↑", onClick = onMoveUp, enabled = canMoveUp)
            ActionText(text = "↓", onClick = onMoveDown, enabled = canMoveDown)
            ActionText(text = "移出", onClick = onRemove, color = AuroraColors.Danger)
        } else {
            ActionText(
                text = if (favorite) "已收藏" else "收藏",
                onClick = onToggleFavorite,
                color = if (favorite) AuroraColors.Warning else AuroraColors.Accent,
            )
            ActionText(text = "加歌单", onClick = onAddToPlaylist)
        }
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    hint: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = AuroraType.title) },
        text = {
            Column(Modifier.width(360.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(text = hint, style = AuroraType.caption) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (name.isNotBlank()) onConfirm(name)
                    }),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "名称不能为空；保存后写入本机，重启仍保留。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name) },
            ) { Text(text = confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "取消") }
        },
    )
}

@Composable
private fun AddToPlaylistDialog(
    track: Track,
    playlists: List<UserPlaylist>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "加入歌单", style = AuroraType.title) },
        text = {
            Column(Modifier.width(380.dp)) {
                Text(
                    text = "${track.title} · ${track.artistText.ifEmpty { track.source.label }}",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                if (playlists.isEmpty()) {
                    Text(
                        text = "暂无自建歌单：请先到「我的歌单」点「＋ 新建」创建歌单，再回来加入。",
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(playlists, key = { _, p -> p.id }) { _, playlist ->
                            val shape = RoundedCornerShape(AuroraRadius.input)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(shape)
                                    .background(AuroraColors.Panel.copy(alpha = 0.72f))
                                    .border(1.dp, AuroraColors.Hairline, shape)
                                    .clickable { onPick(playlist.id) }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = playlist.name,
                                    style = AuroraType.label,
                                    color = AuroraColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${playlist.tracks.size} 首",
                                    style = AuroraType.caption,
                                    color = AuroraColors.TextTertiary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
    )
}

/**
 * 搜索/收藏列表的时长文案：有时长显示 mm:ss；咪咕暂取不到时长时显示 `--:--`，不留空白。
 * 其它源缺时长保持原行为（不占位）。
 */
internal fun trackDurationLabel(source: Source, durationMs: Long): String? = when {
    durationMs > 0L -> formatDuration(durationMs)
    source == Source.MIGU -> "--:--"
    else -> null
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
