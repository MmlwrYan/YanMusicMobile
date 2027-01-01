package com.yanmusic.engine.app

import org.json.JSONObject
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
    private const val LOGIN_DEVICE_MID = "0f607264fc6318a92b9e13c65db7cd3c"
    private const val LOGIN_T1_KEY = "5e4ef500e9597fe004bd09a46d8add98"
    private const val LOGIN_T1_IV = "04bd09a46d8add98"
    private const val LOGIN_T2_KEY = "fd14b35e3f81af3817a20ae7adae7020"
    private const val LOGIN_T2_IV = "17a20ae7adae7020"
    private const val LOGIN_TOKEN_KEY = "c24f74ca2820225badc01946dba4fdf7"
    private const val LOGIN_TOKEN_IV = "adc01946dba4fdf7"
    private const val LOGIN_T3 = "MCwwLDAsMCwwLDAsMCwwLDA="
    private const val PASSWORD_T1 =
        "562a6f12a6e803453647d16a08f5f0c2ff7eee692cba2ab74cc4c8ab47fc467561a7c6b586ce7dc46a63613b246737c03a1dc8f8d162d8ce1d2c71893d19f1d4b797685a4c6d3d81341cbde65e488c4829a9b4d42ef2df470eb102979fa5adcdd9b4eecfea8b909ff7599abeb49867640f10c3c70fc444effca9d15db44a9a6c907731e2bb0f22cd9b3536380169995693e5f0e2424e3378097d3813186e3fe96bbe7023808a0981b4e2b6135a76faac"
    private const val PASSWORD_T2 =
        "31c4daf4cf480169ccea1cb7d4a209295865a9d2b788510301694db229b87807469ea0d41b4d4b9173c2151da7294aeebfc9738df154bbdf11a4e117bb5dff6a3af8ce5ce333e681c1f29a44038f27567d58992eb81283e080778ac77db1400fdf49b7cf7e26be2e5af4da7830cc3be4"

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

    internal fun isValidMainlandMobile(mobile: String): Boolean = Regex("^1\\d{10}$").matches(mobile)

    internal fun maskedMobile(mobile: String): String {
        require(isValidMainlandMobile(mobile)) { "invalid mobile" }
        return mobile.take(2) + "*****" + mobile.drop(10).take(1)
    }

    internal fun randomAesKey(): String = randomString(16, uppercase = false)

    /**
     * 桌面 CryptoJS 的 AES-CBC-PKCS7 hex 输出（登录链路使用 hex，不是设备注册的 Base64）。
     * 未提供 iv 时按桌面 cryptoAesEncrypt 约定：key = md5(tempKey)，iv = key 后 16 位。
     */
    internal fun aesCbcEncryptHex(plaintext: String, key: String, iv: String? = null): String {
        val (realKey, realIv) = if (iv != null) {
            key to iv
        } else {
            val material = md5Hex(key)
            material to material.substring(16)
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(realKey.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(realIv.toByteArray(Charsets.UTF_8)),
        )
        return cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    internal fun aesCbcDecryptHex(hex: String, key: String, iv: String? = null): String {
        val (realKey, realIv) = if (iv != null) {
            key to iv
        } else {
            val material = md5Hex(key)
            material to material.substring(16)
        }
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(realKey.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(realIv.toByteArray(Charsets.UTF_8)),
        )
        return cipher.doFinal(bytes).toString(Charsets.UTF_8)
    }

    internal fun signParamsKey(data: String): String =
        md5Hex(APP_ID + ANDROID_SALT + CLIENT_VER + data)

    /** 云盘 URL 签名：MD5("musicclound" + hash + pid + 固定盐)，沿用桌面 signCloudKey。 */
    fun signCloudKey(hash: String, pid: Int = 20026): String =
        md5Hex("musicclound${hash.lowercase()}$pid" + "ebd1ac3134c880bda6a2194537843caa0162e2e7")

    internal fun loginRandomT1(nowMs: Long, existingT1: String = ""): String =
        aesCbcEncryptHex("${existingT1.ifBlank { "" }}|$nowMs", LOGIN_T1_KEY, LOGIN_T1_IV)

    internal fun loginRandomT2(device: KugouDevice, nowMs: Long): String =
        aesCbcEncryptHex(
            "${device.guid}|$LOGIN_DEVICE_MID|${device.mac}|${device.dev}|$nowMs",
            LOGIN_T2_KEY,
            LOGIN_T2_IV,
        )

    internal fun loginPk(nowMs: Long, aesKey: String, uppercase: Boolean): String {
        val hex = rsaRawHex("""{"clienttime_ms":$nowMs,"key":"${jsonEscape(aesKey)}"}""")
        return if (uppercase) hex.uppercase() else hex
    }

    internal fun sendSmsCodeBody(mobile: String): JSONObject = JSONObject().apply {
        put("businessid", 5)
        put("mobile", mobile)
        put("plat", 3)
    }

    internal fun smsLoginBody(
        device: KugouDevice,
        mobile: String,
        code: String,
        nowMs: Long,
        aesKey: String = randomAesKey(),
    ): EncryptedLoginPayload {
        val encrypted = aesCbcEncryptHex(
            jsonObjectString("mobile" to mobile, "code" to code),
            aesKey,
        )
        val body = JSONObject().apply {
            put("plat", 1)
            put("support_multi", 1)
            put("t1", loginRandomT1(nowMs))
            put("t2", loginRandomT2(device, nowMs))
            put("clienttime_ms", nowMs)
            put("mobile", maskedMobile(mobile))
            put("key", signParamsKey(nowMs.toString()))
            put("pk", loginPk(nowMs, aesKey, uppercase = true))
            put("params", encrypted)
            put("dfid", device.dfid.ifBlank { "-" })
            put("dev", device.dev)
            put("gitversion", "5f0b7c4")
        }
        return EncryptedLoginPayload(body, aesKey)
    }

    internal fun passwordLoginBody(
        device: KugouDevice,
        username: String,
        password: String,
        nowMs: Long,
        aesKey: String = randomAesKey(),
    ): EncryptedLoginPayload {
        val encrypted = aesCbcEncryptHex(
            jsonObjectString(
                "pwd" to password,
                "code" to "",
                "clienttime_ms" to nowMs,
            ),
            aesKey,
        )
        val body = JSONObject().apply {
            put("plat", 1)
            put("support_multi", 1)
            put("clienttime_ms", nowMs)
            put("t1", PASSWORD_T1)
            put("t2", PASSWORD_T2)
            put("t3", LOGIN_T3)
            put("dev", device.dev)
            put("username", username)
            put("params", encrypted)
            put("pk", loginPk(nowMs, aesKey, uppercase = true))
        }
        return EncryptedLoginPayload(body, aesKey)
    }

    internal fun tokenLoginBody(
        device: KugouDevice,
        token: String,
        userId: Long,
        nowMs: Long,
        aesKey: String = randomAesKey(),
    ): EncryptedLoginPayload {
        val p3 = aesCbcEncryptHex(
            jsonObjectString(
                "clienttime" to (nowMs / 1000L),
                "token" to token,
            ),
            LOGIN_TOKEN_KEY,
            LOGIN_TOKEN_IV,
        )
        val body = JSONObject().apply {
            put("dfid", device.dfid.ifBlank { "-" })
            put("p3", p3)
            put("plat", 1)
            put("t1", loginRandomT1(nowMs))
            put("t2", loginRandomT2(device, nowMs))
            put("t3", LOGIN_T3)
            put("pk", loginPk(nowMs, aesKey, uppercase = false))
            put("params", aesCbcEncryptHex("{}", aesKey))
            put("userid", userId)
            put("clienttime_ms", nowMs)
            put("dev", device.dev)
        }
        return EncryptedLoginPayload(body, aesKey)
    }

    /**
     * 微信开放平台登录（桌面 server/module/login_openplat.js 的 lite 分支）：
     * access_token 用随机 aesKey 做 AES-CBC-hex 放入 params，pk 加密 {clienttime_ms, key}，
     * t1/t2 复用概念版登录向量，t3 为固定常量。openid 与加密参数交给 /v6/login_by_openplat。
     * access_token 明文不进入请求体。
     */
    internal fun openPlatLoginBody(
        device: KugouDevice,
        openId: String,
        accessToken: String,
        nowMs: Long,
        aesKey: String = randomAesKey(),
    ): EncryptedLoginPayload {
        val encrypted = aesCbcEncryptHex(
            jsonObjectString("access_token" to accessToken),
            aesKey,
        )
        val body = JSONObject().apply {
            put("dev", device.dev)
            put("force_login", 1)
            put("partnerid", 36)
            put("clienttime_ms", nowMs)
            put("t1", loginRandomT1(nowMs))
            put("t2", loginRandomT2(device, nowMs))
            put("t3", LOGIN_T3)
            put("openid", openId)
            put("params", encrypted)
            put("pk", loginPk(nowMs, aesKey, uppercase = true))
        }
        return EncryptedLoginPayload(body, aesKey)
    }

    private fun jsonObjectString(vararg pairs: Pair<String, Any?>): String =
        pairs.joinToString(prefix = "{", postfix = "}", separator = ",") { (key, value) ->
            JSONObject.quote(key) + ":" + jsonValue(value)
        }

    private fun jsonValue(value: Any?): String = when (value) {
        null -> "null"
        is Number, is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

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

    /** 桌面 crypto.rsaEncrypt2 的等价：PKCS1 v1.5 + 大写 hex（概念版公钥）。 */
    fun rsaEncrypt2(json: String): String = rsaPkcs1Hex(json).uppercase()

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

data class EncryptedLoginPayload(
    val body: org.json.JSONObject,
    val aesKey: String,
)
