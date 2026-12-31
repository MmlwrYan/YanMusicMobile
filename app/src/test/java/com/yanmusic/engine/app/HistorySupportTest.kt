package com.yanmusic.engine.app

import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals

class HistorySupportTest {
    @Test
    fun historyDatesUseLocalZoneAndKeepLegacyRecordsUndated() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = Instant.parse("2026-12-31T04:00:00Z").toEpochMilli() // 本地 12:00
        assertEquals("今天", HistoryDates.label(now - 3_600_000L, now, zone))
        assertEquals(
            "昨天",
            HistoryDates.label(Instant.parse("2026-12-30T04:00:00Z").toEpochMilli(), now, zone),
        )
        assertEquals(
            "12月20日",
            HistoryDates.label(Instant.parse("2026-12-20T04:00:00Z").toEpochMilli(), now, zone),
        )
        assertEquals(
            "2025-12-20",
            HistoryDates.label(Instant.parse("2025-12-20T04:00:00Z").toEpochMilli(), now, zone),
        )
        assertEquals("较早", HistoryDates.label(0L, now, zone))
    }
}
