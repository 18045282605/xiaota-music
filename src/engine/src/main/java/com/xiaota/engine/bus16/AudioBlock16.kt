package com.xiaota.engine.bus16

/**
 * 16ch 内部母线缓冲（float32，48 kHz，planar）：ch0–ch11 主母线 + ch12–ch15 扩展/AUX 母线。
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
    }
}
