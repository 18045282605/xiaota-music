package com.xiaota.engine.android

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal class FakeAudioOutput(
    override val sampleRate: Int = 48000,
    var maxWritePerCall: Int = Int.MAX_VALUE,
    var failWriteCode: Int? = null,
    override val bufferSizeBytes: Int = 16384,
    override val underrunCount: Int = 0,
    override val deviceAddress: String? = null,
) : AudioOutput {
    val written = ByteArrayOutputStream()
    var playCalls = 0
    var pauseCalls = 0
    var flushCalls = 0
    var releaseCalls = 0
    private var playing = false
    private var frozenHeadFrames = 0

    override val playbackHeadPosition: Int
        get() = if (playing) (written.size() / 4) else frozenHeadFrames

    val isPlaying: Boolean get() = playing

    override fun play(): Boolean {
        playCalls++
        playing = true
        return true
    }

    override fun pause() {
        pauseCalls++
        if (playing) frozenHeadFrames = written.size() / 4
        playing = false
    }

    override fun flush() {
        flushCalls++
        written.reset()
        frozenHeadFrames = 0
    }

    override fun stop() {
        pause()
        flush()
    }

    override fun release() {
        releaseCalls++
        playing = false
    }

    override fun writeNonBlocking(buffer: ByteBuffer, size: Int): Int {
        failWriteCode?.let { return it }
        val n = minOf(size, buffer.remaining(), maxWritePerCall)
        if (n <= 0) return 0
        val tmp = ByteArray(n)
        buffer.get(tmp, 0, n)
        written.write(tmp)
        return n
    }

    override fun writeBlocking(buffer: ByteBuffer, size: Int): Int = writeNonBlocking(buffer, size)

    fun bytes(): ByteArray = written.toByteArray()
}

internal class FakeAudioOutputFactory(
    private val output: AudioOutput? = FakeAudioOutput(),
    private val threeDaOutput: AudioOutput? = null,
) : AudioOutputFactory {
    var openCalls = 0
    var openedSampleRate = -1
    var lastAttributes: android.media.AudioAttributes? = null
    var openThreeDaCalls = 0
    var openedThreeDaSampleRate = -1

    override fun open(sampleRate: Int, attributes: android.media.AudioAttributes?, sessionId: Int): AudioOutput? {
        openCalls++
        openedSampleRate = sampleRate
        lastAttributes = attributes
        return output
    }

    override fun openThreeDa(
        sampleRate: Int,
        attributes: android.media.AudioAttributes?,
        sessionId: Int,
    ): AudioOutput? {
        openThreeDaCalls++
        openedThreeDaSampleRate = sampleRate
        return threeDaOutput
    }
}

internal fun makeStereoPcm16(
    frames: Int,
    sampleRate: Int,
    freqHz: Double,
    amplitude: Double,
): ByteBuffer {
    val bb = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until frames) {
        val v = (amplitude * sin(2.0 * PI * freqHz * i / sampleRate) * 32767.0)
            .roundToInt().coerceIn(-32768, 32767).toShort()
        bb.putShort(v)
        bb.putShort(v)
    }
    bb.flip()
    return bb
}

internal fun makeConstantStereoPcm16(frames: Int, value: Double): ByteBuffer {
    val short = (value * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort()
    val bb = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
    repeat(frames) {
        bb.putShort(short)
        bb.putShort(short)
    }
    bb.flip()
    return bb
}

internal fun pcm16BytesToShorts(bytes: ByteArray): ShortArray {
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val out = ShortArray(bytes.size / 2)
    for (i in out.indices) out[i] = bb.short
    return out
}

internal fun rmsDbOfPcm16(bytes: ByteArray): Double {
    val shorts = pcm16BytesToShorts(bytes)
    if (shorts.isEmpty()) return -120.0
    var sum = 0.0
    for (s in shorts) {
        val v = s / 32768.0
        sum += v * v
    }
    val rms = sqrt(sum / shorts.size)
    return if (rms > 0.0) 20.0 * kotlin.math.log10(rms) else -120.0
}

/** 写一个真实本地 WAV（RIFF/WAVE PCM16 stereo）供“本地文件链路”单测从磁盘读取。 */
internal fun writeLocalWavPcm16Stereo(
    file: File,
    sampleRate: Int,
    frames: Int,
    freqHz: Double,
    amplitude: Double,
) {
    val dataBytes = frames * 4
    val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
    bb.put("RIFF".toByteArray(Charsets.US_ASCII))
    bb.putInt(36 + dataBytes)
    bb.put("WAVE".toByteArray(Charsets.US_ASCII))
    bb.put("fmt ".toByteArray(Charsets.US_ASCII))
    bb.putInt(16)
    bb.putShort(1) // PCM
    bb.putShort(2) // stereo
    bb.putInt(sampleRate)
    bb.putInt(sampleRate * 2 * 2)
    bb.putShort(4)
    bb.putShort(16)
    bb.put("data".toByteArray(Charsets.US_ASCII))
    bb.putInt(dataBytes)
    for (i in 0 until frames) {
        val v = (amplitude * sin(2.0 * PI * freqHz * i / sampleRate) * 32767.0)
            .roundToInt().coerceIn(-32768, 32767).toShort()
        bb.putShort(v)
        bb.putShort(v)
    }
    file.writeBytes(bb.array())
}

/** 从本地 WAV 文件解析 data chunk 为小端 PCM 数据 ByteBuffer。 */
internal fun readWavPcmData(file: File): ByteBuffer {
    val bytes = file.readBytes()
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var pos = 12
    while (pos + 8 <= bytes.size) {
        val id = String(bytes, pos, 4, Charsets.US_ASCII)
        val size = bb.getInt(pos + 4)
        if (id == "data") {
            val data = ByteArray(size)
            System.arraycopy(bytes, pos + 8, data, 0, size)
            return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        }
        pos += 8 + size + (size and 1)
    }
    error("WAV data chunk not found: ${file.name}")
}
