package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

data class FollowedProfile(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val isSinger: Boolean = false,
)

data class FollowedVideo(
    val id: String,
    val hash: String = "",
    val title: String,
    val artist: String = "",
    val coverUrl: String = "",
    val albumAudioId: String = "",
)

data class FavoriteAlbum(
    val id: String,
    val name: String,
    val creator: String = "",
    val coverUrl: String = "",
)

data class FollowedResult(
    val singers: List<FollowedProfile>,
    val users: List<FollowedProfile>,
)

data class UserPlaylistsPage(
    val albums: List<FavoriteAlbum>,
    val rawCount: Int,
)

data class UserVideosPage(
    val videos: List<FollowedVideo>,
    val hasMore: Boolean,
)

/**
 * “我最喜爱”账号分类的响应解析：
 * - 关注：`/v4/follow_list` 的 `data.lists`，桌面按 `singerid && iden_type == 1` 区分歌手，
 *   其余为用户；
 * - 专辑：`/v7/get_all_list` 的 `data.info`，只保留桌面 `source === 2` 的收藏专辑；
 * - 视频：`/collectservice/v2/collect_list_mixvideo` 的 `data.info`。
 * 缺关键标识/名称的条目跳过，不补假数据。
 */
object FavoritesProtocol {
    fun parseFollow(root: JSONObject): FollowedResult {
        val data = root.optJSONObject("data") ?: root
        val lists = data.optJSONArray("lists") ?: data.optJSONArray("info") ?: JSONArray()
        val singers = ArrayList<FollowedProfile>()
        val users = ArrayList<FollowedProfile>()
        for (i in 0 until lists.length()) {
            val item = lists.optJSONObject(i) ?: continue
            val singerId = item.optString("singerid").trim()
            val userId = item.optString("userid").trim()
            val isSinger = singerId.isNotBlank() && singerId != "0" && item.optInt("iden_type", 0) == 1
            val id = if (isSinger) singerId else firstNonBlank(userId, item.optString("id"))
            val name = firstNonBlank(item.optString("nickname"), item.optString("name"))
            if (id.isBlank() || id == "0" || name.isBlank()) continue
            val profile = FollowedProfile(
                id = id,
                name = name,
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(item.optString("pic"), item.optString("avatar")).replace("{size}", "400"),
                ),
                description = firstNonBlank(item.optString("source_desc"), item.optString("iden")),
                isSinger = isSinger,
            )
            if (isSinger) singers += profile else users += profile
        }
        return FollowedResult(singers = singers, users = users)
    }

    fun parseUserPlaylists(root: JSONObject): UserPlaylistsPage {
        val data = root.optJSONObject("data")
        val raw = (data?.optJSONArray("info") ?: root.optJSONArray("info")
            ?: data?.optJSONArray("lists") ?: JSONArray())
        val rawCount = raw.length()
        val albums = ArrayList<FavoriteAlbum>()
        for (i in 0 until rawCount) {
            val item = raw.optJSONObject(i) ?: continue
            if (item.optInt("source", 0) != 2) continue
            val id = firstNonBlank(
                item.optString("list_create_listid"),
                item.optString("listid"),
                item.optString("specialid"),
                item.optString("id"),
            )
            val name = firstNonBlank(item.optString("name"), item.optString("specialname"))
            if (id.isBlank() || id == "0" || name.isBlank()) continue
            albums += FavoriteAlbum(
                id = id,
                name = name,
                creator = firstNonBlank(
                    item.optString("list_create_username"),
                    item.optString("nickname"),
                    item.optString("username"),
                ),
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("pic"),
                        item.optString("imgurl"),
                        item.optString("cover"),
                        item.optString("img"),
                    ).replace("{size}", "400"),
                ),
            )
        }
        return UserPlaylistsPage(albums = albums.distinctBy { it.id }, rawCount = rawCount)
    }

    fun parseUserVideos(root: JSONObject, pageSize: Int = 30): UserVideosPage {
        val data = root.optJSONObject("data")
        val raw = data?.optJSONArray("info") ?: root.optJSONArray("info") ?: JSONArray()
        val videos = ArrayList<FollowedVideo>()
        for (i in 0 until raw.length()) {
            val item = raw.optJSONObject(i) ?: continue
            val id = firstNonBlank(item.optString("video_id"), item.optString("id"))
            val title = firstNonBlank(item.optString("video_name"), item.optString("name"))
            if (id.isBlank() || id == "0" || title.isBlank()) continue
            val firstSong = item.optJSONObject("relate_song")
                ?.optJSONArray("relate_songs")
                ?.optJSONObject(0)
            val artist = firstNonBlank(
                item.optString("provider"),
                firstSong?.optString("author_name").orEmpty(),
            )
            videos += FollowedVideo(
                id = id,
                hash = firstNonBlank(item.optString("mkv_sd_hash"), item.optString("mv_hash")).lowercase(),
                title = title,
                artist = artist.ifBlank { "未知歌手" },
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(item.optString("hdpic"), item.optString("cover")).replace("{size}", "400"),
                ),
                albumAudioId = firstSong?.optString("album_audio_id").orEmpty(),
            )
        }
        return UserVideosPage(videos = videos, hasMore = raw.length() >= pageSize)
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
