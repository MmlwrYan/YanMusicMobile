package com.yanmusic.engine.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 账号凭据与设备标识的本机存储。
 *
 * 磁盘上只有 Android Keystore 密钥加密后的 AES-GCM 密文；Keystore 不可用或解密失败时
 * 不会降级为明文，只返回空值。退出登录会清除账号会话与验证缓存，保留设备标识。
 */
class AuthStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yan_music_auth", Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun loadDevice(): KugouDevice? {
        val json = readJson(KEY_DEVICE) ?: return null
        val guid = json.optString("guid")
        val mid = json.optString("mid")
        val dev = json.optString("dev")
        if (guid.isBlank() || mid.isBlank() || dev.isBlank()) return null
        return KugouDevice(
            guid = guid,
            mid = mid,
            dev = dev,
            mac = json.optString("mac", "02:00:00:00:00:00"),
            webgl = json.optString("webgl"),
            dfid = json.optString("dfid"),
        )
    }

    fun saveDevice(device: KugouDevice): Boolean {
        val json = JSONObject()
            .put("guid", device.guid)
            .put("mid", device.mid)
            .put("dev", device.dev)
            .put("mac", device.mac)
            .put("webgl", device.webgl)
            .put("dfid", device.dfid)
        return writeJson(KEY_DEVICE, json)
    }

    fun loadSession(): KugouSession? {
        val json = readJson(KEY_SESSION) ?: return null
        val token = json.optString("token")
        val userId = json.optLong("userId", 0L)
        if (token.isBlank() || userId <= 0L) return null
        return KugouSession(
            token = token,
            userId = userId,
            nickname = json.optString("nickname"),
            avatarUrl = json.optString("avatarUrl"),
            vipType = json.optInt("vipType", 0),
        )
    }

    fun saveSession(session: KugouSession): Boolean {
        val json = JSONObject()
            .put("token", session.token)
            .put("userId", session.userId)
            .put("nickname", session.nickname)
            .put("avatarUrl", session.avatarUrl)
            .put("vipType", session.vipType)
        return writeJson(KEY_SESSION, json)
    }

    /** 退出、切号或登录失效时清除账号会话与验证缓存，设备标识保留。 */
    fun clearSession() {
        prefs.edit().remove(KEY_SESSION).remove(KEY_VERIFICATION).apply()
    }

    private fun readJson(key: String): JSONObject? {
        val encrypted = prefs.getString(key, null) ?: return null
        val plain = decrypt(encrypted) ?: return null
        return runCatching { JSONObject(plain) }.getOrNull()
    }

    private fun writeJson(key: String, value: JSONObject): Boolean {
        val encrypted = encrypt(value.toString()) ?: return false
        return prefs.edit().putString(key, encrypted).commit()
    }

    private fun encrypt(plaintext: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        if (bytes.size <= GCM_IV_BYTES) return null
        val iv = bytes.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = bytes.copyOfRange(GCM_IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    private fun secretKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "yanmusic.auth.v1"
        const val KEY_DEVICE = "device_v1"
        const val KEY_SESSION = "session_v1"
        const val KEY_VERIFICATION = "verification_v1"
        const val GCM_IV_BYTES = 12
    }
}
