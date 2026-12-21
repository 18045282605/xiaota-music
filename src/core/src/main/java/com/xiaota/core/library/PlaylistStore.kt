package com.xiaota.core.library

import android.content.Context
import com.aurora06.source.Source
import com.aurora06.source.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/** 自建歌单：顺序即播放顺序；改名/删歌/排序后整体落盘。 */
data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<Track> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/** 本地资料库：收藏、最近播放、自建歌单。全部只存 Track 引用，不存临时直链。 */
data class LibraryData(
    val favorites: List<Track> = emptyList(),
    val recent: List<Track> = emptyList(),
    val playlists: List<UserPlaylist> = emptyList(),
)

enum class PlaylistAddResult { ADDED, ALREADY_EXISTS, NOT_FOUND, EMPTY_NAME }

/** 存储抽象：生产走 SharedPreferences，单测走内存 Map（验证「重启」后仍可恢复）。 */
interface LibraryStorage {
    fun read(): String?
    fun write(json: String)
}

/** 轻量持久化：单个 SharedPreferences 键存 JSON，不引 Room / DataStore 等额外依赖。 */
class PrefLibraryStorage(context: Context) : LibraryStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("aurora_library", Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY_LIBRARY, null)

    override fun write(json: String) {
        // commit 同步落盘，避免刚收藏/建歌单后立刻杀进程丢数据
        prefs.edit().putString(KEY_LIBRARY, json).commit()
    }

    companion object {
        const val KEY_LIBRARY = "library.v1"
    }
}

/**
 * 歌单/收藏/最近播放仓库：
 * - 内存快照 + 每次写操作原子编码为 JSON 落盘；
 * - 收藏按 key 去重；最近播放按 key 去重并移到最前，默认保留最近 100 首；
 * - 自建歌单支持新建/重命名/删除/加歌去重/删歌/歌曲上移下移/歌单排序；
 * - 损坏 JSON 自动降级为空数据，不阻塞启动。
 */
class PlaylistStore(
    private val storage: LibraryStorage,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { "pl_${UUID.randomUUID().toString().take(8)}" },
) {
    private var data: LibraryData = decodeLibrary(storage.read())

    val snapshot: LibraryData get() = synchronized(this) { data }

    @Synchronized
    fun reload(): LibraryData {
        data = decodeLibrary(storage.read())
        return data
    }

    /** 收藏/取消收藏；返回 true 表示本次加入收藏，false 表示移出。 */
    @Synchronized
    fun toggleFavorite(track: Track): Boolean {
        val exists = data.favorites.any { it.key == track.key }
        val updated = if (exists) {
            data.favorites.filterNot { it.key == track.key }
        } else {
            data.favorites + track
        }
        save(data.copy(favorites = updated))
        return !exists
    }

    @Synchronized
    fun removeFavorite(trackKey: String): Boolean {
        if (data.favorites.none { it.key == trackKey }) return false
        save(data.copy(favorites = data.favorites.filterNot { it.key == trackKey }))
        return true
    }

    @Synchronized
    fun clearFavorites(): Boolean {
        if (data.favorites.isEmpty()) return false
        save(data.copy(favorites = emptyList()))
        return true
    }

    /** 记录一次成功起播：去重后置顶，超过上限截断。 */
    @Synchronized
    fun recordRecent(track: Track, limit: Int = DEFAULT_RECENT_LIMIT): Boolean {
        val next = (listOf(track) + data.recent.filterNot { it.key == track.key }).take(limit.coerceAtLeast(1))
        if (next == data.recent) return false
        save(data.copy(recent = next))
        return true
    }

    @Synchronized
    fun clearRecent(): Boolean {
        if (data.recent.isEmpty()) return false
        save(data.copy(recent = emptyList()))
        return true
    }

    @Synchronized
    fun createPlaylist(name: String): UserPlaylist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val ts = now()
        var id = newId()
        while (data.playlists.any { it.id == id }) id = newId()
        val playlist = UserPlaylist(id = id, name = trimmed, createdAt = ts, updatedAt = ts)
        save(data.copy(playlists = data.playlists + playlist))
        return playlist
    }

    @Synchronized
    fun renamePlaylist(id: String, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (data.playlists.none { it.id == id }) return false
        val ts = now()
        save(
            data.copy(
                playlists = data.playlists.map {
                    if (it.id == id) it.copy(name = trimmed, updatedAt = ts) else it
                },
            )
        )
        return true
    }

    @Synchronized
    fun deletePlaylist(id: String): Boolean {
        if (data.playlists.none { it.id == id }) return false
        save(data.copy(playlists = data.playlists.filterNot { it.id == id }))
        return true
    }

    @Synchronized
    fun addToPlaylist(playlistId: String, track: Track): PlaylistAddResult {
        val target = data.playlists.firstOrNull { it.id == playlistId } ?: return PlaylistAddResult.NOT_FOUND
        if (target.tracks.any { it.key == track.key }) return PlaylistAddResult.ALREADY_EXISTS
        val ts = now()
        save(
            data.copy(
                playlists = data.playlists.map {
                    if (it.id == playlistId) it.copy(tracks = it.tracks + track, updatedAt = ts) else it
                },
            )
        )
        return PlaylistAddResult.ADDED
    }

    @Synchronized
    fun removeFromPlaylist(playlistId: String, trackKey: String): Boolean {
        val target = data.playlists.firstOrNull { it.id == playlistId } ?: return false
        if (target.tracks.none { it.key == trackKey }) return false
        val ts = now()
        save(
            data.copy(
                playlists = data.playlists.map {
                    if (it.id == playlistId) {
                        it.copy(tracks = it.tracks.filterNot { t -> t.key == trackKey }, updatedAt = ts)
                    } else {
                        it
                    }
                },
            )
        )
        return true
    }

    /** 歌单内歌曲上移（delta=-1）或下移（delta=+1）。 */
    @Synchronized
    fun moveTrackInPlaylist(playlistId: String, trackKey: String, delta: Int): Boolean {
        val target = data.playlists.firstOrNull { it.id == playlistId } ?: return false
        val from = target.tracks.indexOfFirst { it.key == trackKey }
        val to = from + delta
        if (from < 0 || to !in target.tracks.indices) return false
        val moved = target.tracks.toMutableList()
        val item = moved.removeAt(from)
        moved.add(to, item)
        val ts = now()
        save(
            data.copy(
                playlists = data.playlists.map {
                    if (it.id == playlistId) it.copy(tracks = moved, updatedAt = ts) else it
                },
            )
        )
        return true
    }

    /** 自建歌单列表整体上移/下移（不改歌单内曲目顺序）。 */
    @Synchronized
    fun movePlaylist(playlistId: String, delta: Int): Boolean {
        val from = data.playlists.indexOfFirst { it.id == playlistId }
        val to = from + delta
        if (from < 0 || to !in data.playlists.indices) return false
        val moved = data.playlists.toMutableList()
        val item = moved.removeAt(from)
        moved.add(to, item)
        save(data.copy(playlists = moved))
        return true
    }

    @Synchronized
    fun playlist(playlistId: String): UserPlaylist? = data.playlists.firstOrNull { it.id == playlistId }

    private fun save(next: LibraryData) {
        data = next
        storage.write(encodeLibrary(next))
    }

    companion object {
        const val DEFAULT_RECENT_LIMIT = 100
    }
}

internal fun encodeLibrary(data: LibraryData): String = buildJsonObject {
    put("version", JsonPrimitive(1))
    put("favorites", buildJsonArray { data.favorites.forEach { add(trackToJson(it)) } })
    put("recent", buildJsonArray { data.recent.forEach { add(trackToJson(it)) } })
    put(
        "playlists",
        buildJsonArray {
            data.playlists.forEach { playlist ->
                add(
                    buildJsonObject {
                        put("id", JsonPrimitive(playlist.id))
                        put("name", JsonPrimitive(playlist.name))
                        put("createdAt", JsonPrimitive(playlist.createdAt))
                        put("updatedAt", JsonPrimitive(playlist.updatedAt))
                        put("tracks", buildJsonArray { playlist.tracks.forEach { add(trackToJson(it)) } })
                    },
                )
            }
        },
    )
}.toString()

internal fun decodeLibrary(raw: String?): LibraryData {
    if (raw.isNullOrBlank()) return LibraryData()
    val root = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return LibraryData()
    return LibraryData(
        favorites = root.arrayOrEmpty("favorites").mapNotNull { it.trackOrNull() },
        recent = root.arrayOrEmpty("recent").mapNotNull { it.trackOrNull() },
        playlists = root.arrayOrEmpty("playlists").mapNotNull { it.playlistOrNull() },
    )
}

private fun JsonObject.arrayOrEmpty(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.primitive(key: String): JsonPrimitive? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }

private fun JsonObject.text(key: String): String? = primitive(key)?.contentOrNullSafe()

private fun JsonPrimitive.contentOrNullSafe(): String? =
    if (this is JsonNull) null else content

private fun trackToJson(track: Track): JsonObject = buildJsonObject {
    put("source", JsonPrimitive(track.source.name))
    put("id", JsonPrimitive(track.id))
    put("title", JsonPrimitive(track.title))
    put("artists", buildJsonArray { track.artists.forEach { add(JsonPrimitive(it)) } })
    put("album", JsonPrimitive(track.album))
    put("coverUrl", track.coverUrl?.let { JsonPrimitive(it) } ?: JsonNull)
    put("durationMs", JsonPrimitive(track.durationMs))
    put("mediaId", track.mediaId?.let { JsonPrimitive(it) } ?: JsonNull)
    put(
        "extra",
        buildJsonObject {
            track.extra.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
        },
    )
}

private fun JsonObject.trackOrNull(): Track? {
    val source = text("source")?.let { name -> Source.entries.firstOrNull { it.name == name } } ?: return null
    val id = text("id") ?: return null
    val title = text("title") ?: return null
    val artists = (this["artists"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNullSafe() }
        .orEmpty()
    val extra = (this["extra"] as? JsonObject)
        ?.mapNotNull { (k, v) ->
            val value = (v as? JsonPrimitive)?.contentOrNullSafe() ?: return@mapNotNull null
            k to value
        }
        ?.toMap()
        .orEmpty()
    return Track(
        source = source,
        id = id,
        title = title,
        artists = artists,
        album = text("album").orEmpty(),
        coverUrl = text("coverUrl"),
        durationMs = text("durationMs")?.toLongOrNull() ?: 0L,
        mediaId = text("mediaId"),
        extra = extra,
    )
}

private fun JsonObject.playlistOrNull(): UserPlaylist? {
    val id = text("id") ?: return null
    val name = text("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return UserPlaylist(
        id = id,
        name = name,
        tracks = arrayOrEmpty("tracks").mapNotNull { it.trackOrNull() },
        createdAt = text("createdAt")?.toLongOrNull() ?: 0L,
        updatedAt = text("updatedAt")?.toLongOrNull() ?: 0L,
    )
}
