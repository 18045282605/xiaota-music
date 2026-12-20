package com.xiaota.app

import android.content.Context
import com.aurora06.source.SearchOutcome
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.core.engine.EngineGateway
import com.xiaota.core.player.AuroraPlayer
import com.xiaota.core.source.SourceRepository
import com.xiaota.engine.android.EngineImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/**
 * 进程级单例：音源仓库 + 播放器 + 搜索/诊断状态。
 * 车机只有一个 Activity、壳不重建，放这里比 ViewModel 更省事。
 */
object AppGraph {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var repository: SourceRepository
        private set
    lateinit var player: AuroraPlayer
        private set

    /** 引擎门面：正式路径挂真实 EngineImpl（M1c：AUTO 优先 3DA 12ch，无 bus10_3da_out 回退 2ch）；FakeEngine 只留给预览。 */
    lateinit var engine: EngineGateway
        private set

    private val _search = MutableStateFlow(SearchUiState())
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _health = MutableStateFlow<List<SourceHealth>>(emptyList())
    val health: StateFlow<List<SourceHealth>> = _health.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiagnosticsUiState())
    val diagnostics: StateFlow<DiagnosticsUiState> = _diagnostics.asStateFlow()

    fun init(context: Context) {
        if (::player.isInitialized) return
        repository = SourceRepository(context)
        player = AuroraPlayer(context, repository)
        engine = EngineGateway(EngineImpl(context.applicationContext))
        engine.start()
    }

    fun setQuery(query: String) {
        _search.update { it.copy(query = query) }
    }

    fun search() {
        val keyword = _search.value.query.trim()
        if (keyword.isEmpty()) return
        scope.launch {
            _search.update { it.copy(loading = true, error = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.searchAll(keyword) }
            }
            result.onSuccess { report ->
                _search.update { it.copy(loading = false, outcomes = report.outcomes, error = null) }
            }.onFailure { t ->
                _search.update { it.copy(loading = false, error = repository.hint(t)) }
            }
        }
    }

    /** 点搜索结果第 [index] 首：整页结果作为队列，从这一首起播。 */
    fun playFromSearch(index: Int) {
        val tracks = _search.value.tracks
        if (index !in tracks.indices) return
        player.play(tracks, index)
    }

    fun refreshHealth() {
        scope.launch {
            _health.value = runCatching {
                withContext(Dispatchers.IO) { repository.health() }
            }.getOrDefault(emptyList())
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
                _diagnostics.update { it.copy(running = false, error = repository.hint(t)) }
            }
        }
    }
}
