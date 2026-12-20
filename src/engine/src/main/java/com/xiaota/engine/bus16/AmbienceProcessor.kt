package com.xiaota.engine.bus16

import com.xiaota.engine.core.Biquad
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/**
 * 7.1 氛围返回：把 ch12–ch15 作为 4 条内部 AUX / 氛围返回母线：
 *
 *   ch12 AUX1 前场氛围 / ch13 AUX2 后场氛围 / ch14 AUX3 顶棚高度氛围 / ch15 AUX4 低频填充返回
 *
 *  - 主通道 ch0–ch11 保持干声；氛围只在 AUX 母线上生成低电平湿声（默认 return -18 dB）。
 *  - 配方：稀疏短早期反射（10–40 ms）+ 一阶全通去相关（不做长混响/大教堂混响）。
 *  - 发送量/返回量/预延时/宽度/抽头均可配置；开关与参数变化用 150–300 ms 平滑（默认 200 ms）。
 *  - 全部 AUX 关闭时整个氛围级旁路，逐位直通（不触碰任何母线）。
 *  - 湿声只写入 ch12–ch15；是否进入 12ch 输出由 16→12 矩阵显式决定（默认列 12–15 为 0）。
 *  - 音频线程零分配、无锁。
 */
class AmbienceProcessor(private val sampleRate: Int = 48000) {
    private class AuxState(val bus: Int) {
        var targetEnabled = false
        var targetSendLin = 0.0
        var targetReturnLin = 0.0
        var currentSendLin = 0.0
        var currentReturnLin = 0.0
        var rampStartSend = 0.0
        var rampStartReturn = 0.0
        var rampTargetSend = 0.0
        var rampTargetReturn = 0.0
        var rampPos = 0
        var rampTotal = 0
        var active = false
        var ring = FloatArray(RING_SIZE)
        var write = 0

        val sources = IntArray(16)
        var sourceCount = 0
        val tapSamples = IntArray(MAX_TAPS)
        val tapGains = FloatArray(MAX_TAPS)
        var tapCount = 0
        var preDelaySamples = 0
        var width = 0.5
        var allpassG = 0.5
        var allpassStages = 0
        val apX = DoubleArray(MAX_STAGES)
        val apY = DoubleArray(MAX_STAGES)
        val lp = Biquad()
        val hp = Biquad()
        var useLp = false
        var useHp = false
    }

    private val aux = Array(4) { AuxState(12 + it) }
    private var masterEnabled = false
    private var crossfadeFrames = 200 * sampleRate / 1000
    private var initialized = false

    @Volatile
    var lastWetPeak: Float = 0f
        private set

    fun applyConfig(cfg: AmbienceConfig) {
        masterEnabled = cfg.enabled
        crossfadeFrames = (cfg.crossfadeMs.coerceAtLeast(0) * sampleRate / 1000)
        for (k in 0 until 4) {
            val a = aux[k]
            val c = cfg.aux.firstOrNull { it.index == k } ?: AuxBusConfig(index = k)
            val enabled = cfg.enabled && c.enabled
            a.targetEnabled = enabled
            a.targetSendLin = if (enabled) dbToLin(c.sendDb) else 0.0
            a.targetReturnLin = if (enabled) dbToLin(c.returnDb) else 0.0
            a.width = c.width.coerceIn(0.0, 1.0)
            a.allpassG = c.allpassG.coerceIn(0.0, 0.95)
            a.allpassStages = c.allpassStages.coerceIn(0, MAX_STAGES)

            val pre = (c.preDelayMs.coerceIn(0.0, 40.0) * sampleRate / 1000.0).toInt()
            a.preDelaySamples = pre
            val srcCount = minOf(c.sourceBuses.size, a.sources.size)
            for (i in 0 until srcCount) {
                val b = c.sourceBuses[i]
                a.sources[i] = if (b in 0 until 12) b else -1
            }
            a.sourceCount = srcCount

            val nTaps = minOf(c.tapsMs.size, c.tapGainsDb.size, MAX_TAPS)
            var taps = 0
            for (i in 0 until nTaps) {
                val delayMs = c.tapsMs[i].coerceIn(0.0, 40.0)
                val d = pre + (delayMs * sampleRate / 1000.0).toInt()
                if (d in 0 until RING_SIZE) {
                    a.tapSamples[taps] = d
                    a.tapGains[taps] = dbToLin(c.tapGainsDb[i]).toFloat()
                    taps++
                }
            }
            a.tapCount = taps

            a.useLp = c.lowPassHz != null
            if (a.useLp) a.lp.setLowPass(sampleRate.toDouble(), c.lowPassHz!!.coerceIn(20.0, 16000.0), Biquad.Q_BUTTERWORTH)
            a.useHp = c.highPassHz != null
            if (a.useHp) a.hp.setHighPass(sampleRate.toDouble(), c.highPassHz!!.coerceIn(20.0, 16000.0), Biquad.Q_BUTTERWORTH)

            if (!initialized) {
                a.currentSendLin = a.targetSendLin
                a.currentReturnLin = a.targetReturnLin
                a.rampTargetSend = a.targetSendLin
                a.rampTargetReturn = a.targetReturnLin
            }
            val changed = a.targetSendLin != a.rampTargetSend || a.targetReturnLin != a.rampTargetReturn
            if (changed) {
                a.rampStartSend = a.currentSendLin
                a.rampStartReturn = a.currentReturnLin
                a.rampTargetSend = a.targetSendLin
                a.rampTargetReturn = a.targetReturnLin
                a.rampPos = 0
                a.rampTotal = crossfadeFrames
                if (a.rampTotal <= 0) {
                    a.currentSendLin = a.targetSendLin
                    a.currentReturnLin = a.targetReturnLin
                    a.rampPos = 0
                    a.rampTotal = 0
                }
            }
            if (!enabled && a.currentSendLin == 0.0 && a.currentReturnLin == 0.0) {
                resetAux(a)
            }
        }
        initialized = true
    }

    fun reset() {
        for (a in aux) {
            resetAux(a)
            a.currentSendLin = a.targetSendLin
            a.currentReturnLin = a.targetReturnLin
            a.rampTargetSend = a.targetSendLin
            a.rampTargetReturn = a.targetReturnLin
            a.rampPos = 0
            a.rampTotal = 0
        }
        lastWetPeak = 0f
    }

    /** 处理 16ch 内部母线（前 frames 帧），把湿声叠加到 ch12–ch15。音频线程零分配。 */
    fun process(block: AudioBlock16, frames: Int) {
        val n = frames.coerceIn(0, block.capacityFrames)
        if (n <= 0) return
        var wetPeak = 0f
        for (k in 0 until 4) {
            val a = aux[k]
            val anyGain = a.currentSendLin != 0.0 || a.currentReturnLin != 0.0 ||
                a.targetSendLin != 0.0 || a.targetReturnLin != 0.0
            if (!a.active && !anyGain) continue
            if (!a.active && anyGain) {
                // 首次进入活动态：清空延时/全通状态，避免旧数据爆音。
                resetAux(a)
                a.active = true
            }
            val outPlane = block.planes[a.bus]
            val ring = a.ring
            val mask = RING_SIZE - 1
            var w = a.write
            val pre = a.preDelaySamples
            val nTaps = a.tapCount
            val nSrc = a.sourceCount
            val src0 = if (nSrc > 0) a.sources[0] else -1
            val src1 = if (nSrc > 1) a.sources[1] else -1
            val src2 = if (nSrc > 2) a.sources[2] else -1
            val src3 = if (nSrc > 3) a.sources[3] else -1
            val src4 = if (nSrc > 4) a.sources[4] else -1
            val src5 = if (nSrc > 5) a.sources[5] else -1
            val width = a.width
            val apG = a.allpassG * width
            val apStages = if (width > 0.0) a.allpassStages else 0
            val useLp = a.useLp
            val useHp = a.useHp

            for (i in 0 until n) {
                // 增益斜坡（raise-cosine）
                if (a.rampPos < a.rampTotal) {
                    a.rampPos++
                    val p = a.rampPos.toDouble() / a.rampTotal
                    val s = 0.5 - 0.5 * cos(PI * p)
                    a.currentSendLin = a.rampStartSend + (a.rampTargetSend - a.rampStartSend) * s
                    a.currentReturnLin = a.rampStartReturn + (a.rampTargetReturn - a.rampStartReturn) * s
                } else {
                    a.currentSendLin = a.rampTargetSend
                    a.currentReturnLin = a.rampTargetReturn
                }
                val sendLin = a.currentSendLin
                val retLin = a.currentReturnLin

                var send = 0.0
                if (sendLin != 0.0) {
                    if (src0 >= 0) send += block.planes[src0][i]
                    if (src1 >= 0) send += block.planes[src1][i]
                    if (src2 >= 0) send += block.planes[src2][i]
                    if (src3 >= 0) send += block.planes[src3][i]
                    if (src4 >= 0) send += block.planes[src4][i]
                    if (src5 >= 0) send += block.planes[src5][i]
                    // 多源求和按源数量归一，避免源越多越响
                    if (nSrc > 1) send /= nSrc
                    send *= sendLin
                }
                ring[w] = send.toFloat()
                var wet = 0.0
                if (retLin != 0.0 && nTaps > 0) {
                    for (t in 0 until nTaps) {
                        val idx = (w - a.tapSamples[t]) and mask
                        wet += a.tapGains[t] * ring[idx]
                    }
                }
                w = (w + 1) and mask
                if (wet != 0.0) {
                    if (useLp) wet = a.lp.tick(wet)
                    if (useHp) wet = a.hp.tick(wet)
                    if (apStages > 0) {
                        for (s in 0 until apStages) {
                            val x = wet
                            val y = -apG * x + a.apX[s] + apG * a.apY[s]
                            a.apX[s] = x
                            a.apY[s] = y
                            wet = y
                        }
                    }
                    val out = (wet * retLin).toFloat()
                    if (out.isFinite()) {
                        val v = outPlane[i] + out
                        outPlane[i] = v
                        val av = if (out < 0f) -out else out
                        if (av > wetPeak) wetPeak = av
                    }
                }
            }
            a.write = w
            if (a.rampPos >= a.rampTotal && a.targetSendLin == 0.0 && a.targetReturnLin == 0.0 &&
                a.currentSendLin == 0.0 && a.currentReturnLin == 0.0
            ) {
                resetAux(a)
                a.active = false
            }
        }
        lastWetPeak = wetPeak
    }

    private fun resetAux(a: AuxState) {
        a.ring.fill(0f)
        a.write = 0
        a.apX.fill(0.0)
        a.apY.fill(0.0)
        a.lp.reset()
        a.hp.reset()
    }

    private fun dbToLin(db: Double): Double = if (db <= -120.0) 0.0 else 10.0.pow(db / 20.0)

    private companion object {
        const val RING_SIZE = 8192
        const val MAX_TAPS = 16
        const val MAX_STAGES = 4
    }
}
