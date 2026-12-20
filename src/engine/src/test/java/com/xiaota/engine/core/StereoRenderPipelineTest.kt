package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.PeqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class StereoRenderPipelineTest {

    private fun pcm16(frames: Int, gen: (Int, Int) -> Double): ByteBuffer {
        val bb = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            for (ch in 0 until 2) {
                val v = (gen(i, ch) * 32767.0).roundToInt().coerceIn(-32768, 32767)
                bb.putShort(v.toShort())
            }
        }
        bb.flip()
        return bb
    }

    private fun drain(pipe: StereoRenderPipeline, input: ByteBuffer, includeTail: Boolean = true): ShortArray {
        val out = ByteBuffer.allocateDirect(pipe.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val list = ArrayList<Short>()
        while (input.hasRemaining()) {
            out.clear()
            val n = pipe.processNext(input, out)
            out.flip()
            repeat(n) {
                list.add(out.short)
                list.add(out.short)
            }
        }
        if (includeTail) {
            while (true) {
                out.clear()
                val n = pipe.drainTail(out)
                if (n <= 0) break
                out.flip()
                repeat(n) {
                    list.add(out.short)
                    list.add(out.short)
                }
            }
        }
        return list.toShortArray()
    }

    private fun rms(shorts: ShortArray, channels: Int = 2): Double {
        val frames = shorts.size / channels
        var sum = 0.0
        for (i in 0 until frames) {
            val v = shorts[i * channels] / 32768.0
            sum += v * v
        }
        return kotlin.math.sqrt(sum / frames)
    }

    @Test
    fun bypass48kStereoPcm16IsBitAccurateWithFlatPreset() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        val out = drain(pipe, pcm16(1024) { _, ch -> if (ch == 0) 0.5 else -0.25 })
        assertEquals(2048, out.size)
        assertEquals(16384, out[0].toInt())
        assertEquals(-8192, out[1].toInt())
        assertEquals(16384, out[out.size - 2].toInt())
        assertEquals(-8192, out[out.size - 1].toInt())
        assertEquals(1024L, pipe.framesProcessed)
    }

    @Test
    fun resample44100To48000PreservesDurationAndAmplitude() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(44100, 2, PcmEncoding.PCM_16BIT)
        val frames = 44100
        val input = pcm16(frames) { i, _ ->
            0.5 * sin(2.0 * PI * 1000.0 * i / 44100.0)
        }
        val out = drain(pipe, input)
        val outFrames = out.size / 2
        assertEquals(48000, outFrames)
        val r = rms(out)
        assertTrue("rms=$r should stay near 0.3535", abs(r - 0.35355) < 0.02)
    }

    @Test
    fun monoAndFloatInputsAreDecodedAndDuplicated() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(48000, 1, PcmEncoding.PCM_FLOAT)
        val input = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f)
        input.flip()
        val out = ByteBuffer.allocateDirect(pipe.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        val n = pipe.processNext(input, out)
        assertEquals(1, n)
        out.flip()
        assertEquals(8192, out.short.toInt())
        assertEquals(8192, out.short.toInt())
    }

    @Test
    fun pcm24AndPcm32AreDecoded() {
        // 24bit: 0.5 -> 0x400000, -0.5 -> 0xC00000 (little-endian)
        val p24 = StereoRenderPipeline(48000, dither = false)
        p24.configureInput(48000, 2, PcmEncoding.PCM_24BIT)
        val in24 = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
        in24.put(byteArrayOf(0x00.toByte(), 0x00.toByte(), 0x40.toByte()))
        in24.put(byteArrayOf(0x00.toByte(), 0x00.toByte(), 0xC0.toByte()))
        in24.flip()
        val out24 = ByteBuffer.allocateDirect(p24.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, p24.processNext(in24, out24))
        out24.flip()
        assertEquals(16384, out24.short.toInt())
        assertEquals(-16384, out24.short.toInt())

        // 32bit: 0.25 -> 0x20000000, -0.25 -> 0xE0000000
        val p32 = StereoRenderPipeline(48000, dither = false)
        p32.configureInput(48000, 2, PcmEncoding.PCM_32BIT)
        val in32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        in32.putInt(0x20000000)
        in32.putInt(0xE0000000.toInt())
        in32.flip()
        val out32 = ByteBuffer.allocateDirect(p32.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, p32.processNext(in32, out32))
        out32.flip()
        assertEquals(8192, out32.short.toInt())
        assertEquals(-8192, out32.short.toInt())
    }

    @Test
    fun masterVolumeIs130msRaisedCosineDigitalAttenuation() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        pipe.setMasterVolume(0.5f)
        val input = pcm16(1024 * 9) { _, _ -> 0.5 }
        val out = ByteBuffer.allocateDirect(pipe.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)

        fun block(): IntArray {
            out.clear()
            val n = pipe.processNext(input, out)
            assertEquals(1024, n)
            out.flip()
            return IntArray(n) { out.short.toInt() }
        }

        val b1 = block()
        assertEquals(8192, b1[0]) // 0.5 input * 0.5 volume

        pipe.setMasterVolume(0.25f)
        val b2 = block()
        // 130 ms = 6240 samples：切换后第一拍必须从旧音量平滑起步，不能瞬间跳到新音量
        assertTrue("b2[0]=${b2[0]} should stay near old level", b2[0] > 8000)
        repeat(5) { block() } // blocks 2..6
        val settled = block() // 累计 7 blocks = 7168 samples > 6240
        assertTrue("settled[0]=${settled[0]}", settled[0] in 4094..4100)
        assertEquals(4096, settled[1023])
    }

    @Test
    fun presetGainPolarityMuteDelayAndCrossfade() {
        // 首次播放前应用预设：立即生效（无淡入）
        val p = StereoRenderPipeline(48000, dither = false)
        p.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        p.setPreset(
            ChannelParams(index = 0, gainDb = -6.0206),
            ChannelParams(index = 1, polarity = -1),
        )
        val out = drain(p, pcm16(64) { _, _ -> 0.25 })
        assertEquals(4096, out[0].toInt()) // left 0.5x
        assertEquals(-8192, out[1].toInt()) // right inverted

        // delay + mute
        val d = StereoRenderPipeline(48000, dither = false)
        d.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        d.setPreset(
            ChannelParams(index = 0, delayMs = 1.0),
            ChannelParams(index = 1, mute = true),
        )
        val inp = pcm16(100) { i, ch -> if (ch == 0 && i == 0) 1.0 else 0.0 }
        val dout = drain(d, inp)
        for (i in 0 until 48) assertEquals(0, dout[i * 2].toInt())
        assertEquals(32767, dout[48 * 2].toInt())
        for (i in 0 until 100) assertEquals(0, dout[i * 2 + 1].toInt())

        // 播放中切预设：10 ms 淡出→淡入，块内不出现硬跳变
        val c = StereoRenderPipeline(48000, dither = false)
        c.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        val tin = pcm16(1024 * 3) { _, _ -> 0.25 }
        val tout = ByteBuffer.allocateDirect(c.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        fun nextBlockLeft(): IntArray {
            tout.clear()
            val n = c.processNext(tin, tout)
            assertEquals(1024, n)
            tout.flip()
            return IntArray(n) {
                val left = tout.short.toInt()
                tout.short // skip right
                left
            }
        }
        val before = nextBlockLeft()
        assertEquals(8192, before[0])
        c.setPreset(ChannelParams(index = 0, gainDb = -6.0206), ChannelParams(index = 1))
        val during = nextBlockLeft()
        assertTrue("first sample during crossfade should stay near old level", during[0] > 8000)
        val after = nextBlockLeft()
        assertEquals(4096, after[0])
        assertEquals(4096, after[1023])
    }

    @Test
    fun loudnessMeterRmsAndTruePeakTrackFinalOutput() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        val amp = 0.1 // -20 dBFS sine
        val frames = 160 * 1024 // ~3.41 s（保证 truePeak 至少刷新一次）
        val input = pcm16(frames) { i, _ ->
            amp * sin(2.0 * PI * 1000.0 * i / 48000.0)
        }
        val out = ByteBuffer.allocateDirect(pipe.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        while (input.hasRemaining()) {
            out.clear()
            pipe.processNext(input, out)
        }
        // 1 kHz -20 dBFS 正弦：RMS ≈ -23.01 dBFS，峰值 ≈ -20 dBFS，立体声 LUFS ≈ -20
        assertTrue("rmsL=${pipe.rmsDbLeft}", abs(pipe.rmsDbLeft - (-23.01)) < 0.5)
        assertTrue("rmsR=${pipe.rmsDbRight}", abs(pipe.rmsDbRight - (-23.01)) < 0.5)
        assertTrue("peakL=${pipe.peakDbLeft}", abs(pipe.peakDbLeft - (-20.0)) < 0.5)
        assertTrue("lufsM=${pipe.lufsM}", abs(pipe.lufsM - (-20.0)) < 1.0)
        assertTrue("truePeak=${pipe.truePeakDb}", pipe.truePeakDb > -21.0 && pipe.truePeakDb < -18.0)
    }

    @Test
    fun steadyStateAudioPathDoesNotAllocateOnCallingThread() {
        val bean: Any
        val allocMethod: java.lang.reflect.Method
        try {
            val mf = Class.forName("java.lang.management.ManagementFactory")
            bean = mf.getMethod("getThreadMXBean").invoke(null)
            val mx = Class.forName("com.sun.management.ThreadMXBean")
            allocMethod = mx.getMethod("getCurrentThreadAllocatedBytes")
        } catch (_: Throwable) {
            return // Android unit-test classpath 不暴露 JDK management 时跳过（真机 JVM 仍可在本地验证）
        }
        val pipe = StereoRenderPipeline(48000, dither = true)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        pipe.setPreset(
            ChannelParams(index = 0, gainDb = -1.0, peq = listOf(PeqBand(fcHz = 1000.0, gainDb = 1.5, q = 1.4))),
            ChannelParams(index = 1, peq = listOf(PeqBand(fcHz = 100.0, gainDb = -1.0, q = 1.4))),
        )
        val input = pcm16(1024) { i, ch -> 0.2 * sin(2.0 * PI * (if (ch == 0) 440.0 else 880.0) * i / 48000.0) }
        val out = ByteBuffer.allocateDirect(pipe.maxOutputFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(200) {
            input.position(0)
            out.clear()
            pipe.processNext(input, out)
        }
        val before = allocMethod.invoke(bean) as Long
        repeat(1000) {
            input.position(0)
            out.clear()
            pipe.processNext(input, out)
        }
        val after = allocMethod.invoke(bean) as Long
        assertTrue("steady-state audio path allocated ${after - before} bytes", after - before < 16_384L)
    }

    @Test
    fun presetPeqBandIsApplied() {
        val pipe = StereoRenderPipeline(48000, dither = false)
        pipe.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        // +6 dB @ 1 kHz，输入 1 kHz 正弦应明显增益
        pipe.setPreset(
            ChannelParams(index = 0, peq = listOf(PeqBand(fcHz = 1000.0, gainDb = 6.0, q = 2.0))),
            ChannelParams(index = 1),
        )
        val input = pcm16(4096) { i, ch ->
            if (ch == 0) 0.1 * sin(2.0 * PI * 1000.0 * i / 48000.0) else 0.0
        }
        val out = drain(pipe, input)
        var sum = 0.0
        val start = 1024 // 跳过滤波器启动
        for (i in start until 4096) {
            val v = out[i * 2] / 32768.0
            sum += v * v
        }
        val rms = kotlin.math.sqrt(sum / (4096 - start))
        val inRms = 0.1 / kotlin.math.sqrt(2.0)
        val gainDb = 20.0 * kotlin.math.log10(rms / inRms)
        assertTrue("gainDb=$gainDb should be near +6", abs(gainDb - 6.0) < 1.0)
    }
}
