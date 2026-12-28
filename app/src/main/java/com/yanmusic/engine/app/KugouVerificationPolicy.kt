package com.yanmusic.engine.app

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 安全验证容器的 URL 策略。
 *
 * 只接受酷狗官方域名上的 HTTPS 页面；不解析任意 scheme，也不把 eventid 直接拼进可执行内容。
 */
internal object KugouVerificationPolicy {
    const val TIMEOUT_MS = 180_000L

    private val eventIdPattern = Regex("[A-Za-z0-9_-]{6,180}")

    fun officialPageUrl(eventId: String): String? {
        val id = eventId.trim()
        if (!eventIdPattern.matches(id)) return null
        return "https://h5.kugou.com/apps/verify/dist/#/index/$id"
    }

    fun isAllowedUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https" || parsed.port != 443) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        val host = parsed.host.lowercase()
        return host == "kugou.com" || host.endsWith(".kugou.com")
    }

    fun hostOf(url: String): String =
        url.toHttpUrlOrNull()?.host?.lowercase() ?: "非 HTTPS 地址"
}
