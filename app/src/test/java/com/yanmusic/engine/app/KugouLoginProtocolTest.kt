package com.yanmusic.engine.app

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 固定向量来自桌面 YanMusic server/util 的 CryptoJS/node-forge 实现（process.env.platform=lite），
 * 输入全是测试假数据；用于保证 Android 直连登录的密文、pk、t1/t2/p3 与桌面服务端一致。
 * 向量本身不包含任何真实账号 token。
 */
class KugouLoginProtocolTest {
    private val now = 1_700_000_000_000L
    private val aesKey = "abcdefghijklmnop"
    private val device = KugouDevice(
        guid = "guid-test-0001",
        mid = "mid-test",
        dev = "DEVICE01",
        mac = "02:00:00:00:00:00",
        webgl = "1",
        dfid = "dfid-test",
    )

    private val pkUpper =
        "01778864A125157E414221798414E0A9D5D01485360EA935894E901D32D3468FCEC78757AE3655A3E68546DE6E7D52FB0AACBAB88A8244639B59B7479B26222C6B1D40B34E03C82F83E6507FF8262D079D39A35E3AC35A3A722DA22FDBADEBCC4301329AE3C3C8E7F34A5BDE059564F5C8DE8FE17E3A4DACD3F9C239DDB88322"
    private val pkLower = pkUpper.lowercase()

    @Test
    fun aesCbcHexMatchesDesktopVectors() {
        val smsPlain = """{"mobile":"13800138000","code":"123456"}"""
        assertEquals(
            "c6dac6892d9b32a77fc2f9ada5c749b10f7fd9c0bb00920206732a534aaca71c6271382834f86dffa884cd12b1542c24",
            KugouProtocol.aesCbcEncryptHex(smsPlain, aesKey),
        )
        assertEquals(smsPlain, KugouProtocol.aesCbcDecryptHex(
            "c6dac6892d9b32a77fc2f9ada5c749b10f7fd9c0bb00920206732a534aaca71c6271382834f86dffa884cd12b1542c24",
            aesKey,
        ))
        assertEquals(
            "7586bc68c78aa9b94609abd54a220dbe",
            KugouProtocol.loginRandomT1(now),
        )
        assertEquals(
            "1c7553c99e74dcdf94cd2c36e02c24f5264a604c1369ae7ae7d4890b5cb966742046dc8ff789d6a7614ae50e6cf8aa9727afcad9c7e1a07b41bc62de5e0e0ed108d7e79ab6ca555a97f84757fdefd823e2a4c7c072248480769314aae74ac2eb",
            KugouProtocol.loginRandomT2(device, now),
        )
    }

    @Test
    fun rsaPkAndSignParamsKeyMatchDesktop() {
        assertEquals(pkUpper, KugouProtocol.loginPk(now, aesKey, uppercase = true))
        assertEquals(pkLower, KugouProtocol.loginPk(now, aesKey, uppercase = false))
        assertEquals("d0ea4884a9807886a7c7e582cda713fa", KugouProtocol.signParamsKey(now.toString()))
        assertEquals(
            "71d7972d8b00ba9a8c0228465243f08b",
            KugouProtocol.aesCbcEncryptHex("{}", aesKey),
        )
    }

    @Test
    fun smsLoginPayloadContainsEncryptedCredentialsOnly() {
        val payload = KugouProtocol.smsLoginBody(device, "13800138000", "123456", now, aesKey)
        val body = payload.body
        assertEquals(1, body.getInt("plat"))
        assertEquals(1, body.getInt("support_multi"))
        assertEquals("13*****0", body.getString("mobile"))
        assertEquals("c6dac6892d9b32a77fc2f9ada5c749b10f7fd9c0bb00920206732a534aaca71c6271382834f86dffa884cd12b1542c24", body.getString("params"))
        assertEquals(pkUpper, body.getString("pk"))
        assertEquals("7586bc68c78aa9b94609abd54a220dbe", body.getString("t1"))
        assertEquals("d0ea4884a9807886a7c7e582cda713fa", body.getString("key"))
        assertEquals("dfid-test", body.getString("dfid"))
        assertEquals("DEVICE01", body.getString("dev"))
        assertEquals("5f0b7c4", body.getString("gitversion"))
        assertEquals(now, body.getLong("clienttime_ms"))
        assertFalse(body.toString().contains("13800138000"))
        assertFalse(body.getString("params").contains("123456"))
        assertEquals(
            """{"mobile":"13800138000","code":"123456"}""",
            KugouProtocol.aesCbcDecryptHex(body.getString("params"), aesKey),
        )
        assertEquals(aesKey, payload.aesKey)
    }

    @Test
    fun passwordPayloadMatchesDesktopVector() {
        val payload = KugouProtocol.passwordLoginBody(
            device, "test-user", "hunter2", now, aesKey,
        )
        val body = payload.body
        assertEquals(
            "5a2903e3cb72825fece8e233f7b424d27974204542f55ed28dcc6893f6754e6a89dc559a922246ab2a1561db9960262deed8434ad9f20bd168c08edf1a143819",
            body.getString("params"),
        )
        assertEquals(pkUpper, body.getString("pk"))
        assertEquals("test-user", body.getString("username"))
        assertEquals("DEVICE01", body.getString("dev"))
        assertEquals("MCwwLDAsMCwwLDAsMCwwLDA=", body.getString("t3"))
        assertTrue(body.getString("t1").startsWith("562a6f12a6e8"))
        assertTrue(body.getString("t2").startsWith("31c4daf4cf48"))
        assertFalse(body.toString().contains("hunter2"))
        assertEquals(
            """{"pwd":"hunter2","code":"","clienttime_ms":1700000000000}""",
            KugouProtocol.aesCbcDecryptHex(body.getString("params"), aesKey),
        )
    }

    @Test
    fun tokenPayloadMatchesDesktopVector() {
        val payload = KugouProtocol.tokenLoginBody(device, "test-token", 42L, now, aesKey)
        val body = payload.body
        assertEquals(
            "8cf37af717d09934ee6ed8faea07ba7163e8b1a89d82e00c04249d4c4acbf758ccaf0456f64ee9b55435f8376bc10a3f",
            body.getString("p3"),
        )
        assertEquals("71d7972d8b00ba9a8c0228465243f08b", body.getString("params"))
        assertEquals(pkLower, body.getString("pk"))
        assertEquals(42L, body.getLong("userid"))
        assertEquals(1, body.getInt("plat"))
        assertEquals("dfid-test", body.getString("dfid"))
        assertEquals("DEVICE01", body.getString("dev"))
        assertFalse(body.toString().contains("test-token"))
        assertFalse(body.getString("p3").contains("test-token"))
        assertEquals(
            """{"clienttime":1700000000,"token":"test-token"}""",
            KugouProtocol.aesCbcDecryptHex(
                body.getString("p3"),
                "c24f74ca2820225badc01946dba4fdf7",
                "adc01946dba4fdf7",
            ),
        )
    }

    @Test
    fun openPlatPayloadMatchesDesktopVector() {
        val payload = KugouProtocol.openPlatLoginBody(
            device, "openid-test", "test-access-token", now, aesKey,
        )
        val body = payload.body
        assertEquals(
            "8ec49a1d97b48195c2d400caa575291abac8b81f7ff73fc9e8503dfd0a4caddbabb821c8c676e2e9c36c440f04cd1021",
            body.getString("params"),
        )
        assertEquals(pkUpper, body.getString("pk"))
        assertEquals("7586bc68c78aa9b94609abd54a220dbe", body.getString("t1"))
        assertEquals(
            "1c7553c99e74dcdf94cd2c36e02c24f5264a604c1369ae7ae7d4890b5cb966742046dc8ff789d6a7614ae50e6cf8aa9727afcad9c7e1a07b41bc62de5e0e0ed108d7e79ab6ca555a97f84757fdefd823e2a4c7c072248480769314aae74ac2eb",
            body.getString("t2"),
        )
        assertEquals("MCwwLDAsMCwwLDAsMCwwLDA=", body.getString("t3"))
        assertEquals("openid-test", body.getString("openid"))
        assertEquals("DEVICE01", body.getString("dev"))
        assertEquals(1, body.getInt("force_login"))
        assertEquals(36, body.getInt("partnerid"))
        assertEquals(now, body.getLong("clienttime_ms"))
        assertFalse(body.toString().contains("test-access-token"))
        assertEquals(
            """{"access_token":"test-access-token"}""",
            KugouProtocol.aesCbcDecryptHex(body.getString("params"), aesKey),
        )
        assertEquals(aesKey, payload.aesKey)
    }

    @Test
    fun parseLoginSessionDecryptsSecuParamsAndRequiresCredentials() {
        val secuParams =
            "73007dcdd6fca10bef2e49689d491f86f5bf14b132c151c2c52d4f5a41ceb8ec65deecd19ef781e05fd4554a7dbc2bd7"
        val root = JSONObject()
            .put("status", 1)
            .put("data", JSONObject().put("secu_params", secuParams))
        val session = KugouClient.parseLoginSession(root, aesKey)
        assertEquals("new-token", session.token)
        assertEquals(42L, session.userId)
        assertEquals(1, session.vipType)

        val plain = JSONObject()
            .put("status", 1)
            .put("data", JSONObject()
                .put("token", "plain-token")
                .put("userid", 7)
                .put("vip_type", 2)
                .put("nickname", "tester"))
        assertEquals("plain-token", KugouClient.parseLoginSession(plain, aesKey).token)
        assertEquals(7L, KugouClient.parseLoginSession(plain, aesKey).userId)

        val missing = JSONObject().put("status", 1).put("data", JSONObject())
        assertFailsWith<KugouException> { KugouClient.parseLoginSession(missing, aesKey) }
        val failure = JSONObject().put("status", 0).put("error", "验证码错误")
        assertEquals("验证码错误", assertFailsWith<KugouException> {
            KugouClient.parseLoginSession(failure, aesKey)
        }.message)
    }

    @Test
    fun mobileValidationMatchesDesktopRule() {
        assertTrue(KugouProtocol.isValidMainlandMobile("13800138000"))
        assertFalse(KugouProtocol.isValidMainlandMobile("23800138000"))
        assertFalse(KugouProtocol.isValidMainlandMobile("1380013800"))
        assertFalse(KugouProtocol.isValidMainlandMobile("1380013800a"))
        assertEquals("13*****0", KugouProtocol.maskedMobile("13800138000"))
        assertFailsWith<IllegalArgumentException> { KugouProtocol.maskedMobile("123") }
    }
}
