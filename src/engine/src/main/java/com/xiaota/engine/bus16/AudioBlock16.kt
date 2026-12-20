package com.xiaota.engine.bus16

/**
 * 16ch 内部母线缓冲（float32，48 kHz，planar）：B0–B11 主母线 + O0–O3 扩展/AUX 母线。
 *
 * 命名与实车 16ch 口径对齐（B0–B11 + O0–O3，经 SpatialRenderer 16→12；DIRECT 下 B 直通、O 静音）；
 * 但本内核内部仍为 float32 16ch，输出前经 16→12 矩阵混成 12ch，再用现有 12ch 3DA 打包器输出，
 * 绝不向 `bus10_3da_out` 写 16ch 包（实车 16ch 实验协议 52,704 B / 1647 帧 / frame1=19840 不在此发出）。
 *
 * 预分配固定容量，音频线程不分配内存；`frames` 为当前有效帧数。
 */
class AudioBlock16(
    val capacityFrames: Int,
    val channels: Int = CHANNELS,
) {
    init {
        require(capacityFrames > 0) { "capacityFrames must be > 0" }
        require(channels == CHANNELS) { "AudioBlock16 must have $CHANNELS channels, got $channels" }
    }

    /** 16 条平面通道；每条长度 = capacityFrames。 */
    val planes: Array<FloatArray> = Array(CHANNELS) { FloatArray(capacityFrames) }

    var frames: Int = 0
        private set

    fun plane(channel: Int): FloatArray = planes[channel]

    fun clear(frames: Int = capacityFrames) {
        val n = frames.coerceIn(0, capacityFrames)
        for (c in 0 until CHANNELS) {
            planes[c].fill(0f, 0, n)
        }
        this.frames = n
    }

    fun setFrames(n: Int) {
        frames = n.coerceIn(0, capacityFrames)
    }

    companion object {
        const val CHANNELS = 16
        const val MAIN_CHANNELS = 12
        const val AUX_CHANNELS = 4

        /** 内部 16ch 母线命名：B0–B11 主母线，O0–O3 扩展/AUX 返回母线。 */
        val MAIN_BUS_NAMES = Array(MAIN_CHANNELS) { "B$it" }
        val AUX_BUS_NAMES = Array(AUX_CHANNELS) { "O$it" }

        fun busName(index: Int): String = when (index) {
            in 0 until MAIN_CHANNELS -> "B$index"
            in MAIN_CHANNELS until CHANNELS -> "O${index - MAIN_CHANNELS}"
            else -> "?"
        }
    }
}
