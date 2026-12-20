package com.xiaota.core.player

/** 解析后的行级歌词：整行高亮用，不做逐字时间戳。 */
data class TimedLyricLine(val timeMs: Long, val text: String)

/**
 * LRC 行级解析：支持 `[mm:ss.xx]` / `[mm:ss.xxx]` / 一行多时间戳；忽略 `[ti:]/[ar:]/[offset:]` 等元数据，
 * 顺带解掉 QQ 歌词里常见的 HTML 实体。三源 `SourceKit.lyrics()` 返回的 LRC/翻译文本都走这里。
 */
object LrcParser {
    private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(lrc: String?): List<TimedLyricLine> {
        if (lrc.isNullOrBlank()) return emptyList()
        val out = ArrayList<TimedLyricLine>()
        lrc.lineSequence().forEach { rawLine ->
            val line = rawLine.trim('\uFEFF', ' ', '\t')
            val tags = TIME_TAG.findAll(line).toList()
            if (tags.isEmpty()) return@forEach
            val text = decodeEntities(line.substring(tags.last().range.last + 1)).trim()
            if (text.isEmpty()) return@forEach
            tags.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fraction = match.groupValues[3]
                val millis = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100L
                    2 -> fraction.toLong() * 10L
                    else -> fraction.take(3).toLong()
                }
                out += TimedLyricLine(timeMs = (minutes * 60L + seconds) * 1000L + millis, text = text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun decodeEntities(text: String): String = text
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
}
