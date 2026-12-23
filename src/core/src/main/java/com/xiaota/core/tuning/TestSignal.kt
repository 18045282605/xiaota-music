package com.xiaota.core.tuning

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 协议 §1 五类测试信号（v1 建议值，待验；48kHz / 24bit 统一格式）。
 * 电平/淡入淡出均照协议 §1.1 默认值，UI 必须以「待验」徽标呈现。
 */
enum class TestSignalKind(
    val label: String,
    val shortCode: String,
    val durationMs: Int,
    val levelDbfs: Double,
    val levelMode: String,
    val fadeInMs: Int,
    val fadeOutMs: Int,
    val description: String,
) {
    ESS(
        label = "ESS 指数扫频",
        shortCode = "ess",
        durationMs = 10_000,
        levelDbfs = -20.0,
        levelMode = "峰值",
        fadeInMs = 50,
        fadeOutMs = 100,
        description = "20Hz–20kHz 对数扫频 · 频响/IR/延时/极性",
    ),
    CHIRP(
        label = "线性 Chirp",
        shortCode = "chirp",
        durationMs = 2_000,
        levelDbfs = -18.0,
        levelMode = "峰值",
        fadeInMs = 20,
        fadeOutMs = 40,
        description = "30Hz–16kHz 线性粗扫 · 存在性/定位粗测",
    ),
    PINK_NOISE(
        label = "粉噪",
        shortCode = "pink",
        durationMs = 5_000,
        levelDbfs = -24.0,
        levelMode = "RMS",
        fadeInMs = 50,
        fadeOutMs = 100,
        description = "6dB/oct · 稳态频响/SNR/重复性",
    ),
    SHORT_TICK(
        label = "短音 Short Tick",
        shortCode = "tick",
        durationMs = 330,
        levelDbfs = -12.0,
        levelMode = "峰值",
        fadeInMs = 0,
        fadeOutMs = 0,
        description = "30ms 脉冲 + 300ms 静默 · 物理定位（provisional）",
    ),
    TONE_1K(
        label = "1kHz 校验音",
        shortCode = "tone1k",
        durationMs = 3_000,
        levelDbfs = -20.0,
        levelMode = "峰值",
        fadeInMs = 20,
        fadeOutMs = 20,
        description = "1kHz 正弦 · 麦克风电平/校准检查",
    ),
}

enum class TestSignalChannels(val label: String, val count: Int) {
    MONO("单通道", 1),
    DUAL("双通道", 2),
}

data class TestSignalSpec(
    val kind: TestSignalKind = TestSignalKind.ESS,
    val channels: TestSignalChannels = TestSignalChannels.MONO,
    val sampleRate: Int = TestSignalGenerator.SAMPLE_RATE,
    val bitsPerSample: Int = TestSignalGenerator.BITS_PER_SAMPLE,
) {
    init {
        require(sampleRate == 48_000) { "协议锁 48kHz 单源，不接受 ${sampleRate}Hz" }
        require(bitsPerSample == 24) { "协议统一 24bit（float32 中间处理 / WAV 24-bit PCM），不接受 ${bitsPerSample}bit" }
    }

    val durationMs: Int get() = kind.durationMs
    val durationSamples: Int get() = sampleRate * durationMs / 1000
    val fadeInMs: Int get() = kind.fadeInMs
    val fadeOutMs: Int get() = kind.fadeOutMs
    val formatLabel: String get() = "48k / 24bit · ${kind.levelMode} ${kind.levelDbfs} dBFS（v1 建议值 · 待验）"
}

/** 独立实现：协议 §1 五类信号合成、24-bit PCM 与 WAV 封装；纯 Kotlin 可单测。 */
object TestSignalGenerator {
    const val SAMPLE_RATE = 48_000
    const val BITS_PER_SAMPLE = 24
    const val ESS_START_HZ = 20.0
    const val ESS_END_HZ = 20_000.0
    const val CHIRP_START_HZ = 30.0
    const val CHIRP_END_HZ = 16_000.0
    const val PINK_SEED = 0x5EED1234L
    const val TICK_PULSE_MS = 30
    const val TICK_SILENCE_MS = 300

    /** ESS 在 t 秒时的瞬时频率：f0 * (f1/f0)^(t/T)。 */
    fun essInstantFrequencyHz(tSeconds: Double, durationSeconds: Double): Double {
        if (durationSeconds <= 0.0) return ESS_START_HZ
        val t = tSeconds.coerceIn(0.0, durationSeconds)
        return ESS_START_HZ * (ESS_END_HZ / ESS_START_HZ).pow(t / durationSeconds)
    }

    /** Chirp 在 t 秒时的瞬时频率：f0 + (f1-f0) * t/T。 */
    fun chirpInstantFrequencyHz(tSeconds: Double, durationSeconds: Double): Double {
        if (durationSeconds <= 0.0) return CHIRP_START_HZ
        val t = tSeconds.coerceIn(0.0, durationSeconds)
        return CHIRP_START_HZ + (CHIRP_END_HZ - CHIRP_START_HZ) * (t / durationSeconds)
    }

    /** 生成单通道浮点样本；峰值/RMS 与淡入淡出按协议 §1.1 默认值。 */
    fun monoFloatSamples(spec: TestSignalSpec): DoubleArray {
        val n = spec.durationSamples
        val out = DoubleArray(n)
        val durSec = spec.durationMs / 1000.0
        val peakAmp = 10.0.pow(spec.kind.levelDbfs / 20.0)
        when (spec.kind) {
            TestSignalKind.ESS -> {
                val k = ln(ESS_END_HZ / ESS_START_HZ) / durSec
                val phaseScale = 2.0 * PI * ESS_START_HZ / k
                for (i in 0 until n) {
                    val t = i.toDouble() / spec.sampleRate
                    out[i] = sin(phaseScale * (exp(k * t) - 1.0)) * peakAmp
                }
                applyFade(out, spec.sampleRate, spec.fadeInMs, spec.fadeOutMs)
            }
            TestSignalKind.CHIRP -> {
                val f0 = CHIRP_START_HZ
                val f1 = CHIRP_END_HZ
                val sweepRate = (f1 - f0) / durSec
                for (i in 0 until n) {
                    val t = i.toDouble() / spec.sampleRate
                    val phase = 2.0 * PI * (f0 * t + 0.5 * sweepRate * t * t)
                    out[i] = sin(phase) * peakAmp
                }
                applyFade(out, spec.sampleRate, spec.fadeInMs, spec.fadeOutMs)
            }
            TestSignalKind.PINK_NOISE -> {
                var rng = PINK_SEED
                var b0 = 0.0
                var b1 = 0.0
                var b2 = 0.0
                var b3 = 0.0
                var b4 = 0.0
                var b5 = 0.0
                var b6 = 0.0
                var sumSq = 0.0
                for (i in 0 until n) {
                    rng = rng xor (rng ushr 12)
                    rng = rng xor (rng shl 25)
                    rng = rng xor (rng ushr 27)
                    val white = ((rng * 0x2545F4914F6CDD1DL) ushr 11).toDouble() / (1L shl 53).toDouble() * 2.0 - 1.0
                    b0 = 0.99886 * b0 + white * 0.0555179
                    b1 = 0.99332 * b1 + white * 0.0750759
                    b2 = 0.96900 * b2 + white * 0.1538520
                    b3 = 0.86650 * b3 + white * 0.3104856
                    b4 = 0.55000 * b4 + white * 0.5329522
                    b5 = -0.7616 * b5 - white * 0.0168980
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11
                    b6 = white * 0.115926
                    out[i] = pink
                    sumSq += pink * pink
                }
                // 归一到协议 RMS 电平（-24 dBFS RMS）
                val rms = sqrt(sumSq / n.coerceAtLeast(1))
                val scale = if (rms > 1e-12) peakAmp / rms else 1.0
                var peak = 0.0
                for (i in 0 until n) {
                    out[i] *= scale
                    if (kotlin.math.abs(out[i]) > peak) peak = kotlin.math.abs(out[i])
                }
                if (peak > 0.98) {
                    val clampScale = 0.98 / peak
                    for (i in 0 until n) out[i] *= clampScale
                }
                applyFade(out, spec.sampleRate, spec.fadeInMs, spec.fadeOutMs)
            }
            TestSignalKind.SHORT_TICK -> {
                val pulse = spec.sampleRate * TICK_PULSE_MS / 1000
                val tukeyHalf = (spec.sampleRate * 5 / 1000 / 2).coerceAtLeast(1)
                for (i in 0 until minOf(pulse, n)) {
                    var env = 1.0
                    if (i < tukeyHalf) env = 0.5 * (1.0 - kotlin.math.cos(PI * i / tukeyHalf))
                    if (i >= pulse - tukeyHalf) env = minOf(env, 0.5 * (1.0 - kotlin.math.cos(PI * (pulse - 1 - i) / tukeyHalf)))
                    val t = i.toDouble() / spec.sampleRate
                    out[i] = sin(2.0 * PI * 1000.0 * t) * env * peakAmp
                }
                // 其余为 300ms 静默
            }
            TestSignalKind.TONE_1K -> {
                for (i in 0 until n) {
                    val t = i.toDouble() / spec.sampleRate
                    out[i] = sin(2.0 * PI * 1000.0 * t) * peakAmp
                }
                applyFade(out, spec.sampleRate, spec.fadeInMs, spec.fadeOutMs)
            }
        }
        return out
    }

    private fun applyFade(samples: DoubleArray, sampleRate: Int, fadeInMs: Int, fadeOutMs: Int) {
        val n = samples.size
        val inN = (sampleRate * fadeInMs / 1000).coerceIn(0, n / 2)
        val outN = (sampleRate * fadeOutMs / 1000).coerceIn(0, n / 2)
        for (i in 0 until inN) {
            val g = if (inN <= 1) 0.0 else i.toDouble() / (inN - 1)
            samples[i] *= g
        }
        for (i in 0 until outN) {
            val g = if (outN <= 1) 0.0 else i.toDouble() / (outN - 1)
            samples[n - 1 - i] *= g
        }
    }

    /** 24-bit PCM 小端字节流（每样本 3 字节）；双通道为 L/R 交错同信号。 */
    fun pcm24(spec: TestSignalSpec): ByteArray {
        val mono = monoFloatSamples(spec)
        val channels = spec.channels.count
        val out = ByteArray(mono.size * channels * 3)
        var p = 0
        for (s in mono) {
            val v = (s.coerceIn(-1.0, 1.0) * 8_388_607.0).toInt().coerceIn(-8_388_608, 8_388_607)
            for (c in 0 until channels) {
                out[p++] = (v and 0xFF).toByte()
                out[p++] = ((v shr 8) and 0xFF).toByte()
                out[p++] = ((v shr 16) and 0xFF).toByte()
            }
        }
        return out
    }

    /** 导出 WAV PCM 24-bit / 48kHz（协议 §1.3）。 */
    fun wav24(spec: TestSignalSpec): ByteArray {
        val pcm = pcm24(spec)
        val channels = spec.channels.count
        val blockAlign = channels * 3
        val byteRate = spec.sampleRate * blockAlign
        val out = ByteArray(44 + pcm.size)
        fun putAscii(offset: Int, text: String) {
            text.forEachIndexed { i, c -> out[offset + i] = c.code.toByte() }
        }
        fun putLe16(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value shr 8) and 0xFF).toByte()
        }
        fun putLe32(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value shr 8) and 0xFF).toByte()
            out[offset + 2] = ((value shr 16) and 0xFF).toByte()
            out[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        putAscii(0, "RIFF")
        putLe32(4, 36 + pcm.size)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putLe32(16, 16)
        putLe16(20, 1) // PCM
        putLe16(22, channels)
        putLe32(24, spec.sampleRate)
        putLe32(28, byteRate)
        putLe16(32, blockAlign)
        putLe16(34, spec.bitsPerSample)
        putAscii(36, "data")
        putLe32(40, pcm.size)
        System.arraycopy(pcm, 0, out, 44, pcm.size)
        return out
    }

    fun spec(kind: TestSignalKind, channels: TestSignalChannels): TestSignalSpec =
        TestSignalSpec(kind = kind, channels = channels)
}

/**
 * 最小播放闭环：AudioTrack 直接播放 48k/24bit PCM（不经过引擎 DSP，不改引擎契约）。
 * 调用方负责在切页/行车/退出时 stop；播放失败返回可读错误。
 */
class TestSignalPlayer {
    private var track: AudioTrack? = null

    val isPlaying: Boolean
        get() = track?.playState == AudioTrack.PLAYSTATE_PLAYING

    fun play(spec: TestSignalSpec): Result<Unit> = runCatching {
        stop()
        val pcm = TestSignalGenerator.pcm24(spec)
        val channelMask = if (spec.channels == TestSignalChannels.DUAL) {
            AudioFormat.CHANNEL_OUT_STEREO
        } else {
            AudioFormat.CHANNEL_OUT_MONO
        }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_24BIT_PACKED)
            .setSampleRate(spec.sampleRate)
            .setChannelMask(channelMask)
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size)
            .build()
        val written = t.write(pcm, 0, pcm.size)
        if (written <= 0) {
            t.release()
            error("AudioTrack.write 失败（$written）")
        }
        t.play()
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) {
            t.release()
            error("AudioTrack 未能进入播放态（playState=${t.playState}）")
        }
        track = t
    }.onFailure { stop() }

    fun stop() {
        val t = track ?: return
        track = null
        runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop() }
        runCatching { t.release() }
    }
}
