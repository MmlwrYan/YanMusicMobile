package com.yanmusic.engine.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** 个人中心账号档案的格式化逻辑，对齐桌面 `Profile.vue` 的 `formatLeLing` / `formatDuration`。 */
class ProfileArchiveFormatTest {
    @Test
    fun listenAgeFormatsYearsMonthsAndDays() {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val day = 86400L
        assertEquals("未知", formatListenAge(0L))
        assertEquals("未知", formatListenAge(-5L))
        assertEquals("0 天", formatListenAge(nowSeconds))
        assertEquals("10 天", formatListenAge(nowSeconds - 10 * day))
        assertEquals("2 个月", formatListenAge(nowSeconds - 70 * day))
        assertEquals("3 年", formatListenAge(nowSeconds - 1100 * day))
    }

    @Test
    fun listenMinutesFormatsHoursAndMinutes() {
        assertEquals("0 小时", formatListenMinutes(0L))
        assertEquals("45 分钟", formatListenMinutes(45L))
        assertEquals("60 分钟", formatListenMinutes(60L))
        assertEquals("1 小时 1 分钟", formatListenMinutes(61L))
        assertEquals("12 小时 5 分钟", formatListenMinutes(725L))
    }

    @Test
    fun profileDefaultsAreSafeForMissingFields() {
        val profile = KugouProfile(
            userId = 1L,
            nickname = "n",
            avatarUrl = "",
            vipType = 0,
        )
        assertEquals(0, profile.level)
        assertEquals(0, profile.follows)
        assertEquals(0, profile.fans)
        assertEquals(0, profile.visitors)
        assertEquals(-1, profile.gender)
        assertEquals(0L, profile.rtime)
        assertEquals(0L, profile.listenMinutes)
        assertEquals("", profile.province)
        assertEquals("", profile.city)
        assertEquals("", profile.signature)
    }
}
