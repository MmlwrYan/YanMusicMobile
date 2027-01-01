package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KugouProtocolTest {
    private val device = KugouDevice(
        guid = "0123456789abcdef0123456789abcdef",
        mid = "1234567890",
        dev = "ABCDEFGHIJ",
        mac = "02:00:00:00:00:00",
        webgl = "123456789",
    )
    private val session = KugouSession(
        token = "SECRET-TOKEN",
        userId = 42L,
        nickname = "测试账号",
        vipType = 0,
    )

    @Test
    fun signatureVectorsMatchReferenceImplementation() {
        val params = linkedMapOf(
            "appid" to "3116",
            "clientver" to "11440",
            "clienttime" to "1700000000",
            "dfid" to "-",
            "mid" to "1234567890",
            "uuid" to "-",
            "album_id" to "45184339",
            "hash" to "abcdef",
            "quality" to "flac",
        )
        assertEquals("fcadd47b3f59b2298135b99a4980a141", KugouProtocol.signatureWeb(params))
        assertEquals("9d267c20d611148c4d4e931ab40d63ff", KugouProtocol.signatureAndroid(params, "{\"a\":1}"))
        assertEquals("a069cd35540522eb2c3a2efe25b634bf", KugouProtocol.songKey(device, null, "abcdef"))
    }

    @Test
    fun sessionIsOnlyIncludedWhenLoggedIn() {
        val anonymous = KugouProtocol.songUrlParams(device, null, "ABC", "128", 1L, 2L, false, 1700000000L)
        assertFalse(anonymous.containsKey("token"))
        assertFalse(anonymous.containsKey("userid"))
        assertEquals("abc", anonymous["hash"])

        val loggedIn = KugouProtocol.songUrlParams(device, session, "ABC", "128", 1L, 2L, false, 1700000000L)
        assertEquals("SECRET-TOKEN", loggedIn["token"])
        assertEquals("42", loggedIn["userid"])
        assertEquals(KugouProtocol.songKey(device, session, "ABC"), loggedIn["key"])
    }

    @Test
    fun qrParamsUseLiteAppAndPollingNeedsDevice() {
        val keyParams = KugouProtocol.qrKeyParams(device, 1700000000L)
        assertEquals("1001", keyParams["appid"])
        assertEquals("1", keyParams["type"])
        assertEquals("4", keyParams["plat"])
        assertEquals("2919", keyParams["srcappid"])
        assertEquals("https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=3116&", keyParams["qrcode_txt"])

        val poll = KugouProtocol.qrCheckParams(device, "qr-key", 1700000000L)
        assertEquals("3116", poll["appid"])
        assertEquals("4", poll["plat"])
        assertEquals("2919", poll["srcappid"])
        assertEquals("qr-key", poll["qrcode"])
        assertEquals("ABCDEFGHIJ", poll["dev"])
        assertEquals("-", poll["dfid"])
    }

    @Test
    fun songUrlQueryCarriesKeyAndFinalAndroidSignature() {
        val params = KugouProtocol.songUrlParams(
            device = device.copy(dfid = "DFID00000000000000000000"),
            session = session,
            hash = "A1BEC997AB502A446F8F992F13DD64BB",
            quality = "320",
            albumId = 45184339L,
            albumAudioId = 316896639L,
            freePart = false,
            nowSeconds = 1798473836L,
        )
        assertEquals("03ca2e557ab872735b6754292361f4eb", params["key"])
        assertEquals("a1bec997ab502a446f8f992f13dd64bb", params["hash"])
        assertEquals("SECRET-TOKEN", params["token"])
        assertEquals("42", params["userid"])
        assertEquals("11430", params["clientver"])
        assertEquals("0", params["IsFreePart"])
        // 取链接口会校验签名，签名覆盖包含 key 在内的全部查询参数。
        params["signature"] = KugouProtocol.signatureAndroid(params)
        assertEquals("327dfde365a88c0e0c8bb7c07999d91d", params["signature"])
    }

    @Test
    fun verificationPolicyOnlyAllowsOfficialHttpsHosts() {
        assertEquals(
            "https://h5.kugou.com/apps/verify/dist/#/index/bj_tx_event_3e9c9157",
            KugouVerificationPolicy.officialPageUrl("bj_tx_event_3e9c9157"),
        )
        assertNull(KugouVerificationPolicy.officialPageUrl("../../evil.example"))
        assertNull(KugouVerificationPolicy.officialPageUrl("javascript:alert(1)"))
        assertNull(KugouVerificationPolicy.officialPageUrl(""))

        assertTrue(KugouVerificationPolicy.isAllowedUrl("https://h5.kugou.com/apps/verify/dist/#/index/event"))
        assertTrue(KugouVerificationPolicy.isAllowedUrl("https://kugou.com/"))
        assertTrue(KugouVerificationPolicy.isAllowedUrl("https://www.kugou.com/"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("http://h5.kugou.com/"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("https://kugou.com.evil.example/"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("https://evil-kugou.com/"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("https://h5.kugou.com:8443/"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("javascript:alert(1)"))
        assertFalse(KugouVerificationPolicy.isAllowedUrl("file:///sdcard/verify.html"))
    }

    @Test
    fun aesCbcMatchesDeterministicVector() {
        val encrypted = KugouProtocol.aesCbcEncrypt("{\"hello\":\"酷狗\"}", "abcdef")
        assertEquals("TVas6+0HF4KJ/DSPrtPTCXcLbb4ovrrZE/07aYbYrfE=", encrypted)
        assertEquals(
            "{\"hello\":\"酷狗\"}",
            KugouProtocol.aesCbcDecrypt(Base64.getDecoder().decode(encrypted), "abcdef"),
        )
    }

    @Test
    fun generatedDeviceFollowsProtocolRules() {
        repeat(24) {
            val generated = KugouProtocol.newDevice()
            assertTrue(Regex("[0-9a-f]{32}").matches(generated.guid))
            assertTrue(Regex("[0-9A-Z]{10}").matches(generated.dev))
            assertEquals("02:00:00:00:00:00", generated.mac)
            assertTrue(generated.dfid.isEmpty())
            assertTrue(Regex("[0-9]+").matches(generated.webgl))
            val digest = MessageDigest.getInstance("MD5").digest(generated.guid.toByteArray(Charsets.UTF_8))
            assertEquals(BigInteger(1, digest).toString(), generated.mid)
            assertFalse(generated.readyForSongUrl)
        }
    }

    @Test
    fun credentialPlaintextNeverGoesIntoSignedBodies() {
        val detailBody = KugouProtocol.userDetailBody(session, 1700000000L)
        assertFalse(detailBody.contains("SECRET-TOKEN"))
        assertTrue(detailBody.contains("\"p\""))

        val registration = KugouProtocol.registerDevicePayload(device, session)
        assertTrue(Regex("[a-z0-9]{6}").matches(registration.aesKey))
        assertFalse(registration.encryptedBody.contains("SECRET-TOKEN"))
        assertFalse(registration.rsa.contains("SECRET-TOKEN"))
        val decrypted = KugouProtocol.aesCbcDecrypt(
            Base64.getDecoder().decode(registration.encryptedBody),
            registration.aesKey,
        )
        assertFalse(decrypted.contains("SECRET-TOKEN"))
        assertTrue(decrypted.contains(device.guid))
    }

    @Test
    fun qrChallengeAndStatusParsing() {
        val challenge = KugouClient.parseQrChallenge(
            JSONObject()
                .put("qrcode", "qr-key")
                .put("qrcode_img", "data:image/png;base64,AAAA"),
        )
        assertNotNull(challenge)
        assertEquals("qr-key", challenge.key)
        assertNull(KugouClient.parseQrChallenge(JSONObject().put("qrcode", "qr-key")))

        val status = KugouClient.parseQrLoginStatus(
            JSONObject()
                .put("status", 4)
                .put("token", "login-token")
                .put("userid", 10086L)
                .put("nickname", "昵称")
                .put("pic", "http://imge.kugou.com/{size}/a.jpg")
                .put("vip_type", 1),
        )
        assertEquals(4, status.status)
        assertEquals("login-token", status.token)
        assertEquals(10086L, status.userId)
        assertEquals("昵称", status.nickname)
        assertEquals("https://imge.kugou.com/400/a.jpg", status.avatarUrl)
        assertEquals(1, status.vipType)
    }

    @Test
    fun qualityCandidatesOnlyDescendWithinSupportedTiers() {
        val track = Track(
            id = "kugou:a",
            title = "歌",
            artist = "歌手",
            hash = "H128",
            highHash = "H320",
            losslessHash = "HFLAC",
        )
        val client = KugouClient()
        assertEquals(
            listOf(
                QualityCandidate("flac", "hflac"),
                QualityCandidate("320", "h320"),
                QualityCandidate("128", "h128"),
            ),
            client.qualityCandidates(track, AudioQuality.LOSSLESS),
        )
        assertEquals(
            listOf(QualityCandidate("320", "h320"), QualityCandidate("128", "h128")),
            client.qualityCandidates(track, AudioQuality.HIGH),
        )
        assertEquals(
            listOf(QualityCandidate("128", "h128")),
            client.qualityCandidates(track, AudioQuality.STANDARD),
        )
        assertEquals(
            listOf(QualityCandidate("128", "h128")),
            client.qualityCandidates(track.copy(highHash = "", losslessHash = ""), AudioQuality.LOSSLESS),
        )
    }

    @Test
    fun songUrlFailuresAreClassified() {
        val expired = assertFailsWith<KugouAuthExpiredException> {
            KugouClient.parseSongUrlResult(JSONObject().put("error_code", 20018), "128", 0L)
        }
            assertTrue(expired.message!!.contains("重新登录"))

        val verification = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(JSONObject().put("error_code", 20028), "128", 0L)
        }
        assertEquals(SongUrlFailure.VERIFICATION, verification.failure)
        assertEquals(20028, verification.upstreamCode)
        assertNull(verification.verificationEventId)

        val verificationFromHeader = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(
                JSONObject().put("errcode", "20028").put("status", 0),
                "128",
                0L,
                ssaCode = "bj_tx_event_3e9c9157",
            )
        }
        assertEquals(SongUrlFailure.VERIFICATION, verificationFromHeader.failure)
        assertEquals("bj_tx_event_3e9c9157", verificationFromHeader.verificationEventId)

        val protocolFailure = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(JSONObject().put("errcode", 20006), "128", 0L)
        }
        assertEquals(SongUrlFailure.UNAVAILABLE, protocolFailure.failure)
        assertTrue(protocolFailure.message!!.contains("校验"))

        val vip = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(JSONObject().put("error_code", 35104), "128", 0L)
        }
        assertEquals(SongUrlFailure.RIGHTS, vip.failure)
        assertEquals(35104, vip.upstreamCode)

        val quality = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(JSONObject().put("error_code", 31863), "flac", 0L)
        }
        assertEquals(SongUrlFailure.RIGHTS, quality.failure)
        assertTrue(quality.message!!.contains("无损"))

        val empty = assertFailsWith<KugouSongUrlException> {
            KugouClient.parseSongUrlResult(
                JSONObject().put("status", 1).put("code", 2).put("url", JSONArray()),
                "320",
                0L,
            )
        }
        assertEquals(SongUrlFailure.RIGHTS, empty.failure)
        assertTrue(empty.message!!.contains("高品质"))
    }

    @Test
    fun trialFlagRequiresExplicitOrShorterUpstreamAudio() {
        fun success(isFullAudio: Int?, timeLength: Int): JSONObject {
            val root = JSONObject()
                .put("status", 1)
                .put("code", 1)
                .put("url", JSONArray().put("https://example.invalid/audio"))
                .put("extName", "flac")
                .put("bitRate", 470000)
                .put("timeLength", timeLength)
            if (isFullAudio != null) root.put("is_full_audio", isFullAudio)
            return root
        }

        val full = KugouClient.parseSongUrlResult(success(1, 152), "flac", 152_000L)
        assertFalse(full.isTrial)
        assertEquals(470000, full.bitRate)
        assertEquals("flac", full.extName)

        val trial = KugouClient.parseSongUrlResult(success(0, 152), "flac", 152_000L)
        assertTrue(trial.isTrial)

        val shorter = KugouClient.parseSongUrlResult(success(1, 30), "flac", 152_000L)
        assertTrue(shorter.isTrial)

        val unspecifiedButFullLength = KugouClient.parseSongUrlResult(success(null, 152), "flac", 152_000L)
        assertFalse(unspecifiedButFullLength.isTrial)
    }
}
