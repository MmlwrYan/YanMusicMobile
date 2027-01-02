package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MV 视频片源（清晰度 / 编码），对应桌面 `VideoSource`。 */
data class MvSource(
    val hash: String,
    val label: String,
    val codec: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Long = 0L,
    val size: Long = 0L,
) {
    /** 桌面 `mv-source-badges`：编码 / 分辨率 / 码率 / 大小，空值不显示。 */
    val badges: List<String>
        get() {
            val result = ArrayList<String>(4)
            if (codec.isNotBlank()) result += codec
            if (width > 0 && height > 0) result += "${width}×${height}"
            if (bitrate > 0L) result += "${Math.round(bitrate / 1000.0)} kbps"
            if (size > 0L) result += "%.1f MB".format(Locale.US, size / 1024.0 / 1024.0)
            return result
        }
}

/**
 * MV 元数据（桌面 `VideoMeta`）：`/kmr/v1/audio/mv` 的每个版本记录解析而来，
 * 一个 `album_audio_id` 可能对应多个版本（`mvVersions`），每个版本自带一个默认片源。
 */
data class MvMeta(
    val id: String = "",
    val hash: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    val playCount: Long = 0L,
    val publishDate: String = "",
    val authors: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val topic: String = "",
    val remark: String = "",
    val description: String = "",
    val collectionCount: Long = 0L,
    val downloadCount: Long = 0L,
    val recommend: Boolean = false,
    val albumAudioId: String = "",
    val artistName: String = "",
    val sources: List<MvSource> = emptyList(),
) {
    /** 桌面 `authorLine`：作者列表用 ` / ` 连接，缺失时回退歌手名。 */
    val artistLine: String
        get() = authors.joinToString(" / ").ifBlank { artistName }

    /** 桌面 `editionList`：`topic` 与 `remark` 去重后的版本说明标签。 */
    val editionTags: List<String>
        get() = listOf(topic, remark)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

/**
 * MV 详情协议解析（对照桌面 `utils/mappers/video.ts` 与 `MvDetail.vue`）：
 * - `/kmr/v1/audio/mv`：`data[0]` 为版本数组，每项含 `h264/h265/mkv` 各清晰度 hash、`tags`、`authors`、
 *   播放量、收藏/下载数、时长（毫秒）、发布时间；
 * - `/v1/get_video_privilege`：`data[0]` 为当前 hash 的清晰度等级（`level` 1~5 → 270P~1080P）、码率、文件大小；
 * - 片源合并与排序：按 hash 去重、分辨率像素数降序、码率降序（与桌面 `mergeVideoSources` 一致）。
 */
object MvProtocol {
    private val QUALITY_ORDER = listOf("fhd", "hd", "qhd", "sd", "ld")
    private val QUALITY_META = mapOf(
        "fhd" to Triple("1080P", 1920, 1080),
        "hd" to Triple("720P", 1280, 720),
        "qhd" to Triple("540P", 960, 540),
        "sd" to Triple("432P", 768, 432),
        "ld" to Triple("270P", 480, 270),
    )
    private val CODECS = listOf("h265" to "H.265", "h264" to "H.264", "mkv" to "MKV")

    /** `/kmr/v1/audio/mv`：`data[0]` 为版本记录数组；也兼容 `data` 直接是记录数组。 */
    fun parseMvVersions(root: JSONObject): List<MvMeta> {
        val records = resolveVersionRecords(root) ?: return emptyList()
        return buildList {
            for (i in 0 until records.length()) {
                val record = records.optJSONObject(i) ?: continue
                val meta = parseRecord(record)
                if (meta.hash.isBlank() && meta.title.isBlank()) continue
                add(meta)
            }
        }
    }

    /** 单条元数据解析：兼容 `data[0][0]`（kmr/audio/mv）、`data[0]`（video/detail）、`data[hash]`（privilege）。 */
    fun parseMvMeta(root: JSONObject, targetHash: String = ""): MvMeta? {
        val record = resolveRecord(root, targetHash) ?: return null
        return parseRecord(record, targetHash)
    }

    /** `/v1/get_video_privilege`：只取 `data[0]`（与桌面 `slice(0, 1)` 一致），返回清晰度片源。 */
    fun parsePrivilegeSources(root: JSONObject): List<MvSource> {
        val data = root.optJSONArray("data") ?: return emptyList()
        val item = data.optJSONObject(0) ?: return emptyList()
        val hash = item.optString("hash").trim()
        if (hash.isBlank()) return emptyList()
        val info = item.optJSONObject("info") ?: JSONObject()
        val level = item.optInt("level", 0)
        val size = if (info.has("filesize")) {
            info.optLong("filesize", 0L)
        } else {
            item.optLong("filesize", 0L)
        }
        return listOf(
            MvSource(
                hash = hash,
                label = levelLabel(level),
                codec = "MP4",
                bitrate = info.optLong("bitrate", 0L),
                size = size,
            ),
        )
    }

    /** 桌面 `level` → 清晰度标签：5=1080P、4=720P、3=540P、2=432P、1=270P，其余显示“等级 N”。 */
    fun levelLabel(level: Int): String = when (level) {
        5 -> "1080P"
        4 -> "720P"
        3 -> "540P"
        2 -> "432P"
        1 -> "270P"
        else -> "等级 $level"
    }

    /** 桌面 `mergeVideoSources`：按 hash 小写去重，后到字段覆盖先前字段，再按像素数与码率降序。 */
    fun mergeSources(vararg groups: List<MvSource>): List<MvSource> {
        val merged = LinkedHashMap<String, MvSource>()
        for (group in groups) {
            for (item in group) {
                if (item.hash.isBlank()) continue
                val key = item.hash.lowercase()
                val previous = merged[key]
                merged[key] = MvSource(
                    hash = item.hash,
                    label = item.label.ifBlank { previous?.label ?: "默认" },
                    codec = item.codec.ifBlank { previous?.codec ?: "" },
                    width = if (item.width > 0) item.width else previous?.width ?: 0,
                    height = if (item.height > 0) item.height else previous?.height ?: 0,
                    bitrate = if (item.bitrate > 0L) item.bitrate else previous?.bitrate ?: 0L,
                    size = if (item.size > 0L) item.size else previous?.size ?: 0L,
                )
            }
        }
        return merged.values.sortedWith(
            compareByDescending<MvSource> { it.width.toLong() * it.height }
                .thenByDescending { it.bitrate },
        )
    }

    /** 桌面 `parsePublishTime` + `formatDate`：输出 `YYYY-MM-DD`，无法识别时返回空串。 */
    fun normalizePublishDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val digits = trimmed.toLongOrNull()
        if (digits != null && digits > 0L) {
            val millis = if (digits > 1_000_000_000_000L) digits else digits * 1000L
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
            }.getOrDefault("")
        }
        val normalized = trimmed.replace('/', '-')
        val match = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").find(normalized) ?: return ""
        val (year, month, day) = match.destructured
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }

    private fun resolveVersionRecords(root: JSONObject): JSONArray? {
        val data = root.optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val group = data.optJSONArray(i)
            if (group != null && group.length() > 0) return group
        }
        // 兼容 `data` 直接是记录数组（没有外层分组）的情况
        if (data.length() > 0 && data.optJSONObject(0) != null) return data
        return null
    }

    private fun resolveRecord(root: JSONObject, targetHash: String): JSONObject? {
        val data = root.opt("data") ?: return null
        if (data is JSONArray) {
            for (i in 0 until data.length()) {
                val group = data.optJSONArray(i)
                if (group != null) {
                    val first = group.optJSONObject(0)
                    if (first != null) return first
                } else {
                    val obj = data.optJSONObject(i)
                    if (obj != null) return obj
                }
            }
            return null
        }
        if (data is JSONObject) {
            val keys = data.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.equals(targetHash, ignoreCase = true)) {
                    data.optJSONObject(key)?.let { return it }
                }
            }
            val firstKey = data.keys().asSequence().firstOrNull() ?: return null
            return data.optJSONObject(firstKey)
        }
        return null
    }

    private fun parseRecord(record: JSONObject, fallbackHash: String = ""): MvMeta {
        val hash = firstNonBlank(record.optString("hash"), fallbackHash)
        val cover = firstNonBlank(
            record.optString("hdpic"),
            record.optString("thumb"),
            record.optString("img"),
            record.optString("image"),
        )
        val rawDuration = record.optLong("duration", 0L)
        return MvMeta(
            id = firstNonBlank(record.optString("video_id"), record.optString("id"), hash),
            hash = hash,
            title = firstNonBlank(
                record.optString("mv_name"),
                record.optString("name"),
                record.optString("video_name"),
            ),
            coverUrl = KugouClient.cleanCoverUrl(cover),
            durationMs = if (rawDuration > 10_000L) rawDuration else rawDuration * 1000L,
            playCount = firstPositiveLong(record, "play_times", "hit", "play_count", "hot"),
            publishDate = normalizePublishDate(record.optString("publish_time")),
            authors = parseAuthors(record.optJSONArray("authors")),
            tags = parseTags(record.optJSONArray("tags")),
            topic = record.optString("topic").trim(),
            remark = record.optString("remark").trim(),
            description = firstNonBlank(record.optString("desc"), record.optString("remark")),
            collectionCount = record.optLong("collection_total", 0L),
            downloadCount = record.optLong("download_total", 0L),
            recommend = record.optInt("is_recommend", 0) == 1,
            albumAudioId = firstNonBlank(
                record.optString("album_audio_id"),
                record.optString("audio_id"),
            ),
            artistName = firstNonBlank(record.optString("singer"), record.optString("singer_name")),
            sources = collectSources(record),
        )
    }

    private fun parseAuthors(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val names = ArrayList<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = firstNonBlank(item.optString("author_name"), item.optString("name"))
            if (name.isNotBlank() && name !in names) names += name
        }
        return names
    }

    private fun parseTags(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val names = ArrayList<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = firstNonBlank(item.optString("tag_name"), item.optString("name"))
            if (name.isNotBlank() && name !in names) names += name
        }
        return names
    }

    /**
     * 桌面 `collectSourcesFromMvRecord`：按 h265 → h264 → mkv 顺序取第一个有 hash 的编码，
     * 再按 fhd → hd → qhd → sd → ld 取第一个可用清晰度，每个版本只产出一个默认片源。
     */
    private fun collectSources(record: JSONObject): List<MvSource> {
        for ((key, label) in CODECS) {
            val codecRecord = record.optJSONObject(key) ?: continue
            for (quality in QUALITY_ORDER) {
                val hash = codecRecord.optString("${quality}_hash").trim()
                if (hash.isBlank()) continue
                val meta = QUALITY_META.getValue(quality)
                val width = codecRecord.optInt("${quality}_width", meta.second)
                val height = codecRecord.optInt("${quality}_height", meta.third)
                val bitrate = codecRecord.optLong("${quality}_bitrate", 0L)
                val size = codecRecord.optLong("${quality}_filesize", 0L)
                return listOf(
                    MvSource(
                        hash = hash,
                        label = meta.first,
                        codec = label,
                        width = width,
                        height = height,
                        bitrate = bitrate,
                        size = size,
                    ),
                )
            }
        }
        return emptyList()
    }

    private fun firstPositiveLong(record: JSONObject, vararg keys: String): Long {
        for (key in keys) {
            if (!record.has(key) || record.isNull(key)) continue
            val value = record.optLong(key, 0L)
            if (value > 0L) return value
        }
        return 0L
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
