package com.yanmusic.engine.app

import java.time.Instant
import java.time.ZoneId

/**
 * 播放历史的日期分组标签。使用设备本地时区（与桌面 History.vue 的本地日期分组一致）；
 * 旧版本迁移来的记录没有时间戳（0），归入“较早”，不伪造日期。
 */
object HistoryDates {
    fun label(
        playedAtMs: Long,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (playedAtMs <= 0L) return "较早"
        val date = Instant.ofEpochMilli(playedAtMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when {
            date == today -> "今天"
            date == today.minusDays(1) -> "昨天"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日"
            else -> date.toString()
        }
    }
}
