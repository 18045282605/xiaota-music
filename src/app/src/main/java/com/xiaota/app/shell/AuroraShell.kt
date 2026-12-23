package com.xiaota.app.shell

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaota.app.AppGraph
import com.xiaota.app.screens.LibraryScreen
import com.xiaota.app.screens.NowPlayingScreen
import com.xiaota.app.screens.SettingsScreen
import com.xiaota.core.tuning.CurveSlot
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.sources.SourceManageScreen
import com.xiaota.feature.tuning.MeasurementWorkbenchActions
import com.xiaota.feature.tuning.TuningWorkbenchScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.xiaota.ui.components.DriveModeToggle
import com.xiaota.ui.components.GlassLevelSelector
import com.xiaota.ui.components.MiniPlayerBar
import com.xiaota.ui.components.MiniPlayerUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraIcons
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import com.xiaota.ui.design.CarMetrics
import com.xiaota.ui.design.DriveMode
import com.xiaota.ui.design.GlassLevel

/** 播放页「下一预设」：按真实预设列表循环，跳过工作台草稿态。 */
private fun nextPresetId(engine: EngineUiState): String {
    val presets = engine.presets
    if (presets.isEmpty()) return ""
    val index = presets.indexOfFirst { it.id == engine.activePresetId }
    return presets[(index + 1).mod(presets.size)].id
}

/** 一级导航：播放 / 资料库（搜索）/ 音源（管理）/ 调音 / 设置（引擎与诊断）。 */
enum class AuroraDestination(val label: String, val icon: ImageVector) {
    NowPlaying("播放", AuroraIcons.Play),
    Library("资料库", AuroraIcons.Library),
    Sources("音源", AuroraIcons.Sources),
    Tuning("调音", AuroraIcons.Tuning),
    Settings("设置", AuroraIcons.Settings),
}

/**
 * 车机壳：左侧窄导航栏 + 内容区 + 底部迷你播放条，全部落在 WindowInsets 安全区内。
 * 数据来自 [AppGraph]：三源搜索、跨源兜底取流、Media3 播放。
 */
@Composable
fun AuroraShell() {
    var destinationKey by rememberSaveable { mutableStateOf(AuroraDestination.Library.name) }
    // 玻璃档位为空 = 自动：驻车默认驻车玻璃，行车默认关玻璃（M2.2 降级规则）
    var glassKey by rememberSaveable { mutableStateOf<String?>(null) }
    var driveKey by rememberSaveable { mutableStateOf(DriveMode.Parking.name) }

    val destination = AuroraDestination.valueOf(destinationKey)
    val driveMode = DriveMode.valueOf(driveKey)
    val driving = driveMode == DriveMode.Driving
    val glassLevel = glassKey?.let(GlassLevel::valueOf) ?: if (driving) GlassLevel.Off else GlassLevel.Parking
    val onGlassLevelChange: (GlassLevel) -> Unit = { glassKey = it.name }
    val onDriveModeChange: (DriveMode) -> Unit = { mode ->
        driveKey = mode.name
        // 切到行车时清掉手动档位，确保「行车默认关玻璃」；切回驻车也回到自动口径
        if (mode != driveMode) glassKey = null
    }

    val playback by AppGraph.player.state.collectAsState()
    val onPickQueue: (Int) -> Unit = { index -> AppGraph.player.play(playback.queue, index) }
    val search by AppGraph.search.collectAsState()
    val health by AppGraph.health.collectAsState()
    val diagnostics by AppGraph.diagnostics.collectAsState()
    val sourceManage by AppGraph.sourceManage.collectAsState()
    val expiredSources by AppGraph.expiredSources.collectAsState()
    val tuningDraft by AppGraph.tuningDraft.collectAsState()
    val tuningApplied by AppGraph.tuningApplied.collectAsState()
    val guardInfo by AppGraph.engine.guardInfo.collectAsState()
    val engineDiagnostics by AppGraph.engineDiagnostics.collectAsState()
    val measurementImport by AppGraph.measurementImport.collectAsState()
    val measureWorkbench by AppGraph.measureWorkbench.collectAsState()
    val inCall by AppGraph.inCall.collectAsState()
    val toast by AppGraph.toast.collectAsState()
    val library by AppGraph.library.collectAsState()
    val localAudio by AppGraph.localAudio.collectAsState()
    val qqLoginDiagnostics by AppGraph.qqLoginDiagnostics.collectAsState()
    val playbackDiagnostics by AppGraph.playbackDiagnostics.collectAsState()

    // 测量文件选择（SAF）：选中后在 IO 线程读取文本，再交给 :core 的 stub 解析器预览
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 本地音乐扫描：Android 13+ 读媒体音频权限，12 及以下读外部存储；授权后走 MediaStore 扫描
    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            AppGraph.scanLocalAudio()
        } else {
            AppGraph.showToast("未授予音频读取权限：无法扫描本地音乐（可在系统设置里开启）")
        }
    }
    val requestLocalScan: () -> Unit = {
        val granted = context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) AppGraph.scanLocalAudio() else audioPermissionLauncher.launch(audioPermission)
    }
    val measurementPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val picked = withContext(Dispatchers.IO) {
                    runCatching {
                        val resolver = context.contentResolver
                        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "测量文件"
                        resolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                displayName = cursor.getString(0) ?: displayName
                            }
                        }
                        val text = resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                            val buffer = CharArray(1_000_001)
                            var total = 0
                            while (total < buffer.size) {
                                val read = reader.read(buffer, total, buffer.size - total)
                                if (read < 0) break
                                total += read
                            }
                            String(buffer, 0, total.coerceAtMost(1_000_000))
                        }.orEmpty()
                        displayName to text
                    }
                }
                picked.onSuccess { (name, text) -> AppGraph.importMeasurement(name, text) }
                    .onFailure { t ->
                        AppGraph.importMeasurement(
                            uri.lastPathSegment?.substringAfterLast('/') ?: "测量文件",
                            "",
                        )
                    }
            }
        }
    }

    // 测量工作台：校准 CSV 与测量前/后曲线（SAF 文本选择，交给 :core 解析）
    val calibrationPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val picked = readPickedDocument(context, uri)
                picked.onSuccess { (name, text) -> AppGraph.importCalibration(name, text) }
                    .onFailure {
                        AppGraph.importCalibration(
                            uri.lastPathSegment?.substringAfterLast('/') ?: "校准.csv",
                            "",
                        )
                    }
            }
        }
    }
    var pendingCurveSlot by remember { mutableStateOf<CurveSlot?>(null) }
    val curvePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val slot = pendingCurveSlot ?: CurveSlot.BEFORE
        pendingCurveSlot = null
        if (uri != null) {
            scope.launch {
                val picked = readPickedDocument(context, uri)
                picked.onSuccess { (name, text) -> AppGraph.importMeasurementCurve(slot, name, text) }
                    .onFailure {
                        AppGraph.importMeasurementCurve(
                            slot,
                            uri.lastPathSegment?.substringAfterLast('/') ?: "${slot.label}.csv",
                            "",
                        )
                    }
            }
        }
    }

    val engineStatus by AppGraph.engine.status.collectAsState()
    val soundEffectEnabled by AppGraph.engine.soundEffectEnabled.collectAsState()
    val activePresetId by AppGraph.engine.activePresetId.collectAsState()
    val lastGuard by AppGraph.engine.lastGuard.collectAsState()
    val selfTest by AppGraph.engine.selfTest.collectAsState()

    val engineUi = EngineUiState(
        status = engineStatus,
        soundEffectEnabled = soundEffectEnabled,
        activePresetId = activePresetId,
        presets = AppGraph.engine.presets,
        lastGuard = lastGuard,
        selfTest = selfTest,
        driving = driving,
        inCall = inCall,
    )

    LaunchedEffect(destination) {
        if (destination == AuroraDestination.Settings || destination == AuroraDestination.Sources) {
            AppGraph.refreshHealth()
        }
        if (destination != AuroraDestination.Tuning) AppGraph.stopTestSignal()
    }

    // 行车降级：切到行车立即停止测试信号
    LaunchedEffect(driving) {
        if (driving) AppGraph.stopTestSignal()
    }

    val measurementActions = MeasurementWorkbenchActions(
        onSelectSignal = AppGraph::selectMeasureSignal,
        onSelectChannels = AppGraph::selectMeasureChannels,
        onVolumeConfirmedChange = AppGraph::setMeasureVolumeConfirmed,
        onToggleSignal = AppGraph::toggleTestSignal,
        onGateInputChange = AppGraph::updateGateInput,
        onRequestCalibrationFile = { calibrationPicker.launch(arrayOf("*/*")) },
        onSelectCalibration = AppGraph::selectCalibration,
        onSelectAbMode = AppGraph::setAbMode,
        onSelectPresetA = AppGraph::selectPresetA,
        onSelectPresetB = AppGraph::selectPresetB,
        onRequestBeforeCurve = {
            pendingCurveSlot = CurveSlot.BEFORE
            curvePicker.launch(arrayOf("*/*"))
        },
        onRequestAfterCurve = {
            pendingCurveSlot = CurveSlot.AFTER
            curvePicker.launch(arrayOf("*/*"))
        },
        onStartBlind = AppGraph::startBlindListening,
        onSubmitBlindScore = AppGraph::submitBlindScore,
        onNextBlindSample = AppGraph::nextBlindSample,
        onResetBlind = AppGraph::resetBlindListening,
        onExportReport = AppGraph::exportMeasurementReport,
    )

    val onPlayPause: () -> Unit = {
        if (playback.error != null) AppGraph.player.retry() else AppGraph.player.togglePlayPause()
    }

    val currentTrack = playback.track
    val miniState = MiniPlayerUiState(
        title = currentTrack?.title ?: "未选择曲目",
        subtitle = if (currentTrack == null) {
            "在资料库搜索后点歌"
        } else {
            currentTrack.artistText.ifEmpty { currentTrack.source.label }
        },
        isPlaying = playback.isPlaying,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(AuroraColors.Deepest, AuroraColors.Page),
                )
            )
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            AuroraNavRail(
                current = destination,
                onSelect = { destinationKey = it.name },
            )

            // 导航栏与内容之间的细分隔线，避免深底粘连
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(AuroraColors.Hairline.copy(alpha = 0.6f))
            )

            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (destination != AuroraDestination.NowPlaying) {
                    AuroraTopBar(
                        destination = destination,
                        glassLevel = glassLevel,
                        onGlassLevelChange = onGlassLevelChange,
                        driveMode = driveMode,
                        onDriveModeChange = onDriveModeChange,
                        engine = engineUi,
                    )
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = CarMetrics.screenHorizontalPadding)
                ) {
                    when (destination) {
                        AuroraDestination.NowPlaying -> NowPlayingScreen(
                            state = playback,
                            glassLevel = glassLevel,
                            onGlassLevelChange = onGlassLevelChange,
                            driveMode = driveMode,
                            onDriveModeChange = onDriveModeChange,
                            onPlayPause = onPlayPause,
                            onNext = { AppGraph.player.next() },
                            onPrevious = { AppGraph.player.previous() },
                            onSeek = { AppGraph.player.seekTo(it) },
                            onPickQueue = onPickQueue,
                            engine = engineUi,
                            onToggleSoundEffect = AppGraph::toggleSoundEffect,
                            onNextPreset = { AppGraph.selectTuningPreset(nextPresetId(engineUi)) },
                            onSelectQuality = AppGraph::setQuality,
                            onSwitchSource = AppGraph::switchSource,
                            bookmarked = library.favorites.any { it.key == (playback.track ?: playback.requested)?.key },
                            onToggleBookmark = {
                                AppGraph.toggleBookmark(playback.track ?: playback.requested)
                            },
                        )

                        AuroraDestination.Library -> LibraryScreen(
                            state = search,
                            health = health,
                            onQueryChange = AppGraph::setQuery,
                            onSearch = AppGraph::search,
                            onPick = { index ->
                                AppGraph.playFromSearch(index)
                                destinationKey = AuroraDestination.NowPlaying.name
                            },
                            local = localAudio,
                            onScanLocal = requestLocalScan,
                            onPlayLocal = { tracks, index ->
                                AppGraph.playLocal(tracks, index)
                                destinationKey = AuroraDestination.NowPlaying.name
                            },
                            onEnqueueLocal = AppGraph::enqueueLocal,
                            library = library,
                            onPlayLibrary = { tracks, index ->
                                AppGraph.playLibraryTracks(tracks, index)
                                destinationKey = AuroraDestination.NowPlaying.name
                            },
                            onEnqueueLibrary = AppGraph::enqueueLibraryTracks,
                            onToggleFavorite = { AppGraph.toggleBookmark(it) },
                            onRemoveFavorite = AppGraph::removeFavorite,
                            onClearRecent = AppGraph::clearRecent,
                            onCreatePlaylist = { AppGraph.createPlaylist(it) },
                            onRenamePlaylist = AppGraph::renamePlaylist,
                            onDeletePlaylist = AppGraph::deletePlaylist,
                            onAddToPlaylist = AppGraph::addToPlaylist,
                            onRemoveFromPlaylist = AppGraph::removeFromPlaylist,
                            onMoveTrackInPlaylist = AppGraph::moveTrackInPlaylist,
                            onMovePlaylist = AppGraph::movePlaylist,
                        )

                        AuroraDestination.Sources -> SourceManageScreen(
                            state = sourceManage,
                            onRefresh = AppGraph::refreshHealth,
                            onSetEnabled = AppGraph::setSourceEnabled,
                            onClearAll = AppGraph::clearAllSources,
                        )

                        AuroraDestination.Tuning -> TuningWorkbenchScreen(
                            engine = engineUi,
                            draft = tuningDraft,
                            measurementImport = measurementImport,
                            measurement = measureWorkbench,
                            measurementActions = measurementActions,
                            guardInfo = guardInfo,
                            draftApplied = tuningApplied == tuningDraft,
                            onSelectPreset = AppGraph::selectTuningPreset,
                            onRunSelfTest = AppGraph::runEngineSelfTest,
                            onDraftChange = AppGraph::setTuningDraft,
                            onApplyDraft = AppGraph::applyTuningDraft,
                            onResetDraft = AppGraph::resetTuningDraft,
                            onRequestMeasurementFile = { measurementPicker.launch(arrayOf("*/*")) },
                            onDismissMeasurement = AppGraph::dismissMeasurementImport,
                        )

                        AuroraDestination.Settings -> SettingsScreen(
                            health = health,
                            diagnostics = diagnostics,
                            engine = engineUi,
                            engineDiagnostics = engineDiagnostics,
                            onRefreshHealth = AppGraph::refreshHealth,
                            onRunDiagnostics = AppGraph::runDiagnostics,
                            onRefreshEngineDiagnostics = AppGraph::refreshEngineDiagnostics,
                            expiredSources = expiredSources,
                            onCreateQrLogin = AppGraph::createQrLogin,
                            onCheckQrLogin = AppGraph::checkQrLogin,
                            qqLoginDiagnostics = qqLoginDiagnostics,
                            playbackDiagnostics = playbackDiagnostics,
                            onWebCookieLogin = AppGraph::loginWithWebQqCookie,
                            onLogout = AppGraph::logoutSource,
                        )
                    }
                }

                // 播放页自带通栏传输条，其余页显示迷你播放条（方案 §6.4）。
                if (destination != AuroraDestination.NowPlaying) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(CarMetrics.miniPlayerBandHeight)
                            .padding(horizontal = CarMetrics.screenHorizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        MiniPlayerBar(
                            state = miniState,
                            onPlayPause = onPlayPause,
                            onNext = { AppGraph.player.next() },
                            onExpand = { destinationKey = AuroraDestination.NowPlaying.name },
                            glassLevel = glassLevel,
                            driving = driving,
                        )
                    }
                }
            }
        }

        // 失败 / 音质回落 toast：全局底部浮层，点按立即关闭，3.5 s 自动消失
        toast?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = if (destination == AuroraDestination.NowPlaying) 36.dp
                        else CarMetrics.miniPlayerBandHeight + 14.dp
                    )
                    .clip(RoundedCornerShape(AuroraRadius.panel))
                    .background(AuroraColors.Warning.copy(alpha = 0.18f))
                    .border(1.dp, AuroraColors.Warning.copy(alpha = 0.55f), RoundedCornerShape(AuroraRadius.panel))
                    .clickable { AppGraph.dismissToast() }
                    .padding(horizontal = AuroraSpacing.md, vertical = 10.dp),
            ) {
                Text(
                    text = message.text,
                    style = AuroraType.label,
                    color = AuroraColors.Warning,
                    maxLines = 2,
                )
            }
        }
    }
}

/** SAF 选择文本文件（≤1MB）：返回 displayName 与文本内容；用于校准 CSV / 测量曲线导入。 */
private suspend fun readPickedDocument(context: Context, uri: Uri): Result<Pair<String, String>> =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "测量文件"
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    displayName = cursor.getString(0) ?: displayName
                }
            }
            val text = resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val buffer = CharArray(1_000_001)
                var total = 0
                while (total < buffer.size) {
                    val read = reader.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                String(buffer, 0, total.coerceAtMost(1_000_000))
            }.orEmpty()
            displayName to text
        }
    }

@Composable
private fun AuroraNavRail(
    current: AuroraDestination,
    onSelect: (AuroraDestination) -> Unit,
) {
    Column(
        Modifier
            .width(CarMetrics.navRailWidth)
            .fillMaxHeight()
            .background(AuroraColors.Deepest.copy(alpha = 0.60f))
            .padding(vertical = AuroraSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(AuroraRadius.image))
                .background(
                    Brush.linearGradient(
                        colors = listOf(AuroraColors.Accent, AuroraColors.AccentBlue),
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "A6",
                style = AuroraType.label.copy(fontSize = 12.sp),
                color = AuroraColors.Deepest,
            )
        }

        Spacer(Modifier.height(AuroraSpacing.lg))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
        ) {
            AuroraDestination.entries.forEach { item ->
                NavRailItem(
                    destination = item,
                    selected = item == current,
                    onClick = { onSelect(item) },
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Text(
            text = "v0",
            style = AuroraType.caption,
            color = AuroraColors.TextDecoration,
        )
    }
}

@Composable
private fun NavRailItem(
    destination: AuroraDestination,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) AuroraColors.Accent else AuroraColors.TextSecondary
    val background = if (selected) AuroraColors.Accent.copy(alpha = 0.14f) else Color.Transparent

    Column(
        Modifier
            .size(CarMetrics.navRailItemSize)
            .clip(RoundedCornerShape(AuroraRadius.panel))
            .background(background)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = destination.label,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(AuroraSpacing.xxs))
        Text(
            text = destination.label,
            style = AuroraType.caption,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun AuroraTopBar(
    destination: AuroraDestination,
    glassLevel: GlassLevel,
    onGlassLevelChange: (GlassLevel) -> Unit,
    driveMode: DriveMode,
    onDriveModeChange: (DriveMode) -> Unit,
    engine: EngineUiState,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(CarMetrics.topBarHeight)
            .padding(horizontal = CarMetrics.screenHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = destination.label,
            style = AuroraType.headline,
            color = AuroraColors.TextPrimary,
        )
        Spacer(Modifier.weight(1f))
        // 路由胶囊跟随真实引擎状态：平板无 bus10_3da_out 自动回退时显示 STEREO FALLBACK
        StatusCapsule(
            text = engine.routeLabel,
            tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
        )
        Spacer(Modifier.width(AuroraSpacing.sm))
        DriveModeToggle(
            current = driveMode,
            onSelect = onDriveModeChange,
        )
        Spacer(Modifier.width(AuroraSpacing.xs))
        GlassLevelSelector(
            current = glassLevel,
            onSelect = onGlassLevelChange,
        )
    }
}
