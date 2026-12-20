package com.xiaota.core.local

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.aurora06.source.Source
import com.aurora06.source.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地音频条目（MediaStore 扫描结果），纯数据、可 JVM 单测。
 * [id] 存 content:// URI，播放时 [toTrack] 直接交给 Media3，无需文件权限路径。
 */
data class LocalAudioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val directory: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val trackNo: Int,
) {
    val key: String get() = "local:$id"

    fun toTrack(): Track = Track(
        source = Source.LOCAL,
        id = id,
        title = title.ifBlank { "未命名音频" },
        artists = listOf(artist.ifBlank { "未知歌手" }),
        album = album,
        durationMs = durationMs,
        extra = buildMap {
            put("local.dir", directory)
            put("local.size", sizeBytes.toString())
        },
    )
}

/** 本地音频分组：按专辑 / 按目录；组内保持专辑曲序。 */
data class LocalAudioGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
)

object LocalAudioGrouper {
    fun byAlbum(items: List<LocalAudioTrack>): List<LocalAudioGroup> =
        items.groupBy { it.albumId to it.album.ifBlank { "未知专辑" } }
            .map { (key, list) ->
                val sorted = list.sortedWith(compareBy<LocalAudioTrack> { it.trackNo <= 0 }.thenBy { it.trackNo })
                val artist = sorted.map { it.artist }.filter { it.isNotBlank() }.distinct().take(2).joinToString(" / ")
                LocalAudioGroup(
                    key = "album:${key.first}:${key.second}",
                    title = key.second,
                    subtitle = listOfNotNull(artist.takeIf { it.isNotBlank() }, "${sorted.size} 首").joinToString(" · "),
                    tracks = sorted.map { it.toTrack() },
                )
            }
            .sortedWith(compareByDescending<LocalAudioGroup> { it.tracks.size }.thenBy { it.title })

    fun byDirectory(items: List<LocalAudioTrack>): List<LocalAudioGroup> =
        items.groupBy { it.directory.ifBlank { "根目录" } }
            .map { (dir, list) ->
                LocalAudioGroup(
                    key = "dir:$dir",
                    title = dir,
                    subtitle = "${list.size} 首",
                    tracks = list.sortedWith(compareBy<LocalAudioTrack> { it.album }.thenBy { it.trackNo }).map { it.toTrack() },
                )
            }
            .sortedWith(compareByDescending<LocalAudioGroup> { it.tracks.size }.thenBy { it.title })

    /** 全部本地曲目（「播放全部」「加入队列」用）。 */
    fun allTracks(items: List<LocalAudioTrack>): List<Track> = items.map { it.toTrack() }
}

/**
 * MediaStore 本地音频扫描（不引第三方库）：
 * - API 29+ 用 RELATIVE_PATH 归目录；API 26–28 用 DATA 的父目录末两段；
 * - 只查 IS_MUSIC != 0，过滤极短提示音（<5 秒）。
 */
class LocalAudioScanner(private val context: Context) {

    suspend fun scan(): List<LocalAudioTrack> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val projection = if (modern) {
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.RELATIVE_PATH,
                MediaStore.Audio.Media.DISPLAY_NAME,
            )
        } else {
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DATA,
            )
        }
        val out = ArrayList<LocalAudioTrack>()
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 5000"
        val sort = "${MediaStore.Audio.Media.ALBUM} COLLATE NOCASE ASC, ${MediaStore.Audio.Media.TRACK} ASC"
        resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null, sort)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val modernPathCol = if (modern) c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH) else -1
            val nameCol = if (modern) c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME) else -1
            val legacyDataCol = if (!modern) c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA) else -1
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val rawTitle = c.getString(titleCol)?.trim().orEmpty()
                val rawName = when {
                    modern && nameCol >= 0 -> c.getString(nameCol).orEmpty()
                    legacyDataCol >= 0 -> c.getString(legacyDataCol).orEmpty().substringAfterLast('/')
                    else -> ""
                }
                val title = rawTitle.ifBlank { rawName.substringBeforeLast('.').ifBlank { "未命名音频" } }
                val artist = c.getString(artistCol)?.trim().orEmpty().let { if (it.equals("<unknown>", true)) "" else it }
                val album = c.getString(albumCol)?.trim().orEmpty()
                val directory = when {
                    modern && modernPathCol >= 0 -> c.getString(modernPathCol).orEmpty().trimEnd('/')
                    legacyDataCol >= 0 -> run {
                        val path = c.getString(legacyDataCol).orEmpty().substringBeforeLast('/')
                        path.split('/').filter { it.isNotBlank() }.takeLast(2).joinToString("/")
                    }
                    else -> ""
                }
                val duration = c.getLong(durCol)
                if (duration < 5_000L) continue
                out += LocalAudioTrack(
                    id = android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
                    title = title,
                    artist = artist,
                    album = album,
                    albumId = c.getLong(albumIdCol),
                    directory = directory,
                    durationMs = duration,
                    sizeBytes = c.getLong(sizeCol),
                    trackNo = c.getInt(trackCol),
                )
            }
        }
        out
    }
}
