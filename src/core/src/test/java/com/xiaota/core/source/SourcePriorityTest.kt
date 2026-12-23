package com.xiaota.core.source

import com.aurora06.source.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourcePriorityTest {

    @Test
    fun defaultOrderMatchesBuiltInOnlineOrder() {
        val config = SourcePriorityConfig.default()
        assertEquals(Source.online, config.orderedSources)
        assertTrue(config.items.all { it.enabled })
        assertTrue(config.items.none { it.pinned })
    }

    @Test
    fun normalizedAppendsMissingNewSourcesAtTail() {
        val stored = SourcePriorityConfig(
            items = listOf(
                SourcePriorityItem(Source.KUGOU),
                SourcePriorityItem(Source.QQ),
                SourcePriorityItem(Source.LOCAL, enabled = false),
                SourcePriorityItem(Source.KUGOU, enabled = false),
            ),
        )
        val normalized = stored.normalized()
        val expectedTail = Source.online.filter { it != Source.KUGOU && it != Source.QQ }
        assertEquals(listOf(Source.KUGOU, Source.QQ) + expectedTail, normalized.orderedSources)
        assertFalse(Source.LOCAL in normalized.orderedSources)
        assertEquals(Source.online.size, normalized.items.size)
        // 重复项保留第一次出现的配置
        assertTrue(normalized.isEnabled(Source.KUGOU))
    }

    @Test
    fun movePersistsOrderAndClearsPinnedFlag() {
        val store = MemorySourcePriorityStore()
        val controller = SourcePriorityController(store)
        controller.pinToTop(Source.TAIHE)
        assertTrue(controller.current.isPinned(Source.TAIHE))
        assertEquals(Source.TAIHE, controller.current.orderedSources.first())

        controller.move(0, 3)
        val moved = controller.current
        assertFalse(moved.isPinned(Source.TAIHE))
        assertEquals(Source.TAIHE, moved.orderedSources[3])

        val reloaded = SourcePriorityController(store).current
        assertEquals(moved.orderedSources, reloaded.orderedSources)
    }

    @Test
    fun pinToTopKeepsSinglePinnedAndPersists() {
        val store = MemorySourcePriorityStore()
        val controller = SourcePriorityController(store)
        controller.pinToTop(Source.KUWO)
        controller.pinToTop(Source.MIGU)
        val config = controller.current
        assertEquals(Source.MIGU, config.orderedSources.first())
        assertEquals(listOf(Source.MIGU), config.items.filter { it.pinned }.map { it.source })

        val reloaded = SourcePriorityController(store).current
        assertEquals(Source.MIGU, reloaded.orderedSources.first())
        assertTrue(reloaded.isPinned(Source.MIGU))
    }

    @Test
    fun enabledStatePersistsAndFiltersEnabledOrder() {
        val store = MemorySourcePriorityStore()
        val controller = SourcePriorityController(store)
        controller.setEnabled(Source.NETEASE, false)
        controller.setEnabled(Source.BILIBILI, false)
        assertFalse(controller.current.isEnabled(Source.NETEASE))
        assertFalse(Source.NETEASE in controller.enabledOrdered())
        assertFalse(Source.BILIBILI in controller.enabledOrdered())
        assertEquals(5, controller.enabledOrdered().size)

        val reloaded = SourcePriorityController(store).current
        assertFalse(reloaded.isEnabled(Source.NETEASE))
        assertFalse(reloaded.isEnabled(Source.BILIBILI))
    }

    @Test
    fun restoreDefaultResetsOrderEnableAndPin() {
        val store = MemorySourcePriorityStore()
        val controller = SourcePriorityController(store)
        controller.move(0, 4)
        controller.setEnabled(Source.QQ, false)
        controller.pinToTop(Source.KUGOU)

        controller.restoreDefault()
        val config = controller.current
        assertEquals(Source.online, config.orderedSources)
        assertTrue(config.items.all { it.enabled })
        assertTrue(config.items.none { it.pinned })
        assertEquals(Source.online, SourcePriorityController(store).current.orderedSources)
    }
}
