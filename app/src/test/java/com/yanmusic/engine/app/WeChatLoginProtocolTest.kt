package com.yanmusic.engine.app

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 微信“移动应用”授权登录的纯协议测试：state 一次性校验、中转地址安全约束、
 * 中转响应/错误码映射，以及构建期配置判定。不访问网络、不包含真实 AppID/AppSecret。
 */
class WeChatLoginProtocolTest {
    @Test
    fun newStateIs32LowerHexAndUnique() {
        val first = WeChatLoginProtocol.newState()
        val second = WeChatLoginProtocol.newState()
        assertEquals(32, first.length)
        assertTrue(WeChatLoginProtocol.isValidState(first))
        assertTrue(WeChatLoginProtocol.isValidState(second))
        assertFalse(first == second)
        assertFalse(WeChatLoginProtocol.isValidState(first.uppercase()))
        assertFalse(WeChatLoginProtocol.isValidState(null))
        assertFalse(WeChatLoginProtocol.isValidState("short"))
    }

    @Test
    fun stateMustMatchExactly() {
        val state = WeChatLoginProtocol.newState()
        assertTrue(WeChatLoginProtocol.stateMatches(state, state))
        assertFalse(WeChatLoginProtocol.stateMatches(state, state + "0"))
        assertFalse(WeChatLoginProtocol.stateMatches(state, null))
        assertFalse(WeChatLoginProtocol.stateMatches(null, state))
        assertFalse(WeChatLoginProtocol.stateMatches("", ""))
    }

    @Test
    fun exchangeUrlRequiresHttpsExceptLoopback() {
        assertEquals(
            "https://relay.example.com/wechat/exchange",
            WeChatLoginProtocol.exchangeUrl("https://relay.example.com"),
        )
        assertEquals(
            "https://relay.example.com/wechat/exchange",
            WeChatLoginProtocol.exchangeUrl("https://relay.example.com/"),
        )
        assertEquals(
            "https://relay.example.com/wechat/exchange",
            WeChatLoginProtocol.exchangeUrl("https://relay.example.com/wechat/exchange"),
        )
        assertEquals(
            "http://127.0.0.1:8787/wechat/exchange",
            WeChatLoginProtocol.exchangeUrl("http://127.0.0.1:8787"),
        )
        assertEquals(
            "http://localhost:8787/wechat/exchange",
            WeChatLoginProtocol.exchangeUrl("http://localhost:8787/"),
        )
        assertFailsWith<KugouException> { WeChatLoginProtocol.exchangeUrl("http://relay.example.com") }
        assertFailsWith<KugouException> { WeChatLoginProtocol.exchangeUrl("") }
        assertFailsWith<KugouException> { WeChatLoginProtocol.exchangeUrl("ftp://relay.example.com") }
    }

    @Test
    fun exchangeRequestBodyCarriesOnlyCode() {
        val body = WeChatLoginProtocol.exchangeRequestBody("code-123")
        assertEquals("code-123", body.getString("code"))
        assertEquals(1, body.length())
    }

    @Test
    fun parseRelayResponseReadsTopLevelAndNestedData() {
        val top = WeChatLoginProtocol.parseRelayResponse(
            200,
            """{"openid":"oid-1","access_token":"token-1"}""",
        )
        assertEquals("oid-1", top.openId)
        assertEquals("token-1", top.accessToken)

        val nested = WeChatLoginProtocol.parseRelayResponse(
            200,
            """{"data":{"openid":"oid-2","access_token":"token-2"}}""",
        )
        assertEquals("oid-2", nested.openId)
        assertEquals("token-2", nested.accessToken)
    }

    @Test
    fun parseRelayResponseMapsErrors() {
        assertEquals(
            "微信授权码无效或已过期，请重新登录",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(400, """{"errcode":40029,"errmsg":"invalid code"}""")
            }.message,
        )
        assertEquals(
            "微信授权码已被使用，请重新登录",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(400, """{"error":"code_used"}""")
            }.message,
        )
        assertEquals(
            "微信登录配置有误，请联系维护者",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(200, """{"errcode":40125}""")
            }.message,
        )
        assertEquals(
            "微信登录请求过于频繁，请稍后再试",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(429, """{"error":"rate_limited"}""")
            }.message,
        )
        assertEquals(
            "微信登录尚未配置，请联系维护者",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(503, """{"error":"not_configured"}""")
            }.message,
        )
        assertEquals(
            "微信授权验证失败，请稍后重试",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(200, "not-json")
            }.message,
        )
        assertEquals(
            "微信授权验证失败，请稍后重试",
            assertFailsWith<KugouException> {
                WeChatLoginProtocol.parseRelayResponse(200, """{"openid":"only-openid"}""")
            }.message,
        )
    }

    @Test
    fun sdkErrorsAreMappedToReadableText() {
        assertNull(WeChatLoginProtocol.sdkErrorText(0))
        assertEquals("已取消微信登录", WeChatLoginProtocol.sdkErrorText(-2))
        assertEquals("已拒绝微信授权", WeChatLoginProtocol.sdkErrorText(-4))
        assertEquals("微信登录失败，请重试", WeChatLoginProtocol.sdkErrorText(-1))
        assertTrue(WeChatLoginProtocol.sdkErrorText(99).orEmpty().contains("99"))
    }

    @Test
    fun configRequiresAppIdAndRelayUrl() {
        assertFalse(WeChatConfig.fromBuild("", "https://relay.example.com").configured)
        assertFalse(WeChatConfig.fromBuild("wx123", "  ").configured)
        val config = WeChatConfig.fromBuild(" wx123 ", " https://relay.example.com ")
        assertTrue(config.configured)
        assertEquals("wx123", config.appId)
        assertEquals("https://relay.example.com", config.relayUrl)
    }
}
