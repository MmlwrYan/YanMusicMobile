package com.yanmusic.engine.app

import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JournalCalculatorTest {
    private val offset = 480 // UTC+8
    private val now = Instant.parse("2026-12-31T04:00:00Z").toEpochMilli() // 本地 2026-12-31 12:00

    private fun event(
        id: String,
        songKey: String,
        title: String,
        artist: String,
        album: String = "",
        playedAt: String,
        synthetic: Boolean = false,
        baselinePlayCount: Int = 0,
        mood: String = "",
    ) = JournalPlayEvent(
        id = id,
        songKey = songKey,
        title = title,
        artist = artist,
        album = album,
        playedAtMs = Instant.parse(playedAt).toEpochMilli(),
        synthetic = synthetic,
        baselinePlayCount = baselinePlayCount,
        mood = mood,
    )

    private fun sampleEvents() = listOf(
        event(
            id = "baseline:kugou:a:1",
            songKey = "kugou:a",
            title = "甲歌",
            artist = "歌手甲",
            album = "专辑A",
            playedAt = "2026-12-30T04:00:00Z",
            synthetic = true,
            baselinePlayCount = 3,
        ),
        event(
            id = "kugou:a:2",
            songKey = "kugou:a",
            title = "甲歌",
            artist = "歌手甲",
            album = "专辑A",
            playedAt = "2026-12-31T03:00:00Z",
        ),
        event(
            id = "kugou:b:3",
            songKey = "kugou:b",
            title = "乙歌",
            artist = "歌手乙",
            album = "专辑B",
            playedAt = "2026-12-31T01:00:00Z",
            mood = " 专注 ",
        ),
    )

    @Test
    fun summaryAndMoodsWeightSyntheticBaselineCorrectly() {
        val summary = JournalCalculator.summarize(sampleEvents())
        assertEquals(5, summary.totalPlays)
        assertEquals(2, summary.distinctSongs)
        assertEquals(1, summary.syntheticEvents)
        assertEquals(2, summary.realEvents)

        val moods = JournalCalculator.summarizeMoods(sampleEvents())
        assertEquals(1, moods.taggedEvents)
        assertEquals(1, moods.taggedPlays)
        assertEquals(4, moods.untaggedPlays)
        assertEquals(3, moods.totalEvents)
        assertEquals(listOf("专注"), moods.moods.map { it.mood })
        assertEquals(1, moods.moods[0].plays)
        assertEquals(1, moods.moods[0].distinctSongs)
    }

    @Test
    fun timelineAndTimeOfDayUseLocalOffsetAndMarkSyntheticDays() {
        val view = JournalCalculator.buildView(sampleEvents(), now, 7, 2, 2026, offset)
        assertEquals(7, view.timeline.size)
        assertEquals("2026-12-25", view.timeline.first().dayKey)
        assertEquals("2026-12-31", view.timeline.last().dayKey)
        assertEquals(listOf(0, 0, 0, 0, 0, 3, 2), view.timeline.map { it.plays })
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 2), view.timeline.map { it.distinctSongs })
        assertTrue(view.timeline[5].hasSynthetic)
        assertFalse(view.timeline[6].hasSynthetic)
        assertEquals(3, view.maxDailyPlays)

        // 3 次基线的最后播放时间在本地 12:00 → 下午；两首真实播放都在上午。
        assertEquals(
            listOf("深夜", "清晨", "上午", "下午", "傍晚", "夜晚"),
            view.timeOfDay.map { it.label },
        )
        assertEquals(listOf(0, 0, 2, 3, 0, 0), view.timeOfDay.map { it.plays })
        assertEquals(2, view.timeOfDay.first { it.id == "morning" }.distinctSongs)
        assertEquals(1, view.timeOfDay.first { it.id == "afternoon" }.distinctSongs)
    }

    @Test
    fun weeklyWindowsAreEpochAlignedSevenDayBlocks() {
        val weekly = JournalCalculator.buildWeeklySummary(sampleEvents(), now, 2, offset)
        assertEquals(2, weekly.size)
        assertEquals(5, weekly.sumOf { it.plays })
        assertEquals(2, weekly.last().distinctSongs)
        for (week in weekly) {
            assertTrue(week.label.contains(" ~ "))
            assertEquals(6L, LocalDate.parse(week.endDayKey).toEpochDay() - LocalDate.parse(week.startDayKey).toEpochDay())
        }
    }

    @Test
    fun yearReviewRanksSongsArtistsAlbumsAndBusiestDay() {
        val review = JournalCalculator.buildYearReview(sampleEvents(), 2026, offset)
        assertEquals(2026, review.year)
        assertEquals(5, review.totalPlays)
        assertEquals(2, review.distinctSongs)
        assertEquals(2, review.activeDays)
        assertEquals(1, review.syntheticEvents)
        assertEquals(2, review.realEvents)
        assertEquals(listOf("甲歌", "乙歌"), review.topSongs.map { it.title })
        assertEquals(listOf(4, 1), review.topSongs.map { it.plays })
        assertEquals(listOf("歌手甲", "歌手乙"), review.topArtists.map { it.artist })
        assertEquals(listOf("专辑A", "专辑B"), review.topAlbums.map { it.album })
        assertEquals(JournalBusiestDay("2026-12-30", 3), review.busiestDay)
        assertEquals(0, JournalCalculator.buildYearReview(sampleEvents(), 2025, offset).totalPlays)
        assertEquals(null, JournalCalculator.buildYearReview(emptyList(), 2026, offset).busiestDay)
    }

    @Test
    fun shareTextDeclaresBaselineAndNeverInvventsData() {
        val view = JournalCalculator.buildView(sampleEvents(), now, 7, 2, 2026, offset)
        val text = JournalCalculator.buildShareText(view)
        assertEquals(
            """
            2026 年听歌档案
            总播放 5 次 · 曲目 2 首 · 活跃 2 天
            （其中 1 条为近似基线：时间点取最后一次播放，次数按历史累计）
            1. 甲歌 — 歌手甲（4 次）
            2. 乙歌 — 歌手乙（1 次）
            """.trimIndent(),
            text,
        )
        val empty = JournalCalculator.buildView(emptyList(), now, 7, 2, 2026, offset)
        assertTrue(JournalCalculator.buildShareText(empty).contains("暂无记录"))
        assertEquals("听歌档案\n暂无记录", JournalCalculator.buildShareText(null))
        assertEquals(0, empty.summary.totalPlays)
        assertEquals(7, empty.timeline.size)
        assertEquals(2, empty.weekly.size)
        assertEquals(6, empty.timeOfDay.size)
    }

    @Test
    fun normalizationAndMoodEditingAreIdempotentAndHonest() {
        val original = sampleEvents()
        val duplicated = JournalCalculator.normalize(original + original.first())
        assertEquals(3, duplicated.size)
        assertEquals(listOf("kugou:a:2", "kugou:b:3", "baseline:kugou:a:1"), duplicated.map { it.id })

        val appended = JournalCalculator.append(original, original.first())
        assertEquals(3, appended.size)

        val mooded = JournalCalculator.applyMood(original, "kugou:b:3", " 很专注\u0000  ")
        assertEquals("很专注", mooded.first { it.id == "kugou:b:3" }.mood)
        val cleared = JournalCalculator.applyMood(mooded, "kugou:b:3", "   ")
        assertEquals("", cleared.first { it.id == "kugou:b:3" }.mood)
        assertEquals("x".repeat(24), JournalCalculator.normalizeMoodText("x".repeat(30)))
        assertTrue(JournalCalculator.MOOD_PRESETS.contains("专注"))

        val track = Track(id = "kugou:a", title = "甲歌", artist = "歌手甲", album = "专辑A", durationMs = 245_000, hash = "a")
        val event = JournalCalculator.createPlayEvent(track, now)!!
        assertEquals("kugou:a:$now", event.id)
        assertEquals("kugou:a", event.songKey)
        assertEquals(245, event.durationSec)
        assertFalse(event.synthetic)

        val history = listOf(
            HistoryEntry(track, playedAtMs = now, playCount = 3),
            HistoryEntry(track.copy(id = "kugou:c"), playedAtMs = 0L, playCount = 2),
        )
        val baseline = JournalCalculator.synthesizeBaselineEvents(history)
        assertEquals(1, baseline.size)
        assertTrue(baseline[0].synthetic)
        assertEquals(3, baseline[0].baselinePlayCount)
        assertEquals("baseline:kugou:a:$now", baseline[0].id)
    }
}
