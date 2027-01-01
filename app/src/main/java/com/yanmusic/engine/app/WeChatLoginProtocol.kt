package com.yanmusic.engine.app

import org.json.JSONObject
import java.net.URI
import java.security.SecureRandom

/** 微信 OAuth 换取结果。只保存在内存里用于当次酷狗开放平台登录，不落盘、不写日志。 */
data class WeChatOAuthTokens(
    val openId: String,
    val accessToken: String,
)

/** WXEntryActivity 通过 [WeChatAuthBus] 回传的授权结果。 */
data class WeChatAuthResult(
    val errCode: Int,
    val code: String?,
    val state: String?,
)

/**
 * 微信“移动应用”授权登录的纯协议层：
 *
 * 1. App 通过微信 OpenSDK `SendAuth` 拉起微信 App 授权（不扫码），微信回传 `code` 与 `state`；
 * 2. App 把 `code` 发给中转服务（[RELAY_PATH]），由中转服务用移动应用的 AppID/AppSecret
 *    调 `sns/oauth2/access_token` 换 `openid`/`access_token` 后只把结果返回 App；
 * 3. App 再按桌面 `server/module/login_openplat.js` 的语义调酷狗 `/v6/login_by_openplat`
 *    换取酷狗账号会话（见 [KugouProtocol.openPlatLoginBody]）。
 *
 * 本文件不包含任何 AppSecret、微信 access_token 或酷狗账号 token 的持久化逻辑。
 */
object WeChatLoginProtocol {
    const val SCOPE = "snsapi_userinfo"
    const val RELAY_PATH = "/wechat/exchange"
    const val ERR_USER_CANCEL = -2

    private val STATE_PATTERN = Regex("^[0-9a-f]{32}$")
    private val random = SecureRandom()

    /** 生成一次性的 OAuth state（32 位小写 hex），用于防 CSRF 与校验回传归属。 */
    fun newState(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun isValidState(state: String?): Boolean = state != null && STATE_PATTERN.matches(state)

    fun stateMatches(expected: String?, actual: String?): Boolean =
        !expected.isNullOrBlank() && !actual.isNullOrBlank() && expected == actual

    /**
     * 计算中转服务的 code 交换地址。
     * 只接受 HTTPS；为便于本机联调，额外放行 127.0.0.1 / localhost / [::1] 的 HTTP。
     */
    fun exchangeUrl(relayBaseUrl: String): String {
        val trimmed = relayBaseUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) throw KugouException("微信登录尚未配置中转服务地址")
        val candidate = if (trimmed.endsWith(RELAY_PATH)) trimmed else trimmed + RELAY_PATH
        val uri = try {
            URI(candidate)
        } catch (error: Exception) {
            throw KugouException("微信登录中转地址无效，请检查构建配置")
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        val loopback = host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        if (host.isNullOrBlank() || (scheme != "https" && !(scheme == "http" && loopback))) {
            throw KugouException("微信登录中转地址必须使用 HTTPS")
        }
        return candidate
    }

    fun exchangeRequestBody(code: String): JSONObject = JSONObject().put("code", code)

    /**
     * 解析中转服务响应。约定中转成功时返回顶层（或 `data` 内）`openid` 与 `access_token`；
     * 失败时返回 HTTP 非 2xx 或 `errcode`/`error` 字段。响应正文不写日志。
     */
    fun parseRelayResponse(httpStatus: Int, body: String): WeChatOAuthTokens {
        val root = runCatching { JSONObject(body) }.getOrElse {
            throw KugouException("微信授权验证失败，请稍后重试")
        }
        val errcode = root.optInt("errcode", 0).takeIf { it != 0 }
            ?: root.optInt("error_code", 0).takeIf { it != 0 }
        if (errcode != null) throw KugouException(relayErrorMessage(errcode))
        if (httpStatus !in 200..299) {
            val mapped = root.optString("error").ifBlank { root.optString("message") }
            throw KugouException(relayErrorText(mapped))
        }
        val data = root.optJSONObject("data") ?: root
        val openId = data.optString("openid").trim()
        val accessToken = data.optString("access_token").trim()
        if (openId.isBlank() || accessToken.isBlank()) {
            throw KugouException("微信授权验证失败，请稍后重试")
        }
        return WeChatOAuthTokens(openId = openId, accessToken = accessToken)
    }

    private fun relayErrorMessage(errcode: Int): String = when (errcode) {
        40029 -> "微信授权码无效或已过期，请重新登录"
        40163 -> "微信授权码已被使用，请重新登录"
        40125, 41008, 41004 -> "微信登录配置有误，请联系维护者"
        40164 -> "微信登录中转服务的 IP 不在白名单，请联系维护者"
        45009 -> "微信登录请求过于频繁，请稍后再试"
        else -> "微信授权验证失败，请稍后重试"
    }

    private fun relayErrorText(error: String): String = when (error) {
        "invalid_code" -> "微信授权码无效或已过期，请重新登录"
        "code_used" -> "微信授权码已被使用，请重新登录"
        "not_configured" -> "微信登录尚未配置，请联系维护者"
        "rate_limited" -> "微信登录请求过于频繁，请稍后再试"
        else -> "微信授权验证失败，请稍后重试"
    }

    /** 微信 OpenSDK 回调的 errCode（BaseResp.ErrCode）到用户可读文案；0 表示成功。 */
    fun sdkErrorText(errCode: Int): String? = when (errCode) {
        0 -> null
        -2 -> "已取消微信登录"
        -4 -> "已拒绝微信授权"
        -3 -> "微信授权发送失败，请重试"
        -1 -> "微信登录失败，请重试"
        else -> "微信登录失败（错误码 $errCode）"
    }

    fun sdkErrorCode(errCode: Int): Int = errCode
}
