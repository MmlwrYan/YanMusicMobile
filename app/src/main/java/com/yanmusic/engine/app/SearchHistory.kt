package com.yanmusic.engine.app

import org.json.JSONArray

/**
 * 搜索历史规则，与桌面 `settingStore.addToSearchHistory / removeFromSearchHistory` 对齐：
 * - 去首尾空白后非空才记录；
 * - 新词去重后放到最前，最多保留 [MAX_ITEMS] 条；
 * - 以 JSON 数组字符串存入 DataStore（`yan_music_settings` 的 `search_history`）。
 */
object SearchHistory {
    const val MAX_ITEMS = 20

    fun normalize(keyword: String): String = keyword.trim()

    fun add(history: List<String>, keyword: String): List<String> {
        val normalized = normalize(keyword)
        if (normalized.isBlank()) return history
        return (listOf(normalized) + history.filterNot { it == normalized }).take(MAX_ITEMS)
    }

    fun remove(history: List<String>, keyword: String): List<String> {
        val normalized = normalize(keyword)
        return history.filterNot { it == normalized }
    }

    fun encode(history: List<String>): String {
        val array = JSONArray()
        history.forEach { array.put(it) }
        return array.toString()
    }

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<String>()
        for (i in 0 until parsed.length()) {
            val value = normalize(parsed.optString(i))
            if (value.isBlank() || result.contains(value)) continue
            result += value
            if (result.size >= MAX_ITEMS) break
        }
        return result
    }
}
