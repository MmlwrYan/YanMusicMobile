package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset

/**
 * 每日 VIP 权益相关的纯解析与日期逻辑。日期边界按服务器时间换算到北京时间（UTC+8），
 * 不使用设备本地时区或 UTC 日期；所有解析都容忍上游字段为字符串/数字的不同形态。
 */
internal object VipProtocol {
    private val datePattern = Regex("^\\d{4}-\\d{2}-\\d{2}")
    private val shanghaiOffset = ZoneOffset.ofHours(8)

    fun formatShanghaiDate(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atOffset(shanghaiOffset).toLocalDate().toString()

    /** 上游时间戳可能是秒或毫秒；必须为正数。 */
    fun parseServerNowMs(root: JSONObject): Long? {
        val data = root.opt("data")
        val sources = buildList {
            if (data is JSONObject) add(data)
            add(root)
        }
        val keys = listOf("now", "time", "timestamp", "server_time", "serverTime")
        for (source in sources) {
            for (key in keys) {
                val value = source.opt(key) ?: continue
                val number = when (value) {
                    is Number -> value.toLong()
                    is String -> value.trim().toLongOrNull()
                    else -> null
                } ?: continue
                if (number <= 0L) continue
                return if (number > 1_000_000_000_000L) number else number * 1000L
            }
        }
        if (data is Number) {
            val raw = data.toLong()
            if (raw > 0L) return if (raw > 1_000_000_000_000L) raw else raw * 1000L
        }
        if (data is String) {
            val raw = data.trim().toLongOrNull()
            if (raw != null && raw > 0L) {
                return if (raw > 1_000_000_000_000L) raw else raw * 1000L
            }
        }
        return null
    }

    fun parseMonthRecord(root: JSONObject): Set<String> {
        val data = root.opt("data")
        val list: JSONArray = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("list")
                ?: data.optJSONArray("records")
                ?: data.optJSONArray("days")
            else -> root.optJSONArray("list")
        } ?: return emptySet()
        val days = linkedSetOf<String>()
        for (index in 0 until list.length()) {
            val item = list.opt(index) ?: continue
            val value = when (item) {
                is JSONObject -> item.opt("day")
                    ?: item.opt("date")
                    ?: item.opt("receive_day")
                    ?: item.opt("receiveDay")
                else -> item
            }
            normalizeDay(value)?.let(days::add)
        }
        return days
    }

    fun parseVipDetail(root: JSONObject): List<VipSubscription> {
        val data = root.opt("data")
        val list: JSONArray = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("busi_vip")
                ?: data.optJSONArray("list")
                ?: data.optJSONArray("vip_list")
            else -> root.optJSONArray("busi_vip")
        } ?: return emptyList()
        val subscriptions = ArrayList<VipSubscription>(list.length())
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val type = item.optString("product_type")
                .ifBlank { item.optString("productType") }
                .lowercase()
            if (type != "tvip" && type != "svip") continue
            val active = item.optInt("is_vip", 0) == 1 || item.optBoolean("is_vip", false)
            subscriptions += VipSubscription(
                productType = type,
                active = active,
                beginTime = optText(item, "vip_begin_time", "begin_time", "beginTime"),
                endTime = optText(item, "vip_end_time", "end_time", "endTime"),
            )
        }
        return subscriptions
    }

    fun parseActionResult(root: JSONObject, upgrade: Boolean): VipActionResult {
        val status = root.optInt("status", 0)
        val code = when {
            root.has("error_code") -> root.optInt("error_code")
            root.has("errcode") -> root.optInt("errcode")
            else -> null
        }
        val alreadyActive = upgrade && code == 297002
        val success = status == 1 || alreadyActive
        val message = listOf("error", "message", "msg", "error_msg")
            .map { root.optString(it) }
            .firstOrNull { it.isNotBlank() }
            ?.let { DiagnosticsRedactor.sanitize(it, 140) }
        return VipActionResult(
            success = success,
            errorCode = code,
            message = message,
            alreadyActive = alreadyActive,
        )
    }

    private fun optText(item: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!item.has(key) || item.isNull(key)) continue
            val text = item.opt(key)?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && text != "null") return text
        }
        return ""
    }

    private fun normalizeDay(value: Any?): String? {
        return when (value) {
            is Number -> numericDay(value.toLong())
            is String -> {
                val text = value.trim()
                when {
                    datePattern.containsMatchIn(text) -> text.take(10)
                    else -> text.toLongOrNull()?.let(::numericDay)
                }
            }
            else -> null
        }
    }

    private fun numericDay(number: Long): String? = when {
        number > 1_000_000_000_000L -> formatShanghaiDate(number)
        number > 1_000_000_000L -> formatShanghaiDate(number * 1000L)
        number in 19000101L..99991231L -> {
            val text = number.toString()
            "${text.substring(0, 4)}-${text.substring(4, 6)}-${text.substring(6, 8)}"
        }
        else -> null
    }
}
