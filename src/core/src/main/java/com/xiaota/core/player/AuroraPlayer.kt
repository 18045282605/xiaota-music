package com.xiaota.core.player

import android.content.Context
import android.util.Log
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.aurora06.source.AudioQuality
import com.aurora06.source.FailureReason
import com.aurora06.source.PlayResolution
import com.aurora06.source.Source
import com.aurora06.source.SourceException
import com.aurora06.source.Track
import com.xiaota.core.source.SourceRepository
import com.xiaota.core.source.isSessionExpiredLike
import com.xiaota.engine.api.OutputRoute
import com.xiaota.engine.api.RoutingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PlayPauseAction { PAUSE, REPLAY, PLAY }

/** 播放/暂停键语义：播放到结尾（STATE_ENDED）后再按播放，必须从头重播而不是无效 play()。 */
internal fun playPauseAction(isPlaying: Boolean, playbackState: Int): PlayPauseAction = when {
    playbackState == Player.STATE_ENDED -> PlayPauseAction.REPLAY
    isPlaying -> PlayPauseAction.PAUSE
    else -> PlayPauseAction.PLAY
}

internal enum class ToggleAction { IGNORE, REVERT_AFTER_ENDED, PAUSE, REPLAY, PLAY }

/**
 * 播放键完整语义：切换曲目/resolving 期间不再一律吞掉按键；
 * 若刚自然播完（存在 ENDED 回退目标），按播放 = 取消自动切歌、回到上一首从 0 播。
 */
internal fun toggleAction(
    resolving: Boolean,
    hasTrack: Boolean,
    isPlaying: Boolean,
    playbackState: Int,
    hasPendingEndedRevert: Boolean,
): ToggleAction = when {
    resolving || !hasTrack ->
        if (hasPendingEndedRevert) ToggleAction.REVERT_AFTER_ENDED else ToggleAction.IGNORE
    else -> when (playPauseAction(isPlaying, playbackState)) {
        PlayPauseAction.PAUSE -> ToggleAction.PAUSE
        PlayPauseAction.REPLAY -> ToggleAction.REPLAY
        PlayPauseAction.PLAY -> ToggleAction.PLAY
    }
}

/** 自然播完后的待定回退目标：记录刚播完曲目所在队列与 ENDED 时间（用于「68ms 内按播放」回退）。 */
internal data class EndedRevert(
    val queue: List<Track>,
    val previousIndex: Int,
    val endedAtMs: Long,
) {
    val previousTrack: Track get() = queue[previousIndex]
}

/**
 * ENDED 自动切歌期间的「按播放回退」闸门：
 * - [onEnded] 记录刚播完的队列位置；
 * - 自动切歌解析中（resolving 且 track==null）按播放 → [takeRevert] 取出目标并消费；
 * - 解析完成/失败、用户主动切歌或其它操作 → [clear]。
 */
internal class EndedRevertGate(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var pending: EndedRevert? = null
    val isPending: Boolean get() = pending != null

    fun onEnded(queue: List<Track>, previousIndex: Int) {
        pending = if (previousIndex in queue.indices) {
            EndedRevert(queue.toList(), previousIndex, clock())
        } else {
            null
        }
    }

    fun takeRevert(): EndedRevert? = pending.also { pending = null }

    fun clear() {
        pending = null
    }

    fun elapsedMs(nowMs: Long): Long = pending?.let { (nowMs - it.endedAtMs).coerceAtLeast(0L) } ?: 0L
}

/** ENDED→下一首耗时诊断阈值：超过 5s 记一条（先观测，不硬改播放行为）。 */
internal const val ENDED_ADVANCE_SLOW_MS = 5_000L

internal fun endedAdvanceSlowDiagnostic(
    previousTitle: String,
    nextTitle: String,
    elapsedMs: Long,
    thresholdMs: Long = ENDED_ADVANCE_SLOW_MS,
): String? = if (elapsedMs > thresholdMs) {
    "ENDED→下一首耗时 ${elapsedMs}ms（>${thresholdMs}ms）：$previousTitle → $nextTitle"
} else {
    null
}

/**
 * 一次 ENDED 自动切歌的耗时观测：从 ENDED 起，到下一首真正开始播放（isPlaying=true）结算一次；
 * 取消自动切歌 / 解析失败 / 用户主动切歌时 [clear]；超过阈值只记一条。
 */
internal class EndedAdvanceTracker(
    private val thresholdMs: Long = ENDED_ADVANCE_SLOW_MS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var pendingPreviousTitle: String? = null
    private var pendingNextTitle: String? = null
    private var endedAtMs: Long = 0L

    fun onEnded(previousTitle: String, nextTitle: String) {
        pendingPreviousTitle = previousTitle
        pendingNextTitle = nextTitle
        endedAtMs = clock()
    }

    fun onNextStarted(): String? {
        val previous = pendingPreviousTitle ?: return null
        val next = pendingNextTitle.orEmpty()
        pendingPreviousTitle = null
        pendingNextTitle = null
        val elapsed = (clock() - endedAtMs).coerceAtLeast(0L)
        return endedAdvanceSlowDiagnostic(previous, next, elapsed, thresholdMs)
    }

    fun clear() {
        pendingPreviousTitle = null
        pendingNextTitle = null
    }
}

/**
 * 单曲自然播完（STATE_ENDED）后的队列去向：返回下一首下标，空队列或无有效下标返回 null。
 * 与手动 next() 的 mod 语义一致：队列中段 → 下一首；队列尾 → 回到队首循环，不停在末尾 paused。
 */
internal fun endedNextIndex(queueSize: Int, currentIndex: Int): Int? = when {
    queueSize <= 0 || currentIndex !in 0 until queueSize -> null
    else -> (currentIndex + 1) % queueSize
}

/** 入队结果：added 实际追加到队列尾部的曲目数；skipped 因去重跳过的曲目数。 */
data class EnqueueResult(val added: Int, val skipped: Int) {
    val alreadyQueued: Boolean get() = added == 0 && skipped > 0
}

internal data class EnqueuePlan(val append: List<Track>, val result: EnqueueResult)

/** 队列去重追加计划（纯逻辑，便于单测）：只保留不在现有队列里的曲目。 */
internal fun planEnqueue(queue: List<Track>, incoming: List<Track>): EnqueuePlan {
    val existing = queue.map { it.key }.toSet()
    val append = incoming.filterNot { it.key in existing }
    return EnqueuePlan(append, EnqueueResult(added = append.size, skipped = incoming.size - append.size))
}

/**
 * 「已换源」胶囊判定：只有实际生效音源与本次请求音源不同（或用户主动切源）才显示。
 * 同源音质回落（请求无损→实际极高/320k/128k）只显示音质回落提示，不误标已换源。
 */
internal fun sourceSwitched(requestedSource: Source, resolvedSource: Source, explicitSwitch: Boolean): Boolean =
    explicitSwitch || requestedSource != resolvedSource

/** 播放状态：队列 + 当前曲目 + 解析结果提示（换源/音质回落/试听/失败原因）。 */
data class PlaybackState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    /** 用户点的那首；[track] 是实际播放的那首（可能已换源）。 */
    val requested: Track? = null,
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val resolving: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** 实际取到的档位标签（跟随实际结果，不是请求档位）。 */
    val quality: String = "",
    /** 请求档位（用户选的档位；切档时按它重解析）。默认标准 128k：先走游客能听的版本。 */
    val requestedQuality: AudioQuality = AudioQuality.STANDARD,
    /** 音质回落提示：请求档位未被满足时给出（如请求无损、实际极高 320k）。 */
    val qualityHint: String? = null,
    val usedFallback: Boolean = false,
    val trialSeconds: Int = 0,
    /** 用户主动操作提示（切源保进度 / 切档重载 / 登录后重取等）：最高优先级。 */
    val headerNote: String = "",
    /** 路由/回退/通话态提示：只写本字段，不覆盖用户主动操作提示。 */
    val routeNote: String = "",
    val error: String? = null,
    /** 结构化失败原因（VIP / DRM / 地区 / 版权 / 登录等），用于游客态提示与 UI 分类展示。 */
    val failureReason: FailureReason? = null,
    /** 取流失败且原因属于「登录态失效/被风控拒绝」时，记录对应音源（AppGraph 据此提示重新登录）。 */
    val authFailureSource: Source? = null,
    /** 当前曲目的真实行级歌词（来自音源套件 LRC；取不到为空列表）。 */
    val lyrics: List<TimedLyricLine> = emptyList(),
    val lyricsLoading: Boolean = false,
) {
    /** 展示提示：用户主动操作提示在前；路由回退提示作为次级后缀，不覆盖。 */
    val note: String
        get() = when {
            headerNote.isBlank() -> routeNote
            routeNote.isBlank() -> headerNote
            else -> "$headerNote · $routeNote"
        }
}

/**
 * 最小播放链路：搜索结果 → 选歌 → 解析直链（主源失败/试听时跨源兜底）→ ExoPlayer 播放。
 * 直链只在起播时解析，不缓存（QQ/网易云直链有有效期）。
 *
 * 音频出口走 [AuroraRenderersFactory]（内部为引擎的 `RoutingAudioSink`，默认 `RoutingMode.AUTO`）：
 * 有 `bus10_3da_out` 设备时走 12ch 3DA16，设备缺失/建轨失败或运行期写失败自动回退 2ch；
 * 运行期回退通过 `fallbackResync` 把 ExoPlayer 定位回失败位置，避免跳播。
 *
 * 通话态（3DA 被系统拒绝）：进入通话瞬态切 2ch（不锁死），挂断后重新尝试 3DA；
 * 切档即时重载、切源保进度：重载/换源都从当前播放位置继续。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AuroraPlayer(context: Context, private val repository: SourceRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appContext = context.applicationContext

    private lateinit var factory: AuroraRenderersFactory
    private lateinit var exo: ExoPlayer

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _diagnostics = MutableStateFlow<List<String>>(emptyList())
    /** 播放诊断（当前记录 ENDED→下一首 >5s 的慢切歌事件，最多保留 20 条），供设置页观测。 */
    val diagnostics: StateFlow<List<String>> = _diagnostics.asStateFlow()

    private val endedRevertGate = EndedRevertGate()
    private val endedAdvanceTracker = EndedAdvanceTracker()

    private var resolveJob: Job? = null
    private var lyricsJob: Job? = null
    private var ticker: Job? = null
    private var lastResolution: PlayResolution? = null
    private var inCall: Boolean = false

    init {
        exo = createExo(RoutingMode.AUTO)
    }

    /** 用一批曲目替换队列并从 [startIndex] 起播。 */
    fun play(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update { it.copy(queue = tracks, index = index) }
        resolveAndPlay(tracks[index])
    }

    /** 追加到队列末尾（去重，不打断正在播放的曲目）；队列为空时从第一首开始播。 */
    fun enqueue(tracks: List<Track>): EnqueueResult {
        if (tracks.isEmpty()) return EnqueueResult(0, 0)
        val current = _state.value
        if (current.queue.isEmpty()) {
            play(tracks, 0)
            return EnqueueResult(added = tracks.size, skipped = 0)
        }
        val plan = planEnqueue(current.queue, tracks)
        if (plan.append.isEmpty()) return plan.result
        _state.update { it.copy(queue = it.queue + plan.append) }
        return plan.result
    }

    fun togglePlayPause() {
        val current = _state.value
        val action = toggleAction(
            resolving = current.resolving,
            hasTrack = current.track != null,
            isPlaying = exo.isPlaying,
            playbackState = exo.playbackState,
            hasPendingEndedRevert = endedRevertGate.isPending,
        )
        when (action) {
            ToggleAction.IGNORE -> return
            ToggleAction.REVERT_AFTER_ENDED -> {
                // 刚自然播完的自动切歌仍在解析中：取消自动切歌，回到上一首从 0 起播
                val revert = endedRevertGate.takeRevert() ?: return
                resolveJob?.cancel()
                _state.update { it.copy(index = revert.previousIndex) }
                resolveAndPlay(
                    track = revert.previousTrack,
                    startPositionMs = 0L,
                    autoPlay = true,
                    headerNote = "已取消自动切歌，回到上一首：${revert.previousTrack.title}（从 0 播放）",
                )
            }
            ToggleAction.REPLAY -> {
                endedAdvanceTracker.clear()
                exo.seekTo(0L)
                _state.update { it.copy(positionMs = 0L) }
                exo.play()
            }
            ToggleAction.PAUSE -> {
                endedAdvanceTracker.clear()
                exo.pause()
            }
            ToggleAction.PLAY -> {
                endedAdvanceTracker.clear()
                exo.play()
            }
        }
    }

    fun next() = step(1)

    fun previous() = step(-1)

    fun retry() {
        val current = _state.value.requested ?: return
        resolveAndPlay(current, startPositionMs = _state.value.positionMs.coerceAtLeast(0L))
    }

    fun seekTo(positionMs: Long) {
        endedAdvanceTracker.clear()
        exo.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    /** 切档即时重载：按新档位重新解析当前曲，并从当前进度继续（不回到 0）。 */
    fun setQuality(quality: AudioQuality) {
        if (_state.value.requestedQuality == quality) return
        val current = _state.value.requested ?: run {
            _state.update { it.copy(requestedQuality = quality) }
            return
        }
        if (_state.value.resolving) {
            _state.update {
                it.copy(
                    requestedQuality = quality,
                    headerNote = "解析中：将在本次解析后按「${quality.label}」重载",
                )
            }
            return
        }
        val pos = currentPositionMs()
        val autoPlay = _state.value.isPlaying || exo.playWhenReady
        _state.update { it.copy(requestedQuality = quality) }
        resolveAndPlay(
            track = current,
            startPositionMs = pos,
            autoPlay = autoPlay,
            headerNote = "切档重载：${quality.label}（保进度 ${pos / 1000}s）",
        )
    }

    /**
     * 登录成功后按新权限刷新当前曲目，尽量不打断播放：
     * - 仅当当前曲目来自刚登录的音源，且处于游客试听（trial>0）/ 尚未解析成功 / 解析失败状态时才重新取流；
     * - 其它音源或已在正常播放的非试听曲目完全不动；
     * - 需要重取时从当前位置续播（resolve 成功才替换音源流，失败保留错误提示）。
     */
    fun reResolveAfterLogin(source: Source) {
        val s = _state.value
        val requested = s.requested ?: return
        if (requested.source != source) return
        if (s.resolving) return
        val needsRefresh = s.track == null || s.trialSeconds > 0 || s.error != null
        if (!needsRefresh) return
        val pos = if (s.track != null) currentPositionMs() else s.positionMs
        val autoPlay = s.isPlaying || exo.playWhenReady || s.track == null
        resolveAndPlay(
            track = requested,
            startPositionMs = pos,
            autoPlay = autoPlay,
            headerNote = "${source.label} 已登录，重新取流（保进度 ${pos / 1000}s）",
        )
    }

    /** 切源保进度：在其它启用音源找同曲，从当前进度继续播放。 */
    fun switchSource(sources: List<Source> = Source.online) {
        val current = _state.value.requested ?: return
        if (_state.value.resolving) return
        val pos = currentPositionMs()
        val autoPlay = _state.value.isPlaying || exo.playWhenReady
        val from = current.source
        scope.launch {
            _state.update { it.copy(resolving = true, error = null, headerNote = "正在查找其它音源的同曲…") }
            val alt = runCatching {
                withContext(Dispatchers.IO) { repository.findOnOtherSources(current, sources) }
            }.getOrNull()
            if (alt == null) {
                _state.update {
                    it.copy(
                        resolving = false,
                        error = "换源失败：其它音源未找到同曲",
                        headerNote = "保持当前音源 ${from.label}",
                    )
                }
                return@launch
            }
            resolveAndPlay(
                track = alt,
                startPositionMs = pos,
                autoPlay = autoPlay,
                explicitSwitch = true,
                headerNote = "切源保进度：${from.label} → ${alt.source.label}（${pos / 1000}s）",
            )
        }
    }

    /**
     * 通话态切换（由 AppGraph 的通话监听驱动）：
     * 通话中显式走 2ch（瞬态、不写失败锁）；挂断后切回 3DA 重试，失败再由 sink 自动回退 2ch。
     */
    fun setInCall(inCall: Boolean) {
        if (this.inCall == inCall) return
        this.inCall = inCall
        if (inCall) {
            reloadWithMode(
                RoutingMode.STEREO_2CH,
                "通话中：3DA 被系统拒绝，已瞬态回退 2ch（不锁死）；挂断后自动重试 3DA",
            )
        } else {
            reloadWithMode(
                RoutingMode.THREE_DA,
                "通话结束：重新尝试 3DA 12ch 输出",
            )
        }
    }

    fun release() {
        resolveJob?.cancel()
        lyricsJob?.cancel()
        stopTicker()
        scope.cancel()
        exo.release()
    }

    private fun step(delta: Int) {
        val current = _state.value
        if (current.queue.isEmpty()) return
        endedRevertGate.clear()
        endedAdvanceTracker.clear()
        val nextIndex = (current.index + delta).mod(current.queue.size)
        _state.update { it.copy(index = nextIndex) }
        resolveAndPlay(current.queue[nextIndex])
    }

    /**
     * 自然播完（STATE_ENDED）自动走队列：与 togglePlayPause 的「ENDED 按播放=重播当前曲 0 起」分开。
     * 队列有下一首 → 自动切下一首并从 0 起播；队列尾 → 回到队首循环（与 next() 的 mod 语义一致）。
     * 注意：ExoPlayer 每次只挂当前曲目的单个 MediaSource（换源/切档需整源替换），
     * 因此队列推进按 [_state] 的 queue/index 判断，而不是依赖 ExoPlayer 自身的播放列表。
     */
    private fun advanceAfterEnded() {
        val current = _state.value
        if (current.resolving) return
        val nextIndex = endedNextIndex(current.queue.size, current.index) ?: run {
            // 空队列/无有效下标：兜底把播放态收口为停止，避免停在末尾 paused 的假播放态
            endedRevertGate.clear()
            endedAdvanceTracker.clear()
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }
        if (current.index in current.queue.indices) {
            // 记录刚播完曲目：供解析窗口内按播放回退，以及 ENDED→下一首耗时观测
            endedRevertGate.onEnded(current.queue, current.index)
            endedAdvanceTracker.onEnded(
                previousTitle = current.queue[current.index].title,
                nextTitle = current.queue[nextIndex].title,
            )
        } else {
            endedRevertGate.clear()
            endedAdvanceTracker.clear()
        }
        _state.update { it.copy(index = nextIndex) }
        resolveAndPlay(current.queue[nextIndex], preserveEndedRevert = true)
    }

    private fun resolveAndPlay(
        track: Track,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        explicitSwitch: Boolean = false,
        headerNote: String? = null,
        preserveEndedRevert: Boolean = false,
    ) {
        if (!preserveEndedRevert) {
            endedRevertGate.clear()
            endedAdvanceTracker.clear()
        }
        resolveJob?.cancel()
        lyricsJob?.cancel()
        stopTicker()
        exo.stop()
        val start = startPositionMs.coerceAtLeast(0L)
        _state.update {
            it.copy(
                requested = track,
                track = null,
                isPlaying = false,
                isBuffering = false,
                resolving = true,
                positionMs = start,
                durationMs = 0L,
                quality = "",
                qualityHint = null,
                usedFallback = false,
                trialSeconds = 0,
                headerNote = headerNote.orEmpty().trim(),
                routeNote = "",
                error = null,
                failureReason = null,
                authFailureSource = null,
                lyrics = emptyList(),
                lyricsLoading = false,
            )
        }
        val quality = _state.value.requestedQuality
        resolveJob = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.play(track, quality) }
            }
            result.onSuccess { resolution ->
                lastResolution = resolution
                endedRevertGate.clear()
                prepareMedia(resolution, start, autoPlay)
                val actualLabel = QualityPolicy.displayLabel(resolution.stream.quality)
                val hint = QualityPolicy.downgradeHint(
                    quality,
                    resolution.stream.quality,
                    resolution.stream.trial,
                    resolution.stream.trialSeconds,
                )
                val activeHeader = _state.value.headerNote.ifBlank { headerNote.orEmpty() }.trim()
                val resolutionNote = resolution.notes.lastOrNull().orEmpty().trim()
                val combinedHeader = buildString {
                    if (activeHeader.isNotEmpty()) append(activeHeader)
                    if (resolutionNote.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append(resolutionNote)
                    }
                }
                _state.update {
                    it.copy(
                        track = resolution.track,
                        resolving = false,
                        positionMs = start,
                        quality = actualLabel,
                        qualityHint = hint,
                        usedFallback = sourceSwitched(track.source, resolution.track.source, explicitSwitch),
                        trialSeconds = if (resolution.stream.trial) resolution.stream.trialSeconds else 0,
                        headerNote = combinedHeader,
                        error = null,
                        failureReason = null,
                        authFailureSource = null,
                        lyrics = emptyList(),
                        lyricsLoading = true,
                    )
                }
                loadLyrics(resolution.track)
            }.onFailure { t ->
                if (t is CancellationException) return@onFailure
                endedRevertGate.clear()
                endedAdvanceTracker.clear()
                val reason = (t as? SourceException)?.reason
                val authFailed = reason?.isSessionExpiredLike() == true
                _state.update {
                    it.copy(
                        resolving = false,
                        error = repository.hint(t),
                        failureReason = reason,
                        authFailureSource = if (authFailed) track.source else null,
                    )
                }
            }
        }
    }

    /** 真实歌词：三源套件的 lyrics(track) → LRC 行级解析；失败/无歌词静默置空。 */
    private fun loadLyrics(track: Track) {
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            val lines = runCatching {
                withContext(Dispatchers.IO) { repository.lyrics(track) }
            }.getOrDefault(emptyList())
            if (_state.value.track?.key == track.key) {
                _state.update { it.copy(lyrics = lines, lyricsLoading = false) }
            }
        }
    }

    private fun prepareMedia(resolution: PlayResolution, startPositionMs: Long, autoPlay: Boolean) {
        val headers = repository.playbackHeaders(resolution.track.source)
        val mediaSource = PlaybackMediaSources.createMediaSource(
            context = appContext,
            url = resolution.stream.url,
            headers = headers,
        )
        exo.setMediaSource(mediaSource)
        exo.prepare()
        if (startPositionMs > 0L) exo.seekTo(startPositionMs)
        exo.playWhenReady = autoPlay
    }

    /**
     * 重建 ExoPlayer 以触发 sink 重新 configure（RoutingAudioSink 只在 configure 时选路）：
     * 保留当前曲目、播放位置与播放/暂停态。
     */
    private fun reloadWithMode(mode: RoutingMode, note: String) {
        val resolution = lastResolution
        if (resolution == null) {
            factory.setRoutingMode(mode)
            _state.update { it.copy(routeNote = note) }
            return
        }
        val pos = currentPositionMs()
        val wasPlaying = exo.playWhenReady || _state.value.isPlaying
        stopTicker()
        val old = exo
        val fresh = createExo(mode)
        exo = fresh
        old.release()
        prepareMedia(resolution, pos, wasPlaying)
        _state.update { it.copy(positionMs = pos, routeNote = note) }
    }

    private fun currentPositionMs(): Long {
        val live = runCatching { exo.currentPosition }.getOrDefault(0L)
        return if (live > 0L) live else _state.value.positionMs
    }

    private fun createExo(mode: RoutingMode): ExoPlayer {
        val createdFactory = AuroraRenderersFactory(
            context = appContext,
            fallbackResync = ::onFallbackResync,
            initialMode = mode,
            onRouteChanged = ::onSinkRouteChanged,
        )
        factory = createdFactory
        val player = ExoPlayer.Builder(appContext, createdFactory).build()
        player.addListener(object : Player.Listener {
            private fun current(): Boolean = player === exo

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!current()) return
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    endedAdvanceTracker.onNextStarted()?.let { message ->
                        _diagnostics.update { (it + message).takeLast(20) }
                        Log.w("AuroraPlayer", message)
                    }
                    startTicker()
                } else {
                    stopTicker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!current()) return
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
                if (playbackState == Player.STATE_ENDED) {
                    advanceAfterEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!current()) return
                val name = error.errorCodeName
                val label = when {
                    name.contains("NETWORK") || name.contains("TIMEOUT") -> "网络中断"
                    name.contains("PARSING") || name.contains("UNSUPPORTED") || name.contains("DECOD") -> "音频格式/解码受限"
                    else -> "播放器异常"
                }
                endedRevertGate.clear()
                endedAdvanceTracker.clear()
                _state.update {
                    it.copy(isPlaying = false, error = "播放失败：$label（$name），可重试或切源")
                }
            }
        })
        return player
    }

    /** 运行期 3DA 写失败/看门狗回退 2ch 后由引擎播放线程回调：切回主线程按失败位置续播。 */
    private fun onFallbackResync(positionUs: Long) {
        scope.launch {
            val targetMs = (positionUs / 1000L).coerceAtLeast(0L)
            exo.seekTo(targetMs)
            _state.update {
                it.copy(
                    positionMs = targetMs,
                    routeNote = "3DA 12ch 输出异常，已自动回退 2ch",
                )
            }
        }
    }

    private fun onSinkRouteChanged(route: OutputRoute, reason: String?) {
        if (route == OutputRoute.STEREO_2CH && reason != null) {
            _state.update {
                it.copy(routeNote = "3DA 不可用，已回退 2ch：${reason.take(80)}")
            }
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val duration = exo.duration
                _state.update {
                    it.copy(
                        positionMs = exo.currentPosition.coerceAtLeast(0L),
                        durationMs = if (duration > 0L) duration else it.durationMs,
                    )
                }
                delay(500L)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }
}
