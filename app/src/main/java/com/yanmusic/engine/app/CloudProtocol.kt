package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** 云盘条目：曲目快照 + 云盘文件标识（kv_id/fileid，可用于删除）。 */
data class CloudSong(
    val track: Track,
    val fileId: String = "",
)

data class CloudListPage(
    val songs: List<CloudSong>,
    val total: Int,
    val capacityBytes: Long,
    val availableBytes: Long,
)

/** 云盘容量单位格式化，对照桌面 `Cloud.vue` 的 formatBytes（B/KB/MB/GB/TB、位数规则）。 */
object CloudFormat {
    fun formatBytes(value: Long): String {
        if (value <= 0L) return "0 B"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var size = value.toDouble()
        var index = 0
        while (size >= 1024.0 && index < units.lastIndex) {
            size /= 1024.0
            index++
        }
        val digits = when {
            index == 0 || size >= 100.0 -> 0
            size >= 10.0 -> 1
            else -> 2
        }
        return String.format(Locale.ROOT, "%.${digits}f %s", size, units[index])
    }
}

/**
 * 云盘列表响应解析，对照桌面 `Cloud.vue` 的 mapCloudPage + `mapCloudSong`。
 * 解密后的 payload 通常是 { status, data: { list, list_count/count, max_size/capacity,
 * availble_size/available } }。缺 hash 与 kv_id/fileid 的条目跳过（既不显示也不假删）。
 */
object CloudProtocol {
    fun parseList(root: JSONObject): CloudListPage {
        val data = root.optJSONObject("data") ?: root
        val raw = data.optJSONArray("list") ?: data.optJSONArray("info") ?: JSONArray()
        val songs = buildList {
            for (i in 0 until raw.length()) {
                val item = raw.optJSONObject(i) ?: continue
                parseSong(item)?.let(::add)
            }
        }
        return CloudListPage(
            songs = songs,
            total = data.optInt("list_count", data.optInt("count", songs.size)),
            capacityBytes = data.optLong("max_size", data.optLong("capacity", 0L)),
            availableBytes = data.optLong("availble_size", data.optLong("available", 0L)),
        )
    }

    fun parseSong(item: JSONObject): CloudSong? {
        val audio = item.optJSONObject("audio_info")
        val album = item.optJSONObject("album_info")
        val trans = item.optJSONObject("trans_param")
        val hash = firstNonBlank(
            item.optString("hash"),
            audio?.optString("hash").orEmpty(),
            audio?.optString("hash_128").orEmpty(),
        ).lowercase()
        val fileId = firstNonBlank(
            item.optString("kv_id"),
            item.optString("kvId"),
            item.optString("fileid"),
            item.optString("file_id"),
        )
        if (hash.isBlank() && fileId.isBlank()) return null

        val rawName = firstNonBlank(
            item.optString("songname"),
            item.optString("filename"),
            item.optString("name"),
            audio?.optString("songname").orEmpty(),
        ).ifBlank { "未知歌曲" }
        var singerName = firstNonBlank(
            item.optString("singername"),
            item.optString("author_name"),
            item.optString("singer"),
            audio?.optString("author_name").orEmpty(),
        )
        val cleanedName = cleanupAudioExtension(rawName)
        val (parsedArtist, parsedTitle) = KugouClient.splitArtistTitle(cleanedName, singerName)
        val title = parsedTitle.ifBlank { cleanedName }.ifBlank { "未知歌曲" }
        var artist = singerName.ifBlank { parsedArtist }
        if (artist.isBlank() && cleanedName.contains(" - ")) {
            artist = cleanedName.substringBefore(" - ").trim()
        }
        artist = cleanupAudioExtension(artist).ifBlank { "未知歌手" }

        val durationRaw = firstPositiveLong(
            item.optLong("duration", 0L),
            item.optLong("timelen", 0L),
            audio?.optLong("duration", 0L) ?: 0L,
            audio?.optLong("duration_128", 0L) ?: 0L,
        )
        val durationMs = if (durationRaw <= 0L) {
            0L
        } else if (item.has("timelen") || audio?.has("duration_128") == true) {
            durationRaw
        } else {
            durationRaw * 1000L
        }
        val coverRaw = firstNonBlank(
            item.optString("cover"),
            item.optString("pic"),
            album?.optString("sizable_cover").orEmpty(),
            trans?.optString("union_cover").orEmpty(),
        )
        return CloudSong(
            track = Track(
                id = if (hash.isNotBlank()) "cloud:$hash" else "cloud:file:$fileId",
                title = title,
                artist = artist,
                album = firstNonBlank(
                    item.optString("albumname"),
                    item.optString("album_name"),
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
                coverUrl = KugouClient.cleanCoverUrl(coverRaw.replace("{size}", "400")),
                albumId = firstNonBlank(
                    item.optString("albumid"),
                    item.optString("album_id"),
                    album?.optString("id").orEmpty(),
                    album?.optString("album_id").orEmpty(),
                ),
                albumAudioId = firstNonBlank(
                    item.optString("mixsongid"),
                    item.optString("album_audio_id"),
                    audio?.optString("audio_id").orEmpty(),
                    item.optString("audio_id"),
                ),
            ),
            fileId = fileId,
        )
    }

    /**
     * 云盘播放地址响应：桌面 `/user/cloud/url` 优先读取 `data.url`（字符串）；
     * 兼容 `data.url` 数组、`data.play_url/playUrl/url_list` 与根级 `url` 等形态。
     * 不是 http(s) 地址的候选被忽略，找不到时返回 null（调用方如实报不可播放）。
     */
    fun parseUrl(root: JSONObject): String? {
        fun readUrl(obj: JSONObject?, key: String): String? {
            val value = obj?.opt(key) ?: return null
            return when (value) {
                is String -> value.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
                is JSONArray -> (0 until value.length()).asSequence()
                    .mapNotNull { value.optString(it).trim().takeIf { url -> url.startsWith("http://") || url.startsWith("https://") } }
                    .firstOrNull()
                else -> null
            }
        }
        val data = root.optJSONObject("data")
        return readUrl(data, "url")
            ?: readUrl(data, "play_url")
            ?: readUrl(data, "playUrl")
            ?: readUrl(data, "url_list")
            ?: readUrl(root, "url")
            ?: readUrl(root, "url_list")
    }

    private fun cleanupAudioExtension(name: String): String {
        val trimmed = name.trim()
        val dot = trimmed.lastIndexOf('.')
        if (dot <= 0) return trimmed
        val ext = trimmed.substring(dot + 1).lowercase()
        return if (ext in setOf("mp3", "flac", "m4a", "aac", "ogg", "wav", "ape", "wma")) {
            trimmed.substring(0, dot).trim()
        } else {
            trimmed
        }
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun firstPositiveLong(vararg values: Long): Long =
        values.firstOrNull { it > 0L } ?: 0L
}
