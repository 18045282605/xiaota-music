package com.xiaota.app

/**
 * 纯占位数据：UI 壳阶段不接播放核心、不接引擎、不读曲库。
 * 所有字段都是演示值，接 Media3 后由 :core 的 UiState 映射替换。
 */
data class PlaceholderTrack(
    val title: String,
    val artist: String,
    val album: String,
    val source: String,
    val quality: String,
)

object PlaceholderData {
    val track = PlaceholderTrack(
        title = "夜航（占位曲目）",
        artist = "AURORA-06 示例艺人",
        album = "占位专辑",
        source = "LOCAL",
        quality = "FLAC 24/96",
    )

    /** 演示歌词：明确标注为占位，不指向任何真实作品。 */
    val lyrics: List<String> = listOf(
        "夜色未央 · 占位歌词",
        "把音量留给路面",
        "当前行以 100% 白高亮",
        "其余行保持 40–55% 白",
        "翻译 / 对唱 / 偏移在歌词菜单",
        "无歌词时展示封面，不伪造歌词",
        "—— AURORA-06 静态壳 ——",
    )

    const val activeLyricIndex: Int = 2
}
