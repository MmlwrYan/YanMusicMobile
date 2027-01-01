package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * 首页“推荐歌单 / 编辑精选”响应解析。
 *
 * 编辑精选来自桌面 `/top/ip`（`musicadservice.kugou.com/v1/daily_recommend`）：
 * 桌面 `Home.vue` 只保留 `type === 1` 且 `extra.global_collection_id` 或
 * `extra.global_special_id` 存在的条目，再按 `mapPlaylistMeta` 取字段。
 */
object HomeProtocol {
    fun parseTopIp(root: JSONObject): List<PublicPlaylist> {
        val data = root.optJSONObject("data") ?: return emptyList()
        val list: JSONArray = data.optJSONArray("list") ?: return emptyList()
        val result = ArrayList<PublicPlaylist>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            if (item.optInt("type", 0) != 1) continue
            val extra = item.optJSONObject("extra") ?: JSONObject()
            val globalId = firstNonBlank(
                extra.optString("global_collection_id"),
                extra.optString("global_special_id"),
            )
            if (globalId.isBlank()) continue
            val id = firstNonBlank(
                item.optString("list_create_gid"),
                item.optString("global_collection_id"),
                item.optString("gid"),
                extra.optString("global_collection_id"),
                extra.optString("global_special_id"),
                item.optString("specialid"),
                item.optString("listid"),
                item.optString("id"),
            )
            val name = firstNonBlank(
                item.optString("specialname"),
                item.optString("name"),
                item.optString("title"),
            )
            if (id.isBlank() || id == "0" || name.isBlank()) continue
            result += PublicPlaylist(
                specialId = id,
                name = name,
                coverUrl = KugouClient.cleanCoverUrl(
                    firstNonBlank(
                        item.optString("flexible_cover"),
                        item.optString("pic"),
                        item.optString("imgurl"),
                        item.optString("img"),
                        item.optString("image_url"),
                    ).replace("{size}", "400"),
                ),
                creator = firstNonBlank(
                    item.optString("nickname"),
                    item.optString("username"),
                    item.optString("author"),
                    item.optString("list_create_username"),
                    extra.optString("list_create_username"),
                ).ifBlank { "酷狗编辑精选" },
                intro = firstNonBlank(item.optString("intro"), item.optString("description")),
                songCount = firstInt(
                    item,
                    "song_count",
                    "songcount",
                    "count",
                ).let { if (it > 0) it else extra.optInt("song_count", 0) },
                playCount = firstLong(item, "playcount", "play_count", "count", "play_total")
                    .let { if (it > 0L) it else extra.optLong("play_count", 0L) },
            )
        }
        return result.distinctBy { it.specialId }
    }

    private fun firstInt(item: JSONObject, vararg keys: String): Int {
        for (key in keys) {
            if (item.has(key) && !item.isNull(key)) {
                val value = item.optInt(key, -1)
                if (value >= 0) return value
            }
        }
        return 0
    }

    private fun firstLong(item: JSONObject, vararg keys: String): Long {
        for (key in keys) {
            if (item.has(key) && !item.isNull(key)) {
                val value = item.optLong(key, -1L)
                if (value >= 0L) return value
            }
        }
        return 0L
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
