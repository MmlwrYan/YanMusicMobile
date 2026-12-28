package com.yanmusic.engine.app

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

/**
 * KuGou 概念版（lite，appid 3116）的协议常量与签名、加密工具。
 *
 * 这里只做协议算法，不保存任何凭据。桌面端参照 KuGouMusicApi 1.6.2：
 * login_qr_key / login_qr_check / register_dev / user_detail / song_url。
 * web/android 签名算法的固定盐值来自该参考实现，仅用于调用酷狗官方接口。
 */
internal object KugouProtocol {
    const val APP_ID = "3116"
    const val CLIENT_VER = "11440"
    const val SRC_APP_ID = "2919"
    const val PLATFORM = "lite"

    private const val WEB_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
    private const val ANDROID_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
    private const val SONG_KEY_SALT = "185672dd44712f60bb1736df5a377e82"
    private const val MAC = "02:00:00:00:00:00"
    private const val ALPHANUMERIC = "1234567890ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    private const val LITE_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDECi0Np2UR87scwrvTr72L6oO01rBbbBPriSDFPxr3Z5syug0O24QyQO8bg27+0+4kBzTBTBOZ/WWU0WryL1JSXRTXLgFVxtzIY41Pe7lPOgsfTCn5kZcvKhYKJesKnnJDNr5/abvTGf+rHG3YRwsCHcQ08/q6ifSioBszvb3QiwIDAQAB"
    private const val SONG_PAGE_ID = "967177915"
    private const val SONG_PPAGE_ID = "356753938,823673182,967485191"

    private val random = SecureRandom()

    fun md5Hex(text: String): String = md5Hex(text.toByteArray(Charsets.UTF_8))

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    fun randomString(length: Int, uppercase: Boolean = true): String {
        val alphabet = if (uppercase) ALPHANUMERIC else ALPHANUMERIC.lowercase()
        return buildString(length) { repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    fun newDevice(): KugouDevice {
        val guid = md5Hex(UUID.randomUUID().toString())
        val mid = BigInteger(1, MessageDigest.getInstance("MD5").digest(guid.toByteArray(Charsets.UTF_8))).toString()
        val webgl = BigInteger(1, ByteArray(8).also { random.nextBytes(it) }).toString()
        return KugouDevice(
            guid = guid,
            mid = mid,
            dev = randomString(10, uppercase = true),
            mac = MAC,
            webgl = webgl,
            dfid = "",
        )
    }

    fun signatureWeb(params: Map<String, String>, body: String = ""): String =
        md5Hex(WEB_SALT + sortedParams(params) + body + WEB_SALT)

    fun signatureAndroid(params: Map<String, String>, body: String = ""): String =
        md5Hex(ANDROID_SALT + sortedParams(params) + body + ANDROID_SALT)

    private fun sortedParams(params: Map<String, String>): String =
        params.keys.sorted().joinToString("") { key -> "$key=${params.getValue(key)}" }

    fun defaultParams(
        device: KugouDevice,
        session: KugouSession?,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = linkedMapOf(
        "dfid" to device.dfid.ifBlank { "-" },
        "mid" to device.mid,
        "uuid" to "-",
        "appid" to APP_ID,
        "clientver" to CLIENT_VER,
        "clienttime" to nowSeconds.toString(),
    ).also { params ->
        if (session != null) {
            params["token"] = session.token
            params["userid"] = session.userId.toString()
        }
    }

    fun songKey(device: KugouDevice, session: KugouSession?, hash: String): String =
        md5Hex(
            hash.lowercase() + SONG_KEY_SALT + APP_ID + device.mid + (session?.userId ?: 0L),
        )

    fun qrKeyParams(device: KugouDevice, nowSeconds: Long): LinkedHashMap<String, String> =
        defaultParams(device, null, nowSeconds).apply {
            put("appid", "1001")
            put("type", "1")
            put("plat", "4")
            put("qrcode_txt", "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=$APP_ID&")
            put("srcappid", SRC_APP_ID)
        }

    fun qrCheckParams(
        device: KugouDevice,
        qrKey: String,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = defaultParams(device, null, nowSeconds).apply {
        put("plat", "4")
        put("appid", APP_ID)
        put("srcappid", SRC_APP_ID)
        put("qrcode", qrKey)
        put("dev", device.dev)
    }

    fun songUrlParams(
        device: KugouDevice,
        session: KugouSession?,
        hash: String,
        quality: String,
        albumId: Long,
        albumAudioId: Long,
        freePart: Boolean,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = defaultParams(device, session, nowSeconds).apply {
        put("album_id", albumId.toString())
        put("area_code", "1")
        put("hash", hash.lowercase())
        put("ssa_flag", "is_fromtrack")
        put("version", "11430")
        put("page_id", SONG_PAGE_ID)
        put("quality", quality)
        put("album_audio_id", albumAudioId.toString())
        put("behavior", "play")
        put("pid", "411")
        put("cmd", "26")
        put("pidversion", "3001")
        put("IsFreePart", if (freePart) "1" else "0")
        put("ppage_id", SONG_PPAGE_ID)
        put("cdnBackup", "1")
        put("module", "")
        put("clientver", "11430")
        put("key", songKey(device, session, hash))
    }

    fun userDetailBody(session: KugouSession, nowSeconds: Long): String =
        """{"visit_time":$nowSeconds,"usertype":1,"p":"${
            rsaRawHex("""{"token":"${jsonEscape(session.token)}","clienttime":$nowSeconds}""").uppercase()
        }","userid":${session.userId}}"""

    fun userDetailQuery(
        device: KugouDevice,
        session: KugouSession,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = defaultParams(device, session, nowSeconds).apply {
        put("plat", "1")
    }

    fun registerDeviceQuery(
        device: KugouDevice,
        session: KugouSession?,
        rsa: String,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = defaultParams(device, session, nowSeconds).apply {
        put("part", "1")
        put("platid", "1")
        put("p", rsa)
    }

    fun registerDevicePayload(device: KugouDevice, session: KugouSession?): DeviceRegistrationPayload {
        val key = randomString(6, uppercase = false)
        val data = buildJson(
            "availableRamSize" to 4983533568L,
            "availableRomSize" to 48114719L,
            "availableSDSize" to 48114717L,
            "basebandVer" to "",
            "batteryLevel" to 100,
            "batteryStatus" to 3,
            "brand" to "Redmi",
            "buildSerial" to "unknown",
            "device" to "marble",
            "imei" to device.guid,
            "imsi" to "",
            "manufacturer" to "Xiaomi",
            "uuid" to device.guid,
            "accelerometer" to false,
            "accelerometerValue" to "",
            "gravity" to false,
            "gravityValue" to "",
            "gyroscope" to false,
            "gyroscopeValue" to "",
            "light" to false,
            "lightValue" to "",
            "magnetic" to false,
            "magneticValue" to "",
            "orientation" to false,
            "orientationValue" to "",
            "pressure" to false,
            "pressureValue" to "",
            "step_counter" to false,
            "step_counterValue" to "",
            "temperature" to false,
            "temperatureValue" to "",
        )
        val encrypted = aesCbcEncrypt(data, key)
        val rsa = rsaPkcs1Hex(
            """{"aes":"$key","uid":${session?.userId ?: 0L},"token":"${jsonEscape(session?.token.orEmpty())}"}""",
        )
        return DeviceRegistrationPayload(aesKey = key, encryptedBody = encrypted, rsa = rsa)
    }

    fun aesCbcEncrypt(plaintext: String, randomKey: String): String {
        val material = md5Hex(randomKey)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(material.substring(0, 16).toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(material.substring(16, 32).toByteArray(Charsets.UTF_8)),
        )
        return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)))
    }

    fun aesCbcDecrypt(ciphertext: ByteArray, randomKey: String): String {
        val material = md5Hex(randomKey)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(material.substring(0, 16).toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(material.substring(16, 32).toByteArray(Charsets.UTF_8)),
        )
        return cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    fun rsaRawHex(json: String): String {
        val key = publicKey()
        val modulusBytes = (key.modulus.bitLength() + 7) / 8
        val input = json.toByteArray(Charsets.UTF_8)
        require(input.size <= modulusBytes) { "RSA payload too large" }
        val padded = ByteArray(modulusBytes).also { input.copyInto(it) }
        val encrypted = BigInteger(1, padded).modPow(key.publicExponent, key.modulus)
        val hex = encrypted.toString(16)
        return hex.padStart(modulusBytes * 2, '0')
    }

    private fun rsaPkcs1Hex(json: String): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey())
        return cipher.doFinal(json.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun publicKey(): java.security.interfaces.RSAPublicKey {
        val bytes = Base64.getDecoder().decode(LITE_PUBLIC_KEY)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes)) as java.security.interfaces.RSAPublicKey
    }

    fun buildJson(vararg values: Pair<String, Any?>): String {
        val objectValue = org.json.JSONObject()
        for ((key, value) in values) objectValue.put(key, value)
        return objectValue.toString()
    }

    private fun jsonEscape(value: String): String =
        org.json.JSONObject.quote(value).removeSurrounding("\"")
}

/** 本机设备标识。只以 Android Keystore 加密后的形式落盘。 */
data class KugouDevice(
    val guid: String,
    val mid: String,
    val dev: String,
    val mac: String,
    val webgl: String,
    val dfid: String = "",
) {
    val readyForSongUrl: Boolean get() = dfid.isNotBlank()
}

/** 账号会话。token 只以 Keystore 密文落盘，不进入普通数据库或日志。 */
data class KugouSession(
    val token: String,
    val userId: Long,
    val nickname: String = "",
    val avatarUrl: String = "",
    val vipType: Int = 0,
)

data class DeviceRegistrationPayload(
    val aesKey: String,
    val encryptedBody: String,
    val rsa: String,
)
