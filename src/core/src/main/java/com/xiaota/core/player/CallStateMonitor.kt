package com.xiaota.core.player

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 车机通话态监听（交互口径对齐云屿 487/496）：`AudioManager.mode` 为 MODE_IN_CALL / MODE_IN_COMMUNICATION
 * 即视为通话中。API 31+（车机 Android 12）用 `OnModeChangedListener` 事件；更低版本退化为 1 s 轮询。
 *
 * 只读系统音频模式，不申请通话权限、不读联系人、不碰任何凭据。
 */
class CallStateMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _inCall = MutableStateFlow(readInCall())
    val inCall: StateFlow<Boolean> = _inCall.asStateFlow()

    private var started = false
    private var handler: Handler? = null
    private var poll: Runnable? = null
    private var listener: Any? = null

    fun start() {
        if (started || audioManager == null) return
        started = true
        _inCall.value = readInCall()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val l = AudioManager.OnModeChangedListener { mode -> _inCall.value = isCallMode(mode) }
            listener = l
            runCatching { audioManager?.addOnModeChangedListener(appContext.mainExecutor, l) }
                .onFailure { startPolling() }
        } else {
            startPolling()
        }
    }

    fun stop() {
        if (!started) return
        started = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (listener as? AudioManager.OnModeChangedListener)?.let { l ->
                runCatching { audioManager?.removeOnModeChangedListener(l) }
            }
        }
        handler?.removeCallbacksAndMessages(null)
        handler = null
        poll = null
        listener = null
    }

    private fun startPolling() {
        val h = Handler(Looper.getMainLooper())
        handler = h
        val r = object : Runnable {
            override fun run() {
                if (!started) return
                _inCall.value = readInCall()
                h.postDelayed(this, 1000L)
            }
        }
        poll = r
        h.postDelayed(r, 1000L)
    }

    private fun readInCall(): Boolean = isCallMode(audioManager?.mode ?: AudioManager.MODE_NORMAL)

    private fun isCallMode(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
}
