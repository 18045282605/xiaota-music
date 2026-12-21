package com.aurora06.source

import kotlin.test.Test
import kotlin.test.assertEquals

class MiguDurationTest {

    @Test
    fun parsesMiguLengthFormatsToMilliseconds() {
        // 咪咕 resourceinfo.do / listen.do 的 songItem.length 实测格式
        assertEquals(182_000L, parseMiguDurationMs("00:03:02"))
        assertEquals(239_000L, parseMiguDurationMs("00:03:59"))
        assertEquals(3_723_000L, parseMiguDurationMs("01:02:03"))
        assertEquals(182_000L, parseMiguDurationMs("03:02"))
    }

    @Test
    fun missingOrInvalidLengthFallsBackToZero() {
        assertEquals(0L, parseMiguDurationMs(null))
        assertEquals(0L, parseMiguDurationMs(""))
        assertEquals(0L, parseMiguDurationMs("   "))
        assertEquals(0L, parseMiguDurationMs("00:00:00"))
        assertEquals(0L, parseMiguDurationMs("unknown"))
        assertEquals(0L, parseMiguDurationMs("1:2:3:4"))
    }
}
