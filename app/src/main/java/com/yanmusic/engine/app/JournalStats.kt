package com.yanmusic.engine.app

import java.time.LocalDate
import kotlin.math.floor

/** 听歌档案事件；字段语义对齐桌面 `shared/musicJournal.ts` 的 JournalPlayEvent。 */
data class JournalPlayEvent(
    val id: String,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Int = 0,
    val playedAtMs: Long,
    val source: String = "kugou",
    val synthetic: Boolean = false,
    val baselinePlayCount: Int = 0,
    val mood: String = "",
)

data class JournalSummary(
    val totalPlays: Int,
    val distinctSongs: Int,
    val syntheticEvents: Int,
    val realEvents: Int,
    val firstPlayedAtMs: Long?,
    val lastPlayedAtMs: Long?,
)

data class JournalTimelinePoint(
    val dayKey: String,
    val dayIndex: Long,
    val plays: Int,
    val distinctSongs: Int,
    val hasSynthetic: Boolean,
)

data class JournalWeeklyPoint(
    val weekIndex: Long,
    val label: String,
    val startDayKey: String,
    val endDayKey: String,
    val plays: Int,
    val distinctSongs: Int,
)

data class JournalTimeBucket(
    val id: String,
    val label: String,
    val plays: Int,
    val distinctSongs: Int,
)

data class JournalRankedSong(
    val songKey: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val lastPlayedAtMs: Long,
)

data class JournalRankedArtist(
    val artist: String,
    val plays: Int,
    val distinctSongs: Int,
)

data class JournalRankedAlbum(
    val album: String,
    val plays: Int,
    val distinctSongs: Int,
)

data class JournalBusiestDay(val dayKey: String, val plays: Int)

data class JournalYearReview(
    val year: Int,
    val totalPlays: Int,
    val distinctSongs: Int,
    val activeDays: Int,
    val syntheticEvents: Int,
    val realEvents: Int,
    val topSongs: List<JournalRankedSong>,
    val topArtists: List<JournalRankedArtist>,
    val topAlbums: List<JournalRankedAlbum>,
    val busiestDay: JournalBusiestDay?,
)

data class JournalMoodBucket(val mood: String, val plays: Int, val distinctSongs: Int)

data class JournalMoodSummary(
    val moods: List<JournalMoodBucket>,
    val taggedPlays: Int,
    val untaggedPlays: Int,
    val taggedEvents: Int,
    val totalEvents: Int,
)

data class JournalView(
    val timeline: List<JournalTimelinePoint>,
    val weekly: List<JournalWeeklyPoint>,
    val timeOfDay: List<JournalTimeBucket>,
    val moods: JournalMoodSummary,
    val review: JournalYearReview,
    val summary: JournalSummary,
    val maxDailyPlays: Int,
    val year: Int,
)

/**
 * 听歌档案纯逻辑：逐项对照桌面 `shared/musicJournal.ts`（截断 2000、基线上限 500、
 * 权重播放次数、6 个时段桶、epoch 对齐 7 天块、年度回顾排序与情绪手动标注）。
 * 时间聚合使用“UTC 以东偏移分钟数”，与桌面实现一致，便于用固定时区测试。
 */
object JournalCalculator {
    const val MAX_EVENTS = 2000
    const val BASELINE_MAX_EVENTS = 500
    const val MOOD_MAX_LENGTH = 24
    const val DAY_MS = 86_400_000L
    val MOOD_PRESETS = listOf("专注", "放松", "伤感", "兴奋", "怀旧", "深夜")

    private data class TimeBucketSpec(val id: String, val label: String, val fromHour: Int, val toHour: Int)

    private val timeBuckets = listOf(
        TimeBucketSpec("deepNight", "深夜", 0, 5),
        TimeBucketSpec("earlyMorning", "清晨", 5, 8),
        TimeBucketSpec("morning", "上午", 8, 12),
        TimeBucketSpec("afternoon", "下午", 12, 17),
        TimeBucketSpec("evening", "傍晚", 17, 20),
        TimeBucketSpec("night", "夜晚", 20, 24),
    )

    fun normalizeMoodText(value: String): String =
        value.replace(Regex("[\\u0000-\\u001f\\u007f]"), "").trim().take(MOOD_MAX_LENGTH)

    fun normalize(events: List<JournalPlayEvent>, max: Int = MAX_EVENTS): List<JournalPlayEvent> {
        val seen = HashSet<String>()
        val out = ArrayList<JournalPlayEvent>()
        for (event in events) {
            if (event.id.isBlank() || event.songKey.isBlank() || event.playedAtMs < 0L) continue
            if (!seen.add(event.id)) continue
            out += event.copy(
                title = event.title.ifBlank { "未知曲目" },
                artist = event.artist.ifBlank { "未知歌手" },
                durationSec = event.durationSec.coerceAtLeast(0),
                source = event.source.ifBlank { "unknown" },
                baselinePlayCount = event.baselinePlayCount.coerceAtLeast(0),
                mood = normalizeMoodText(event.mood),
            )
        }
        return out.sortedByDescending { it.playedAtMs }.take(max.coerceAtLeast(0))
    }

    fun createPlayEvent(track: Track, playedAtMs: Long): JournalPlayEvent? {
        if (playedAtMs < 0L) return null
        val songKey = track.id.trim()
        if (songKey.isBlank()) return null
        return JournalPlayEvent(
            id = "$songKey:$playedAtMs",
            songKey = songKey,
            title = track.title.ifBlank { "未知曲目" },
            artist = track.artist.ifBlank { "未知歌手" },
            album = track.album,
            durationSec = (track.durationMs.coerceAtLeast(0L) / 1000L).toInt(),
            playedAtMs = playedAtMs,
            source = if (track.isLocal) "local" else "kugou",
            synthetic = false,
            baselinePlayCount = 0,
        )
    }

    fun synthesizeBaselineEvents(
        entries: List<HistoryEntry>,
        max: Int = BASELINE_MAX_EVENTS,
    ): List<JournalPlayEvent> {
        val out = ArrayList<JournalPlayEvent>()
        for (entry in entries) {
            val playedAt = entry.playedAtMs
            if (playedAt <= 0L) continue
            val track = entry.track
            if (track.id.isBlank()) continue
            out += JournalPlayEvent(
                id = "baseline:${track.id}:$playedAt",
                songKey = track.id,
                title = track.title.ifBlank { "未知曲目" },
                artist = track.artist.ifBlank { "未知歌手" },
                album = track.album,
                durationSec = (track.durationMs.coerceAtLeast(0L) / 1000L).toInt(),
                playedAtMs = playedAt,
                source = if (track.isLocal) "local" else "kugou",
                synthetic = true,
                baselinePlayCount = entry.playCount.coerceAtLeast(1),
            )
        }
        return normalize(out, max)
    }

    fun append(
        events: List<JournalPlayEvent>,
        event: JournalPlayEvent?,
        max: Int = MAX_EVENTS,
    ): List<JournalPlayEvent> {
        val current = normalize(events)
        if (event == null) return current
        if (current.any { it.id == event.id }) return current
        return normalize(current + event, max)
    }

    fun applyMood(events: List<JournalPlayEvent>, eventId: String, mood: String): List<JournalPlayEvent> {
        val current = normalize(events)
        if (eventId.isBlank() || current.none { it.id == eventId }) return current
        val next = normalizeMoodText(mood)
        return current.map { if (it.id == eventId) it.copy(mood = next) else it }
    }

    fun playsOf(event: JournalPlayEvent): Int = if (event.synthetic) event.baselinePlayCount else 1

    fun summarize(events: List<JournalPlayEvent>): JournalSummary {
        val valid = normalize(events)
        val songs = HashSet<String>()
        var total = 0
        var synthetic = 0
        var real = 0
        var first: Long? = null
        var last: Long? = null
        for (event in valid) {
            songs += event.songKey
            if (event.synthetic) {
                synthetic++
                total += event.baselinePlayCount
            } else {
                real++
                total++
            }
            first = if (first == null) event.playedAtMs else minOf(first, event.playedAtMs)
            last = if (last == null) event.playedAtMs else maxOf(last, event.playedAtMs)
        }
        return JournalSummary(
            totalPlays = total,
            distinctSongs = songs.size,
            syntheticEvents = synthetic,
            realEvents = real,
            firstPlayedAtMs = first,
            lastPlayedAtMs = last,
        )
    }

    fun dayIndexOf(timestampMs: Long, offsetMinutes: Int): Long {
        val local = timestampMs + offsetMinutes.toLong() * 60_000L
        return floor(local.toDouble() / DAY_MS.toDouble()).toLong()
    }

    fun dayKeyFromIndex(dayIndex: Long): String = LocalDate.ofEpochDay(dayIndex).toString()

    fun dayKeyOf(timestampMs: Long, offsetMinutes: Int): String =
        dayKeyFromIndex(dayIndexOf(timestampMs, offsetMinutes))

    fun localHourOf(timestampMs: Long, offsetMinutes: Int): Int {
        val local = timestampMs + offsetMinutes.toLong() * 60_000L
        val withinDay = ((local % DAY_MS) + DAY_MS) % DAY_MS
        return (withinDay / 3_600_000L).toInt()
    }

    fun buildDailyTimeline(
        events: List<JournalPlayEvent>,
        nowMs: Long,
        days: Int,
        offsetMinutes: Int,
    ): List<JournalTimelinePoint> {
        if (days <= 0) return emptyList()
        val valid = normalize(events)
        val endDay = dayIndexOf(nowMs, offsetMinutes)
        val startDay = endDay - days + 1
        data class Bucket(var plays: Int = 0, val songs: HashSet<String> = HashSet(), var synthetic: Boolean = false)

        val buckets = HashMap<Long, Bucket>()
        for (event in valid) {
            val day = dayIndexOf(event.playedAtMs, offsetMinutes)
            if (day < startDay || day > endDay) continue
            val bucket = buckets.getOrPut(day) { Bucket() }
            bucket.plays += playsOf(event)
            bucket.songs += event.songKey
            bucket.synthetic = bucket.synthetic || event.synthetic
        }
        return (startDay..endDay).map { day ->
            val bucket = buckets[day]
            JournalTimelinePoint(
                dayKey = dayKeyFromIndex(day),
                dayIndex = day,
                plays = bucket?.plays ?: 0,
                distinctSongs = bucket?.songs?.size ?: 0,
                hasSynthetic = bucket?.synthetic ?: false,
            )
        }
    }

    fun clusterByTimeOfDay(events: List<JournalPlayEvent>, offsetMinutes: Int): List<JournalTimeBucket> {
        val valid = normalize(events)
        val plays = HashMap<String, Int>()
        val songs = HashMap<String, HashSet<String>>()
        for (event in valid) {
            val hour = localHourOf(event.playedAtMs, offsetMinutes)
            val spec = timeBuckets.firstOrNull { hour >= it.fromHour && hour < it.toHour } ?: continue
            plays[spec.id] = (plays[spec.id] ?: 0) + playsOf(event)
            songs.getOrPut(spec.id) { HashSet() } += event.songKey
        }
        return timeBuckets.map {
            JournalTimeBucket(
                id = it.id,
                label = it.label,
                plays = plays[it.id] ?: 0,
                distinctSongs = songs[it.id]?.size ?: 0,
            )
        }
    }

    fun buildWeeklySummary(
        events: List<JournalPlayEvent>,
        nowMs: Long,
        weeks: Int,
        offsetMinutes: Int,
    ): List<JournalWeeklyPoint> {
        if (weeks <= 0) return emptyList()
        val valid = normalize(events)
        val endWeek = Math.floorDiv(dayIndexOf(nowMs, offsetMinutes), 7L)
        val startWeek = endWeek - weeks + 1
        val plays = HashMap<Long, Int>()
        val songs = HashMap<Long, HashSet<String>>()
        for (event in valid) {
            val week = Math.floorDiv(dayIndexOf(event.playedAtMs, offsetMinutes), 7L)
            if (week < startWeek || week > endWeek) continue
            plays[week] = (plays[week] ?: 0) + playsOf(event)
            songs.getOrPut(week) { HashSet() } += event.songKey
        }
        return (startWeek..endWeek).map { week ->
            val startKey = dayKeyFromIndex(week * 7)
            val endKey = dayKeyFromIndex(week * 7 + 6)
            JournalWeeklyPoint(
                weekIndex = week,
                label = "$startKey ~ $endKey",
                startDayKey = startKey,
                endDayKey = endKey,
                plays = plays[week] ?: 0,
                distinctSongs = songs[week]?.size ?: 0,
            )
        }
    }

    fun buildYearReview(
        events: List<JournalPlayEvent>,
        year: Int,
        offsetMinutes: Int,
    ): JournalYearReview {
        val valid = normalize(events)
        data class SongBucket(val title: String, val artist: String, var plays: Int, var last: Long)
        data class RankBucket(var plays: Int = 0, val songs: HashSet<String> = HashSet(), var last: Long = 0L)

        val songs = HashMap<String, SongBucket>()
        val artists = HashMap<String, RankBucket>()
        val albums = HashMap<String, RankBucket>()
        val days = HashMap<String, Int>()
        var totalPlays = 0
        var syntheticEvents = 0
        var realEvents = 0
        for (event in valid) {
            val day = dayIndexOf(event.playedAtMs, offsetMinutes)
            if (LocalDate.ofEpochDay(day).year != year) continue
            val plays = playsOf(event)
            totalPlays += plays
            if (event.synthetic) syntheticEvents++ else realEvents++
            val existing = songs[event.songKey]
            if (existing != null) {
                existing.plays += plays
                if (event.playedAtMs > existing.last) existing.last = event.playedAtMs
            } else {
                songs[event.songKey] = SongBucket(event.title, event.artist, plays, event.playedAtMs)
            }
            val artist = event.artist.ifBlank { "未知歌手" }
            val artistBucket = artists.getOrPut(artist) { RankBucket() }
            artistBucket.plays += plays
            artistBucket.songs += event.songKey
            if (event.album.isNotBlank()) {
                val albumBucket = albums.getOrPut(event.album) { RankBucket() }
                albumBucket.plays += plays
                albumBucket.songs += event.songKey
            }
            val key = dayKeyFromIndex(day)
            days[key] = (days[key] ?: 0) + plays
        }

        val topSongs = songs.map { (key, value) ->
            JournalRankedSong(key, value.title, value.artist, value.plays, value.last)
        }.sortedWith(compareByDescending<JournalRankedSong> { it.plays }.thenBy { it.title })
        val topArtists = artists.map { (name, value) ->
            JournalRankedArtist(name, value.plays, value.songs.size)
        }.sortedWith(compareByDescending<JournalRankedArtist> { it.plays }.thenBy { it.artist })
        val topAlbums = albums.map { (name, value) ->
            JournalRankedAlbum(name, value.plays, value.songs.size)
        }.sortedWith(compareByDescending<JournalRankedAlbum> { it.plays }.thenBy { it.album })
        val busiest = days.entries.sortedWith(
            compareByDescending<MutableMap.MutableEntry<String, Int>> { it.value }.thenBy { it.key },
        ).firstOrNull()?.let { JournalBusiestDay(it.key, it.value) }

        return JournalYearReview(
            year = year,
            totalPlays = totalPlays,
            distinctSongs = songs.size,
            activeDays = days.size,
            syntheticEvents = syntheticEvents,
            realEvents = realEvents,
            topSongs = topSongs,
            topArtists = topArtists,
            topAlbums = topAlbums,
            busiestDay = busiest,
        )
    }

    fun summarizeMoods(events: List<JournalPlayEvent>): JournalMoodSummary {
        val valid = normalize(events)
        data class Bucket(var plays: Int = 0, val songs: HashSet<String> = HashSet())
        val buckets = HashMap<String, Bucket>()
        var taggedPlays = 0
        var untaggedPlays = 0
        var taggedEvents = 0
        for (event in valid) {
            val plays = playsOf(event)
            val mood = normalizeMoodText(event.mood)
            if (mood.isBlank()) {
                untaggedPlays += plays
                continue
            }
            taggedEvents++
            taggedPlays += plays
            val bucket = buckets.getOrPut(mood) { Bucket() }
            bucket.plays += plays
            bucket.songs += event.songKey
        }
        val moods = buckets.map { (mood, value) ->
            JournalMoodBucket(mood, value.plays, value.songs.size)
        }.sortedWith(compareByDescending<JournalMoodBucket> { it.plays }.thenBy { it.mood })
        return JournalMoodSummary(
            moods = moods,
            taggedPlays = taggedPlays,
            untaggedPlays = untaggedPlays,
            taggedEvents = taggedEvents,
            totalEvents = valid.size,
        )
    }

    fun buildView(
        events: List<JournalPlayEvent>,
        nowMs: Long,
        days: Int,
        weeks: Int,
        year: Int,
        offsetMinutes: Int,
    ): JournalView {
        val valid = normalize(events)
        val timeline = buildDailyTimeline(valid, nowMs, days, offsetMinutes)
        val weekly = buildWeeklySummary(valid, nowMs, weeks, offsetMinutes)
        val timeOfDay = clusterByTimeOfDay(valid, offsetMinutes)
        val moods = summarizeMoods(valid)
        val review = buildYearReview(valid, year, offsetMinutes)
        val summary = summarize(valid)
        return JournalView(
            timeline = timeline,
            weekly = weekly,
            timeOfDay = timeOfDay,
            moods = moods,
            review = review,
            summary = summary,
            maxDailyPlays = timeline.maxOfOrNull { it.plays } ?: 0,
            year = year,
        )
    }

    fun buildShareText(view: JournalView?): String {
        if (view == null) return "听歌档案\n暂无记录"
        val summary = view.summary
        val review = view.review
        val lines = ArrayList<String>()
        lines += "${view.year} 年听歌档案"
        lines += "总播放 ${summary.totalPlays} 次 · 曲目 ${summary.distinctSongs} 首 · 活跃 ${review.activeDays} 天"
        if (summary.syntheticEvents > 0) {
            lines += "（其中 ${summary.syntheticEvents} 条为近似基线：时间点取最后一次播放，次数按历史累计）"
        }
        val topSongs = review.topSongs.take(5)
        if (topSongs.isEmpty()) {
            lines += "暂无记录"
        } else {
            topSongs.forEachIndexed { index, song ->
                lines += "${index + 1}. ${song.title} — ${song.artist}（${song.plays} 次）"
            }
        }
        return lines.joinToString("\n")
    }
}
