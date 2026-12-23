package com.xiaota.app

import android.content.Context
import com.aurora06.source.AudioQuality
import com.aurora06.source.FailureReason
import com.aurora06.source.QrLoginKey
import com.aurora06.source.QrLoginState
import com.aurora06.source.SearchOutcome
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.core.engine.EngineDiagnosticsJson
import com.xiaota.core.engine.EngineGateway
import com.xiaota.core.library.LibraryData
import com.xiaota.core.library.PlaylistAddResult
import com.xiaota.core.library.PlaylistStore
import com.xiaota.core.library.PrefLibraryStorage
import com.xiaota.core.library.UserPlaylist
import com.xiaota.core.local.LocalAudioGroup
import com.xiaota.core.local.LocalAudioGrouper
import com.xiaota.core.local.LocalAudioScanner
import com.xiaota.core.local.LocalAudioTrack
import com.xiaota.core.player.AuroraPlayer
import com.xiaota.core.player.CallStateMonitor
import com.xiaota.core.player.EnqueueResult
import com.xiaota.core.source.CookieLoginOutcome
import com.xiaota.core.source.LOGINABLE_SOURCES
import com.xiaota.core.source.LoginMethod
import com.xiaota.core.source.SourceRepository
import com.xiaota.core.source.isSessionExpiredLike
import com.xiaota.core.tuning.AbMode
import com.xiaota.core.tuning.BlindListening
import com.xiaota.core.tuning.CalibrationStore
import com.xiaota.core.tuning.CurveSlot
import com.xiaota.core.tuning.EnginePresets
import com.xiaota.core.tuning.GateInput
import com.xiaota.core.tuning.MeasureWorkbench
import com.xiaota.core.tuning.MeasurementFile
import com.xiaota.core.tuning.MeasurementParseResult
import com.xiaota.core.tuning.MeasurementParser
import com.xiaota.core.tuning.MeasurementReportPackager
import com.xiaota.core.tuning.MeasurementWorkbenchState
import com.xiaota.core.tuning.PrefCalibrationStorage
import com.xiaota.core.tuning.ReportExportResult
import com.xiaota.core.tuning.StubMeasurementParser
import com.xiaota.core.tuning.TestSignalChannels
import com.xiaota.core.tuning.TestSignalKind
import com.xiaota.core.tuning.TestSignalPlayer
import com.xiaota.core.tuning.TuningDraft
import com.xiaota.engine.android.EngineImpl
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.sources.SourceManageUiState
import com.xiaota.feature.tuning.MeasurementImportUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 三源并发搜索结果：单源失败只影响自己那一行。 */
data class SearchUiState(
    val query: String = "",
    val loading: Boolean = false,
    val outcomes: List<SearchOutcome> = emptyList(),
    val error: String? = null,
) {
    val tracks: List<Track> get() = outcomes.flatMap { it.tracks }
}

data class DiagnosticsUiState(
    val running: Boolean = false,
    val text: String = "",
    val error: String? = null,
)

/** 失败 toast（交互对齐云屿 496：失败 toast 回灌）：全局浮层，3.5 s 自动消失。 */
data class UiToast(val id: Long, val text: String)

/** 引擎诊断快照：engine.diagnosticsJson() 的原文 + 读取状态（设置页直接展示）。 */
data class EngineDiagnosticsUiState(
    val running: Boolean = false,
    val text: String = "",
    val error: String? = null,
)

/** 本地音乐（MediaStore）扫描结果：按专辑 / 按目录两种归组。 */
data class LocalAudioUiState(
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    val byAlbum: List<LocalAudioGroup> = emptyList(),
    val byDirectory: List<LocalAudioGroup> = emptyList(),
    val trackCount: Int = 0,
    val error: String? = null,
)

/**
 * 进程级单例：音源仓库 + 播放器 + 搜索/诊断/音源管理/调音草稿状态。
 * 车机只有一个 Activity、壳不重建，放这里比 ViewModel 更省事。
 */
object AppGraph {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 测量文件解析器：本轮为 stub，只做结构预览。 */
    private val measurementParser: MeasurementParser = StubMeasurementParser()

    lateinit var repository: SourceRepository
        private set
    lateinit var player: AuroraPlayer
        private set
    lateinit var playlists: PlaylistStore
        private set

    /** 引擎门面：只挂真实 EngineImpl（M1c：AUTO 优先 3DA 12ch，无 bus10_3da_out 自动回退 2ch）。 */
    lateinit var engine: EngineGateway
        private set

    private val _search = MutableStateFlow(SearchUiState())
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _health = MutableStateFlow<List<SourceHealth>>(emptyList())
    val health: StateFlow<List<SourceHealth>> = _health.asStateFlow()

    /** 已保存登录态但被音源判为失效/风控拒绝的音源（重登或退出后清除）。 */
    private val _expiredSources = MutableStateFlow<Set<Source>>(emptySet())
    val expiredSources: StateFlow<Set<Source>> = _expiredSources.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiagnosticsUiState())
    val diagnostics: StateFlow<DiagnosticsUiState> = _diagnostics.asStateFlow()

    private val _sourceManage = MutableStateFlow(SourceManageUiState())
    val sourceManage: StateFlow<SourceManageUiState> = _sourceManage.asStateFlow()

    private val _tuningDraft = MutableStateFlow(EnginePresets.flatDraft())
    val tuningDraft: StateFlow<TuningDraft> = _tuningDraft.asStateFlow()

    /** 最近一次成功下发给引擎的草稿（用于「已下发 / 草稿未下发」判断）。 */
    private val _tuningApplied = MutableStateFlow<TuningDraft?>(null)
    val tuningApplied: StateFlow<TuningDraft?> = _tuningApplied.asStateFlow()

    private val _engineDiagnostics = MutableStateFlow(EngineDiagnosticsUiState())
    val engineDiagnostics: StateFlow<EngineDiagnosticsUiState> = _engineDiagnostics.asStateFlow()

    private val _measurementImport = MutableStateFlow(MeasurementImportUiState())
    val measurementImport: StateFlow<MeasurementImportUiState> = _measurementImport.asStateFlow()

    /** 测量工作台状态（协议 v1 裁决口径：信号/门禁/校准/A-B 盲听/报告导出）。 */
    private val _measureWorkbench = MutableStateFlow(MeasurementWorkbenchState())
    val measureWorkbench: StateFlow<MeasurementWorkbenchState> = _measureWorkbench.asStateFlow()

    private var calibrationStore: CalibrationStore? = null
    private var signalPlayer: TestSignalPlayer? = null
    private var signalStopJob: Job? = null
    private var lastReportExport: ReportExportResult? = null

    private val _inCall = MutableStateFlow(false)
    val inCall: StateFlow<Boolean> = _inCall.asStateFlow()

    private val _toast = MutableStateFlow<UiToast?>(null)
    val toast: StateFlow<UiToast?> = _toast.asStateFlow()

    /** 持久化的本地资料库：收藏、最近播放、自建歌单（SharedPreferences JSON，重启保留）。 */
    private val _library = MutableStateFlow(LibraryData())
    val library: StateFlow<LibraryData> = _library.asStateFlow()

    private val _localAudio = MutableStateFlow(LocalAudioUiState())
    val localAudio: StateFlow<LocalAudioUiState> = _localAudio.asStateFlow()

    /** QQ 原生扫码诊断（状态码 / errcode / 域名 / 时间 / 脱敏 Cookie 名），设置页弹窗可展开查看。 */
    private val _qqLoginDiagnostics = MutableStateFlow<List<String>>(emptyList())
    val qqLoginDiagnostics: StateFlow<List<String>> = _qqLoginDiagnostics.asStateFlow()

    /** 播放诊断（ENDED→下一首 >5s 慢切歌，先观测不硬改），设置页右栏展示。 */
    private val _playbackDiagnostics = MutableStateFlow<List<String>>(emptyList())
    val playbackDiagnostics: StateFlow<List<String>> = _playbackDiagnostics.asStateFlow()

    private var appContext: Context? = null
    private val localTracks = ArrayList<LocalAudioTrack>()
    private var callMonitor: CallStateMonitor? = null
    private var toastSeq = 0L
    private var toastJob: Job? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        if (::player.isInitialized) return
        playlists = PlaylistStore(PrefLibraryStorage(context.applicationContext))
        _library.value = playlists.snapshot
        syncFavoriteCounts()
        repository = SourceRepository(context)
        player = AuroraPlayer(context, repository)
        engine = EngineGateway(EngineImpl(context.applicationContext))
        engine.start()
        _tuningApplied.value = _tuningDraft.value
        calibrationStore = CalibrationStore(PrefCalibrationStorage(context.applicationContext)).also { store ->
            val loaded = store.load()
            _measureWorkbench.update {
                it.copy(calibrations = loaded.profiles, selectedCalibration = loaded.selectedName)
            }
        }
        signalPlayer = TestSignalPlayer()
        refreshEngineDiagnostics()

        // 通话态：3DA 被系统拒绝 → 瞬态回退 2ch（不锁死），挂断后重试 3DA
        val monitor = CallStateMonitor(context.applicationContext)
        callMonitor = monitor
        scope.launch {
            monitor.inCall.collect { inCall ->
                _inCall.value = inCall
                player.setInCall(inCall)
                if (inCall) {
                    engine.enterCallFallback()
                    showToast("通话中：3DA 暂不可用，已瞬态回退 2ch；挂断后自动重试")
                } else {
                    engine.exitCallFallback()
                }
            }
        }
        monitor.start()

        // 播放诊断（ENDED→下一首 >5s）回灌，供设置页观测
        scope.launch {
            player.diagnostics.collect { list -> _playbackDiagnostics.value = list }
        }
        // 失败 toast / 音质回落提示：统一从播放状态回灌到全局浮层
        scope.launch {
            player.state.map { it.error }.distinctUntilChanged().collect { err ->
                if (err != null) showToast(err)
            }
        }
        // 登录态失效检测：已登录音源取流被 LOGIN_REQUIRED / CRISIS_BLOCKED 拒绝 → 标记并提示重新登录
        scope.launch {
            player.state.map { it.authFailureSource }.distinctUntilChanged().collect { src ->
                if (src != null) markSessionExpired(src, "取流被拒绝")
            }
        }
        scope.launch {
            player.state.map { it.qualityHint }.distinctUntilChanged().collect { hint ->
                if (hint != null) showToast(hint)
            }
        }
        // 最近播放：以实际起播曲目为准，去重置顶并落盘；切歌/跨源兜底后同样记录
        scope.launch {
            player.state.map { it.track }.distinctUntilChanged().collect { track ->
                if (track != null) recordRecent(track)
            }
        }
        // 游客优先：只有未登录且遇到 VIP / 需登录曲目才提示一次登录（登录后不再提示，冷启由持久化恢复）
        scope.launch {
            player.state.map { Triple(it.failureReason, it.requested?.source, it.error) }
                .distinctUntilChanged { a, b -> a.first == b.first && a.second == b.second }
                .collect { (reason, source, _) ->
                    val src = source ?: return@collect
                    if (repository.kit.isLoggedIn(src)) return@collect
                    when (reason) {
                        FailureReason.VIP_REQUIRED ->
                            promptGuestLoginOnce(
                                "vip:${src.name}",
                                "游客默认播放免费/标准音质：该曲需 VIP 会员，可到「设置」页扫码登录 ${src.label}",
                            )
                        FailureReason.LOGIN_REQUIRED ->
                            promptGuestLoginOnce(
                                "login:${src.name}",
                                "该曲需要登录后播放，可到「设置」页扫码登录 ${src.label}",
                            )
                        else -> Unit
                    }
                }
        }
        // 冷启恢复：直接从持久化会话读取登录态并刷新账号区，避免重启后显示游客
        refreshHealth()
    }

    private val guestLoginHintShown = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun hasAnyLogin(): Boolean = LOGINABLE_SOURCES.any { repository.kit.isLoggedIn(it) }

    /** 游客态登录提示：已登录不提示；同一类提示同一进程只弹一次，避免反复打扰。 */
    private fun promptGuestLoginOnce(key: String, text: String) {
        if (!::repository.isInitialized || hasAnyLogin()) return
        if (guestLoginHintShown.add(key)) showToast(text)
    }

    fun showToast(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val id = ++toastSeq
        _toast.value = UiToast(id, trimmed)
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(3500L)
            if (_toast.value?.id == id) _toast.value = null
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        _toast.value = null
    }

    fun setQuery(query: String) {
        _search.update { it.copy(query = query) }
    }

    fun search() {
        val keyword = _search.value.query.trim()
        if (keyword.isEmpty()) return
        val enabled = _sourceManage.value.enabledSources
        if (enabled.isEmpty()) {
            val message = "全部音源已禁用：请到「音源」页启用至少一个音源"
            _search.update {
                it.copy(loading = false, outcomes = emptyList(), error = message)
            }
            showToast(message)
            return
        }
        scope.launch {
            _search.update { it.copy(loading = true, error = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.searchAll(keyword, sources = enabled) }
            }
            result.onSuccess { report ->
                _search.update { it.copy(loading = false, outcomes = report.outcomes, error = null) }
                val failures = report.outcomes.associate { it.source to it.error }
                _sourceManage.update { state ->
                    state.copy(
                        items = state.items.map { item ->
                            if (item.source !in failures) {
                                item
                            } else {
                                item.copy(failure = failures[item.source])
                            }
                        },
                    )
                }
                report.outcomes.filter { it.error != null }.forEach { outcome ->
                    showToast("${outcome.source.label} 搜索失败：${outcome.error}")
                }
                report.outcomes.forEach { outcome ->
                    if (outcome.failureReason?.isSessionExpiredLike() == true) {
                        markSessionExpired(outcome.source, "搜索被拒绝")
                    }
                }
            }.onFailure { t ->
                val message = repository.hint(t)
                _search.update { it.copy(loading = false, error = message) }
                showToast("搜索失败：$message")
            }
        }
    }

    /** 点搜索结果第 [index] 首：整页结果作为队列，从这一首起播。 */
    fun playFromSearch(index: Int) {
        val tracks = _search.value.tracks
        if (index !in tracks.indices) return
        player.play(tracks, index)
    }

    /** 切档即时重载（保进度）。默认标准 128k 游客可听；主动选高码率且未登录时才提示登录。 */
    fun setQuality(quality: AudioQuality) {
        if (quality in HIGH_QUALITIES) {
            promptGuestLoginOnce(
                "quality",
                "高码率（${quality.label}）通常需要登录会员；游客默认先播放标准 128k 免费版本，可到「设置」页扫码登录",
            )
        }
        player.setQuality(quality)
    }

    private val HIGH_QUALITIES = setOf(
        AudioQuality.EXHIGH,
        AudioQuality.LOSSLESS,
        AudioQuality.HIRES,
        AudioQuality.SPATIAL,
    )

    /** 切源保进度重播（只在启用音源里找同曲；无匹配时回灌失败 toast）。 */
    fun switchSource() {
        val enabled = _sourceManage.value.enabledSources
        player.switchSource(enabled.ifEmpty { Source.online })
    }

    // ---------- 本地音频（MediaStore 扫描 → 按专辑/目录归组 → 进队列/播放） ----------

    fun scanLocalAudio() {
        val ctx = appContext ?: return
        if (_localAudio.value.scanning) return
        scope.launch {
            _localAudio.update { it.copy(scanning = true, error = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) { LocalAudioScanner(ctx).scan() }
            }
            result.onSuccess { items ->
                localTracks.clear()
                localTracks.addAll(items)
                _localAudio.value = LocalAudioUiState(
                    scanning = false,
                    scanned = true,
                    byAlbum = LocalAudioGrouper.byAlbum(items),
                    byDirectory = LocalAudioGrouper.byDirectory(items),
                    trackCount = items.size,
                    error = null,
                )
                showToast(if (items.isEmpty()) "本地未扫描到音频文件" else "本地音乐扫描完成：${items.size} 首")
            }.onFailure { t ->
                _localAudio.value = LocalAudioUiState(
                    scanning = false,
                    scanned = true,
                    error = "扫描本地音频失败：${t.javaClass.simpleName} ${t.message.orEmpty().take(80)}",
                )
                showToast(_localAudio.value.error.orEmpty())
            }
        }
    }

    /** 本地曲目入队并播放：整组作为队列，从 [index] 起播（MediaStore content:// 直出）。 */
    fun playLocal(tracks: List<Track>, index: Int) {
        if (index !in tracks.indices) return
        player.play(tracks, index)
    }

    /** 本地曲目追加到当前队列末尾（不打断正在播放的曲目；队列为空时从第一首开始播）。 */
    fun enqueueLocal(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val hadTrack = player.state.value.track != null
        val result = player.enqueue(tracks)
        if (hadTrack) enqueueToast(result)?.let(::showToast)
    }

    /** 入队结果 toast：按实际追加数提示，全部去重时明确告知未加入，不再误报「已加入队列：N 首」。 */
    private fun enqueueToast(result: EnqueueResult): String? = when {
        result.added > 0 && result.skipped > 0 ->
            "已加入队列：${result.added} 首（已跳过 ${result.skipped} 首重复）"
        result.added > 0 -> "已加入队列：${result.added} 首"
        result.alreadyQueued -> "未加入队列：曲目已在队列中"
        else -> null
    }

    /** 收藏（原书签）：不依赖账号/cookie，只记 Track 引用并持久化到本机。 */
    fun toggleBookmark(track: Track?) {
        if (track == null) return
        val added = playlists.toggleFavorite(track)
        reloadLibrary()
        showToast(if (added) "已收藏：${track.title}" else "已取消收藏：${track.title}")
    }

    fun removeFavorite(trackKey: String) {
        if (playlists.removeFavorite(trackKey)) {
            reloadLibrary()
            showToast("已取消收藏")
        }
    }

    fun clearRecent() {
        if (playlists.clearRecent()) {
            reloadLibrary()
            showToast("已清空最近播放")
        }
    }

    // ---------- 我的歌单（收藏 / 最近播放 / 自建歌单） ----------

    private fun reloadLibrary() {
        _library.value = playlists.snapshot
        syncFavoriteCounts()
    }

    private fun syncFavoriteCounts() {
        val favorites = _library.value.favorites
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { item ->
                    item.copy(bookmarkCount = favorites.count { it.source == item.source })
                },
            )
        }
    }

    private fun recordRecent(track: Track) {
        if (playlists.recordRecent(track)) {
            _library.value = playlists.snapshot
        }
    }

    fun createPlaylist(name: String): UserPlaylist? {
        val created = playlists.createPlaylist(name)
        if (created == null) {
            showToast("歌单名不能为空")
            return null
        }
        reloadLibrary()
        showToast("已新建歌单：${created.name}")
        return created
    }

    fun renamePlaylist(playlistId: String, name: String) {
        if (playlists.renamePlaylist(playlistId, name)) {
            reloadLibrary()
            showToast("歌单已重命名：${name.trim()}")
        } else {
            showToast("重命名失败：歌单名不能为空或歌单不存在")
        }
    }

    fun deletePlaylist(playlistId: String) {
        val name = playlists.playlist(playlistId)?.name
        if (playlists.deletePlaylist(playlistId)) {
            reloadLibrary()
            showToast("已删除歌单${name?.let { "：$it" }.orEmpty()}")
        }
    }

    fun addToPlaylist(playlistId: String, track: Track) {
        val name = playlists.playlist(playlistId)?.name.orEmpty()
        when (playlists.addToPlaylist(playlistId, track)) {
            PlaylistAddResult.ADDED -> {
                reloadLibrary()
                showToast("已加入歌单「$name」：${track.title}")
            }
            PlaylistAddResult.ALREADY_EXISTS -> showToast("歌单「$name」已包含：${track.title}")
            PlaylistAddResult.NOT_FOUND -> showToast("歌单不存在")
            PlaylistAddResult.EMPTY_NAME -> showToast("歌单名不能为空")
        }
    }

    fun removeFromPlaylist(playlistId: String, trackKey: String) {
        if (playlists.removeFromPlaylist(playlistId, trackKey)) {
            reloadLibrary()
            showToast("已从歌单移出")
        }
    }

    fun moveTrackInPlaylist(playlistId: String, trackKey: String, delta: Int) {
        if (playlists.moveTrackInPlaylist(playlistId, trackKey, delta)) {
            reloadLibrary()
        }
    }

    fun movePlaylist(playlistId: String, delta: Int) {
        if (playlists.movePlaylist(playlistId, delta)) {
            reloadLibrary()
        }
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        val track = _library.value.playlists.firstOrNull { it.id == playlistId }?.tracks?.getOrNull(fromIndex) ?: return
        if (playlists.moveTrackInPlaylist(playlistId, track.key, toIndex - fromIndex)) {
            reloadLibrary()
        }
    }

    /** 我的歌单/收藏/最近播放：点列表项从该位置起播（整表作为队列）。 */
    fun playLibraryTracks(tracks: List<Track>, index: Int) {
        if (index !in tracks.indices) return
        player.play(tracks, index)
    }

    /** 我的歌单/收藏/最近播放：追加到当前队列末尾（队列为空时起播）。 */
    fun enqueueLibraryTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val wasEmpty = player.state.value.queue.isEmpty()
        val result = player.enqueue(tracks)
        // 队列为空时 player.enqueue 直接起播整表，不提示「已加入队列」
        if (!wasEmpty) enqueueToast(result)?.let(::showToast)
    }

    fun refreshHealth() {
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.health() }
            }
            result.onSuccess { list ->
                _health.value = list
                // 已退出/已失效清除的音源不再标记为「登录态失效」
                _expiredSources.update { old ->
                    old.filter { s -> list.firstOrNull { it.source == s }?.loggedIn == true }.toSet()
                }
                _sourceManage.update { state ->
                    state.copy(
                        items = state.items.map { item ->
                            val health = list.firstOrNull { it.source == item.source }
                            if (health == null) {
                                item
                            } else {
                                item.copy(
                                    loggedIn = health.loggedIn,
                                    account = health.account,
                                    failure = null,
                                )
                            }
                        },
                        healthChecked = true,
                        healthError = null,
                    )
                }
            }.onFailure { t ->
                _health.value = emptyList()
                _sourceManage.update { it.copy(healthError = repository.hint(t)) }
            }
        }
    }

    fun runDiagnostics() {
        val keyword = _search.value.query.trim().ifEmpty { "纯音乐 轻音乐" }
        scope.launch {
            _diagnostics.update { it.copy(running = true, error = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.diagnoseText(keyword) }
            }
            result.onSuccess { text ->
                _diagnostics.update { it.copy(running = false, text = text) }
            }.onFailure { t ->
                val message = repository.hint(t)
                _diagnostics.update { it.copy(running = false, error = message) }
                showToast("诊断失败：$message")
            }
        }
    }

    // ---------- 音源管理页 ----------

    fun setSourceEnabled(source: Source, enabled: Boolean) {
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { if (it.source == source) it.copy(enabled = enabled) else it },
                lastAction = "${source.label}已${if (enabled) "启用" else "禁用"}（仅过滤搜索请求）",
            )
        }
    }

    /** 一键清除：调用各音源 logout() 清掉本机会话，再刷新登录态。 */
    fun clearAllSources() {
        runCatching { repository.clearAllSessions() }
        _expiredSources.value = emptySet()
        expiredToastShown.clear()
        guestLoginHintShown.clear()
        _health.value = emptyList()
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { it.copy(loggedIn = false, account = "", failure = null) },
                lastAction = "已一键清除三源本地会话（Cookie / token）",
                healthChecked = false,
                healthError = null,
            )
        }
        showToast("已一键清除三源本地登录会话")
        refreshHealth()
    }

    // ---------- 账号登录（设置页）：全部扫码（网易云 / 酷狗 / QQ 原生扫码 + WebView 兜底） ----------

    fun loginMethodOf(source: Source): LoginMethod = repository.auth.loginMethod(source)

    private fun refreshQqDiagnostics() {
        if (!::repository.isInitialized) return
        _qqLoginDiagnostics.value = repository.auth.qqDiagnostics().map { it.line() }
    }

    /** 扫码第一步：申请一次性二维码（QQ 为 ptqrshow PNG 原图；网易云 / 酷狗为套件二维码）。失败由 UI 展示原因。 */
    suspend fun createQrLogin(source: Source): Result<QrLoginKey> {
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.auth.createQrLogin(source) }
        }
        if (source == Source.QQ) refreshQqDiagnostics()
        return result
    }

    /** 扫码轮询：Waiting/Scanned 继续轮询；QQ 确认后完成换票并持久化；Success 后刷新搜索与当前曲目。 */
    suspend fun checkQrLogin(source: Source, key: String): QrLoginState {
        val state = withContext(Dispatchers.IO) {
            runCatching { repository.auth.checkQrLogin(source, key) }
                .getOrElse { QrLoginState.Failed(repository.hint(it)) }
        }
        if (source == Source.QQ) refreshQqDiagnostics()
        if (state is QrLoginState.Success) {
            onLoginSucceeded(source, state.nickname)
        }
        return state
    }

    /** QQ WebView 兜底扫码：CookieManager 自动捕获的 cookie 交给内部 loginWithCookie 校验并持久化。 */
    suspend fun loginWithWebQqCookie(raw: String): CookieLoginOutcome {
        val outcome = withContext(Dispatchers.IO) { repository.auth.loginWithCookie(Source.QQ, raw) }
        if (outcome.ok) onLoginSucceeded(Source.QQ, outcome.account)
        return outcome
    }

    fun logoutSource(source: Source) {
        runCatching { repository.auth.logout(source) }
        _expiredSources.update { it - source }
        expiredToastShown.remove(source)
        guestLoginHintShown.clear()
        _health.update { list ->
            list.map { if (it.source == source) it.copy(loggedIn = false, account = "") else it }
        }
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.source == source) item.copy(loggedIn = false, account = "", failure = null) else item
                },
                lastAction = "${source.label} 已退出登录",
            )
        }
        showToast("${source.label} 已退出登录")
        refreshHealth()
    }

    /**
     * 登录成功后的统一收尾（不打断当前播放）：
     * 1) 清失效标记 + 刷新登录态；2) 用当前关键词静默重搜（不覆盖旧结果除非新搜索成功）；
     * 3) 若当前播放曲目正来自该音源且是试听/未取流成功，则按新权限从当前进度重取流；其它音源播放不动。
     */
    private fun onLoginSucceeded(source: Source, account: String) {
        _expiredSources.update { it - source }
        expiredToastShown.remove(source)
        guestLoginHintShown.clear()
        _health.update { list ->
            list.map {
                if (it.source == source) {
                    it.copy(loggedIn = true, account = account.takeIf { a -> a.isNotBlank() } ?: it.account)
                } else {
                    it
                }
            }
        }
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.source == source) item.copy(loggedIn = true, account = account, failure = null) else item
                },
            )
        }
        showToast("${source.label} 登录成功${if (account.isNotBlank()) "：$account" else ""}")
        refreshHealth()
        refreshSearchAfterLogin()
        runCatching { player.reResolveAfterLogin(source) }
    }

    /** 登录后静默重搜：保留当前播放/队列，只更新搜索结果与单源失败信息。 */
    private fun refreshSearchAfterLogin() {
        val keyword = _search.value.query.trim()
        if (keyword.isEmpty()) return
        val enabled = _sourceManage.value.enabledSources
        if (enabled.isEmpty()) return
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.searchAll(keyword, sources = enabled) }
            }
            result.onSuccess { report ->
                _search.update { it.copy(outcomes = report.outcomes, error = null) }
                val failures = report.outcomes.associate { it.source to it.error }
                _sourceManage.update { state ->
                    state.copy(
                        items = state.items.map { item ->
                            if (item.source !in failures) item else item.copy(failure = failures[item.source])
                        },
                    )
                }
                report.outcomes.forEach { outcome ->
                    if (outcome.failureReason?.isSessionExpiredLike() == true) {
                        markSessionExpired(outcome.source, "搜索被拒绝")
                    }
                }
            }
        }
    }

    /** 标记登录态失效：只在本地确有登录会话时提示（游客态失败不报「失效」）；同一失效只提示一次。 */
    private fun markSessionExpired(source: Source, cause: String) {
        if (!repository.kit.isLoggedIn(source)) return
        val fresh = source !in _expiredSources.value
        if (fresh) _expiredSources.update { it + source }
        if (fresh && expiredToastShown.add(source)) {
            showToast("${source.label} 登录态可能已失效（$cause），请到设置页重新登录")
        }
    }

    private val expiredToastShown = java.util.Collections.synchronizedSet(HashSet<Source>())

    // ---------- 调音工作台：真实预设 / 草稿下发 / 自检 / 引擎诊断 ----------

    fun setTuningDraft(draft: TuningDraft) {
        _tuningDraft.value = draft
    }

    /** 选预设：立即下发真实引擎，并把预设回填成可编辑草稿。 */
    fun selectTuningPreset(id: String) {
        engine.selectPreset(id)
        engine.presetDraft(id)?.let { draft ->
            _tuningDraft.value = draft
            _tuningApplied.value = draft
        }
        refreshEngineDiagnostics()
    }

    /** 工作台「应用到引擎」：草稿 → 12 通道 10 段预设，守卫回缩后下发。 */
    fun applyTuningDraft() {
        val draft = _tuningDraft.value
        val info = engine.applyDraft(draft)
        _tuningApplied.value = draft
        showToast(
            if (info.rawOk) {
                "已应用：${info.presetName}（守卫通过）"
            } else {
                "已应用：${info.presetName}（${info.label}，峰值 ${"%.1f".format(info.appliedReport.maxPeakDb)} dB）"
            },
        )
        refreshEngineDiagnostics()
    }

    /** 重置草稿为直通（不下发，等用户点「应用到引擎」）。 */
    fun resetTuningDraft() {
        _tuningDraft.value = EnginePresets.flatDraft()
    }

    /** 音效总开关：关 → 直通，开 → 恢复当前预设或工作台草稿；随后刷新 diagnosticsJson。 */
    fun toggleSoundEffect() {
        engine.setSoundEffectEnabled(!engine.soundEffectEnabled.value)
        refreshEngineDiagnostics()
    }

    /** 启动自检（驻车）：跑真实 selfTest()，并刷新 diagnosticsJson。 */
    fun runEngineSelfTest() {
        val report = runCatching { engine.runSelfTest() }.getOrNull()
        refreshEngineDiagnostics()
        if (report != null) {
            showToast(
                when {
                    !report.passed -> "自检未通过：${report.details.firstOrNull().orEmpty().take(60)}"
                    report.degraded -> "自检通过（降级）：${report.degradedReason.orEmpty().take(60)}"
                    else -> "自检通过（${report.route ?: "-"}，${report.packetsWritten} 包）"
                },
            )
        }
    }

    /** 读取 engine.diagnosticsJson() 并补 fallbackReason（与 UI 降级原因同源）；设置页直接展示，失败保留错误。 */
    fun refreshEngineDiagnostics() {
        if (!::engine.isInitialized) return
        scope.launch {
            _engineDiagnostics.update { it.copy(running = true, error = null) }
            val uiState = EngineUiState(
                status = engine.status.value,
                selfTest = engine.selfTest.value,
                inCall = _inCall.value,
            )
            val result = runCatching {
                val raw = withContext(Dispatchers.Default) { engine.diagnosticsJson() }
                EngineDiagnosticsJson.withFallbackReason(raw, uiState.degradedReason)
            }
            result.onSuccess { text ->
                _engineDiagnostics.value = EngineDiagnosticsUiState(running = false, text = text)
            }.onFailure { t ->
                _engineDiagnostics.value = EngineDiagnosticsUiState(
                    running = false,
                    error = "读取 diagnosticsJson 失败：${t.javaClass.simpleName} ${t.message.orEmpty().take(80)}",
                )
            }
        }
    }

    fun importMeasurement(fileName: String, content: String) {
        scope.launch {
            _measurementImport.value = MeasurementImportUiState(fileName = fileName, loading = true)
            val result = withContext(Dispatchers.Default) {
                runCatching { measurementParser.parse(MeasurementFile(fileName, content)) }
                    .getOrElse { t ->
                        MeasurementParseResult.Failed("解析异常：${t.javaClass.simpleName} ${t.message.orEmpty().take(80)}")
                    }
            }
            _measurementImport.value = MeasurementImportUiState(
                fileName = fileName,
                loading = false,
                result = result,
            )
        }
    }

    fun dismissMeasurementImport() {
        _measurementImport.value = MeasurementImportUiState()
    }

    // ---------- 测量工作台：五类测试信号 / 门禁 / 校准 CSV / A-B 盲听 / 报告导出 ----------

    fun selectMeasureSignal(kind: TestSignalKind) {
        if (_measureWorkbench.value.signalPlaying) stopTestSignal()
        _measureWorkbench.update { it.copy(signalKind = kind, signalError = null) }
    }

    fun selectMeasureChannels(channels: TestSignalChannels) {
        if (_measureWorkbench.value.signalPlaying) stopTestSignal()
        _measureWorkbench.update { it.copy(signalChannels = channels, signalError = null) }
    }

    fun setMeasureVolumeConfirmed(confirmed: Boolean) {
        _measureWorkbench.update { it.copy(volumeConfirmed = confirmed, signalError = null) }
    }

    /** 播放/停止测试信号：未确认音量先提示；AudioTrack 直接播 48k/24bit PCM，不经过引擎 DSP。 */
    fun toggleTestSignal() {
        val current = _measureWorkbench.value
        if (current.signalPlaying) {
            stopTestSignal()
            return
        }
        if (!current.volumeConfirmed) {
            _measureWorkbench.update { it.copy(signalError = "请先确认车机音量已调至 ≤30%（音量校准）再播放") }
            return
        }
        val spec = current.signalSpec
        val player = signalPlayer ?: TestSignalPlayer().also { signalPlayer = it }
        player.play(spec).onSuccess {
            signalStopJob?.cancel()
            _measureWorkbench.update { it.copy(signalPlaying = true, signalError = null) }
            signalStopJob = scope.launch {
                delay(spec.durationMs.toLong() + 150L)
                stopTestSignal()
            }
        }.onFailure { t ->
            _measureWorkbench.update {
                it.copy(
                    signalPlaying = false,
                    signalError = "播放失败：${t.javaClass.simpleName} ${t.message.orEmpty().take(80)}",
                )
            }
        }
    }

    fun stopTestSignal() {
        signalStopJob?.cancel()
        signalStopJob = null
        runCatching { signalPlayer?.stop() }
        _measureWorkbench.update { it.copy(signalPlaying = false) }
    }

    fun updateGateInput(input: GateInput) {
        _measureWorkbench.update { it.copy(gateInput = input) }
    }

    /** 导入校准 CSV（兼容 2 列与 6 列协议）：成功则落盘并选中，失败保留原状态并提示原因。 */
    fun importCalibration(name: String, content: String) {
        val next = MeasureWorkbench.importCalibration(_measureWorkbench.value, name, content, System.currentTimeMillis())
        _measureWorkbench.value = next
        if (next.calibrationError == null) {
            next.selectedCalibrationProfile?.let { profile ->
                calibrationStore?.save(profile)
                calibrationStore?.load()?.let { loaded ->
                    _measureWorkbench.update {
                        it.copy(calibrations = loaded.profiles, selectedCalibration = loaded.selectedName)
                    }
                }
            }
            showToast("已导入校准：${next.selectedCalibration}")
        } else {
            showToast(next.calibrationError.orEmpty())
        }
    }

    fun selectCalibration(name: String) {
        val next = MeasureWorkbench.selectCalibration(_measureWorkbench.value, name)
        _measureWorkbench.value = next
        if (next.calibrationError == null) {
            calibrationStore?.select(name)
        } else {
            showToast(next.calibrationError.orEmpty())
        }
    }

    fun setAbMode(mode: AbMode) {
        _measureWorkbench.update { it.copy(abMode = mode) }
    }

    fun selectPresetA(id: String) {
        _measureWorkbench.update { it.copy(presetAId = id) }
    }

    fun selectPresetB(id: String) {
        _measureWorkbench.update { it.copy(presetBId = id) }
    }

    fun importMeasurementCurve(slot: CurveSlot, name: String, content: String) {
        val next = MeasureWorkbench.importCurve(_measureWorkbench.value, slot, name, content, System.currentTimeMillis())
        _measureWorkbench.value = next
        if (next.curveError == null) {
            showToast("已导入${slot.label}曲线：${name}")
        } else {
            showToast(next.curveError.orEmpty())
        }
    }

    fun startBlindListening(listener: String, track: String) {
        _measureWorkbench.update { it.copy(blind = BlindListening.start(listener, track, rounds = 2)) }
    }

    fun submitBlindScore(clarity: Int, bass: Int, imaging: Int, balance: Int, overall: Int) {
        _measureWorkbench.update {
            it.copy(blind = BlindListening.submit(it.blind, clarity, bass, imaging, balance, overall))
        }
    }

    fun nextBlindSample() {
        _measureWorkbench.update { it.copy(blind = BlindListening.next(it.blind)) }
    }

    fun resetBlindListening() {
        _measureWorkbench.update { it.copy(blind = BlindListening.reset()) }
    }

    /** 导出报告包：WAV + CSV + report.json/md + manifest + sha256；缺真机证据恒 verified=false、结论 provisional。 */
    fun exportMeasurementReport() {
        val ctx = appContext ?: return
        val state = _measureWorkbench.value
        val routeLabel = EngineUiState(status = engine.status.value, inCall = _inCall.value).routeLabel
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val root = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "aurora-measure")
                    MeasurementReportPackager.export(
                        outRoot = root,
                        state = state,
                        presets = engine.presets,
                        routeLabel = routeLabel,
                        appVersion = BuildConfig.VERSION_NAME,
                        commit = BuildConfig.GIT_COMMIT,
                    )
                }
            }
            result.onSuccess { r ->
                lastReportExport = r
                val msg = "已导出 ${r.reportId} → ${r.directory} · 结论 ${r.conclusionStatus} · verified=false · manifest sha256 ${r.manifestSha256.take(12)}…"
                _measureWorkbench.update { it.copy(reportMessage = msg) }
                showToast("已导出报告 ${r.reportId}（verified=false · ${r.conclusionStatus}）")
            }.onFailure { t ->
                val msg = "导出失败：${t.javaClass.simpleName} ${t.message.orEmpty().take(80)}"
                _measureWorkbench.update { it.copy(reportMessage = msg) }
                showToast(msg)
            }
        }
    }
}
