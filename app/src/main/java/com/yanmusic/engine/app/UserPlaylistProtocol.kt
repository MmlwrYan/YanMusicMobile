package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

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
) {
    fun toPublicPlaylist(): PublicPlaylist = PublicPlaylist(
        specialId = listId.ifBlank { gid },
        name = name,
        coverUrl = coverUrl,
        creator = creator,
        songCount = songCount,
        playCount = playCount,
        listId = listId,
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
        )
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

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
