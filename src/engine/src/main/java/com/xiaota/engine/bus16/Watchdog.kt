package com.xiaota.engine.bus16

/**
 * 3DA 播放看门狗：
 *  - 只在「正在播放且路由就绪」时计时；
 *  - 暂停、缓冲、失焦（未持有焦点）不计时；
 *  - 超时后锁存（latch），避免重复触发；
 *  - 显式切路由调用 [clearLatchOnRouteSwitch] 清锁并重新计时；
 *  - 时钟可注入，便于单测。
 */
class PlaybackWatchdog(
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var active = false
    private var startMs = 0L
    private var latched = false
    private var timedOutCount = 0

    val isLatched: Boolean get() = latched
    val isTiming: Boolean get() = active
    val timeoutCount: Int get() = timedOutCount

    /** 每次播放/暂停/缓冲/失焦/路由变化后更新条件。 */
    fun updateState(playing: Boolean, routeReady: Boolean, buffering: Boolean, focusHeld: Boolean) {
        val shouldRun = playing && routeReady && !buffering && focusHeld && !latched
        if (shouldRun) {
            if (!active) {
                active = true
                startMs = clockMs()
            }
        } else {
            active = false
        }
    }

    /** 返回 true 表示本次触发超时（仅触发一次，随后锁存）。 */
    fun tick(): Boolean {
        if (latched || !active) return false
        if (clockMs() - startMs >= timeoutMs) {
            latched = true
            active = false
            timedOutCount++
            return true
        }
        return false
    }

    /** 显式切路由：清锁，等下一次 [updateState] 重新计时。 */
    fun clearLatchOnRouteSwitch() {
        latched = false
        active = false
        startMs = 0L
    }

    fun reset() {
        active = false
        latched = false
        startMs = 0L
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 6000L
    }
}
