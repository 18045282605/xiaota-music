package com.xiaota.globaleffectpoc

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * 自带测试音：48000 Hz / 立体声 / PCM16，200 Hz + 1 kHz + 6 kHz 三频叠加（低电平防削波）。
 * 用于对照组：把 Equalizer 挂到本 App 自己的 AudioTrack session，验证设备上的 EQ 本身有效、
 * 并作为「全局挂载失败/无声」时的排查基准。
 */
class TonePlayer {

    @Volatile
    private var running = false

    @Volatile
    var sessionId: Int = -1
        private set

    private var track: AudioTrack? = null
    private var worker: Thread? = null

    val isPlaying: Boolean get() = running

    @Synchronized
    fun start(onStarted: (error: String?) -> Unit) {
        if (running) {
            onStarted("已在播放")
            return
        }
        try {
            val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_MASK, ENCODING)
            if (minBuf <= 0) {
                onStarted("AudioTrack.getMinBufferSize 返回 $minBuf")
                return
            }
            val bufferBytes = max(minBuf, FRAMES_PER_WRITE * CHANNELS * 2 * 4)
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(ENCODING)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL_MASK)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                val state = t.state
                t.release()
                onStarted("AudioTrack 初始化失败 state=$state")
                return
            }
            track = t
            sessionId = t.audioSessionId
            running = true
            t.play()
            val th = Thread({ loop(t) }, "poc-tone")
            worker = th
            th.start()
            onStarted(null)
        } catch (t: Throwable) {
            cleanup()
            onStarted("${t.javaClass.name}: ${t.message}")
        }
    }

    @Synchronized
    fun stop() {
        running = false
        val w = worker
        worker = null
        if (w != null && w !== Thread.currentThread()) {
            try {
                w.join(500)
            } catch (_: InterruptedException) {
            }
        }
        cleanup()
    }

    private fun cleanup() {
        running = false
        val t = track
        track = null
        if (t != null) {
            try { t.pause() } catch (_: Throwable) {}
            try { t.flush() } catch (_: Throwable) {}
            try { t.stop() } catch (_: Throwable) {}
            try { t.release() } catch (_: Throwable) {}
        }
        sessionId = -1
    }

    private fun loop(t: AudioTrack) {
        val chunk = ShortArray(FRAMES_PER_WRITE * CHANNELS)
        var p1 = 0.0
        var p2 = 0.0
        var p3 = 0.0
        val inc1 = TWO_PI * TONE_1 / SAMPLE_RATE
        val inc2 = TWO_PI * TONE_2 / SAMPLE_RATE
        val inc3 = TWO_PI * TONE_3 / SAMPLE_RATE
        try {
            while (running) {
                for (i in 0 until FRAMES_PER_WRITE) {
                    val v = AMP * (sin(p1) + sin(p2) + sin(p3))
                    val s = (v * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
                    chunk[2 * i] = s
                    chunk[2 * i + 1] = s
                    p1 += inc1
                    if (p1 >= TWO_PI) p1 -= TWO_PI
                    p2 += inc2
                    if (p2 >= TWO_PI) p2 -= TWO_PI
                    p3 += inc3
                    if (p3 >= TWO_PI) p3 -= TWO_PI
                }
                val written = t.write(chunk, 0, chunk.size)
                if (written < 0) break
            }
        } catch (_: Throwable) {
        } finally {
            running = false
        }
    }

    companion object {
        const val SAMPLE_RATE = 48000
        const val CHANNELS = 2
        private const val CHANNEL_MASK = AudioFormat.CHANNEL_OUT_STEREO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val FRAMES_PER_WRITE = 960 // 20 ms
        private const val AMP = 0.12
        private const val TONE_1 = 200.0
        private const val TONE_2 = 1000.0
        private const val TONE_3 = 6000.0
        private val TWO_PI = 2.0 * PI
    }
}
