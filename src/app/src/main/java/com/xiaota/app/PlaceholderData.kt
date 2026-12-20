package com.xiaota.app

/**
 * 歌词舞台仍为占位：音源层已能取歌词，但本轮只做搜索→播放最小链路，
 * 歌词解析与同步时钟留给后续迭代。
 */
object PlaceholderData {

    /** 演示歌词：明确标注为占位，不指向任何真实作品。 */
    val lyrics: List<String> = listOf(
        "歌词未接入 · 占位",
        "把音量留给路面",
        "当前行以 100% 白高亮",
        "其余行保持 40–55% 白",
        "LRC/TTML 与同步时钟待接入",
        "—— AURORA-06 播放壳 ——",
    )

    const val activeLyricIndex: Int = 2
}
