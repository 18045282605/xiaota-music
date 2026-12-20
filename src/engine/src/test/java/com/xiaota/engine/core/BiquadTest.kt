package com.xiaota.engine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * Biquad 与 Python(numpy) RBJ 参考实现逐点比对（误差 < 1e-4 dB，参考值保留 4 位小数取 2e-4 容差）。
 */
class BiquadTest {
    private val fs = 48000.0

    private fun assertDb(expected: Double, actual: Double, msg: String = "") {
        assertEquals("$msg expected=$expected actual=$actual", expected, actual, 2.0e-4)
    }

    @Test
    fun peakingMatchesPythonReference() {
        val b = Biquad().apply { setPeaking(fs, 1000.0, 1.4142135623730951, 6.0) }
        val exp = doubleArrayOf(0.0328, 1.132, 6.0, 1.1224, 0.2108)
        val fr = doubleArrayOf(100.0, 500.0, 1000.0, 2000.0, 4000.0)
        for (i in fr.indices) assertDb(exp[i], b.responseDb(fs, fr[i]), "PK@${fr[i]}")
    }

    @Test
    fun lowShelfMatchesPythonReference() {
        val b = Biquad().apply { setLowShelf(fs, 60.0, 0.7071067811865476, 3.0) }
        val exp = doubleArrayOf(2.9627, 1.5, 0.1794, 0.0101)
        val fr = doubleArrayOf(20.0, 60.0, 120.0, 250.0)
        for (i in fr.indices) assertDb(exp[i], b.responseDb(fs, fr[i]), "LS@${fr[i]}")
    }

    @Test
    fun highShelfMatchesPythonReference() {
        val b = Biquad().apply { setHighShelf(fs, 14000.0, 0.7071067811865476, 2.0) }
        val exp = doubleArrayOf(0.0036, 0.0748, 1.0, 1.8424)
        val fr = doubleArrayOf(4000.0, 8000.0, 14000.0, 18000.0)
        for (i in fr.indices) assertDb(exp[i], b.responseDb(fs, fr[i]), "HS@${fr[i]}")
    }

    @Test
    fun highPassAndLowPassMatchPythonReference() {
        val hp = Biquad().apply { setHighPass(fs, 120.0, 0.7071067811865476) }
        val expHp = doubleArrayOf(-24.0997, -12.3047, -3.0103, -0.2632)
        val fr = doubleArrayOf(30.0, 60.0, 120.0, 240.0)
        for (i in fr.indices) assertDb(expHp[i], hp.responseDb(fs, fr[i]), "HP@${fr[i]}")

        val lp = Biquad().apply { setLowPass(fs, 120.0, 0.7071067811865476) }
        val expLp = doubleArrayOf(-0.0169, -0.2633, -3.0103, -12.3055)
        for (i in fr.indices) assertDb(expLp[i], lp.responseDb(fs, fr[i]), "LP@${fr[i]}")
    }

    @Test
    fun zeroGainIsBitExactIdentity() {
        val b = Biquad().apply { setPeaking(fs, 1000.0, 1.414, 0.0) }
        assertTrue(b.isIdentity)
        for (x in doubleArrayOf(0.1, -0.3, 1.234, -0.999)) assertEquals(x, b.tick(x), 0.0)
        // 无状态偏移
        assertEquals(0.5, b.tick(0.5), 0.0)
    }

    @Test
    fun peqBoostAppliesSteadyStateGainInTimeDomain() {
        val b = Biquad().apply { setPeaking(fs, 1000.0, 1.4142135623730951, 6.0) }
        val f = 1000.0
        val amp = 0.25
        val n = 48000
        var rms = 0.0
        var cnt = 0
        for (i in 0 until n) {
            val y = b.tick(amp * sin(2.0 * PI * f * i / fs))
            if (i >= n - 4800) {
                rms += y * y
                cnt++
            }
        }
        rms = kotlin.math.sqrt(rms / cnt)
        val inRms = amp / kotlin.math.sqrt(2.0)
        val ratio = rms / inRms
        val target = 10.0.pow(6.0 / 20.0)
        assertTrue("ratio=$ratio target=$target", abs(ratio - target) < 0.01)
    }

    @Test
    fun lr24HasSixDbDipAtCrossoverAndDoubleSlope() {
        val hp = Lr24Crossover(fs, 120.0, highPass = true)
        val lp = Lr24Crossover(fs, 120.0, highPass = false)
        assertEquals(-6.02, hp.responseDb(fs, 120.0), 0.02)
        assertEquals(-6.02, lp.responseDb(fs, 120.0), 0.02)
        assertTrue(hp.responseDb(fs, 60.0) < -20.0)
        assertTrue(lp.responseDb(fs, 240.0) < -20.0)
        // 两节完全相同的 Butterworth：Q 逐位固定
        assertEquals(0.7071067811865476, Biquad.Q_BUTTERWORTH, 0.0)
    }

    @Test
    fun setDispatchesByType() {
        val pk = Biquad().apply { set("PK", fs, 1000.0, 6.0, 1.4142135623730951) }
        assertEquals(6.0, pk.responseDb(fs, 1000.0), 1e-3)
        val ls = Biquad().apply { set("LS", fs, 60.0, 3.0, 0.7071067811865476) }
        assertEquals(3.0, ls.responseDb(fs, 1.0), 0.05)
        val hp = Biquad().apply { set("HP", fs, 120.0, 0.0, 0.7071067811865476) }
        assertEquals(-3.0103, hp.responseDb(fs, 120.0), 1e-3)
        val off = Biquad().apply { set("something-else", fs, 1000.0, 6.0) }
        assertTrue(off.isIdentity)
    }
}
