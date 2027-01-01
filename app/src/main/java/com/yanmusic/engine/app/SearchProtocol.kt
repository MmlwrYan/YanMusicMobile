package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

/** 分类搜索结果：专辑（`/v1/search/album`）。 */
data class SearchAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val coverUrl: String = "",
    val publishDate: String = "",
    val songCount: Int = 0,
)

/** 分类搜索结果：歌手（`/v1/search/author`）。 */
data class SearchArtist(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val songCount: Int = 0,
    val albumCount: Int = 0,
)

/** 分类搜索结果：歌词（`/v1/search/lyric`），曲目信息用于直接播放，[snippet] 为命中的歌词片段。 */
data class LyricSearchItem(
    val track: Track,
    val snippet: String = "",
)

/** 分类搜索结果：MV（`/v1/search/mv`）。 */
data class SearchMv(
    val id: String,
    val hash: String,
    val name: String,
    val artist: String,
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    val publishDate: String = "",
)

/** 一页分类搜索结果与上游给出的总数。 */
data class SearchPage<out T>(
    val items: List<T>,
    val total: Int,
)

/**
 * 酷狗分类搜索（`complexsearch.kugou.com`，桌面端 `server/module/search.js` 对应接口）与 MV 取链响应解析。
 *
 * 只映射真实字段；缺关键身份（hash / id / 名称）的条目跳过，不伪造结果。
 */
object SearchProtocol {
    fun parsePlaylists(root: JSONObject): SearchPage<PublicPlaylist> {
        val lists = lists(root)
        val items = buildList {
            for (i in 0 until lists.length()) {
                val item = lists.optJSONObject(i) ?: continue
                val id = firstNonBlank(item.optString("gid"), item.optString("global_collection_id"), item.optString("specialid"))
                val name = firstNonBlank(item.optString("specialname"), item.optString("name"))
                if (id.isBlank() || id == "0" || name.isBlank()) continue
                add(
                    PublicPlaylist(
                        specialId = id,
                        name = name,
                        coverUrl = KugouClient.cleanCoverUrl(
                            firstNonBlank(item.optString("img"), item.optString("pic"), item.optString("cover")),
                        ),
                        creator = firstNonBlank(
                            item.optString("nickname"),
                            item.optString("username"),
                            item.optString("author"),
                        ).ifBlank { "酷狗精选" },
                        intro = item.optString("intro"),
                        songCount = item.optInt("song_count", item.optInt("songcount", 0)),
                        playCount = item.optLong("play_count", item.optLong("playcount", 0L)),
                    ),
                )
            }
        }
        return SearchPage(items = items, total = total(root, items.size))
    }

    fun parseAlbums(root: JSONObject): SearchPage<SearchAlbum> {
        val lists = lists(root)
        val items = buildList {
            for (i in 0 until lists.length()) {
                val item = lists.optJSONObject(i) ?: continue
                val id = firstNonBlank(item.optString("albumid"), item.optString("album_id"))
                val name = firstNonBlank(
                    item.optString("albumname"),
                    item.optString("name"),
                    item.optString("title"),
                )
                if (id.isBlank() || id == "0" || name.isBlank()) continue
                val artist = firstNonBlank(
                    item.optString("singer"),
                    joinNames(item.optJSONArray("singers"), "name"),
                ).ifBlank { "未知歌手" }
                add(
                    SearchAlbum(
                        id = id,
                        name = name,
                        artist = artist,
                        coverUrl = KugouClient.cleanCoverUrl(
                            firstNonBlank(item.optString("img"), item.optString("imgurl"), item.optString("pic")),
                        ),
                        publishDate = item.optString("publish_time").trim().take(10),
                        songCount = item.optInt("songcount", item.optInt("song_count", 0)),
                    ),
                )
            }
        }
        return SearchPage(items = items, total = total(root, items.size))
    }

    fun parseArtists(root: JSONObject): SearchPage<SearchArtist> {
        val lists = lists(root)
        val items = buildList {
            for (i in 0 until lists.length()) {
                val item = lists.optJSONObject(i) ?: continue
                val id = firstNonBlank(
                    item.optString("AuthorId"),
                    item.optString("singerid"),
                    item.optString("author_id"),
                    item.optString("id"),
                )
                val name = firstNonBlank(
                    item.optString("AuthorName"),
                    item.optString("singername"),
                    item.optString("author_name"),
                    item.optString("name"),
                )
                if (id.isBlank() || id == "0" || name.isBlank()) continue
                add(
                    SearchArtist(
                        id = id,
                        name = name,
                        coverUrl = KugouClient.cleanCoverUrl(
                            firstNonBlank(item.optString("Avatar"), item.optString("avatar")),
                        ),
                        songCount = item.optInt("AudioCount", item.optInt("song_count", item.optInt("songcount", 0))),
                        albumCount = item.optInt("AlbumCount", item.optInt("album_count", item.optInt("albumcount", 0))),
                    ),
                )
            }
        }
        return SearchPage(items = items, total = total(root, items.size))
    }

    fun parseLyrics(root: JSONObject): SearchPage<LyricSearchItem> {
        val lists = lists(root)
        val items = buildList {
            for (i in 0 until lists.length()) {
                val item = lists.optJSONObject(i) ?: continue
                val hash = firstNonBlank(item.optString("FileHash"), item.optString("hash")).lowercase()
                if (hash.isBlank()) continue
                val singer = firstNonBlank(item.optString("SingerName"), item.optString("singername"))
                val fileName = firstNonBlank(item.optString("FileName"), item.optString("filename"))
                val (fallbackArtist, fallbackTitle) = KugouClient.splitArtistTitle(fileName, singer)
                val title = firstNonBlank(item.optString("SongName"), item.optString("songname"), fallbackTitle)
                if (title.isBlank()) continue
                val artist = firstNonBlank(singer, fallbackArtist).ifBlank { "未知歌手" }
                val track = Track(
                    id = "kugou:$hash",
                    title = title,
                    artist = artist,
                    durationMs = secondsToMs(item.optLong("TimeLength", item.optLong("Duration", 0L))),
                    hash = hash,
                    highHash = firstNonBlank(item.optString("320Hash"), item.optString("HQHash")).lowercase(),
                    losslessHash = firstNonBlank(item.optString("SQHash"), item.optString("FLACHash")).lowercase(),
                    coverUrl = KugouClient.cleanCoverUrl(
                        firstNonBlank(item.optString("Image"), item.optString("img"), item.optString("ImgUrl")),
                    ),
                    albumId = item.optString("AlbumID").trim().takeIf { it != "0" }.orEmpty(),
                    albumAudioId = firstNonBlank(
                        item.optString("Scid").takeIf { it != "0" }.orEmpty(),
                        item.optString("Audioid").takeIf { it != "0" }.orEmpty(),
                        item.optString("MixSongID"),
                    ),
                )
                add(
                    LyricSearchItem(
                        track = track,
                        snippet = firstNonBlank(item.optString("Lyric"), item.optString("FullLyric")),
                    ),
                )
            }
        }
        return SearchPage(items = items, total = total(root, items.size))
    }

    fun parseMvs(root: JSONObject): SearchPage<SearchMv> {
        val lists = lists(root)
        val items = buildList {
            for (i in 0 until lists.length()) {
                val item = lists.optJSONObject(i) ?: continue
                val hash = firstNonBlank(item.optString("MvHash"), item.optString("mvhash")).lowercase()
                if (hash.isBlank()) continue
                val fileName = firstNonBlank(item.optString("FileName"), item.optString("filename"))
                val singer = firstNonBlank(item.optString("SingerName"), item.optString("singername"))
                val (fallbackArtist, fallbackTitle) = KugouClient.splitArtistTitle(fileName, singer)
                val name = firstNonBlank(item.optString("MvName"), item.optString("mvname"), fallbackTitle)
                if (name.isBlank()) continue
                val pic = firstNonBlank(item.optString("Pic"), item.optString("pic"))
                val durationRaw = item.optLong("Duration", 0L)
                add(
                    SearchMv(
                        id = firstNonBlank(item.optString("MvID"), item.optString("video_id"), hash),
                        hash = hash,
                        name = name,
                        artist = firstNonBlank(singer, fallbackArtist).ifBlank { "未知歌手" },
                        coverUrl = if (pic.isBlank()) {
                            ""
                        } else {
                            KugouClient.cleanCoverUrl("https://imge.kugou.com/mvhdpic/400/$pic")
                        },
                        durationMs = if (durationRaw > 10_000L) durationRaw else durationRaw * 1000L,
                        publishDate = item.optString("PublishDate").trim().take(10),
                    ),
                )
            }
        }
        return SearchPage(items = items, total = total(root, items.size))
    }

    /** MV 取链：`data[hash].downurl` 优先，其次 `backupdownurl` 第一条；没有可用地址返回 null。 */
    fun parseMvUrl(root: JSONObject, hash: String): String? {
        if (root.optInt("status", 0) != 1) return null
        val data = root.optJSONObject("data") ?: return null
        val key = data.keys().asSequence().firstOrNull { it.equals(hash, ignoreCase = true) } ?: return null
        val item = data.optJSONObject(key) ?: return null
        val down = item.optString("downurl").trim()
        if (down.isNotBlank()) return down
        val backups = item.optJSONArray("backupdownurl") ?: return null
        for (i in 0 until backups.length()) {
            val url = backups.optString(i).trim()
            if (url.isNotBlank()) return url
        }
        return null
    }

    private fun lists(root: JSONObject): JSONArray =
        root.optJSONObject("data")?.optJSONArray("lists") ?: JSONArray()

    private fun total(root: JSONObject, fallback: Int): Int {
        val data = root.optJSONObject("data") ?: return fallback
        val total = data.optInt("total", -1)
        return if (total >= 0) total else fallback
    }

    private fun joinNames(array: JSONArray?, field: String): String {
        if (array == null) return ""
        return buildList {
            for (i in 0 until array.length()) {
                val name = array.optJSONObject(i)?.optString(field).orEmpty().trim()
                if (name.isNotBlank()) add(name)
            }
        }.joinToString("、")
    }

    private fun secondsToMs(raw: Long): Long = if (raw > 10_000L) raw else raw * 1000L

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
