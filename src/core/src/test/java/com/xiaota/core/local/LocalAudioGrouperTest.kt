package com.xiaota.core.local

import com.aurora06.source.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalAudioGrouperTest {

    private fun item(id: Long, title: String, artist: String, album: String, albumId: Long, dir: String, trackNo: Int = 0) =
        LocalAudioTrack(
            id = "content://media/external/audio/media/$id",
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            directory = dir,
            durationMs = 200_000,
            sizeBytes = 4_000_000,
            trackNo = trackNo,
        )

    private val items = listOf(
        item(3, "七里香", "周杰伦", "七里香", 10, "Music/周杰伦", 2),
        item(1, "晴天", "周杰伦", "叶惠美", 11, "Music/周杰伦", 3),
        item(2, "以父之名", "周杰伦", "叶惠美", 11, "Music/周杰伦", 1),
        item(4, "夜曲", "周杰伦", "十一月的萧邦", 12, "Music/周杰伦", 0),
        item(5, "海阔天空", "Beyond", "乐与怒", 13, "Downloads/beyond", 0),
        item(6, "", "", "", -1, "", 0),
    )

    @Test
    fun groupsByAlbumWithTrackOrder() {
        val groups = LocalAudioGrouper.byAlbum(items)
        val ye = groups.first { it.title == "叶惠美" }
        assertEquals(listOf("以父之名", "晴天"), ye.tracks.map { it.title })
        assertTrue(ye.subtitle.contains("周杰伦"))
        assertTrue(ye.subtitle.contains("2 首"))
        // 未知专辑兜底
        assertTrue(groups.any { it.title == "未知专辑" && it.tracks.single().title == "未命名音频" })
        // 最大的专辑排前面
        assertEquals("叶惠美", groups.first().title)
    }

    @Test
    fun groupsByDirectory() {
        val groups = LocalAudioGrouper.byDirectory(items)
        val music = groups.first { it.title == "Music/周杰伦" }
        assertEquals(4, music.tracks.size)
        val downloads = groups.first { it.title == "Downloads/beyond" }
        assertEquals("海阔天空", downloads.tracks.single().title)
        assertTrue(groups.any { it.title == "根目录" })
    }

    @Test
    fun tracksArePlayableLocalSourceWithContentUri() {
        val tracks = LocalAudioGrouper.allTracks(items)
        assertEquals(items.size, tracks.size)
        assertTrue(tracks.all { it.source == Source.LOCAL })
        assertEquals("content://media/external/audio/media/1", tracks[1].id)
        assertEquals(listOf("周杰伦"), tracks[1].artists)
        assertEquals("Music/周杰伦", tracks[1].extra["local.dir"])
        assertTrue(Source.LOCAL !in Source.online)
        assertEquals(7, Source.online.size)
    }
}
