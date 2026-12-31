package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

data class ExploreRank(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val updateFrequency: String = "",
)

data class ExploreAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val coverUrl: String = "",
    val publishTime: String = "",
)

data class ExploreArtist(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val songCount: Int = 0,
    val albumCount: Int = 0,
    val fansCount: Int = 0,
)

data class ExploreArtistGroup(
    val title: String,
    val artists: List<ExploreArtist>,
)

data class ExploreArtistsPage(
    val groups: List<ExploreArtistGroup>,
    val all: List<ExploreArtist>,
)

data class ExplorePlaylistTag(
    val id: String,
    val name: String,
    val group: String,
)

data class ExploreTracksPage(
    val tracks: List<Track>,
    val hasMore: Boolean,
)

/** 一个探索数据列表的加载状态；分页错误保留已有条目。 */
data class ExploreListState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
)

/**
 * “探索发现”与“新歌速递”响应解析，字段优先级对照桌面 `extractList`、`mapTopSong`、
 * `mapRankMeta`、`mapRankSong`、`mapAlbumMeta`、`mapArtistMeta` 与 `sheet_tags` 使用方式。
 * 缺关键标识（hash/ID/名称）的条目跳过，不用占位数据填充。
 */
object ExploreProtocol {
    fun extractList(root: JSONObject): List<JSONObject> {
        val data = root.optJSONObject("data")
        val info = root.optJSONObject("info")
        val songs = data?.optJSONObject("songs")
        val candidates = listOfNotNull(
            data?.optJSONArray("special_list"),
            data?.optJSONArray("list"),
            data?.optJSONArray("info"),
            data?.optJSONArray("song_list"),
            data?.optJSONArray("songlist"),
            data?.optJSONArray("songs"),
            songs?.optJSONArray("list"),
            songs?.optJSONArray("songs"),
            info?.optJSONArray("list"),
            info?.optJSONArray("songs"),
            info?.optJSONArray("songlist"),
            root.optJSONArray("special_list"),
            root.optJSONArray("list"),
            root.optJSONArray("info"),
            root.optJSONArray("song_list"),
            root.optJSONArray("songlist"),
            root.optJSONArray("songs"),
            root.optJSONArray("data"),
        )
        val array = candidates.firstOrNull() ?: return emptyList()
        return objects(array)
    }

    fun parseTracks(root: JSONObject): List<Track> =
        extractList(root).mapNotNull(::parseTrack)

    /** 兼容 mapTopSong 与 mapRankSong 的常用字段；用于新歌速递/榜单歌曲。 */
    fun parseTrack(item: JSONObject): Track? {
        val base = item.optJSONObject("base")
        val audio = item.optJSONObject("audio_info")
        val album = item.optJSONObject("album_info") ?: item.optJSONObject("albuminfo")
        val trans = item.optJSONObject("trans_param")
        val hash = firstNonBlank(
            item.optString("hash"),
            audio?.optString("hash").orEmpty(),
            audio?.optString("hash_128").orEmpty(),
        ).lowercase()
        if (hash.isBlank()) return null
        val title = firstNonBlank(
            item.optString("songname"),
            item.optString("name"),
            base?.optString("audio_name").orEmpty(),
            audio?.optString("songname").orEmpty(),
            audio?.optString("filename").orEmpty(),
            audio?.optString("name").orEmpty(),
        )
        if (title.isBlank()) return null
        val authorNames = buildList {
            val authors = item.optJSONArray("authors") ?: audio?.optJSONArray("authors")
            if (authors != null) {
                for (i in 0 until authors.length()) {
                    authors.optJSONObject(i)?.optString("author_name")?.takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.joinToString("、")
        val artist = firstNonBlank(
            item.optString("author_name"),
            item.optString("singername"),
            item.optString("singer"),
            authorNames,
            base?.optString("author_name").orEmpty(),
            base?.optString("AuthorName").orEmpty(),
            audio?.optString("author_name").orEmpty(),
            audio?.optString("singername").orEmpty(),
            audio?.optString("AuthorName").orEmpty(),
        ).ifBlank { "未知歌手" }
        val timeLength = item.optLong("time_length", 0L)
        val durationMs = when {
            timeLength > 0L -> timeLength * 1000L
            else -> firstPositiveLong(
                item.optLong("duration", 0L),
                audio?.optLong("duration", 0L) ?: 0L,
                audio?.optLong("duration_128", 0L) ?: 0L,
            )
        }
        val coverRaw = firstNonBlank(
            item.optString("album_sizable_cover"),
            item.optString("sizable_cover"),
            item.optString("cover"),
            trans?.optString("union_cover").orEmpty(),
            album?.optString("sizable_cover").orEmpty(),
            album?.optString("cover").orEmpty(),
            audio?.optString("img").orEmpty(),
            item.optString("img"),
            item.optString("pic"),
            firstRelateGoodCover(item),
        )
        val albumAudioId = firstNonBlank(
            item.optString("album_audio_id"),
            base?.optString("album_audio_id").orEmpty(),
            base?.optString("audio_id").orEmpty(),
            item.optString("audio_id"),
            item.optString("mixsongid"),
            audio?.optString("audio_id").orEmpty(),
            base?.optString("mixsongid").orEmpty(),
        )
        val highHash = firstNonBlank(
            item.optString("hash_320"),
            audio?.optString("hash_320").orEmpty(),
            item.optString("320hash"),
            audio?.optString("hash_high").orEmpty(),
        ).lowercase()
        val losslessHash = firstNonBlank(
            item.optString("hash_flac"),
            audio?.optString("hash_flac").orEmpty(),
            item.optString("sqhash"),
            audio?.optString("hash_high").orEmpty(),
        ).lowercase()
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist,
            album = firstNonBlank(
                album?.optString("album_name").orEmpty(),
                album?.optString("albumname").orEmpty(),
                album?.optString("name").orEmpty(),
                base?.optString("album_name").orEmpty(),
                base?.optString("albumname").orEmpty(),
                audio?.optString("album_name").orEmpty(),
                audio?.optString("albumname").orEmpty(),
                item.optString("album_name"),
            ),
            durationMs = durationMs,
            hash = hash,
            highHash = highHash,
            losslessHash = losslessHash,
            coverUrl = KugouClient.cleanCoverUrl(coverRaw.replace("{size}", "400")),
            freeHint = item.optInt("pay_type", -1) == 0 || item.optInt("privilege", -1) == 0,
            albumId = firstNonBlank(
                item.optString("album_id"),
                item.optString("albumid"),
                album?.optString("id").orEmpty(),
                album?.optString("album_id").orEmpty(),
                album?.optString("albumid").orEmpty(),
                base?.optString("album_id").orEmpty(),
                base?.optString("albumid").orEmpty(),
                audio?.optString("album_id").orEmpty(),
                audio?.optString("albumid").orEmpty(),
            ),
            albumAudioId = albumAudioId,
        )
    }

    fun parseRanks(root: JSONObject): List<ExploreRank> =
        extractList(root).mapNotNull { item ->
            val id = firstNonBlank(item.optString("rankid"), item.optString("id"))
            val name = firstNonBlank(item.optString("rankname"), item.optString("name"), item.optString("title"))
            if (id.isBlank() || id == "0" || name.isBlank()) return@mapNotNull null
            ExploreRank(
                id = id,
                name = name,
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("imgurl"),
                        item.optString("pic"),
                        item.optString("cover"),
                        item.optString("image"),
                    ).replace("{size}", "400"),
                ),
                updateFrequency = firstNonBlank(
                    item.optString("updatefrequency"),
                    item.optString("updateFrequency"),
                    item.optString("update"),
                ),
            )
        }

    fun parseAlbums(root: JSONObject, type: String = "all"): List<ExploreAlbum> {
        val data = root.optJSONObject("data") ?: root.optJSONObject("info") ?: root
        fun group(aliases: List<String>): List<JSONObject> =
            aliases.firstNotNullOfOrNull { alias ->
                val fromObject = data.optJSONObject(alias)?.let { value ->
                    (value.optJSONArray("list") ?: value.optJSONArray("info") ?: value.optJSONArray("data"))
                        ?.let(::objects)
                }
                val fromArray = data.optJSONArray(alias)?.let(::objects)
                (fromObject?.takeIf { it.isNotEmpty() } ?: fromArray?.takeIf { it.isNotEmpty() })
            }.orEmpty()
        val raw: List<JSONObject> = if (type != "all") {
            val aliases = when (type) {
                "chn" -> listOf("chn", "1")
                "eur" -> listOf("eur", "2")
                "jpn" -> listOf("jpn", "3")
                "kor" -> listOf("kor", "4")
                else -> emptyList()
            }
            val selected = group(aliases)
            selected.ifEmpty { extractList(root) }
        } else {
            listOf("chn" to "1", "eur" to "2", "jpn" to "3", "kor" to "4")
                .flatMap { (chinese, numeric) -> group(listOf(chinese, numeric)) }
                .ifEmpty { extractList(root) }
        }
        return raw.mapNotNull { item ->
            val id = firstNonBlank(
                item.optString("AlbumId"),
                item.optString("albumid"),
                item.optString("album_id"),
                item.optString("id"),
            )
            val name = firstNonBlank(
                item.optString("AlbumName"),
                item.optString("albumname"),
                item.optString("album_name"),
                item.optString("name"),
            )
            if (id.isBlank() || id == "0" || name.isBlank()) return@mapNotNull null
            ExploreAlbum(
                id = id,
                name = name,
                artist = firstNonBlank(
                    item.optString("SingerName"),
                    item.optString("singername"),
                    item.optString("singer_name"),
                    item.optString("author_name"),
                    item.optString("singer"),
                ).ifBlank { "未知歌手" },
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("img"),
                        item.optString("Image"),
                        item.optString("imgurl"),
                        item.optString("sizable_cover"),
                        item.optString("pic"),
                        item.optString("cover"),
                    ).replace("{size}", "400"),
                ),
                publishTime = firstNonBlank(
                    item.optString("PublishTime"),
                    item.optString("publishtime"),
                    item.optString("publish_time"),
                    item.optString("publish_date"),
                ),
            )
        }
    }

    fun parseArtists(root: JSONObject): ExploreArtistsPage {
        val data = root.optJSONObject("data") ?: root.optJSONObject("info") ?: root
        val info = data.optJSONArray("info") ?: JSONArray()
        val groups = ArrayList<ExploreArtistGroup>()
        for (i in 0 until info.length()) {
            val group = info.optJSONObject(i) ?: continue
            val singers = group.optJSONArray("singer") ?: group.optJSONArray("info") ?: continue
            val artists = objects(singers).mapNotNull(::parseArtist)
            if (artists.isEmpty()) continue
            groups += ExploreArtistGroup(
                title = group.optString("title").ifBlank { "全部" },
                artists = artists,
            )
        }
        return ExploreArtistsPage(groups = groups, all = groups.flatMap { it.artists })
    }

    fun parseArtist(item: JSONObject): ExploreArtist? {
        val id = firstNonBlank(
            item.optString("AuthorId"),
            item.optString("singerid"),
            item.optString("id"),
            item.optString("author_id"),
            item.optString("singer_id"),
        )
        val name = firstNonBlank(
            item.optString("AuthorName"),
            item.optString("singername"),
            item.optString("author_name"),
            item.optString("name"),
            item.optString("singer_name"),
        )
        if (id.isBlank() || id == "0" || name.isBlank()) return null
        return ExploreArtist(
            id = id,
            name = name,
            coverUrl = KugouClient.cleanCoverUrl(
                firstNonBlank(
                    item.optString("Avatar"),
                    item.optString("imgurl"),
                    item.optString("avatar"),
                    item.optString("pic"),
                    item.optString("image"),
                    item.optString("singer_img"),
                    item.optString("sizable_avatar"),
                ).replace("{size}", "400"),
            ),
            songCount = item.optInt("AudioCount", item.optInt("song_count", item.optInt("songcount", 0))),
            albumCount = item.optInt("AlbumCount", item.optInt("album_count", 0)),
            fansCount = item.optInt("fans_count", item.optInt("fanscount", item.optInt("FansCount", 0))),
        )
    }

    fun parsePlaylistTags(root: JSONObject): List<ExplorePlaylistTag> {
        val out = ArrayList<ExplorePlaylistTag>()
        for (category in extractList(root)) {
            val groupName = firstNonBlank(category.optString("tag_name"), category.optString("name"))
            val sons = category.optJSONArray("son") ?: continue
            for (son in objects(sons)) {
                val id = firstNonBlank(son.optString("tag_id"), son.optString("id"))
                val name = firstNonBlank(son.optString("tag_name"), son.optString("name"))
                if (id.isBlank() || name.isBlank()) continue
                out += ExplorePlaylistTag(id = id, name = name, group = groupName)
            }
        }
        return out
    }

    /**
     * 分类歌单：桌面 `mapPlaylistMeta` 对 `/v2/special_recommend` 的关键字段映射。
     * 列表来自 extractList（常见 data.special_list）；id 优先 specialid，兼容 global_collection_id。
     */
    fun parsePlaylists(root: JSONObject): List<PublicPlaylist> =
        extractList(root).mapNotNull { item ->
            val id = firstNonBlank(
                item.optString("global_collection_id"),
                item.optString("list_create_gid"),
                item.optString("specialid"),
                item.optString("listid"),
                item.optString("id"),
            )
            val name = firstNonBlank(
                item.optString("specialname"),
                item.optString("name"),
                item.optString("title"),
            )
            if (id.isBlank() || id == "0" || name.isBlank()) return@mapNotNull null
            PublicPlaylist(
                specialId = id,
                name = name,
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("imgurl"),
                        item.optString("pic"),
                        item.optString("cover"),
                        item.optString("img"),
                        item.optString("flexible_cover"),
                        item.optString("image_url"),
                    ).replace("{size}", "400"),
                ),
                creator = firstNonBlank(
                    item.optString("nickname"),
                    item.optString("username"),
                    item.optString("author"),
                    item.optString("list_create_username"),
                ),
                intro = firstNonBlank(
                    item.optString("intro"),
                    item.optString("description"),
                    item.optString("desc"),
                    item.optString("sub_title"),
                ),
                songCount = item.optInt("songcount", item.optInt("song_count", item.optInt("count", 0))),
                playCount = item.optLong("playcount", item.optLong("play_count", item.optLong("play_total", 0L))),
            )
        }

    private fun firstRelateGoodCover(item: JSONObject): String {
        val goods = item.optJSONArray("relate_goods") ?: return ""
        for (i in 0 until goods.length()) {
            val good = goods.optJSONObject(i) ?: continue
            val cover = good.optString("cover")
            if (cover.isNotBlank()) return cover
            val infoCover = good.optJSONObject("info")?.optString("cover").orEmpty()
            if (infoCover.isNotBlank()) return infoCover
        }
        return ""
    }

    private fun objects(array: JSONArray): List<JSONObject> {
        val out = ArrayList<JSONObject>(array.length())
        for (i in 0 until array.length()) {
            array.optJSONObject(i)?.let(out::add)
        }
        return out
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun firstPositiveLong(vararg values: Long): Long =
        values.firstOrNull { it > 0L } ?: 0L
}
