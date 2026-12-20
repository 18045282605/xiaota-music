package com.xiaota.app

/**
 * 行级歌词占位：音源层已能取歌词，但 LRC/TTML 解析与逐字时间戳留给后续迭代（M2.3）。
 * 本轮只按 [LyricLine.timeMs] 做行级高亮（不做逐字扫光），高亮行由播放进度 positionMs 驱动。
 */
data class LyricLine(val timeMs: Long, val text: String)

object PlaceholderData {

    /** 演示歌词：明确标注为占位，不指向任何真实作品。 */
    val lyrics: List<LyricLine> = listOf(
        LyricLine(0L, "歌词未接入 · 占位"),
        LyricLine(6000L, "把音量留给路面"),
        LyricLine(12000L, "当前行整行高亮，不做逐字扫光"),
        LyricLine(18000L, "其余行保持 40–55% 白"),
        LyricLine(24000L, "LRC/TTML 与同步时钟待接入"),
        LyricLine(30000L, "—— AURORA-06 播放壳 ——"),
    )
}
