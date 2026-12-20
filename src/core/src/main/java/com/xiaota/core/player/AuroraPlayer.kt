package com.xiaota.core.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.aurora06.source.Track
import com.xiaota.core.source.SourceRepository
import com.xiaota.engine.android.EngineRenderersFactory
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

/** 播放状态：队列 + 当前曲目 + 解析结果提示（换源/试听/失败原因）。 */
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
    val quality: String = "",
    val usedFallback: Boolean = false,
    val trialSeconds: Int = 0,
    val note: String = "",
    val error: String? = null,
)

/**
 * 最小播放链路：搜索结果 → 选歌 → 解析直链（主源失败/试听时跨源兜底）→ ExoPlayer 播放。
 * 直链只在起播时解析，不缓存（QQ/网易云直链有有效期）。
 *
 * 音频出口走 [EngineRenderersFactory]（默认 `RoutingMode.AUTO`）：解码出的 PCM 交给
 * RoutingAudioSink —— 有 `bus10_3da_out` 设备时走 Avtr3daAudioSink（12ch 3DA16），
 * 设备缺失/建轨失败或运行期写失败自动回退 EngineAudioSink（2ch 48 kHz），不再用系统默认 AudioSink。
 * 运行期回退时通过 `fallbackResync` 回调把 ExoPlayer 定位回失败位置，避免跳播。
 */
class AuroraPlayer(context: Context, private val repository: SourceRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appContext = context.applicationContext
    private val exo: ExoPlayer = ExoPlayer.Builder(
        appContext,
        EngineRenderersFactory(appContext, fallbackResync = ::onFallbackResync),
    ).build()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var resolveJob: Job? = null
    private var ticker: Job? = null

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update {
                    it.copy(isPlaying = false, error = "播放失败：${error.errorCodeName}")
                }
            }
        })
    }

    /** 用一批曲目替换队列并从 [startIndex] 起播。 */
    fun play(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update { it.copy(queue = tracks, index = index) }
        resolveAndPlay(tracks[index])
    }

    fun togglePlayPause() {
        if (_state.value.resolving || _state.value.track == null) return
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    fun next() = step(1)

    fun previous() = step(-1)

    fun retry() {
        _state.value.requested?.let(::resolveAndPlay)
    }

    fun seekTo(positionMs: Long) {
        exo.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun release() {
        resolveJob?.cancel()
        stopTicker()
        scope.cancel()
        exo.release()
    }

    private fun step(delta: Int) {
        val current = _state.value
        if (current.queue.isEmpty()) return
        val nextIndex = (current.index + delta).mod(current.queue.size)
        _state.update { it.copy(index = nextIndex) }
        resolveAndPlay(current.queue[nextIndex])
    }

    private fun resolveAndPlay(track: Track) {
        resolveJob?.cancel()
        stopTicker()
        exo.stop()
        _state.update {
            it.copy(
                requested = track,
                track = null,
                isPlaying = false,
                isBuffering = false,
                resolving = true,
                positionMs = 0L,
                durationMs = 0L,
                quality = "",
                usedFallback = false,
                trialSeconds = 0,
                note = "",
                error = null,
            )
        }
        resolveJob = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.play(track) }
            }
            result.onSuccess { resolution ->
                val headers = repository.playbackHeaders(resolution.track.source)
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(headers["User-Agent"] ?: DEFAULT_UA)
                    .setDefaultRequestProperties(headers.filterKeys { it != "User-Agent" })
                    .setAllowCrossProtocolRedirects(true)
                val mediaSource = DefaultMediaSourceFactory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(resolution.stream.url))
                exo.setMediaSource(mediaSource)
                exo.prepare()
                exo.playWhenReady = true
                _state.update {
                    it.copy(
                        track = resolution.track,
                        resolving = false,
                        quality = resolution.stream.quality,
                        usedFallback = resolution.usedFallback,
                        trialSeconds = if (resolution.stream.trial) resolution.stream.trialSeconds else 0,
                        note = resolution.notes.lastOrNull().orEmpty(),
                    )
                }
            }.onFailure { t ->
                if (t is CancellationException) return@onFailure
                _state.update { it.copy(resolving = false, error = repository.hint(t)) }
            }
        }
    }

    /** 运行期 3DA 写失败/看门狗回退 2ch 后由引擎播放线程回调：切回主线程按失败位置续播。 */
    private fun onFallbackResync(positionUs: Long) {
        scope.launch {
            val targetMs = (positionUs / 1000L).coerceAtLeast(0L)
            exo.seekTo(targetMs)
            _state.update {
                it.copy(
                    positionMs = targetMs,
                    note = "3DA 12ch 输出异常，已自动回退 2ch",
                )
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

    private companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
    }
}
