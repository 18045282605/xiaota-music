package com.xiaota.engine.bus16

import com.xiaota.engine.core.Biquad
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/**
 * 7.2 立体声源上混到 7.1.4（默认关闭，低优先级；可在配置中启用做 A/B）。
 *
 *  - M/S 展宽（side 先经 120 Hz 高通，低频保持单声道，避免低频漂到后场/顶棚）；
 *  - 中置人声提取（mid 高通后低电平送入 FC，保持中心声像稳定）；
 *  - 侧/顶去相关（一阶全通）+ 空气感：顶棚只给 2 kHz 以上氛围，不塞主唱/强瞬态；
 *  - 宽度 / 包围感 / 前后比例 / 顶棚量感独立可调；
 *  - 干声/氛围 A/B 用 150–300 ms raised-cosine 过渡（默认 200 ms）；关闭时逐位直通。
 */
class StereoUpmixer(private val sampleRate: Int = 48000) {
    private var enabled = false
    private var widthLin = 1.0
    private var centerLin = 0.7079457843841379
    private var surroundLin = 0.5011872336272722
    private var topLin = 0.251188643150958
    private var ceilingLin = 0.251188643150958
    private var frontBack = 0.5

    private var blendFrames = 200 * sampleRate / 1000
    private var mixCurrent = 0.0
    private var mixTarget = 0.0
    private var mixStart = 0.0
    private var mixPos = 0
    private var mixTotal = 0

    private val sideHp = Biquad()
    private val sideHp2 = Biquad()
    private val midHp = Biquad()
    private val midHp2 = Biquad()
    private val airHp = Biquad()
    private val apSideX = DoubleArray(2)
    private val apSideY = DoubleArray(2)
    private val apAirX = DoubleArray(2)
    private val apAirY = DoubleArray(2)
    private var apG = 0.5

    @Volatile
    var mixApplied: Double = 0.0
        private set

    fun applyConfig(cfg: UpmixConfig16) {
        val on = cfg.enabled && cfg.mode.lowercase() != "off"
        enabled = on
        widthLin = 10.0.pow(cfg.widthDb.coerceIn(0.0, 3.0) / 20.0)
        centerLin = 10.0.pow(cfg.centerGainDb.coerceIn(-24.0, 0.0) / 20.0)
        surroundLin = 10.0.pow(cfg.surroundGainDb.coerceIn(-24.0, 3.0) / 20.0)
        topLin = 10.0.pow(cfg.topGainDb.coerceIn(-36.0, 0.0) / 20.0)
        ceilingLin = 10.0.pow(cfg.ceilingGainDb.coerceIn(-36.0, 0.0) / 20.0)
        frontBack = cfg.frontBackRatio.coerceIn(0.0, 1.0)
        blendFrames = (cfg.blendMs.coerceAtLeast(0) * sampleRate / 1000)
        val fs = sampleRate.toDouble()
        val low = cfg.lowMonoHz.coerceIn(60.0, 300.0)
        sideHp.setHighPass(fs, low, Biquad.Q_BUTTERWORTH)
        sideHp2.setHighPass(fs, low, Biquad.Q_BUTTERWORTH)
        midHp.setHighPass(fs, low, Biquad.Q_BUTTERWORTH)
        midHp2.setHighPass(fs, low, Biquad.Q_BUTTERWORTH)
        airHp.setHighPass(fs, 2000.0, Biquad.Q_BUTTERWORTH)
        val newTarget = if (on) 1.0 else 0.0
        if (newTarget != mixTarget) {
            mixStart = mixCurrent
            mixTarget = newTarget
            mixPos = 0
            mixTotal = blendFrames
            if (mixTotal <= 0) {
                mixCurrent = newTarget
                mixStart = newTarget
            }
        }
    }

    fun reset() {
        sideHp.reset(); sideHp2.reset(); midHp.reset(); midHp2.reset(); airHp.reset()
        apSideX.fill(0.0); apSideY.fill(0.0)
        apAirX.fill(0.0); apAirY.fill(0.0)
        mixCurrent = mixTarget
        mixStart = mixTarget
        mixPos = 0
        mixTotal = 0
        mixApplied = mixCurrent
    }

    /** 仅当输入源为 2ch 且 upmix 启用时处理；否则不改动任何母线（逐位直通）。 */
    fun process(block: AudioBlock16, sourceChannels: Int, frames: Int) {
        val n = frames.coerceIn(0, block.capacityFrames)
        if (n <= 0) return
        val any = mixCurrent != 0.0 || mixTarget != 0.0
        if (!any) return
        if (sourceChannels != 2) return
        val fl = block.planes[0]
        val fr = block.planes[1]
        val fc = block.planes[2]
        val bl = block.planes[4]
        val br = block.planes[5]
        val sl = block.planes[6]
        val sr = block.planes[7]
        val tfl = block.planes[8]
        val tfr = block.planes[9]
        val tbl = block.planes[10]
        val tbr = block.planes[11]

        val rearGain = surroundLin * frontBack
        val sideGain = surroundLin * (1.0 - frontBack)
        val topFrontGain = topLin
        val topBackGain = ceilingLin

        for (i in 0 until n) {
            if (mixPos < mixTotal) {
                mixPos++
                val p = mixPos.toDouble() / mixTotal
                val s = 0.5 - 0.5 * cos(PI * p)
                mixCurrent = mixStart + (mixTarget - mixStart) * s
            } else {
                mixCurrent = mixTarget
            }
            val mix = mixCurrent
            if (mix == 0.0) continue

            val l = fl[i].toDouble()
            val r = fr[i].toDouble()
            val mid = 0.5 * (l + r)
            val side = 0.5 * (l - r)
            val sideHf = sideHp2.tick(sideHp.tick(side))
            val midHf = midHp2.tick(midHp.tick(mid))
            val air = airHp.tick(side)

            // M/S 展宽（只作用于 side 高频，低频保持单声道）
            val wSide = sideHf * (widthLin - 1.0)
            fl[i] = (l + wSide * mix).toFloat()
            fr[i] = (r - wSide * mix).toFloat()

            // 中置：温和人声提取
            fc[i] = (fc[i] + midHf * centerLin * mix).toFloat()

            // 后场/侧场：去相关侧信号，左右反相保证单声道兼容
            val sideDec = allpass(sideHf, apSideX, apSideY, apG)
            bl[i] = (bl[i] + sideDec * rearGain * mix).toFloat()
            br[i] = (br[i] - sideDec * rearGain * mix).toFloat()
            sl[i] = (sl[i] + sideDec * sideGain * mix).toFloat()
            sr[i] = (sr[i] - sideDec * sideGain * mix).toFloat()

            // 顶棚：只给高频空气感
            val airDec = allpass(air, apAirX, apAirY, apG * 0.8)
            tfl[i] = (tfl[i] + airDec * topFrontGain * mix).toFloat()
            tfr[i] = (tfr[i] - airDec * topFrontGain * mix).toFloat()
            tbl[i] = (tbl[i] + airDec * topBackGain * mix).toFloat()
            tbr[i] = (tbr[i] - airDec * topBackGain * mix).toFloat()
        }
        mixApplied = mixCurrent
    }

    private fun allpass(x: Double, xState: DoubleArray, yState: DoubleArray, g: Double): Double {
        var v = x
        for (s in xState.indices) {
            val y = -g * v + xState[s] + g * yState[s]
            xState[s] = v
            yState[s] = y
            v = y
        }
        return v
    }
}
