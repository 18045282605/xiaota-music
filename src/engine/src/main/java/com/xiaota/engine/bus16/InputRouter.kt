package com.xiaota.engine.bus16

import java.util.concurrent.atomic.AtomicReference

/**
 * 输入路由：把解码/重采样后的 N 声道 48 kHz float32 映射到 16ch 内部母线。
 *
 * 默认规则（不做黑箱上混）：
 *  - 2ch  → FL/FR (ch0/ch1)
 *  - 6ch  → FL FR FC LFE BL BR (ch0..5)
 *  - 8ch  → FL FR FC LFE BL BR SL SR (ch0..7)
 *  - 12ch → FL FR FC LFE BL BR SL SR TFL TFR TBL TBR (ch0..11)
 *  - 其他通道数 → 全零（可用 [InputRouteRule] 显式配置）
 *  - 未映射到的内部通道（含 ch12–ch15）一律置零。
 *
 * 热更新：控制线程 [configure] 预构建映射表；音频线程 [beginBlock] 在 block 边界原子切换。
 */
class InputRouter {
    private var pending = AtomicReference<Map<Int, IntArray>?>(null)
    @Volatile
    private var rules: Map<Int, IntArray> = defaultRules()

    fun configure(inputRoutes: List<InputRouteRule>) {
        val m = HashMap<Int, IntArray>()
        for (rule in inputRoutes) {
            if (rule.sourceChannels <= 0) continue
            val targets = IntArray(rule.sourceChannels) { i ->
                val t = rule.targetBuses.getOrNull(i) ?: -1
                if (t in 0 until AudioBlock16.CHANNELS) t else -1
            }
            m[rule.sourceChannels] = targets
        }
        pending.set(m)
    }

    fun beginBlock() {
        val p = pending.get()
        if (p != null) {
            val next = pending.getAndSet(null)
            if (next != null) rules = next
        }
    }

    fun reset() {
        pending.set(null)
        rules = defaultRules()
    }

    /**
     * 把 [source]（sourceChannels 条平面，至少 frames 帧）路由到 [dst] 的前 frames 帧。
     * 音频线程零分配。
     */
    fun route(source: Array<FloatArray>, sourceChannels: Int, frames: Int, dst: AudioBlock16) {
        val n = frames.coerceIn(0, dst.capacityFrames)
        dst.clear(n)
        val map = rules[sourceChannels] ?: return
        val count = minOf(sourceChannels, map.size, source.size)
        for (c in 0 until count) {
            val target = map[c]
            if (target < 0) continue
            val src = source[c]
            val out = dst.planes[target]
            System.arraycopy(src, 0, out, 0, minOf(n, src.size))
        }
    }

    private fun defaultRules(): Map<Int, IntArray> {
        val m = HashMap<Int, IntArray>()
        for (rule in Bus16Config.defaultInputRoutes()) {
            m[rule.sourceChannels] = rule.targetBuses.toIntArray()
        }
        return m
    }
}
