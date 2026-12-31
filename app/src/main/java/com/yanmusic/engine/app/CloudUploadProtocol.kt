package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest

/** 云盘上传阶段（与桌面 `user_cloud_upload.js` 的五个步骤对应）。 */
enum class CloudUploadStage(val label: String) {
    AUTHORIZING("获取上传授权"),
    INITIATING("初始化分片上传"),
    UPLOADING("上传分片"),
    COMPLETING("完成分片上传"),
    ADDING("添加到云盘"),
    DONE("上传完成"),
}

/** 上传进度快照；`fraction` 是给进度条使用的整体阶段估算，不代表服务器端处理比例。 */
data class CloudUploadProgress(
    val stage: CloudUploadStage,
    val uploadedParts: Int = 0,
    val totalParts: Int = 0,
    val uploadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
) {
    val fraction: Float
        get() = when (stage) {
            CloudUploadStage.AUTHORIZING -> 0f
            CloudUploadStage.INITIATING -> 0.03f
            CloudUploadStage.UPLOADING -> if (totalBytes > 0L) {
                0.06f + 0.80f * (uploadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0.06f
            }
            CloudUploadStage.COMPLETING -> 0.90f
            CloudUploadStage.ADDING -> 0.95f
            CloudUploadStage.DONE -> 1f
        }
}

/** 已准备好的本地音频信息：名称来自文件元数据/文件名，`md5` 是真实文件内容摘要。 */
data class CloudUploadFile(
    val title: String,
    val author: String,
    val extension: String,
    val md5: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val bitrate: Int = 4,
    val audioId: Long = 0L,
    val albumAudioId: Long = 0L,
)

/** 初始化分片上传的响应拆解。`instant=true` 表示秒传（upload_id 为空但返回了 x-bss-filename）。 */
data class CloudUploadInit(
    val uploadId: String,
    val externalHost: String,
    val bssFileHash: String,
    val instant: Boolean,
)

data class CloudUploadResult(
    val fileHash: String,
    val instant: Boolean,
    val totalParts: Int,
    val sizeBytes: Long,
)

/**
 * 云盘上传协议：对齐桌面 `server/module/user_cloud_upload.js` 的五个步骤。
 * 这里只做参数构造/响应解析/摘要计算，不发请求，便于离线单测。
 */
object CloudUploadProtocol {
    const val BUCKET = "musicclound"
    const val PART_SIZE = 1024 * 1024
    const val ADD_FILES_SALT = "8ae10344e9738dcb"
    const val AUTH_PATH = "/bsstrackercdngz/v1/upload/auth"
    const val INIT_HOST = "http://bssulbig.kugou.com"
    const val INIT_PATH = "/v2/multipart/initiate/music"

    val SUPPORTED_EXTENSIONS = setOf(
        "aac", "aif", "aiff", "ape", "caf", "dff", "dsf", "flac", "m4a", "mp3",
        "oga", "ogg", "opus", "wav", "wave", "wma", "amr",
    )

    private val MIME_EXTENSIONS = mapOf(
        "audio/aac" to "aac",
        "audio/aiff" to "aiff",
        "audio/x-aiff" to "aiff",
        "audio/flac" to "flac",
        "audio/x-flac" to "flac",
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/ogg" to "ogg",
        "audio/opus" to "opus",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/wave" to "wav",
        "audio/x-ms-wma" to "wma",
        "audio/amr" to "amr",
    )

    /** 去掉前导点并转小写；非受支持扩展名返回 null（不能把未知格式硬当 mp3）。 */
    fun normalizeExtension(raw: String?): String? {
        val ext = raw?.trim()?.lowercase()?.removePrefix(".").orEmpty()
        return ext.takeIf { it in SUPPORTED_EXTENSIONS }
    }

    /**
     * 优先取文件名扩展名；文件名明确带有不受支持的扩展名时返回 null，不回退 MIME 伪造格式。
     * 只有文件名没有扩展名时才使用 ContentResolver 的 MIME 类型映射。
     */
    fun extensionFor(displayName: String?, mimeType: String?): String? {
        val name = displayName?.trim().orEmpty()
        val dot = name.lastIndexOf('.')
        if (dot > 0 && dot < name.lastIndex) {
            return normalizeExtension(name.substring(dot + 1))
        }
        return MIME_EXTENSIONS[mimeType?.trim()?.lowercase()]
    }

    fun partCount(sizeBytes: Long, partSize: Int = PART_SIZE): Int {
        if (sizeBytes <= 0L || partSize <= 0) return 0
        return (((sizeBytes - 1L) / partSize) + 1L).toInt()
    }

    /** 桌面 `bssVerifyCode = md5(appid + bucket + "8ae10344e9738dcb")`。 */
    fun bssVerifyCode(appId: String = KugouProtocol.APP_ID, bucket: String = BUCKET): String =
        KugouProtocol.md5Hex("$appId$bucket$ADD_FILES_SALT")

    /** 与桌面 `signatureAndroidParams(params, '')` 一致：先对参数签名，再把 signature 加入 query。 */
    private fun signed(params: LinkedHashMap<String, String>): LinkedHashMap<String, String> {
        params["signature"] = KugouProtocol.signatureAndroid(params, "")
        return params
    }

    private fun baseParams(
        device: KugouDevice,
        session: KugouSession,
        nowSeconds: Long,
    ): LinkedHashMap<String, String> = linkedMapOf(
        "version" to KugouProtocol.CLIENT_VER,
        "userid" to session.userId.toString(),
        "token" to session.token,
        "dfid" to device.dfid,
        "mid" to device.mid,
        "uuid" to device.guid,
        "appid" to KugouProtocol.APP_ID,
        "clientver" to KugouProtocol.CLIENT_VER,
        "clienttime" to nowSeconds.toString(),
    )

    fun authQuery(
        device: KugouDevice,
        session: KugouSession,
        filenameMd5: String,
        nowSeconds: Long,
    ): Map<String, String> {
        val params = linkedMapOf(
            "bucket" to BUCKET,
            "filename" to filenameMd5.lowercase(),
            "method" to "POST",
            "loginType" to "1",
            "buVerifyCode" to bssVerifyCode(),
            "extranet" to "1",
        )
        params.putAll(baseParams(device, session, nowSeconds))
        return signed(params)
    }

    fun initQuery(
        device: KugouDevice,
        session: KugouSession,
        filenameMd5: String,
        extension: String,
        authorization: String,
        nowSeconds: Long,
    ): Map<String, String> {
        val params = linkedMapOf(
            "bucket" to BUCKET,
            "filename" to filenameMd5.lowercase(),
            "ssl" to "1",
            "extendname" to extension,
            "authorization" to authorization,
        )
        params.putAll(baseParams(device, session, nowSeconds))
        return signed(params)
    }

    fun partQuery(
        device: KugouDevice,
        session: KugouSession,
        filenameMd5: String,
        partNumber: Int,
        uploadId: String,
        authorization: String,
        nowSeconds: Long,
    ): Map<String, String> {
        val params = linkedMapOf(
            "bucket" to BUCKET,
            "authorization" to authorization,
            "filename" to filenameMd5.lowercase(),
            "partnumber" to partNumber.toString(),
            "upload_id" to uploadId,
            "body_empty" to "1",
        )
        params.putAll(baseParams(device, session, nowSeconds))
        return signed(params)
    }

    fun completeQuery(
        device: KugouDevice,
        session: KugouSession,
        filenameMd5: String,
        partCount: Int,
        uploadId: String,
        authorization: String,
        nowSeconds: Long,
    ): Map<String, String> {
        val params = linkedMapOf(
            "bucket" to BUCKET,
            "authorization" to authorization,
            "filename" to filenameMd5.lowercase(),
            "partnumber" to partCount.toString(),
            "upload_id" to uploadId,
            "md5" to filenameMd5.lowercase(),
            "if_id3" to "1",
        )
        params.putAll(baseParams(device, session, nowSeconds))
        return signed(params)
    }

    /** 授权响应：`data.authorization`。其他结构或空值一律视为未授权（由调用方报错）。 */
    fun parseAuth(root: JSONObject): String? =
        root.optJSONObject("data")?.optString("authorization")?.trim()?.takeIf { it.isNotBlank() }

    /**
     * 初始化响应（`data` 内）：有 upload_id 且含 external_host 走分片上传；
     * 无 upload_id 且含 x-bss-filename 视为秒传；否则返回 null。
     */
    fun parseInit(root: JSONObject, filenameMd5: String): CloudUploadInit? {
        val data = root.optJSONObject("data") ?: return null
        val uploadId = data.optString("upload_id").trim()
        val host = data.optString("external_host").trim()
        val returnedBssHash = data.optString("x-bss-filename").trim()
        val bssHash = returnedBssHash.ifBlank { filenameMd5.lowercase() }
        if (uploadId.isBlank()) {
            if (returnedBssHash.isBlank()) return null
            return CloudUploadInit(uploadId = "", externalHost = "", bssFileHash = bssHash, instant = true)
        }
        if (host.isBlank()) return null
        return CloudUploadInit(uploadId = uploadId, externalHost = host, bssFileHash = bssHash, instant = false)
    }

    /** 桌面 `withProtocol`：没有协议头时补 http。 */
    fun withProtocol(host: String): String {
        val trimmed = host.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
    }

    /** 最后一步 `/v1/add_files` 的明文 JSON（由调用方 AES/RSA 加密后发送）。 */
    fun addFilesBody(file: CloudUploadFile, fileHash: String): JSONObject {
        val item = JSONObject().apply {
            put("name", file.title)
            put("ext", file.extension)
            put("author_name", file.author)
            put("hash", fileHash)
            put("hash_std", file.md5.lowercase())
            put("audio_id", file.audioId)
            put("bitrate", file.bitrate)
            put("album_audio_id", file.albumAudioId)
            put("size", file.sizeBytes)
            put("timelen", file.durationMs)
        }
        return JSONObject().apply {
            put("data", JSONArray().put(item))
            put("list_ver", 0)
        }
    }

    /** 流式 MD5 + 字节计数（文件可能较大，不整体读入内存）。调用方负责关闭流。 */
    fun md5Stream(input: InputStream): Pair<String, Long> {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            digest.update(buffer, 0, read)
            total += read
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return hex to total
    }

    /**
     * 读取一个分片：循环补齐直到 wanted 字节或 EOF。返回少于 wanted 表示文件短于预期，
     * 由调用方报“文件可能已被修改”，不发不完整分片。
     */
    fun readChunk(input: InputStream, wanted: Int): ByteArray {
        if (wanted <= 0) return ByteArray(0)
        val buffer = ByteArray(wanted)
        var offset = 0
        while (offset < wanted) {
            val read = input.read(buffer, offset, wanted - offset)
            if (read < 0) break
            if (read == 0) continue
            offset += read
        }
        return if (offset == wanted) buffer else buffer.copyOf(offset)
    }
}
