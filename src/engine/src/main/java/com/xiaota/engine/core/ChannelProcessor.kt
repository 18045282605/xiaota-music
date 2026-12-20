package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import kotlin.math.pow

/**
 * 单通道处理条（调音工作台 12 个通道条之一的核心）：
 *
 *   输入 → 增益 → PEQ 级联 → 延时（样本精度）→ 极性 → 静音 → 输出
 *
 * 处理顺序与方案 §4.1 数据流一致（增益/PEQ 在延时/极性之前）。
 * 实时约定：process 不分配、不加锁、不打日志；configure/reset 在控制线程、块边界调用。
 * 参数切换的 10 ms raised-cosine 平滑在 M1b 与分频/路由一起接入（当前静态参数直接生效）。
 */
class ChannelProcessor(private val sampleRate: Int = 48000) {
    private var gainLin = 1.0
    private var polarity = 1.0
    private var mute = false
    private var delaySamples = 0
    private var delayRing = DoubleArray(1)
    private var wp = 0
    private var filters: Array<Biquad> = emptyArray()

    fun configure(p: ChannelParams) {
        gainLin = 10.0.pow(p.gainDb / 20.0)
        polarity = if (p.polarity < 0) -1.0 else 1.0
        mute = p.mute
        val ds = Math.round(p.delayMs * sampleRate / 1000.0).toInt().coerceAtLeast(0)
        if (ds != delaySamples || (ds > 0 && delayRing.size < ds + 1)) {
            delaySamples = ds
            var n = 1
            while (n < ds + 1) n = n shl 1
            delayRing = DoubleArray(n)
            wp = 0
        }
        filters = Array(p.peq.size) { i ->
            val b = p.peq[i]
            Biquad().apply { set(b.type, sampleRate.toDouble(), b.fcHz, b.gainDb, b.q) }
        }
    }

    fun reset() {
        for (f in filters) f.reset()
        delayRing.fill(0.0)
        wp = 0
    }

    /** 处理一块单通道样本：dst[n] = f(src[n])，frames 为样本数。 */
    fun process(src: DoubleArray, frames: Int, dst: DoubleArray) {
        process(src, 0, frames, dst, 0)
    }

    /**
     * 带偏移的处理重载：供 2ch 渲染链在平滑参数切换的块边界做子块处理，
     * 避免为分段再分配/拷贝数组（音频线程零分配）。
     */
    fun process(
        src: DoubleArray,
        srcOffset: Int,
        frames: Int,
        dst: DoubleArray,
        dstOffset: Int,
    ) {
        require(frames >= 0 && srcOffset >= 0 && dstOffset >= 0 &&
            srcOffset + frames <= src.size && dstOffset + frames <= dst.size) {
            "buffer too small for frames=$frames"
        }
        for (n in 0 until frames) {
            var x = src[srcOffset + n]
            if (!x.isFinite()) x = 0.0
            x *= gainLin
            for (f in filters) x = f.tick(x)
            val y: Double
            if (delaySamples > 0) {
                delayRing[wp] = x
                val r = (wp - delaySamples) and (delayRing.size - 1)
                y = delayRing[r]
                wp = (wp + 1) and (delayRing.size - 1)
            } else {
                y = x
            }
            dst[dstOffset + n] = if (mute) 0.0 else y * polarity
        }
    }
}
