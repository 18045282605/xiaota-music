package com.xiaota.engine.bus16

import com.xiaota.engine.api.EngineMode
import com.xiaota.engine.api.OutputRoute

/** 引擎生命周期状态机。 */
enum class EngineState { IDLE, PREPARING, PINNED, RUNNING, STOPPING }

/** 播放状态（与生命周期分离；看门狗只在 PLAYING 且路由就绪时计时）。 */
enum class PlaybackState { STOPPED, PLAYING, PAUSED, BUFFERING }

/** 输出端口抽象（3DA 12ch / 2ch 回退由实现提供；测试用 fake）。 */
interface EngineOutputPort {
    fun open(route: OutputRoute): Boolean
    fun start(): Boolean
    fun pause()
    fun flush()
    fun stop()
    fun release()
    val isReady: Boolean
    val isPlaying: Boolean
}

interface EngineControllerCallbacks {
    fun onStateChanged(state: EngineState) {}
    fun onRouteChanged(route: OutputRoute?) {}
    fun onReconfigureCurrentTrack(reason: String) {}
    fun onFocusLostTransientPaused() {}
    fun onFallbackRequired(reason: String) {}
    fun onError(message: String) {}
    /** 通话态结束（挂断）：上层重新加载/配置当前曲并重新选路，不自动续播、不锁 failedThisBoot。 */
    fun onRouteReallowed() {}
}

/**
 * 引擎生命周期与路由控制器：
 *
 *   IDLE → PREPARING → PINNED → RUNNING → STOPPING → IDLE
 *
 *  - HYBRID 启动：先恢复上次强杀 journal（若有）→ 读当前快照 pin → 读回校验；失败中止并恢复；
 *  - 路由切换：重建 sink / 重新配置当前输出，并回调 onReconfigureCurrentTrack（上层 reload/reconfigure 当前曲）；
 *    显式切路由清看门狗锁；
 *  - 焦点：只在真正播放时持有；AUDIOFOCUS_LOSS_TRANSIENT 立即暂停；恢复后不自动续播；停止释放；
 *  - 看门狗：只在 playing && routeReady && !buffering && focusHeld 时计时；超时锁存并可回退 2ch；
 *  - 测试静默模式：禁止自动起播、禁止后台抢焦点；
 *  - 退出 try/finally 恢复原厂基线 + 读回校验；shutdown hook 兜底；强杀靠下次启动 journal。
 */
class EngineController(
    private val sinkFactory: (OutputRoute) -> EngineOutputPort?,
    private val pinController: FactoryPinController? = null,
    focusPort: AudioFocusPort = NoOpAudioFocusPort(),
    val watchdog: PlaybackWatchdog = PlaybackWatchdog(),
    private val engineMode: EngineMode = EngineMode.HYBRID,
    private val enableShutdownHook: Boolean = true,
) {
    var state: EngineState = EngineState.IDLE
        private set
    var playbackState: PlaybackState = PlaybackState.STOPPED
        private set
    var route: OutputRoute? = null
        private set
    var testSilentMode: Boolean = false
        private set
    var lastError: String? = null
        private set
    /** 非通话态的 3DA 失败锁；显式切路由清锁；通话态瞬态回退不锁。 */
    var failedThisBoot: Boolean = false
        private set
    /** 通话态（486 蓝牙通话冷启 3DA 被 AudioPolicy 拒绝 status -38）瞬态回退标记。 */
    var transientCallFallback: Boolean = false
        private set
    private var inCall: Boolean = false

    val focus: FocusController = FocusController(focusPort)
    private var sink: EngineOutputPort? = null
    private var buffering = false
    private var callbacks: EngineControllerCallbacks? = null
    private var callStateHook: CallStateHook? = null

    init {
        focus.onPauseRequired = { handleFocusPause() }
    }

    fun setCallbacks(callbacks: EngineControllerCallbacks?) {
        this.callbacks = callbacks
    }

    fun setCallStateHook(hook: CallStateHook?) {
        callStateHook = hook
    }

    fun currentSink(): EngineOutputPort? = sink

    /** 启动引擎；HYBRID 下先恢复旧 journal 再 pin；testSilentMode 下 autoPlay 被禁止。 */
    fun start(route: OutputRoute, autoPlay: Boolean = false, testSilentMode: Boolean = false): Boolean {
        if (state != EngineState.IDLE) return false
        this.testSilentMode = testSilentMode
        this.route = route
        lastError = null
        setState(EngineState.PREPARING)
        try {
            val pin = pinController
            if (pin != null && engineMode == EngineMode.HYBRID) {
                val rec = pin.recoverPreviousSession()
                if (rec is RestoreResult.Failed) {
                    fail("recover previous session failed: ${rec.reason}")
                    cleanupStartFailure()
                    return false
                }
                when (val result = pin.pin()) {
                    is PinResult.Failed -> {
                        fail(result.reason)
                        cleanupStartFailure()
                        return false
                    }
                    is PinResult.Success -> {
                        if (enableShutdownHook) pin.installShutdownHook()
                    }
                }
            }
            setState(EngineState.PINNED)
            val opened = sinkFactory(route)
            if (opened == null || !opened.open(route)) {
                opened?.release()
                if (route == OutputRoute.THREE_DA_12CH && inCall) {
                    // 486/487：通话态 3DA 被 AudioPolicy 拒绝（status -38）→ 瞬态回退 2ch，不锁 failedThisBoot
                    val stereo = sinkFactory(OutputRoute.STEREO_2CH)
                    if (stereo != null && stereo.open(OutputRoute.STEREO_2CH)) {
                        sink = stereo
                        this.route = OutputRoute.STEREO_2CH
                        transientCallFallback = true
                        failedThisBoot = false
                        setState(EngineState.RUNNING)
                        updateWatchdog()
                        callbacks?.onRouteChanged(OutputRoute.STEREO_2CH)
                        callbacks?.onReconfigureCurrentTrack("in-call transient fallback -> STEREO_2CH")
                        if (autoPlay && !testSilentMode) play()
                        return true
                    }
                    stereo?.release()
                }
                if (route == OutputRoute.THREE_DA_12CH) failedThisBoot = true
                fail("open sink failed: $route")
                cleanupStartFailure()
                return false
            }
            sink = opened
            if (route == OutputRoute.THREE_DA_12CH) {
                failedThisBoot = false
                transientCallFallback = false
            }
            setState(EngineState.RUNNING)
            updateWatchdog()
            if (autoPlay && !testSilentMode) {
                play()
            }
            return true
        } catch (t: Throwable) {
            fail("start failed: ${t.message}")
            cleanupStartFailure()
            return false
        }
    }

    /** 显式开始播放：此刻才请求音频焦点并启动 sink。 */
    fun play(): Boolean {
        if (state != EngineState.RUNNING) return false
        val s = sink ?: return false
        if (!focus.requestFocusForPlayback()) {
            fail("audio focus request denied")
            return false
        }
        if (!s.start()) {
            focus.releaseFocus()
            fail("sink start failed")
            return false
        }
        playbackState = PlaybackState.PLAYING
        buffering = false
        updateWatchdog()
        return true
    }

    fun pause() {
        if (state != EngineState.RUNNING) return
        sink?.pause()
        playbackState = PlaybackState.PAUSED
        buffering = false
        focus.releaseFocus()
        updateWatchdog()
    }

    fun onAudioFocusChange(change: Int) {
        focus.onAudioFocusChange(change)
        updateWatchdog()
    }

    private fun handleFocusPause() {
        if (playbackState == PlaybackState.PLAYING) {
            sink?.pause()
            playbackState = PlaybackState.PAUSED
            buffering = false
            callbacks?.onFocusLostTransientPaused()
        }
        updateWatchdog()
    }

    /** 缓冲开始/结束：缓冲期间看门狗不计时。 */
    fun onBuffering(active: Boolean) {
        buffering = active
        updateWatchdog()
    }

    /**
     * 通话态钩子（真车数据未验证，只做接口与测试钩子）：
     *  - 通话中：立即暂停（不自动恢复），若当前为 3DA 则瞬态回退 2ch，不锁 failedThisBoot；
     *  - 挂断：若发生过通话态瞬态回退，触发 onRouteReallowed 让上层重载当前曲并重新选路。
     */
    fun onCallStateChanged(inCall: Boolean) {
        val was = this.inCall
        this.inCall = inCall
        callStateHook?.onCallStateChanged(inCall)
        if (inCall) {
            if (state == EngineState.RUNNING && playbackState == PlaybackState.PLAYING) {
                sink?.pause()
                playbackState = PlaybackState.PAUSED
                buffering = false
                focus.releaseFocus()
                callbacks?.onFocusLostTransientPaused()
            }
            if (state == EngineState.RUNNING && route == OutputRoute.THREE_DA_12CH) {
                transientCallFallback = true
                // 瞬态回退：不锁 failedThisBoot、不清看门狗锁（通话本身不是失败）
                switchRoute(OutputRoute.STEREO_2CH, "in-call transient fallback", clearWatchdogLatch = false)
            }
            updateWatchdog()
        } else {
            if (was && transientCallFallback) {
                transientCallFallback = false
                callbacks?.onRouteReallowed()
            }
            updateWatchdog()
        }
    }

    /**
     * 显式切路由：清看门狗锁 → 重建 sink 或重新配置当前输出 → 回调 reconfigure 当前曲目。
     * 不能只写偏好。
     */
    fun switchRoute(
        newRoute: OutputRoute,
        reason: String = "route switch",
        clearWatchdogLatch: Boolean = true,
    ): Boolean {
        if (state != EngineState.RUNNING) {
            route = newRoute
            return false
        }
        val wasPlaying = playbackState == PlaybackState.PLAYING
        if (clearWatchdogLatch) {
            watchdog.clearLatchOnRouteSwitch()
            failedThisBoot = false
        }
        val old = sink
        sink = null
        try {
            old?.stop()
            old?.release()
        } catch (_: Throwable) {
        }
        val next = sinkFactory(newRoute)
        if (next == null || !next.open(newRoute)) {
            next?.release()
            playbackState = PlaybackState.STOPPED
            buffering = false
            updateWatchdog()
            callbacks?.onRouteChanged(newRoute)
            callbacks?.onReconfigureCurrentTrack("$reason -> ${newRoute.name} (open failed)")
            fail("route switch failed: $newRoute")
            return false
        }
        sink = next
        route = newRoute
        if (wasPlaying) {
            if (next.start()) {
                playbackState = PlaybackState.PLAYING
            } else {
                playbackState = PlaybackState.PAUSED
                fail("route switch sink start failed: $newRoute")
            }
        } else if (playbackState != PlaybackState.PAUSED) {
            playbackState = PlaybackState.STOPPED
        }
        buffering = false
        updateWatchdog()
        callbacks?.onRouteChanged(newRoute)
        callbacks?.onReconfigureCurrentTrack("$reason -> ${newRoute.name}")
        return true
    }

    /** mode/matrix 等变化：重建当前输出并通知上层重新加载/配置当前曲目。 */
    fun reconfigureCurrentOutput(reason: String = "reconfigure"): Boolean {
        val r = route ?: return false
        return switchRoute(r, reason)
    }

    /** 看门狗 tick；超时触发回调，3DA 路由下自动回退 2ch 并重新配置当前曲。 */
    fun tickWatchdog(): Boolean {
        if (!watchdog.tick()) return false
        val reason = "watchdog timeout (${watchdog.timeoutMs})"
        callbacks?.onFallbackRequired(reason)
        if (route == OutputRoute.THREE_DA_12CH && state == EngineState.RUNNING) {
            // 看门狗超时属于失败：锁 failedThisBoot；锁存保留到显式切路由才解除
            failedThisBoot = true
            switchRoute(OutputRoute.STEREO_2CH, "watchdog fallback", clearWatchdogLatch = false)
        }
        return true
    }

    /** 停止：try/finally 恢复原厂基线并读回校验，释放焦点，清理 shutdown hook。 */
    fun stop() {
        if (state == EngineState.IDLE) return
        setState(EngineState.STOPPING)
        watchdog.reset()
        var restoreError: String? = null
        try {
            val s = sink
            sink = null
            try {
                s?.stop()
            } finally {
                s?.release()
            }
        } finally {
            playbackState = PlaybackState.STOPPED
            buffering = false
            focus.releaseFocus()
            val pin = pinController
            if (pin != null) {
                try {
                    if (pin.isPinned || pin.baseline != null) {
                        val r = pin.restore()
                        if (r is RestoreResult.Failed) restoreError = r.reason
                    }
                } catch (t: Throwable) {
                    restoreError = t.message ?: t.javaClass.simpleName
                }
                pin.removeShutdownHook()
            }
            route = null
            setState(EngineState.IDLE)
            if (restoreError != null) fail("restore failed: $restoreError")
        }
    }

    private fun cleanupStartFailure() {
        val s = sink
        sink = null
        try {
            s?.release()
        } catch (_: Throwable) {
        }
        val pin = pinController
        if (pin != null) {
            try {
                if (pin.isPinned || pin.baseline != null) pin.restore()
            } catch (_: Throwable) {
            }
            pin.removeShutdownHook()
        }
        playbackState = PlaybackState.STOPPED
        buffering = false
        transientCallFallback = false
        focus.releaseFocus()
        route = null
        setState(EngineState.IDLE)
    }

    private fun updateWatchdog() {
        watchdog.updateState(
            playing = playbackState == PlaybackState.PLAYING,
            routeReady = state == EngineState.RUNNING && (sink?.isReady ?: false),
            buffering = buffering,
            focusHeld = focus.hasFocus,
        )
    }

    private fun setState(next: EngineState) {
        if (state == next) return
        state = next
        callbacks?.onStateChanged(next)
    }

    private fun fail(message: String) {
        lastError = message
        callbacks?.onError(message)
    }
}
