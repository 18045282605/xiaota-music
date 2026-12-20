package com.xiaota.engine.bus16

/** 音频焦点变化常量（与 Android AudioManager 数值一致，纯 JVM 可测）。 */
object AudioFocusChange {
    const val GAIN = 1
    const val LOSS = -1
    const val LOSS_TRANSIENT = -2
    const val LOSS_TRANSIENT_CAN_DUCK = -3
}

/** 音频焦点端口（真机由 AudioManager 封装；测试用 fake）。 */
interface AudioFocusPort {
    fun requestAudioFocus(): Boolean
    fun abandonAudioFocus()
}

class NoOpAudioFocusPort : AudioFocusPort {
    override fun requestAudioFocus(): Boolean = true
    override fun abandonAudioFocus() {}
}

/**
 * 焦点控制：
 *  - 只在真正播放时请求/持有音频焦点；
 *  - 收到 AUDIOFOCUS_LOSS_TRANSIENT 立即回调暂停；
 *  - 失焦恢复（GAIN）后只更新焦点状态，绝不自动续播；
 *  - 停止/暂停时释放焦点。
 */
class FocusController(private val port: AudioFocusPort) {
    var hasFocus: Boolean = false
        private set
    var pausedByFocusLoss: Boolean = false
        private set
    var requestCount: Int = 0
        private set
    var abandonCount: Int = 0
        private set

    /** EngineController 挂接：失焦需要立即暂停当前播放。 */
    var onPauseRequired: (() -> Unit)? = null

    fun requestFocusForPlayback(): Boolean {
        if (hasFocus) return true
        requestCount++
        val ok = port.requestAudioFocus()
        if (ok) {
            hasFocus = true
            pausedByFocusLoss = false
        }
        return ok
    }

    /** Android AudioManager.OnAudioFocusChangeListener 入口。 */
    fun onAudioFocusChange(change: Int) {
        when (change) {
            AudioFocusChange.GAIN -> {
                hasFocus = true
                // 失焦恢复后不自动续播：只更新焦点状态，由调用方/用户显式恢复。
            }
            AudioFocusChange.LOSS, AudioFocusChange.LOSS_TRANSIENT, AudioFocusChange.LOSS_TRANSIENT_CAN_DUCK -> {
                val wasHeld = hasFocus
                hasFocus = false
                pausedByFocusLoss = true
                onPauseRequired?.invoke()
                if (wasHeld) {
                    // 失焦即放弃焦点；恢复后重新播放时再请求。
                    port.abandonAudioFocus()
                    abandonCount++
                }
            }
        }
    }

    /** 暂停或停止时释放焦点。 */
    fun releaseFocus() {
        if (hasFocus) {
            port.abandonAudioFocus()
            abandonCount++
        }
        hasFocus = false
        pausedByFocusLoss = false
    }
}
