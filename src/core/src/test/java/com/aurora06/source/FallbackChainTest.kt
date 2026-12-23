package com.aurora06.source

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FallbackChainTest {

    @Test
    fun priorityKeepsUserOrderAndAppendsMissingSourcesAtTail() {
        val ordered = normalizePriority(
            listOf(Source.KUWO, Source.NETEASE, Source.KUWO, Source.LOCAL),
        )
        assertEquals(Source.online.size, ordered.size)
        assertEquals(listOf(Source.KUWO, Source.NETEASE), ordered.take(2))
        assertEquals(Source.online.filter { it != Source.KUWO && it != Source.NETEASE }, ordered.drop(2))
        assertFalse(Source.LOCAL in ordered)
    }

    @Test
    fun fallbackCandidatesSkipPrimaryAndCircuitOpenSources() {
        val priority = listOf(
            Source.NETEASE,
            Source.QQ,
            Source.KUGOU,
            Source.KUWO,
            Source.MIGU,
            Source.BILIBILI,
            Source.TAIHE,
        )
        val candidates = fallbackCandidates(
            priority = priority,
            primary = Source.QQ,
            skipSources = setOf(Source.NETEASE, Source.KUGOU),
        )
        assertEquals(
            listOf(Source.KUWO, Source.MIGU, Source.BILIBILI, Source.TAIHE),
            candidates,
        )
    }

    @Test
    fun fallbackCandidatesFollowUserPriorityOrder() {
        val priority = listOf(Source.TAIHE, Source.MIGU, Source.NETEASE)
        val candidates = fallbackCandidates(
            priority = priority,
            primary = Source.QQ,
            skipSources = emptySet(),
        )
        assertEquals(listOf(Source.TAIHE, Source.MIGU, Source.NETEASE, Source.KUGOU, Source.KUWO, Source.BILIBILI), candidates)
    }

    @Test
    fun allCandidatesSkippedReturnsEmptyList() {
        val priority = listOf(Source.NETEASE, Source.QQ)
        val candidates = fallbackCandidates(
            priority = priority,
            primary = Source.NETEASE,
            skipSources = Source.online.toSet(),
        )
        assertTrue(candidates.isEmpty())
    }
}
