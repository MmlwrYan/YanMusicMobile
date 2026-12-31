package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

/** 已购专辑的最小展示模型；不包含播放地址，打开专辑时再按 album_id 取真实歌曲。 */
data class PurchasedAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val coverUrl: String,
)

data class PurchasedSongsPage(
    val songs: List<Track>,
    val total: Int,
)

data class PurchasedAlbumsPage(
    val albums: List<PurchasedAlbum>,
    val total: Int,
)

/** 一个分页列表的 UI 状态；错误保留已有条目，重试时再拉真实数据。 */
data class PurchasedListUiState<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

data class PurchasedUiState(
    val songs: PurchasedListUiState<Track> = PurchasedListUiState(),
    val albums: PurchasedListUiState<PurchasedAlbum> = PurchasedListUiState(),
)

/**
 * 已购音乐响应解析，对照桌面 `Purchased.vue` 的 `parsePurchasedSongList` /
 * `parsePurchasedAlbumList`：两者都优先读 `data`，列表键为 `goods`，总数为 `total`。
 * 字段缺失时跳过该条目，不伪造歌曲或封面。
 */
object PurchasedProtocol {
    fun parseSongs(root: JSONObject): PurchasedSongsPage {
        val data = purchasedData(root)
        val total = data.optInt("total", data.optInt("count", 0)).coerceAtLeast(0)
        val goods = data.optJSONArray("goods") ?: data.optJSONArray("list") ?: JSONArray()
        val songs = buildList {
            for (i in 0 until goods.length()) {
                val item = goods.optJSONObject(i) ?: continue
                parseSong(item)?.let(::add)
            }
        }
        return PurchasedSongsPage(songs = songs, total = total)
    }

    fun parseAlbums(root: JSONObject): PurchasedAlbumsPage {
        val data = purchasedData(root)
        val total = data.optInt("total", data.optInt("count", 0)).coerceAtLeast(0)
        val goods = data.optJSONArray("goods") ?: data.optJSONArray("list") ?: JSONArray()
        val albums = buildList {
            for (i in 0 until goods.length()) {
                val item = goods.optJSONObject(i) ?: continue
                parseAlbum(item)?.let(::add)
            }
        }
        return PurchasedAlbumsPage(albums = albums, total = total)
    }

    private fun purchasedData(root: JSONObject): JSONObject =
        root.optJSONObject("data") ?: root

    private fun parseSong(item: JSONObject): Track? {
        val audio = item.optJSONObject("audio_info") ?: JSONObject()
        val hash = firstNonBlank(
            audio.optString("hash_high"),
            audio.optString("hash_flac"),
            audio.optString("hash_320"),
            audio.optString("hash_128"),
            item.optString("hash"),
        ).lowercase()
        val title = item.optString("songname").trim()
        if (title.isBlank() || hash.isBlank()) return null
        val albumAudioId = firstNonBlank(
            item.optString("album_audio_id"),
            item.optString("good_scid"),
            item.optString("audio_id"),
        )
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = item.optString("author_name").trim().ifBlank { "未知歌手" },
            album = audio.optString("album_name").trim(),
            durationMs = audio.optLong("duration", 0L).coerceAtLeast(0L),
            hash = hash,
            highHash = firstNonBlank(audio.optString("hash_320"), audio.optString("hash_high")).lowercase(),
            losslessHash = firstNonBlank(audio.optString("hash_flac"), audio.optString("hash_high")).lowercase(),
            coverUrl = KugouClient.cleanCoverUrl(item.optString("album_cover").replace("{size}", "400")),
            albumId = firstNonBlank(audio.optString("album_id"), item.optString("album_id")),
            albumAudioId = albumAudioId,
        )
    }

    private fun parseAlbum(item: JSONObject): PurchasedAlbum? {
        val id = firstNonBlank(item.optString("album_id"), item.optString("good_scid"))
        val name = item.optString("album_name").trim()
        if (id.isBlank() || name.isBlank()) return null
        return PurchasedAlbum(
            id = id,
            name = name,
            artist = item.optString("singer_name").trim().ifBlank { "未知歌手" },
            coverUrl = KugouClient.cleanCoverUrl(item.optString("cover").replace("{size}", "400")),
        )
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}
