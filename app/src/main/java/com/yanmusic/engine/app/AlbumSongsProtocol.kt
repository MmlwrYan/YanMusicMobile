package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

data class AlbumSongsPage(
    val tracks: List<Track>,
    val hasMore: Boolean,
)

data class AlbumDetailUiState(
    val album: PurchasedAlbum? = null,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val page: Int = 0,
    val error: String? = null,
)

/**
 * 专辑歌曲响应解析：对照桌面 `AlbumDetail.vue` + `mapAlbumSong`。
 * 上游 `/v1/album_audio/lite` 的条目通常把歌曲、音质、专辑信息放在
 * `base` / `audio_info` / `album_info` 中；缺 hash 或标题的条目跳过，不伪造歌曲。
 */
object AlbumSongsProtocol {
    fun parse(root: JSONObject, pageSize: Int = 30): AlbumSongsPage {
        val items = extractItems(root)
        val tracks = buildList {
            for (item in items) {
                parseSong(item)?.let(::add)
            }
        }
        // 桌面 AlbumDetail 以“本页是否达到 pageSize”决定 hasMore；避免猜测总数。
        val hasMore = tracks.size >= pageSize
        return AlbumSongsPage(tracks = tracks, hasMore = hasMore)
    }

    fun extractItems(root: JSONObject): List<JSONObject> {
        val data = root.optJSONObject("data")
        val songs = data?.optJSONObject("songs")
        val info = root.optJSONObject("info")
        val candidates = listOfNotNull(
            data?.optJSONArray("info"),
            data?.optJSONArray("list"),
            data?.optJSONArray("song_list"),
            data?.optJSONArray("songlist"),
            data?.optJSONArray("songs"),
            songs?.optJSONArray("list"),
            songs?.optJSONArray("songs"),
            info?.optJSONArray("list"),
            info?.optJSONArray("songs"),
            info?.optJSONArray("songlist"),
            root.optJSONArray("info"),
            root.optJSONArray("list"),
            root.optJSONArray("song_list"),
            root.optJSONArray("songlist"),
            root.optJSONArray("songs"),
        )
        val array = candidates.firstOrNull() ?: return emptyList()
        val out = ArrayList<JSONObject>(array.length())
        for (i in 0 until array.length()) {
            array.optJSONObject(i)?.let(out::add)
        }
        return out
    }

    private fun parseSong(item: JSONObject): Track? {
        val base = item.optJSONObject("base") ?: JSONObject()
        val audio = item.optJSONObject("audio_info") ?: JSONObject()
        val album = item.optJSONObject("album_info") ?: JSONObject()
        val hash = firstNonBlank(
            audio.optString("hash"),
            item.optString("hash"),
            base.optString("hash"),
        ).lowercase()
        if (hash.isBlank()) return null
        val title = firstNonBlank(
            base.optString("audio_name"),
            item.optString("songname"),
            audio.optString("audio_name"),
        )
        if (title.isBlank()) return null
        val artist = firstNonBlank(
            base.optString("author_name"),
            base.optString("AuthorName"),
            item.optString("author_name"),
            item.optString("singername"),
            audio.optString("author_name"),
        ).ifBlank { "未知歌手" }
        val durationMs = firstPositiveLong(
            audio.optLong("duration", 0L),
            item.optLong("timelength", 0L),
        )
        val coverRaw = firstNonBlank(
            item.optString("pic"),
            item.optString("img"),
            audio.optString("img"),
            album.optString("cover"),
            item.optJSONObject("trans_param")?.optString("union_cover").orEmpty(),
        )
        val albumAudioId = firstNonBlank(
            base.optString("album_audio_id"),
            base.optString("audio_id"),
            item.optString("album_audio_id"),
            item.optString("audio_id"),
            audio.optString("audio_id"),
        )
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist,
            album = firstNonBlank(
                album.optString("album_name"),
                album.optString("albumname"),
                item.optString("album_name"),
            ),
            durationMs = durationMs,
            hash = hash,
            highHash = firstNonBlank(audio.optString("hash_320"), audio.optString("hash_high")).lowercase(),
            losslessHash = firstNonBlank(audio.optString("hash_flac"), audio.optString("hash_high")).lowercase(),
            coverUrl = KugouClient.cleanCoverUrl(coverRaw.replace("{size}", "400")),
            albumId = firstNonBlank(
                base.optString("album_id"),
                base.optString("albumid"),
                item.optString("album_id"),
                item.optString("albumid"),
                album.optString("album_id"),
                album.optString("id"),
            ),
            albumAudioId = albumAudioId,
        )
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun firstPositiveLong(vararg values: Long): Long =
        values.firstOrNull { it > 0L } ?: 0L
}
