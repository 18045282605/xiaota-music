package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.PeqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class ChannelProcessorTest {
    private val fs = 48000

    @Test
    fun defaultParamsAreBitExactBypass() {
        val p = ChannelProcessor(fs)
        p.configure(ChannelParams(index = 0))
        val src = DoubleArray(256) { i -> sin(i * 0.13) * 0.7 + (i % 7) * 0.001 }
        val dst = DoubleArray(256)
        p.process(src, 256, dst)
        for (i in src.indices) assertEquals(src[i], dst[i], 0.0)
    }

    @Test
    fun gainAndPolarityAndMute() {
        val p = ChannelProcessor(fs)
        p.configure(ChannelParams(index = 0, gainDb = -6.020599913279624, polarity = -1))
        val src = doubleArrayOf(1.0, -0.5, 0.25, 0.0)
        val dst = DoubleArray(4)
        p.process(src, 4, dst)
        assertEquals(-0.5, dst[0], 1e-12)
        assertEquals(0.25, dst[1], 1e-12)
        assertEquals(-0.125, dst[2], 1e-12)

        p.configure(ChannelParams(index = 0, mute = true))
        p.reset()
        p.process(src, 4, dst)
        for (v in dst) assertEquals(0.0, v, 0.0)
    }

    @Test
    fun delayShiftsByExactSamples() {
        val p = ChannelProcessor(fs)
        p.configure(ChannelParams(index = 0, delayMs = 1.0, polarity = 1))
        val src = DoubleArray(200)
        src[5] = 1.0
        val dst = DoubleArray(200)
        p.process(src, 200, dst)
        assertEquals(0.0, dst[5], 0.0)
        assertEquals(1.0, dst[5 + 48], 0.0)
        assertEquals(0.0, dst[5 + 47], 0.0)
    }

    @Test
    fun peqBoostReachesTargetGainInSteadyState() {
        val p = ChannelProcessor(fs)
        p.configure(
            ChannelParams(
                index = 0,
                peq = listOf(PeqBand("PK", 1000.0, 6.0, 1.4142135623730951)),
            ),
        )
        val n = 48000
        val amp = 0.25
        val src = DoubleArray(n) { i -> amp * sin(2.0 * PI * 1000.0 * i / fs) }
        val dst = DoubleArray(n)
        p.process(src, n, dst)
        var sum = 0.0
        var cnt = 0
        for (i in n - 4800 until n) {
            sum += dst[i] * dst[i]
            cnt++
        }
        val ratio = kotlin.math.sqrt(sum / cnt) / (amp / kotlin.math.sqrt(2.0))
        val target = 10.0.pow(6.0 / 20.0)
        assertTrue("ratio=$ratio target=$target", abs(ratio - target) < 0.01)
    }

    @Test
    fun resetClearsFilterAndDelayState() {
        val p = ChannelProcessor(fs)
        p.configure(ChannelParams(index = 0, delayMs = 0.5, peq = listOf(PeqBand("PK", 1000.0, 6.0))))
        val src = DoubleArray(100) { 0.5 }
        val dst = DoubleArray(100)
        p.process(src, 100, dst)
        p.reset()
        p.configure(ChannelParams(index = 0))
        val out = DoubleArray(10)
        p.process(DoubleArray(10), 10, out)
        for (v in out) assertEquals(0.0, v, 0.0)
    }
}
