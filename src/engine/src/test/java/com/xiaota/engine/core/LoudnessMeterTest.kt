package com.xiaota.engine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** BS.1770-4 读数回归：1 kHz 正弦 -20 dBFS 立体声 → 约 -20 LUFS；单声道 → 约 -23 LUFS。 */
class LoudnessMeterTest {
    private val fs = 48000

    @Test
    fun stereoMinus20DbfsSineReadsMinus20Lufs() {
        val m = LoudnessMeter(12, LoudnessMeter.STEREO_WEIGHTS)
        m.configure(fs, 2)
        val amp = 10.0.pow(-20.0 / 20.0)
        val f = 1000.0
        val frame = DoubleArray(2)
        for (i in 0 until fs * 7 / 2) {
            val v = amp * sin(2.0 * PI * f * i / fs)
            frame[0] = v; frame[1] = v
            m.push(frame, 0)
        }
        val r = m.reading()
        // BS.1770-4 1 kHz 参考信号：读数误差 < 0.1 LUFS（验收线）
        assertEquals("LUFS-M", -20.0, r.lufsM, 0.1)
        assertTrue("TP should be >= sample peak", r.truePeakDb >= r.samplePeakDb - 0.01)
        assertEquals("sample peak dBFS", -20.0, r.samplePeakDb, 0.02)
    }

    @Test
    fun monoMinus20DbfsSineReadsMinus23Lufs() {
        val m = LoudnessMeter(12, doubleArrayOf(1.0))
        m.configure(fs, 1)
        val amp = 10.0.pow(-20.0 / 20.0)
        val frame = DoubleArray(1)
        for (i in 0 until fs * 7 / 2) {
            frame[0] = amp * sin(2.0 * PI * 1000.0 * i / fs)
            m.push(frame, 0)
        }
        assertEquals(-23.0, m.reading().lufsM, 0.1)
    }

    @Test
    fun silenceReadsFloorAndLfeWeightIsZero() {
        val m = LoudnessMeter(12)
        m.configure(fs, 12)
        val frame = DoubleArray(12)
        for (i in 0 until fs) m.push(frame, 0)
        assertEquals(-120.0, m.reading().lufsM, 0.0001)
        // 只给 LFE（ch3，权重 0）满幅信号，响度应保持 -120
        val amp = 1.0
        for (i in 0 until fs * 2) {
            frame[3] = amp * sin(2.0 * PI * 60.0 * i / fs)
            m.push(frame, 0)
        }
        assertEquals(-120.0, m.reading().lufsM, 0.0001)
    }
}
