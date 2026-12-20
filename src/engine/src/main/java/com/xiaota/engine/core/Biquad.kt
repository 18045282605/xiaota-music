package com.xiaota.engine.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * RBJ 双二阶滤波器（PK 峰值 / LS 低架 / HS 高架 / HP / LP）。
 *
 * 口径（方案 §3.3，与云屿 484 Biquad.kt 一致，且与 Python 参考实现误差 < 1e-4 dB）：
 *  - A = 10^(dB/40)（A 是幅度不是 dB）
 *  - α = sin(ω0)/(2Q)，ω0 = 2π·fc/fs
 *  - 系数归一化到 a0 = 1；Q 默认 Butterworth = 0.7071067811865476（逐位写死）
 *  - 内部用 Double 精度，状态做 denormal 归零
 */
class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    /** 零增益段退化成恒等，tick 直接返回输入（#50 真机余量）。 */
    var isIdentity: Boolean = true
        private set

    fun setIdentity() {
        b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        isIdentity = true
    }

    /** 直接灌入归一化系数（a0 = 1）；用于 BS.1770-4 官方 K 加权系数。 */
    fun setCoefficients(b0: Double, b1: Double, b2: Double, a1: Double, a2: Double) {
        this.b0 = b0; this.b1 = b1; this.b2 = b2; this.a1 = a1; this.a2 = a2
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        isIdentity = false
    }

    fun setPeaking(fs: Double, f0: Double, q: Double, gainDb: Double) {
        if (gainDb == 0.0) {
            setIdentity()
            return
        }
        isIdentity = false
        val bigA = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2.0 * q)
        val a0 = 1.0 + alpha / bigA
        b0 = (1.0 + alpha * bigA) / a0
        b1 = (-2.0 * cw) / a0
        b2 = (1.0 - alpha * bigA) / a0
        a1 = (-2.0 * cw) / a0
        a2 = (1.0 - alpha / bigA) / a0
    }

    /** RBJ 低架（带 Q）。 */
    fun setLowShelf(fs: Double, f0: Double, q: Double, gainDb: Double) {
        if (gainDb == 0.0) {
            setIdentity()
            return
        }
        isIdentity = false
        val bigA = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(bigA) * alpha
        val a0 = (bigA + 1) + (bigA - 1) * cw + twoSqrtAAlpha
        b0 = bigA * ((bigA + 1) - (bigA - 1) * cw + twoSqrtAAlpha) / a0
        b1 = 2 * bigA * ((bigA - 1) - (bigA + 1) * cw) / a0
        b2 = bigA * ((bigA + 1) - (bigA - 1) * cw - twoSqrtAAlpha) / a0
        a1 = -2 * ((bigA - 1) + (bigA + 1) * cw) / a0
        a2 = ((bigA + 1) + (bigA - 1) * cw - twoSqrtAAlpha) / a0
    }

    /** RBJ 高架（带 Q）。 */
    fun setHighShelf(fs: Double, f0: Double, q: Double, gainDb: Double) {
        if (gainDb == 0.0) {
            setIdentity()
            return
        }
        isIdentity = false
        val bigA = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(bigA) * alpha
        val a0 = (bigA + 1) - (bigA - 1) * cw + twoSqrtAAlpha
        b0 = bigA * ((bigA + 1) + (bigA - 1) * cw + twoSqrtAAlpha) / a0
        b1 = -2 * bigA * ((bigA - 1) + (bigA + 1) * cw) / a0
        b2 = bigA * ((bigA + 1) + (bigA - 1) * cw - twoSqrtAAlpha) / a0
        a1 = 2 * ((bigA - 1) - (bigA + 1) * cw) / a0
        a2 = ((bigA + 1) - (bigA - 1) * cw - twoSqrtAAlpha) / a0
    }

    /** RBJ 二阶高通。 */
    fun setHighPass(fs: Double, f0: Double, q: Double) {
        isIdentity = false
        val w0 = 2.0 * PI * f0 / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = (1.0 + cw) / 2.0 / a0
        b1 = -(1.0 + cw) / a0
        b2 = (1.0 + cw) / 2.0 / a0
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alpha) / a0
    }

    /** RBJ 二阶低通。 */
    fun setLowPass(fs: Double, f0: Double, q: Double) {
        isIdentity = false
        val w0 = 2.0 * PI * f0 / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = (1.0 - cw) / 2.0 / a0
        b1 = (1.0 - cw) / a0
        b2 = (1.0 - cw) / 2.0 / a0
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alpha) / a0
    }

    /** 按预设频带类型（PK / LS / HS / HP / LP）设置；未知类型退化为恒等。 */
    fun set(type: String, fs: Double, f0: Double, gainDb: Double = 0.0, q: Double = Q_BUTTERWORTH) {
        when (type.uppercase()) {
            "PK", "PEQ" -> setPeaking(fs, f0, q, gainDb)
            "LS", "LSC", "LSQ" -> setLowShelf(fs, f0, q, gainDb)
            "HS", "HSC", "HSQ" -> setHighShelf(fs, f0, q, gainDb)
            "HP" -> setHighPass(fs, f0, q)
            "LP" -> setLowPass(fs, f0, q)
            "AP" -> setIdentity()
            else -> setIdentity()
        }
    }

    fun tick(x: Double): Double {
        if (isIdentity) return x
        val v = if (x.isFinite()) x else 0.0
        val y = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = denorm(x1); x1 = denorm(v)
        y2 = denorm(y1); y1 = denorm(y)
        return denorm(y)
    }

    /** 次正规数（denormal）下溢会让音频线程被拖慢并在起振瞬间产生可闻噪声，直接归 0。 */
    private fun denorm(v: Double): Double = if (abs(v) < 1e-15) 0.0 else v

    fun reset() {
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
    }

    /** 当前系数的幅频响应（线性幅度，|H(e^{jw})|）。 */
    fun magnitudeAt(fs: Double, freqHz: Double): Double {
        if (isIdentity) return 1.0
        val w = 2.0 * PI * freqHz / fs
        val c1 = cos(w)
        val s1 = sin(w)
        val c2 = cos(2.0 * w)
        val s2 = sin(2.0 * w)
        val numRe = b0 + b1 * c1 + b2 * c2
        val numIm = -(b1 * s1 + b2 * s2)
        val denRe = 1.0 + a1 * c1 + a2 * c2
        val denIm = -(a1 * s1 + a2 * s2)
        val mag2 = (numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm)
        return sqrt(mag2.coerceAtLeast(0.0))
    }

    /** 当前系数的幅频响应（dB）。 */
    fun responseDb(fs: Double, freqHz: Double): Double {
        val m = magnitudeAt(fs, freqHz)
        return if (m > 1e-12) 20.0 * log10(m) else -240.0
    }

    companion object {
        const val Q_BUTTERWORTH: Double = 0.7071067811865476
        const val Q_DEFAULT_PEAK: Double = 1.4142135623730951
    }
}

/**
 * LR24（Linkwitz-Riley 4 阶）分频：同一节双二阶复制两遍（两节系数必须完全相同，改一节 Q 会破坏相位）。
 */
class Lr24Crossover(fs: Double, fcHz: Double, highPass: Boolean) {
    private val hp1 = Biquad().apply { setHighPass(fs, fcHz, Biquad.Q_BUTTERWORTH) }
    private val hp2 = Biquad().apply { setHighPass(fs, fcHz, Biquad.Q_BUTTERWORTH) }
    private val lp1 = Biquad().apply { setLowPass(fs, fcHz, Biquad.Q_BUTTERWORTH) }
    private val lp2 = Biquad().apply { setLowPass(fs, fcHz, Biquad.Q_BUTTERWORTH) }
    private val useHigh = highPass

    fun tick(x: Double): Double =
        if (useHigh) hp2.tick(hp1.tick(x)) else lp2.tick(lp1.tick(x))

    fun reset() {
        hp1.reset(); hp2.reset(); lp1.reset(); lp2.reset()
    }

    fun responseDb(fs: Double, freqHz: Double): Double =
        if (useHigh) hp1.responseDb(fs, freqHz) * 2.0 else lp1.responseDb(fs, freqHz) * 2.0
}
