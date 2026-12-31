package com.yanmusic.engine.app

import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HistoryStatsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-12-31T04:00:00Z").toEpochMilli() // 本地 2026-12-31 12:00

    private fun track(
        id: String,
        artist: String,
        album: String,
        durationMs: Long,
    ) = Track(id = id, title = "歌曲$id", artist = artist, album = album, durationMs = durationMs, hash = id)

    @Test
    fun aggregatesMatchDesktopHistorySemantics() {
        val entries = listOf(
            HistoryEntry(track("A", "歌手甲", "专辑A", 200_000L), now - 3_600_000L, 3),
            HistoryEntry(track("B", "歌手甲、歌手乙", "专辑A", 180_000L), now - 86_400_000L, 1),
            HistoryEntry(track("C", "", "", 60_000L), Instant.parse("2026-12-20T04:00:00Z").toEpochMilli(), 2),
            HistoryEntry(track("D", "无名", "", 100_000L), 0L, 1),
        )
        val stats = HistoryStatsCalculator.compute(entries, now, zone)

        assertEquals(4, stats.totalSongs)
        assertEquals(7, stats.totalPlays)
        assertEquals(1_000L, stats.estimatedSeconds)
        assertEquals(2, stats.replayedSongs)
        assertEquals(3, stats.activeDays)
        assertEquals(12, stats.spanDays)
        assertEquals("12月31日 11:00", stats.latestPlayedLabel)

        // 近 7 天按最后播放日期统计曲目数：今天 A=1，昨天 B=1，其他 0。
        assertEquals(7, stats.recentDays.size)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 1), stats.recentDays.map { it.value })
        assertEquals("今天", stats.recentDays.last().label)
        assertEquals("12/31", stats.recentDays.last().dateLabel)
        assertEquals("周三", stats.recentDays[5].label)
        assertEquals(1f, stats.recentDays.last().ratio)

        // 时段：A=上午，B/C=下午，旧记录（时间 0）不参与。
        assertEquals(listOf("凌晨", "上午", "下午", "夜晚"), stats.timeBuckets.map { it.label })
        assertEquals(listOf(0, 1, 2, 0), stats.timeBuckets.map { it.value })
        assertEquals(0.5f, stats.timeBuckets[1].ratio)
        assertEquals(1f, stats.timeBuckets[2].ratio)

        // 歌手按累计次数：歌手甲 4 次/2 首；组合歌手拆分；空歌手归为未知歌手。
        assertEquals("歌手甲", stats.topArtists.first().name)
        assertEquals(4, stats.topArtists.first().plays)
        assertEquals(2, stats.topArtists.first().songs)
        assertEquals(2, stats.topArtists.first { it.name == "未知歌手" }.plays)
        assertEquals(1, stats.topArtists.first { it.name == "歌手乙" }.plays)

        // 专辑：专辑A 4 次，未知专辑 3 次。
        val topAlbum = assertNotNull(stats.topAlbum)
        assertEquals("专辑A", topAlbum.name)
        assertEquals(4, topAlbum.plays)
        assertEquals(2, topAlbum.songs)

        // 高频歌曲按次数降序，再按最后播放时间降序。
        assertEquals(listOf("A", "C", "B", "D"), stats.topSongs.map { it.track.id })
        assertEquals("12月31日 11:00", stats.topSongs.first().lastPlayedLabel)
        assertEquals("未知", stats.topSongs.last().lastPlayedLabel)

        // 4 张统计卡片的文案与桌面一致。
        assertEquals(listOf("累计播放", "估算时长", "活跃天数", "复听占比"), stats.cards.map { it.label })
        assertEquals(listOf("7", "17 分钟", "3 天", "50%"), stats.cards.map { it.value })
        assertEquals("4 首本地历史", stats.cards[0].caption)
        assertEquals("按歌曲时长与次数估算", stats.cards[1].caption)
        assertEquals("覆盖最近 12 天", stats.cards[2].caption)
        assertEquals("2 首听过多次", stats.cards[3].caption)
    }

    @Test
    fun emptyHistoryAndDurationFormattingStayHonest() {
        val stats = HistoryStatsCalculator.compute(emptyList(), now, zone)
        assertEquals(0, stats.totalSongs)
        assertEquals(0, stats.totalPlays)
        assertEquals(0L, stats.estimatedSeconds)
        assertEquals(0, stats.activeDays)
        assertEquals(0, stats.spanDays)
        assertTrue(stats.topArtists.isEmpty())
        assertTrue(stats.topSongs.isEmpty())
        assertEquals(null, stats.topAlbum)
        assertEquals("0 分钟", stats.cards[1].value)
        assertEquals("0%", stats.cards[3].value)
        assertEquals("暂无日期记录", stats.cards[2].caption)
        assertEquals("未知", stats.latestPlayedLabel)
        assertTrue(stats.timeBuckets.all { it.value == 0 && it.ratio == 0f })

        assertEquals("0 分钟", HistoryStatsCalculator.formatListenDuration(0L))
        assertEquals("1 分钟", HistoryStatsCalculator.formatListenDuration(30L))
        assertEquals("59 分钟", HistoryStatsCalculator.formatListenDuration(59 * 60L))
        assertEquals("1.0 小时", HistoryStatsCalculator.formatListenDuration(3_600L))
        assertEquals("10 小时", HistoryStatsCalculator.formatListenDuration(36_000L))
        assertEquals("4.2 天", HistoryStatsCalculator.formatListenDuration(100 * 3_600L))
        assertEquals("1,234", HistoryStatsCalculator.formatCompactNumber(1_234))
    }
}
