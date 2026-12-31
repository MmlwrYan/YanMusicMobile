package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

data class ArtistProfile(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val intro: String = "",
    val songCount: Int = 0,
    val albumCount: Int = 0,
    val mvCount: Int = 0,
    val fansCount: Int = 0,
    val isFollowed: Boolean = false,
)

/**
 * 歌手详情/歌曲解析：对照桌面 `mapArtistDetailMeta` 与 `mapArtistSong`（`getArtistSongs`）。
 * 详情先按 extractFirstObject 的方式寻找 data/info/list 中的对象；歌曲按扁平行映射，
 * 缺 hash 的条目跳过（无法播放，不伪造曲目）。
 */
object ArtistProtocol {
    fun parseDetail(root: JSONObject): ArtistProfile? {
        val base = root.optJSONObject("data") ?: root.optJSONObject("info") ?: root
        var item: JSONObject = base
        for (key in listOf("list", "info", "data", "song_list", "songs")) {
            val first = base.optJSONArray(key)?.optJSONObject(0)
            if (first != null) {
                item = first
                break
            }
        }
        val id = firstNonBlank(
            item.optString("AuthorId"),
            item.optString("author_id"),
            item.optString("singerid"),
            item.optString("singer_id"),
            item.optString("id"),
        )
        val name = firstNonBlank(
            item.optString("AuthorName"),
            item.optString("author_name"),
            item.optString("singername"),
            item.optString("name"),
        )
        if (id.isBlank() || id == "0" || name.isBlank()) return null
        val intro = parseIntro(item)
        val followedRaw = firstNonBlank(
            item.optString("is_followed"),
            item.optString("is_follow"),
            item.optString("followed"),
            item.optString("follow"),
            "0",
        ).lowercase()
        return ArtistProfile(
            id = id,
            name = name,
            coverUrl = KugouClient.cleanCoverUrl(
                firstNonBlank(
                    item.optString("sizable_avatar"),
                    item.optString("Avatar"),
                    item.optString("imgurl"),
                    item.optString("pic"),
                    item.optString("avatar"),
                    item.optString("image"),
                ).replace("{size}", "400"),
            ),
            intro = intro,
            songCount = item.optInt("AudioCount", item.optInt("song_count", item.optInt("songcount", 0))),
            albumCount = item.optInt("AlbumCount", item.optInt("album_count", item.optInt("albumcount", 0))),
            mvCount = item.optInt("VideoCount", item.optInt("mv_count", item.optInt("mvcount", 0))),
            fansCount = item.optInt("FansNum", item.optInt("fansnums", item.optInt("fanscount", 0))),
            isFollowed = followedRaw == "1" || followedRaw == "true",
        )
    }

    private fun parseIntro(item: JSONObject): String {
        val longIntro = item.optJSONArray("long_intro")
        if (longIntro != null) {
            val parts = ArrayList<String>()
            for (i in 0 until longIntro.length()) {
                val entry = longIntro.optJSONObject(i)
                val content = entry?.optString("content").orEmpty().trim()
                if (content.isNotBlank()) parts += content
            }
            if (parts.isNotEmpty()) return parts.joinToString("\n\n")
        }
        return firstNonBlank(
            item.optString("long_intro"),
            item.optString("intro"),
            item.optString("profile"),
        )
    }

    fun parseSongs(root: JSONObject, pageSize: Int = 30): ExploreTracksPage {
        val items = // extractList covers data.info/list/song_list/info etc.
            try {
                ExploreProtocol.extractList(root)
            } catch (_: Throwable) {
                emptyList()
            }
        val tracks = items.mapNotNull(::parseSong)
        return ExploreTracksPage(tracks = tracks, hasMore = tracks.size >= pageSize)
    }

    fun parseSong(item: JSONObject): Track? {
        val audio = item.optJSONObject("audio_info")
        val trans = item.optJSONObject("trans_param")
        val album = item.optJSONObject("album_info")
        val hash = firstNonBlank(
            item.optString("hash"),
            audio?.optString("hash").orEmpty(),
            audio?.optString("hash_128").orEmpty(),
        ).lowercase()
        if (hash.isBlank()) return null
        val title = firstNonBlank(
            item.optString("audio_name"),
            item.optString("songname"),
            item.optString("name"),
            audio?.optString("audio_name").orEmpty(),
        )
        if (title.isBlank()) return null
        val artist = firstNonBlank(
            item.optString("author_name"),
            item.optString("singername"),
            audio?.optString("author_name").orEmpty(),
            audio?.optString("singername").orEmpty(),
        ).ifBlank { "未知歌手" }
        val durationMs = firstPositiveLong(
            item.optLong("timelength", 0L),
            audio?.optLong("duration", 0L) ?: 0L,
            audio?.optLong("duration_128", 0L) ?: 0L,
        )
        val albumAudioId = firstNonBlank(
            item.optString("mixsongid"),
            item.optString("album_audio_id"),
            audio?.optString("audio_id").orEmpty(),
            item.optString("audio_id"),
        )
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist,
            album = firstNonBlank(
                item.optString("album_name"),
                audio?.optString("album_name").orEmpty(),
                album?.optString("album_name").orEmpty(),
            ),
            durationMs = durationMs,
            hash = hash,
            highHash = firstNonBlank(
                item.optString("hash_320"),
                audio?.optString("hash_320").orEmpty(),
                audio?.optString("hash_high").orEmpty(),
            ).lowercase(),
            losslessHash = firstNonBlank(
                item.optString("hash_flac"),
                audio?.optString("hash_flac").orEmpty(),
                audio?.optString("hash_high").orEmpty(),
            ).lowercase(),
            coverUrl = KugouClient.cleanCoverUrl(
                firstNonBlank(
                    trans?.optString("union_cover").orEmpty(),
                    item.optString("cover"),
                    item.optString("img"),
                    album?.optString("sizable_cover").orEmpty(),
                    album?.optString("cover").orEmpty(),
                ).replace("{size}", "400"),
            ),
            albumId = firstNonBlank(
                item.optString("album_id"),
                item.optString("albumid"),
                album?.optString("album_id").orEmpty(),
            ),
            albumAudioId = albumAudioId,
        )
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun firstPositiveLong(vararg values: Long): Long =
        values.firstOrNull { it > 0L } ?: 0L
}
