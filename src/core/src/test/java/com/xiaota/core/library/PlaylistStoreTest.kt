package com.xiaota.core.library

import com.aurora06.source.Source
import com.aurora06.source.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistStoreTest {

    private class MemoryStorage(var raw: String? = null) : LibraryStorage {
        var writes = 0
        override fun read(): String? = raw
        override fun write(json: String) {
            raw = json
            writes++
        }
    }

    private fun track(
        id: String,
        source: Source = Source.NETEASE,
        title: String = "歌 $id",
        extra: Map<String, String> = emptyMap(),
    ) = Track(
        source = source,
        id = id,
        title = title,
        artists = listOf("歌手 $id"),
        album = "专辑 $id",
        coverUrl = "https://img.example/$id.jpg",
        durationMs = 180_000L + id.length,
        mediaId = "mid_$id",
        extra = extra,
    )

    @Test
    fun favoritesPersistAcrossRestartWithFullTrackFields() {
        val storage = MemoryStorage()
        var clock = 100L
        val store = PlaylistStore(storage, now = { clock++ }, newId = { "pl_test" })
        val a = track("a", Source.QQ, extra = mapOf("hash" to "abc", "albumId" to "9"))
        val b = track("b", Source.KUGOU)

        assertTrue(store.toggleFavorite(a))
        assertTrue(store.toggleFavorite(b))
        assertFalse(store.toggleFavorite(a)) // 取消收藏

        // 模拟进程重启：新建 PlaylistStore 从同一存储加载
        val restarted = PlaylistStore(storage, now = { clock++ }, newId = { "pl_test2" })
        val favorites = restarted.snapshot.favorites
        assertEquals(listOf("b"), favorites.map { it.id })
        assertEquals(Source.KUGOU, favorites[0].source)
        assertEquals("歌手 b", favorites[0].artists.first())

        // 再收藏 a 后重启，额外 map / mediaId 也必须保留（跨源取流需要）
        assertTrue(restarted.toggleFavorite(a))
        val restarted2 = PlaylistStore(storage, now = { clock++ }, newId = { "pl_test3" })
        val savedA = restarted2.snapshot.favorites.first { it.id == "a" }
        assertEquals(Source.QQ, savedA.source)
        assertEquals("mid_a", savedA.mediaId)
        assertEquals(mapOf("hash" to "abc", "albumId" to "9"), savedA.extra)
        assertTrue(storage.writes >= 3)
    }

    @Test
    fun recentPlayDeduplicatesMovesToFrontCapsAndPersists() {
        val storage = MemoryStorage()
        val store = PlaylistStore(storage, now = { 1L }, newId = { "pl_x" })
        val a = track("a")
        val b = track("b")
        val c = track("c")

        store.recordRecent(a)
        store.recordRecent(b)
        store.recordRecent(a) // 重复播放 a：移到最前，不重复
        assertEquals(listOf("a", "b"), store.snapshot.recent.map { it.id })

        store.recordRecent(c, limit = 2)
        assertEquals(listOf("c", "a"), store.snapshot.recent.map { it.id })
        assertTrue(store.snapshot.recent.all { it.source == Source.NETEASE })

        val restarted = PlaylistStore(storage, now = { 2L }, newId = { "pl_y" })
        assertEquals(listOf("c", "a"), restarted.snapshot.recent.map { it.id })
        assertTrue(restarted.clearRecent())
        assertFalse(restarted.clearRecent())
        val restartedAgain = PlaylistStore(storage, now = { 3L }, newId = { "pl_z" })
        assertTrue(restartedAgain.snapshot.recent.isEmpty())
    }

    @Test
    fun customPlaylistCreateRenameDeleteReorderAndPersist() {
        val storage = MemoryStorage()
        var clock = 10L
        val store = PlaylistStore(storage, now = { clock++ }, newId = { "pl_${clock}" })

        assertNull(store.createPlaylist("   "))
        val created = store.createPlaylist("  通勤  ")
        assertNotNull(created)
        assertEquals("通勤", created.name)
        val id = created.id

        val a = track("a", Source.QQ)
        val b = track("b", Source.NETEASE)
        val c = track("c", Source.KUWO)
        assertEquals(PlaylistAddResult.ADDED, store.addToPlaylist(id, a))
        assertEquals(PlaylistAddResult.ADDED, store.addToPlaylist(id, b))
        assertEquals(PlaylistAddResult.ADDED, store.addToPlaylist(id, c))
        assertEquals(PlaylistAddResult.ALREADY_EXISTS, store.addToPlaylist(id, b))
        assertEquals(PlaylistAddResult.NOT_FOUND, store.addToPlaylist("missing", a))

        // 排序：c 上移一位 -> a, c, b；a 下移一位 -> c, a, b
        assertTrue(store.moveTrackInPlaylist(id, c.key, -1))
        assertEquals(listOf("a", "c", "b"), store.playlist(id)!!.tracks.map { it.id })
        assertTrue(store.moveTrackInPlaylist(id, a.key, +1))
        assertEquals(listOf("c", "a", "b"), store.playlist(id)!!.tracks.map { it.id })
        assertFalse(store.moveTrackInPlaylist(id, c.key, -1))

        // 删歌
        assertTrue(store.removeFromPlaylist(id, a.key))
        assertFalse(store.removeFromPlaylist(id, a.key))
        assertEquals(listOf("c", "b"), store.playlist(id)!!.tracks.map { it.id })

        // 重命名 + 新建第二个歌单并调整歌单顺序
        assertTrue(store.renamePlaylist(id, "夜间"))
        assertFalse(store.renamePlaylist(id, "  "))
        val second = store.createPlaylist("健身")!!
        assertEquals(listOf("夜间", "健身"), store.snapshot.playlists.map { it.name })
        assertTrue(store.movePlaylist(second.id, -1))
        assertEquals(listOf("健身", "夜间"), store.snapshot.playlists.map { it.name })

        // 重启后全部保留（含 Track 来源与歌单顺序）
        val restarted = PlaylistStore(storage, now = { clock++ }, newId = { "pl_restart" })
        val restored = restarted.snapshot.playlists.first { it.id == id }
        assertEquals("夜间", restored.name)
        assertEquals(listOf("c", "b"), restored.tracks.map { it.id })
        assertEquals(Source.KUWO, restored.tracks.first().source)
        assertEquals(listOf("健身", "夜间"), restarted.snapshot.playlists.map { it.name })

        // 删除歌单后重启不再出现
        assertTrue(restarted.deletePlaylist(second.id))
        assertFalse(restarted.deletePlaylist("missing"))
        val restartedAgain = PlaylistStore(storage, now = { clock++ }, newId = { "pl_restart2" })
        assertEquals(listOf("夜间"), restartedAgain.snapshot.playlists.map { it.name })
    }

    @Test
    fun malformedJsonFallsBackToEmptyLibrary() {
        val storage = MemoryStorage("{not-json")
        val store = PlaylistStore(storage)
        assertEquals(LibraryData(), store.snapshot)
        assertEquals(LibraryData(), decodeLibrary(null))
        assertEquals(LibraryData(), decodeLibrary(""))
        assertEquals(LibraryData(), decodeLibrary("[]"))
    }
}
