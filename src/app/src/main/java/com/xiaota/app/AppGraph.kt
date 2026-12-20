package com.xiaota.app

import android.content.Context
import com.aurora06.source.SearchOutcome
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
import com.aurora06.source.Track
import com.xiaota.core.engine.EngineGateway
import com.xiaota.core.player.AuroraPlayer
import com.xiaota.core.source.SourceCredentialImporter
import com.xiaota.core.source.SourceImportKind
import com.xiaota.core.source.SourceImportRequest
import com.xiaota.core.source.SourceImportResult
import com.xiaota.core.source.SourceRepository
import com.xiaota.core.source.StubSourceCredentialImporter
import com.xiaota.core.tuning.MeasurementFile
import com.xiaota.core.tuning.MeasurementParseResult
import com.xiaota.core.tuning.MeasurementParser
import com.xiaota.core.tuning.StubMeasurementParser
import com.xiaota.core.tuning.TuningDraft
import com.xiaota.engine.android.EngineImpl
import com.xiaota.feature.sources.SourceManageUiState
import com.xiaota.feature.tuning.MeasurementImportUiState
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
 * 进程级单例：音源仓库 + 播放器 + 搜索/诊断/音源管理/调音草稿状态。
 * 车机只有一个 Activity、壳不重建，放这里比 ViewModel 更省事。
 */
object AppGraph {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 导入执行层尚未接入：用 stub，只校验并返回失败，不写 Cookie/token。 */
    private val credentialImporter: SourceCredentialImporter = StubSourceCredentialImporter()

    /** 测量文件解析器：本轮为 stub，只做结构预览。 */
    private val measurementParser: MeasurementParser = StubMeasurementParser()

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

    private val _sourceManage = MutableStateFlow(SourceManageUiState())
    val sourceManage: StateFlow<SourceManageUiState> = _sourceManage.asStateFlow()

    private val _tuningDraft = MutableStateFlow(TuningDraft.default())
    val tuningDraft: StateFlow<TuningDraft> = _tuningDraft.asStateFlow()

    private val _measurementImport = MutableStateFlow(MeasurementImportUiState())
    val measurementImport: StateFlow<MeasurementImportUiState> = _measurementImport.asStateFlow()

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
        val enabled = _sourceManage.value.enabledSources
        if (enabled.isEmpty()) {
            _search.update {
                it.copy(
                    loading = false,
                    outcomes = emptyList(),
                    error = "全部音源已禁用：请到「音源」页启用至少一个音源",
                )
            }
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
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.health() }
            }
            result.onSuccess { list ->
                _health.value = list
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
                _diagnostics.update { it.copy(running = false, error = repository.hint(t)) }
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

    /** 导入入口：调用 :core 的 stub，明确记录失败/成功结果，不写任何凭据。 */
    fun importSource(source: Source, payload: String) {
        val result = credentialImporter.import(
            SourceImportRequest(source, SourceImportKind.COOKIE_TEXT, payload),
        )
        when (result) {
            is SourceImportResult.Failed -> _sourceManage.update { state ->
                state.copy(
                    items = state.items.map { item ->
                        if (item.source == source) {
                            item.copy(failure = "${result.code} · ${result.message}")
                        } else {
                            item
                        }
                    },
                    lastAction = "导入 ${source.label} 失败（stub）",
                )
            }

            is SourceImportResult.Accepted -> _sourceManage.update { state ->
                state.copy(
                    items = state.items.map { item ->
                        if (item.source == source) {
                            item.copy(failure = null, loggedIn = true, account = result.account)
                        } else {
                            item
                        }
                    },
                    lastAction = "${source.label} 登录态已导入",
                )
            }
        }
    }

    /** 一键清除：调用各音源 logout() 清掉本机会话，再刷新登录态。 */
    fun clearAllSources() {
        runCatching { repository.clearAllSessions() }
        _health.value = emptyList()
        _sourceManage.update { state ->
            state.copy(
                items = state.items.map { it.copy(loggedIn = false, account = "", failure = null) },
                lastAction = "已一键清除三源本地会话（Cookie / token）",
                healthChecked = false,
                healthError = null,
            )
        }
        refreshHealth()
    }

    // ---------- 调音工作台草稿与测量导入 ----------

    fun setTuningDraft(draft: TuningDraft) {
        _tuningDraft.value = draft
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
}
