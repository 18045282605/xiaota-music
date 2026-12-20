package com.xiaota.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LrcParserTest {

    @Test fun parsesTimeTagsAndSorts() {
        val lrc = """
            [ti:测试曲目]
            [ar:测试歌手]
            [00:12.50]第二行
            [00:01.00]第一行
            [00:03.456]第三行
            [00:20.00]
        """.trimIndent()
        val lines = LrcParser.parse(lrc)
        assertEquals(3, lines.size)
        assertEquals(TimedLyricLine(1_000, "第一行"), lines[0])
        assertEquals(TimedLyricLine(3_456, "第三行"), lines[1])
        assertEquals(TimedLyricLine(12_500, "第二行"), lines[2])
    }

    @Test fun handlesMultipleTagsPerLineAndEntities() {
        val lines = LrcParser.parse("[00:01.00][00:05.00]It&apos;s me &amp; you\n[01:02.05]下一段")
        assertEquals(3, lines.size)
        assertEquals("It's me & you", lines[0].text)
        assertEquals(5_000, lines[1].timeMs)
        assertEquals(62_050, lines[2].timeMs)
    }

    @Test fun blankOrMetadataOnlyReturnsEmpty() {
        assertTrue(LrcParser.parse(null).isEmpty())
        assertTrue(LrcParser.parse("").isEmpty())
        assertTrue(LrcParser.parse("[ti:纯音乐]\n[by:someone]").isEmpty())
    }
}
