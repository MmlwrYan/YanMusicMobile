package com.yanmusic.engine.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class HistoryStatCard(val label: String, val value: String, val caption: String)

data class HistoryDayStat(
    val label: String,
    val dateLabel: String,
    val value: Int,
    val ratio: Float,
)

data class HistoryTimeBucketStat(
    val label: String,
    val hint: String,
    val value: Int,
    val ratio: Float,
)

data class HistoryArtistStat(val name: String, val plays: Int, val songs: Int)

data class HistoryAlbumStat(val name: String, val plays: Int, val songs: Int)

data class HistorySongStat(
    val track: Track,
    val plays: Int,
    val lastPlayedLabel: String,
)

data class HistoryStats(
    val totalSongs: Int,
    val totalPlays: Int,
    val estimatedSeconds: Long,
    val activeDays: Int,
    val spanDays: Int,
    val replayedSongs: Int,
    val latestPlayedLabel: String,
    val cards: List<HistoryStatCard>,
    val recentDays: List<HistoryDayStat>,
    val timeBuckets: List<HistoryTimeBucketStat>,
    val topArtists: List<HistoryArtistStat>,
    val topAlbum: HistoryAlbumStat?,
    val topSongs: List<HistorySongStat>,
)

/**
 * 桌面 `History.vue` 的 `historyStats` 计算对应的 Kotlin 纯函数。
 *
 * 口径保持一致：累计播放按播放次数、时长按曲目时长×次数估算、活跃天数按最后播放日期去重、
 * 复听占比为播放次数>1 的曲目占比、近 7 天按最后播放日期统计曲目数、时段按最后播放小时
 * 归类、常听歌手按累计次数排序、高频歌曲按次数再按最后播放时间排序。旧版本迁移来的记录
 * （playedAtMs=0）不参与日期/时段统计，避免把未知时间归到某个时段。
 */
object HistoryStatsCalculator {
    private val artistSeparator =
        Regex("\\s*(?:,|，|、|/|&|feat\\.?|ft\\.?)\\s*", RegexOption.IGNORE_CASE)

    private data class TimeBucketSpec(val label: String, val hint: String, val start: Int, val end: Int)

    private val timeBucketSpecs = listOf(
        TimeBucketSpec("凌晨", "00:00-05:59", 0, 5),
        TimeBucketSpec("上午", "06:00-11:59", 6, 11),
        TimeBucketSpec("下午", "12:00-17:59", 12, 17),
        TimeBucketSpec("夜晚", "18:00-23:59", 18, 23),
    )

    fun compute(
        entries: List<HistoryEntry>,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HistoryStats {
        val totalSongs = entries.size
        val plays = entries.associateWith { safePlayCount(it) }
        val totalPlays = plays.values.sum()
        val estimatedSeconds = entries.sumOf { entry ->
            (entry.track.durationMs.coerceAtLeast(0L) / 1000L) * safePlayCount(entry)
        }
        val replayedSongs = entries.count { safePlayCount(it) > 1 }

        val timestamps = entries.map { it.playedAtMs }.filter { it > 0L }
        val latestPlayedAt = timestamps.maxOrNull() ?: 0L
        val oldestPlayedAt = timestamps.minOrNull() ?: 0L
        val activeDays = timestamps.map { dateOf(it, zone) }.toSet().size
        val spanDays = if (timestamps.isNotEmpty()) {
            ChronoUnit.DAYS.between(dateOf(oldestPlayedAt, zone), dateOf(latestPlayedAt, zone))
                .toInt() + 1
        } else {
            0
        }

        val today = dateOf(nowMs, zone)
        val recentDays = (0 until 7).map { index ->
            val date = today.minusDays((6 - index).toLong())
            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val value = entries.count { it.playedAtMs >= dayStart && it.playedAtMs < dayEnd }
            HistoryDayStat(
                label = if (index == 6) "今天" else "周${weekdayLabel(date)}",
                dateLabel = "${date.monthValue}/${date.dayOfMonth}",
                value = value,
                ratio = 0f,
            )
        }
        val maxDayValue = max(1, recentDays.maxOfOrNull { it.value } ?: 0)
        val normalizedDays = recentDays.map { it.copy(ratio = it.value.toFloat() / maxDayValue) }

        val timeBuckets = timeBucketSpecs.map { spec ->
            val value = entries.count { entry ->
                if (entry.playedAtMs <= 0L) return@count false
                val hour = Instant.ofEpochMilli(entry.playedAtMs).atZone(zone).hour
                hour in spec.start..spec.end
            }
            HistoryTimeBucketStat(label = spec.label, hint = spec.hint, value = value, ratio = 0f)
        }
        val maxBucketValue = max(1, timeBuckets.maxOfOrNull { it.value } ?: 0)
        val normalizedBuckets = timeBuckets.map { it.copy(ratio = it.value.toFloat() / maxBucketValue) }

        val artists = linkedMapOf<String, HistoryArtistStat>()
        val albums = linkedMapOf<String, HistoryAlbumStat>()
        for (entry in entries) {
            val count = plays.getValue(entry)
            for (name in artistNames(entry.track.artist)) {
                val current = artists[name] ?: HistoryArtistStat(name = name, plays = 0, songs = 0)
                artists[name] = current.copy(plays = current.plays + count, songs = current.songs + 1)
            }
            val albumName = entry.track.album.trim().ifBlank { "未知专辑" }
            val currentAlbum = albums[albumName] ?: HistoryAlbumStat(name = albumName, plays = 0, songs = 0)
            albums[albumName] =
                currentAlbum.copy(plays = currentAlbum.plays + count, songs = currentAlbum.songs + 1)
        }
        val artistRanking = artists.values.sortedWith(
            compareByDescending<HistoryArtistStat> { it.plays }
                .thenByDescending { it.songs }
                .thenBy { it.name },
        )
        val albumRanking = albums.values.sortedWith(
            compareByDescending<HistoryAlbumStat> { it.plays }
                .thenByDescending { it.songs }
                .thenBy { it.name },
        )
        val topSongs = entries.sortedWith(
            compareByDescending<HistoryEntry> { safePlayCount(it) }
                .thenByDescending { it.playedAtMs },
        ).take(6).map { entry ->
            HistorySongStat(
                track = entry.track,
                plays = safePlayCount(entry),
                lastPlayedLabel = formatHistoryDate(entry.playedAtMs, zone),
            )
        }

        val cards = listOf(
            HistoryStatCard(
                label = "累计播放",
                value = formatCompactNumber(totalPlays),
                caption = "${formatCompactNumber(totalSongs)} 首本地历史",
            ),
            HistoryStatCard(
                label = "估算时长",
                value = formatListenDuration(estimatedSeconds),
                caption = "按歌曲时长与次数估算",
            ),
            HistoryStatCard(
                label = "活跃天数",
                value = "$activeDays 天",
                caption = if (spanDays > 0) "覆盖最近 $spanDays 天" else "暂无日期记录",
            ),
            HistoryStatCard(
                label = "复听占比",
                value = if (totalSongs > 0) "${(replayedSongs * 100.0 / totalSongs).roundToInt()}%" else "0%",
                caption = "${formatCompactNumber(replayedSongs)} 首听过多次",
            ),
        )

        return HistoryStats(
            totalSongs = totalSongs,
            totalPlays = totalPlays,
            estimatedSeconds = estimatedSeconds,
            activeDays = activeDays,
            spanDays = spanDays,
            replayedSongs = replayedSongs,
            latestPlayedLabel = if (latestPlayedAt > 0L) formatHistoryDate(latestPlayedAt, zone) else "未知",
            cards = cards,
            recentDays = normalizedDays,
            timeBuckets = normalizedBuckets,
            topArtists = artistRanking.take(6),
            topAlbum = albumRanking.firstOrNull(),
            topSongs = topSongs,
        )
    }

    fun safePlayCount(entry: HistoryEntry): Int = max(1, entry.playCount)

    fun formatListenDuration(seconds: Long): String {
        if (seconds <= 0L) return "0 分钟"
        val minutes = max(1, (seconds / 60.0).roundToInt())
        if (minutes < 60) return "$minutes 分钟"
        val hours = seconds / 3600.0
        if (hours < 100.0) {
            return if (hours >= 10.0) {
                "${String.format(Locale.ROOT, "%.0f", hours)} 小时"
            } else {
                "${String.format(Locale.ROOT, "%.1f", hours)} 小时"
            }
        }
        val days = hours / 24.0
        return if (days >= 10.0) {
            "${String.format(Locale.ROOT, "%.0f", days)} 天"
        } else {
            "${String.format(Locale.ROOT, "%.1f", days)} 天"
        }
    }

    fun formatCompactNumber(value: Int): String = String.format(Locale.US, "%,d", value)

    fun formatHistoryDate(timestampMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestampMs <= 0L) return "未知"
        val dateTime = Instant.ofEpochMilli(timestampMs).atZone(zone)
        return String.format(
            Locale.ROOT,
            "%d月%d日 %02d:%02d",
            dateTime.monthValue,
            dateTime.dayOfMonth,
            dateTime.hour,
            dateTime.minute,
        )
    }

    private fun dateOf(timestampMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(timestampMs).atZone(zone).toLocalDate()

    private fun weekdayLabel(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        else -> "日"
    }

    private fun artistNames(artist: String): List<String> {
        val names = artist.split(artistSeparator)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return names.ifEmpty { listOf("未知歌手") }
    }
}
