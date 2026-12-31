package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VipProtocolTest {
    @Test
    fun shanghaiDateUsesUtc8BoundaryNotUtcOrLocal() {
        assertEquals(
            "2026-12-31",
            VipProtocol.formatShanghaiDate(Instant.parse("2026-12-31T15:59:59Z").toEpochMilli()),
        )
        assertEquals(
            "2027-01-01",
            VipProtocol.formatShanghaiDate(Instant.parse("2026-12-31T16:00:00Z").toEpochMilli()),
        )
    }

    @Test
    fun serverTimeAcceptsSecondsMillisecondsAndNestedFields() {
        assertEquals(
            1_700_000_000_000L,
            VipProtocol.parseServerNowMs(JSONObject().put("data", JSONObject().put("now", 1_700_000_000L))),
        )
        assertEquals(
            1_700_000_000_000L,
            VipProtocol.parseServerNowMs(JSONObject().put("data", 1_700_000_000_000L)),
        )
        assertEquals(
            1_700_000_000_000L,
            VipProtocol.parseServerNowMs(JSONObject().put("data", JSONObject().put("server_time", "1700000000"))),
        )
        assertEquals(
            1_700_000_000_000L,
            VipProtocol.parseServerNowMs(JSONObject().put("timestamp", 1_700_000_000_000L)),
        )
        assertNull(VipProtocol.parseServerNowMs(JSONObject()))
        assertNull(VipProtocol.parseServerNowMs(JSONObject().put("data", JSONObject().put("now", 0))))
    }

    @Test
    fun monthRecordAcceptsStringEpochAndCompactDayForms() {
        val epochMs = Instant.parse("2026-12-28T04:00:00Z").toEpochMilli()
        val list = JSONArray()
            .put(JSONObject().put("day", "2026-12-31"))
            .put(JSONObject().put("date", "2026-12-30"))
            .put(JSONObject().put("day", 20261229))
            .put(JSONObject().put("receive_day", epochMs))
            .put(JSONObject().put("day", ""))
        val days = VipProtocol.parseMonthRecord(
            JSONObject().put("status", 1).put("data", JSONObject().put("list", list)),
        )
        assertEquals(setOf("2026-12-31", "2026-12-30", "2026-12-29", "2026-12-28"), days)
        assertTrue(VipProtocol.parseMonthRecord(JSONObject()).isEmpty())
    }

    @Test
    fun vipDetailKeepsOnlyTvipAndSvipWithActiveFlags() {
        val busi = JSONArray()
            .put(JSONObject()
                .put("product_type", "tvip")
                .put("is_vip", 1)
                .put("vip_begin_time", "2026-12-31 00:00:00")
                .put("vip_end_time", "2027-01-01 00:00:00"))
            .put(JSONObject().put("product_type", "dvip").put("is_vip", 1))
            .put(JSONObject().put("product_type", "svip").put("is_vip", 0))
            .put(JSONObject()
                .put("product_type", "svip")
                .put("is_vip", 1)
                .put("vip_begin_time", "2026-12-31 00:00:00")
                .put("vip_end_time", "2027-01-07 00:00:00"))
        val subscriptions = VipProtocol.parseVipDetail(
            JSONObject().put("status", 1).put("data", JSONObject().put("busi_vip", busi)),
        )
        assertEquals(3, subscriptions.size)
        val tvip = subscriptions.first { it.productType == "tvip" }
        assertTrue(tvip.active)
        assertEquals("2027-01-01 00:00:00", tvip.endTime)
        val svip = subscriptions.filter { it.productType == "svip" }
        assertEquals(1, svip.count { it.active })
        assertEquals(1, svip.count { !it.active })
        assertTrue(VipProtocol.parseVipDetail(JSONObject()).isEmpty())
    }

    @Test
    fun claimAndUpgradeResultsFollowDesktopSemantics() {
        val claimed = VipProtocol.parseActionResult(JSONObject().put("status", 1), upgrade = false)
        assertTrue(claimed.success)
        assertFalse(claimed.alreadyActive)

        val claimFailure = VipProtocol.parseActionResult(
            JSONObject().put("status", 0).put("error_code", 297002).put("error", "今日已领取"),
            upgrade = false,
        )
        assertFalse(claimFailure.success)
        assertFalse(claimFailure.alreadyActive)
        assertEquals(297002, claimFailure.errorCode)
        assertEquals("今日已领取", claimFailure.message)

        val upgraded = VipProtocol.parseActionResult(JSONObject().put("status", 1), upgrade = true)
        assertTrue(upgraded.success)
        assertFalse(upgraded.alreadyActive)

        val already = VipProtocol.parseActionResult(
            JSONObject().put("status", 0).put("error_code", 297002),
            upgrade = true,
        )
        assertTrue(already.success)
        assertTrue(already.alreadyActive)

        val failed = VipProtocol.parseActionResult(
            JSONObject().put("status", 0).put("error_code", 297003).put("msg", "暂无资格"),
            upgrade = true,
        )
        assertFalse(failed.success)
        assertFalse(failed.alreadyActive)
        assertEquals("暂无资格", failed.message)
    }

    @Test
    fun expireTextMatchesDesktopRemainingTimeSemantics() {
        val now = Instant.parse("2026-12-30T04:00:00Z").toEpochMilli() // 北京时间 12:00
        assertEquals("1天后到期", VipProtocol.expireText("2026-12-31 23:59:59", now))
        assertEquals("1小时后到期", VipProtocol.expireText("2026-12-30 13:30:00", now))
        assertEquals("30分钟后到期", VipProtocol.expireText("2026-12-30 12:30:00", now))
        assertEquals("已过期", VipProtocol.expireText("2026-12-29 12:00:00", now))
        assertNull(VipProtocol.expireText("not-a-date", now))
        assertNull(VipProtocol.expireText("", now))
        val threeDaysSec = (now + 3L * 86_400_000L) / 1000L
        assertEquals("3天后到期", VipProtocol.expireText(threeDaysSec.toString(), now))
    }
}
