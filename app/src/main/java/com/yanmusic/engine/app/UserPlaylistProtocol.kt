package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

/** 账号歌单条目（自建或收藏），来自 `/v7/get_all_list`。 */
data class UserPlaylistEntry(
    val listId: String,
    val gid: String,
    val name: String,
    val coverUrl: String = "",
    val creator: String = "",
    val songCount: Int = 0,
    val playCount: Long = 0L,
    val isOwner: Boolean = false,
    val isDefault: Boolean = false,
    val isPrivate: Boolean = false,
    val createTime: Long = 0L,
    val source: Int = 1,
    val type: Int = 0,
) {
    /** 桌面 `canRemovePlaylist`：默认歌单（默认收藏 / 我喜欢）不可删除或取消收藏。 */
    val canRemove: Boolean get() = !(source != 2 && type == 0 && isDefault)

    fun toPublicPlaylist(): PublicPlaylist = PublicPlaylist(
        specialId = listId.ifBlank { gid },
        name = name,
        coverUrl = coverUrl,
        creator = creator,
        songCount = songCount,
        playCount = playCount,
        listId = listId,
        ownedByMe = isOwner,
    )
}

/**
 * 侧栏歌单区与歌单歌曲解析：
 * - 列表：`/v7/get_all_list` 的 `data.info`，跳过 `source == 2`（收藏专辑，归“我最喜爱”），
 *   按 `list_create_userid == 当前用户` 区分自建与收藏；
 * - 歌曲：`/v4/get_list_all_file` 的 `data.info`（或 `data.songs`），字段兼容桌面 `mapPlaylistSong`。
 */
object UserPlaylistProtocol {
    fun parseEntries(root: JSONObject, currentUserId: Long): List<UserPlaylistEntry> {
        val data = root.optJSONObject("data")
        val raw = data?.optJSONArray("info") ?: root.optJSONArray("info")
            ?: data?.optJSONArray("lists") ?: JSONArray()
        val result = ArrayList<UserPlaylistEntry>()
        for (i in 0 until raw.length()) {
            val item = raw.optJSONObject(i) ?: continue
            val source = item.optInt("source", 1)
            if (source == 2) continue
            val listId = firstNonBlank(
                item.optString("listid"),
                item.optString("list_create_listid"),
                item.optString("specialid"),
            )
            val gid = firstNonBlank(
                item.optString("list_create_gid"),
                item.optString("global_collection_id"),
                item.optString("gid"),
                item.optString("specialid"),
            )
            val name = firstNonBlank(item.optString("name"), item.optString("specialname"))
            if ((listId.isBlank() || listId == "0") && (gid.isBlank() || gid == "0")) continue
            if (name.isBlank()) continue
            val ownerId = item.optLong("list_create_userid", 0L)
            val isOwner = currentUserId > 0L && ownerId == currentUserId
            result += UserPlaylistEntry(
                listId = listId,
                gid = gid,
                name = name,
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("pic"),
                        item.optString("imgurl"),
                        item.optString("cover"),
                        item.optString("img"),
                    ).replace("{size}", "400"),
                ),
                creator = firstNonBlank(
                    item.optString("nickname"),
                    item.optString("list_create_username"),
                    item.optString("username"),
                ),
                songCount = item.optInt("song_count", item.optInt("songcount", item.optInt("count", 0))),
                playCount = item.optLong("play_count", item.optLong("playcount", item.optLong("count", 0L))),
                isOwner = isOwner,
                isDefault = item.optInt("is_def", 0) == 1 || item.optInt("is_default", 0) == 1 ||
                    item.optInt("is_def", 0) == 2,
                isPrivate = item.optInt("is_pri", 0) == 1 || item.optInt("is_private", 0) == 1,
                createTime = item.optLong("create_time", item.optLong("addtime", 0L)),
                source = source,
                type = item.optInt("type", 0),
            )
        }
        return result
    }

    fun parseSongs(root: JSONObject): PlaylistSongsPage {
        val data = root.optJSONObject("data") ?: root
        val raw = data.optJSONArray("info")
            ?: data.optJSONArray("songs")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("lists")
            ?: root.optJSONArray("info")
            ?: JSONArray()
        val tracks = ArrayList<Track>()
        for (i in 0 until raw.length()) {
            val item = raw.optJSONObject(i) ?: continue
            parseTrack(item)?.let { tracks += it }
        }
        val total = data.optInt("total", data.optInt("count", tracks.size))
        return PlaylistSongsPage(tracks = tracks, total = if (total > 0) total else tracks.size)
    }

    private fun parseTrack(item: JSONObject): Track? {
        val audio = item.optJSONObject("audio_info") ?: JSONObject()
        val albumInfo = item.optJSONObject("albuminfo") ?: item.optJSONObject("album_info") ?: JSONObject()
        val trans = item.optJSONObject("trans_param") ?: JSONObject()
        val hash = firstNonBlank(
            item.optString("hash"),
            audio.optString("hash_128"),
            audio.optString("hash"),
            item.optString("filehash"),
        ).lowercase()
        if (hash.isBlank()) return null
        val singer = firstNonBlank(
            item.optString("singername"),
            item.optString("author_name"),
            item.optString("singer"),
            audio.optString("singername"),
            audio.optString("author_name"),
            item.optJSONArray("singerinfo")?.optJSONObject(0)?.optString("name").orEmpty(),
        )
        val fileName = firstNonBlank(
            item.optString("filename"),
            item.optString("songname"),
            item.optString("name"),
            item.optString("audio_name"),
            audio.optString("songname"),
            audio.optString("filename"),
        )
        val (fallbackArtist, rawTitle) = KugouClient.splitArtistTitle(fileName, singer)
        val title = stripAudioExtension(rawTitle)
        if (title.isBlank()) return null
        val artist = stripAudioExtension(firstNonBlank(singer, fallbackArtist)).ifBlank { "未知歌手" }
        val durationMs = when {
            item.optLong("timelen", 0L) > 0L -> {
                val raw = item.optLong("timelen", 0L)
                if (raw > 10_000L) raw else raw * 1000L
            }
            else -> {
                val raw = firstLong(item, "duration")
                    ?: firstLong(audio, "duration_128")
                    ?: firstLong(audio, "duration")
                    ?: 0L
                if (raw > 10_000L) raw else raw * 1000L
            }
        }
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist,
            album = firstNonBlank(item.optString("album_name"), albumInfo.optString("name")),
            durationMs = durationMs,
            hash = hash,
            highHash = firstNonBlank(item.optString("320hash"), item.optString("hash_320")).lowercase(),
            losslessHash = firstNonBlank(item.optString("sqhash"), item.optString("hash_flac")).lowercase(),
            coverUrl = KugouClient.cleanCoverUrl(
                firstNonBlank(
                    item.optString("cover"),
                    item.optString("pic"),
                    item.optString("img"),
                    item.optString("album_sizable_cover"),
                    audio.optString("img"),
                    trans.optString("union_cover"),
                    albumInfo.optString("cover"),
                    albumInfo.optString("sizable_cover"),
                ).replace("{size}", "400"),
            ),
            freeHint = item.has("privilege") && item.optInt("privilege", 10) == 0,
            albumId = firstNonBlank(item.optString("album_id"), albumInfo.optString("id")),
            albumAudioId = firstNonBlank(
                item.optString("mixsongid"),
                item.optString("album_audio_id"),
                item.optString("audio_id"),
            ),
            playlistFileId = firstNonBlank(item.optString("fileid"), item.optString("file_id")),
        )
    }

    /** `/cloudlist.service/v5/add_list` 新建歌单请求体（桌面 `playlist_add.js` 的 type=0 自建分支）。 */
    fun buildAddListBody(userId: Long, token: String, name: String, isPrivate: Boolean): JSONObject =
        JSONObject().apply {
            put("userid", userId)
            put("token", token)
            put("total_ver", 0)
            put("name", name)
            put("type", 0)
            put("source", 1)
            put("is_pri", if (isPrivate) 1 else 0)
            put("list_create_userid", userId)
            put("list_create_listid", 0)
            put("list_create_gid", "")
            put("from_shupinmv", 0)
        }

    /** 从 `add_list` 响应读取新建歌单的 listid；缺失返回 null。 */
    fun parseCreatedListId(root: JSONObject): String? {
        val data = root.optJSONObject("data") ?: return null
        val info = data.optJSONObject("info") ?: data
        return firstNonBlank(info.optString("listid"), info.optString("list_create_listid"))
            .takeIf { it.isNotBlank() && it != "0" }
    }

    /** 歌单内条目名称：桌面 `buildPlaylistTrackPayload` 的 `song.name`，即“歌手 - 歌名”。 */
    fun trackDisplayName(track: Track): String {
        val artist = track.artist.trim()
        val title = track.title.trim()
        return if (artist.isBlank() || artist == "未知歌手") title else "$artist - $title"
    }

    /** `/cloudlist.service/v6/add_song` 请求体，逐曲对应桌面 `buildPlaylistTrackPayload`。 */
    fun buildAddSongsBody(userId: Long, token: String, listId: Long, tracks: List<Track>): JSONObject =
        JSONObject().apply {
            put("userid", userId)
            put("token", token)
            put("listid", listId)
            put("list_ver", 0)
            put("type", 0)
            put("slow_upload", 1)
            put("scene", "false;null")
            put(
                "data",
                JSONArray().apply {
                    tracks.forEach { track ->
                        put(
                            JSONObject().apply {
                                put("number", 1)
                                put("name", trackDisplayName(track))
                                put("hash", track.hash)
                                put("size", 0)
                                put("sort", 0)
                                put("timelen", 0)
                                put("bitrate", 0)
                                put("album_id", track.albumId.trim().toLongOrNull() ?: 0L)
                                put("mixsongid", track.albumAudioId.trim().toLongOrNull() ?: 0L)
                            },
                        )
                    }
                },
            )
        }

    /** `/v4/delete_songs` 请求体；`fileid` 取歌单条目里的 `fileid`（不是 mixsongid）。 */
    fun buildDeleteSongsBody(userId: Long, token: String, listId: String, fileIds: List<Long>): JSONObject =
        JSONObject().apply {
            put("listid", listId)
            put("userid", userId)
            put(
                "data",
                JSONArray().apply {
                    fileIds.forEach { fileId -> put(JSONObject().put("fileid", fileId)) }
                },
            )
            put("type", 0)
            put("token", token)
            put("list_ver", 0)
        }

    /** `/v2/delete_list` 加密前的明文（桌面 `playlist_del.js`：listid / total_ver / type=1）。 */
    fun buildDeleteListPayload(listId: Long): JSONObject = JSONObject().apply {
        put("listid", listId)
        put("total_ver", 0)
        put("type", 1)
    }

    private fun stripAudioExtension(raw: String): String {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        val extensions = listOf(".mp3", ".flac", ".m4a", ".wav", ".ape", ".ogg", ".aac", ".wma", ".mkv")
        val ext = extensions.firstOrNull { lower.endsWith(it) } ?: return trimmed
        return trimmed.dropLast(ext.length).trim()
    }

    private fun firstLong(item: JSONObject, key: String): Long? {
        if (!item.has(key) || item.isNull(key)) return null
        return item.optLong(key, 0L)
    }

    /**
     * 自建歌单排序（桌面 `createdPlaylists`）：默认歌单/我喜欢置顶并保持原顺序，
     * 普通自建歌单按 [order] 排序；默认顺序直接原样返回。
     */
    fun sortCreated(entries: List<UserPlaylistEntry>, order: PlaylistSortOrder): List<UserPlaylistEntry> {
        if (order == PlaylistSortOrder.DEFAULT) return entries
        val pinned = entries.filter { it.isDefault }
        val normal = sortEntries(entries.filter { !it.isDefault }, order)
        return pinned + normal
    }

    /** 收藏歌单排序（桌面 `favoritedPlaylists`）：按 [order] 排序，不含默认歌单。 */
    fun sortFavorited(entries: List<UserPlaylistEntry>, order: PlaylistSortOrder): List<UserPlaylistEntry> {
        if (order == PlaylistSortOrder.DEFAULT) return entries
        return sortEntries(entries.filter { !it.isDefault }, order)
    }

    fun sortEntries(entries: List<UserPlaylistEntry>, order: PlaylistSortOrder): List<UserPlaylistEntry> =
        when (order) {
            PlaylistSortOrder.DEFAULT -> entries
            PlaylistSortOrder.TIME_ASC -> entries.sortedBy { it.createTime }
            PlaylistSortOrder.TIME_DESC -> entries.sortedByDescending { it.createTime }
            PlaylistSortOrder.NAME_ASC -> entries.sortedWith { a, b -> compareNames(a.name, b.name) }
            PlaylistSortOrder.NAME_DESC -> entries.sortedWith { a, b -> compareNames(b.name, a.name) }
        }

    private fun compareNames(a: String, b: String): Int {
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply {
            strength = Collator.PRIMARY
        }
        return collator.compare(a, b)
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}

/** 桌面 `PlaylistSortOrder`：侧栏歌单排序方式（`settingStore.playlistSortOrder`）。 */
enum class PlaylistSortOrder(val key: String, val label: String) {
    DEFAULT("default", "默认顺序"),
    TIME_ASC("time-asc", "时间正序"),
    TIME_DESC("time-desc", "时间倒序"),
    NAME_ASC("name-asc", "字母正序"),
    NAME_DESC("name-desc", "字母倒序");

    companion object {
        fun fromKey(key: String?): PlaylistSortOrder =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
