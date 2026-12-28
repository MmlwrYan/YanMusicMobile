package com.yanmusic.engine.app

import org.json.JSONArray

/** v0.1–v0.4 的 SharedPreferences 原始值。迁移只依赖这些公开过的 v1 键。 */
data class LegacyRawSnapshot(
    val favoritesJson: String?,
    val recentJson: String?,
    val queueJson: String?,
    val currentIndex: Int,
    val positionMs: Long,
    val mode: String?,
    val quality: String?,
    val darkTheme: Boolean,
    val forcedNextIndex: Int,
)

/**
 * 旧快照的逐表解析器。
 *
 * 三张曲目列表表互相独立：一个分区损坏不会阻止其他分区迁移；单条记录损坏只跳过该条。
 * 所有问题都作为 warning 返回，调用方必须提示用户，而不是把整份旧数据静默清空。
 */
object LegacySnapshotParser {
    fun parse(raw: LegacyRawSnapshot): StoredState {
        val warnings = mutableListOf<String>()
        val favorites = parseTracks("收藏", raw.favoritesJson, warnings)
        val recent = parseTracks("最近播放", raw.recentJson, warnings)
        val queue = parseTracks("播放队列", raw.queueJson, warnings)

        val mode = runCatching {
            PlayMode.valueOf(raw.mode ?: PlayMode.LIST_LOOP.name)
        }.getOrElse {
            if (!raw.mode.isNullOrBlank()) warnings += "播放模式记录无效，已恢复为列表循环"
            PlayMode.LIST_LOOP
        }
        val quality = runCatching {
            AudioQuality.valueOf(raw.quality ?: AudioQuality.HIGH.name)
        }.getOrElse {
            if (!raw.quality.isNullOrBlank()) warnings += "音质偏好记录无效，已恢复为 HQ"
            AudioQuality.HIGH
        }
        val index = when {
            raw.currentIndex in queue.indices -> raw.currentIndex
            queue.isNotEmpty() -> 0
            else -> -1
        }
        return StoredState(
            favorites = favorites,
            recent = recent,
            queue = queue,
            currentIndex = index,
            positionMs = raw.positionMs.coerceAtLeast(0L),
            mode = mode,
            quality = quality,
            darkTheme = raw.darkTheme,
            forcedNextIndex = raw.forcedNextIndex.takeIf { it in queue.indices },
            warnings = warnings,
        )
    }

    private fun parseTracks(label: String, raw: String?, warnings: MutableList<String>): List<Track> {
        if (raw == null) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (_: Throwable) {
            warnings += "本地数据损坏：$label 无法读取，已重建该表"
            return emptyList()
        }
        val tracks = ArrayList<Track>(array.length())
        var skipped = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            val track = obj?.let(LibraryStore::decodeTrack)
            if (track == null) skipped++ else tracks += track
        }
        if (skipped > 0) {
            warnings += "本地数据损坏：$label 有 $skipped 条无法读取，其余已保留"
        }
        return tracks
    }
}
