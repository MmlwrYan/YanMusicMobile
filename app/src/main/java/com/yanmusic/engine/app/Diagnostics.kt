package com.yanmusic.engine.app

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.yanmusic.engine.demo.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断文字脱敏。诊断只应包含分类、受控状态和布尔/数值，不包含凭据、Cookie、设备唯一标识
 * 或带签名查询参数的 URL。这里再做一次兜底，防止未来调用方把异常原文或 URL 带进来。
 */
object DiagnosticsRedactor {
    private val urlPattern = Regex("""(?i)\b(?:https?|content)://[^\s"'<>]+""")
    private val cookiePattern = Regex("""(?i)\b(?:set-)?cookie\s*[:=]\s*[^\r\n,}]+""")
    private val sensitivePair = Regex(
        """(?i)(["']?(?:token|cookie|dfid|mid|signature|access_?key|accesskey|qrcode|user_?id|guid|authorization|password|secret)["']?\s*[:=]\s*["']?)([^\s&;,"'}]+)""",
    )

    fun sanitize(raw: String, maxLength: Int = 500): String {
        if (raw.isEmpty()) return ""
        var text = raw
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace('\t', ' ')
            .filter { it == ' ' || it.code >= 32 }
            .replace(urlPattern) { match -> sanitizeUrl(match.value) }
            .replace(cookiePattern) { match ->
                val prefix = match.value.substringBefore('=').substringBefore(':').trim()
                "$prefix=<redacted>"
            }
            .replace(sensitivePair) { match -> "${match.groupValues[1]}<redacted>" }
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.length > maxLength) text = text.take(maxLength) + "…"
        return text
    }

    private fun sanitizeUrl(raw: String): String {
        if (raw.startsWith("content://", ignoreCase = true)) return "<local-content-uri>"
        return try {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase() ?: return "<url>"
            val host = uri.host?.take(80) ?: "<host>"
            val path = uri.rawPath?.take(120) ?: ""
            "$scheme://$host$path"
        } catch (_: Throwable) {
            "<url>"
        }
    }
}

data class DiagnosticEvent(
    val timeMs: Long,
    val category: String,
    val code: String,
    val detail: String,
    val trackTitle: String = "",
    val trackHash: String = "",
)

/**
 * 有界的内存诊断环。这里不接第三方统计/崩溃 SDK，也不自动上传、不写敏感日志文件。
 */
class DiagnosticLog(
    private val maxEntries: Int = 120,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val limit = maxEntries.coerceAtLeast(10)
    private val _events = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val events: StateFlow<List<DiagnosticEvent>> = _events.asStateFlow()

    @Synchronized
    fun record(category: String, code: String, detail: String = "", track: Track? = null) {
        val safeCategory = category.take(40)
        val safeCode = DiagnosticsRedactor.sanitize(code, 160)
        val safeDetail = DiagnosticsRedactor.sanitize(detail, 400)
        val title = DiagnosticsRedactor.sanitize(track?.title.orEmpty(), 80)
        val hash = if (track != null && !track.isLocal) track.hash.take(80) else ""
        val event = DiagnosticEvent(clock(), safeCategory, safeCode, safeDetail, title, hash)
        _events.value = (_events.value + event).takeLast(limit)
    }

    @Synchronized
    fun clear() {
        _events.value = emptyList()
    }

    fun snapshot(): List<DiagnosticEvent> = _events.value
}

data class DiagnosticTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val hash: String,
    val isLocal: Boolean,
)

data class DiagnosticsSnapshot(
    val exportedAtMs: Long,
    val appVersionName: String,
    val appVersionCode: Int,
    val buildType: String,
    val androidSdk: Int,
    val manufacturer: String,
    val model: String,
    val engineLabel: String,
    val audioOutputs: String,
    val audioParamsLabel: String,
    val streamLabel: String,
    val playbackStatus: String,
    val positionMs: Long,
    val durationMs: Long,
    val mode: String,
    val quality: String,
    val queueSize: Int,
    val currentIndex: Int,
    val retryCount: Int,
    val networkAvailable: Boolean,
    val waitingForNetwork: Boolean,
    val lastErrorKind: String?,
    val lastErrorMessage: String?,
    val lastErrorHint: String?,
    val track: DiagnosticTrack?,
    val events: List<DiagnosticEvent>,
) {
    fun toJson(): String {
        val root = JSONObject()
        root.put("schemaVersion", 1)
        root.put("exportedAt", exportedAtMs)
        root.put("app", JSONObject()
            .put("versionName", appVersionName)
            .put("versionCode", appVersionCode)
            .put("buildType", buildType))
        root.put("device", JSONObject()
            .put("androidSdk", androidSdk)
            .put("manufacturer", manufacturer)
            .put("model", model))
        root.put("engine", JSONObject()
            .put("playback", engineLabel)
            .put("audioOutputs", audioOutputs)
            .put("audioParams", audioParamsLabel)
            .put("streamLabel", streamLabel))
        root.put("playback", JSONObject()
            .put("status", playbackStatus)
            .put("positionMs", positionMs)
            .put("durationMs", durationMs)
            .put("mode", mode)
            .put("qualityPreference", quality)
            .put("queueSize", queueSize)
            .put("currentIndex", currentIndex)
            .put("retryCount", retryCount)
            .put("networkAvailable", networkAvailable)
            .put("waitingForNetwork", waitingForNetwork)
            .put("lastErrorKind", lastErrorKind ?: "")
            .put("lastErrorMessage", lastErrorMessage ?: "")
            .put("lastErrorHint", lastErrorHint ?: ""))
        track?.let { current ->
            root.put("currentTrack", JSONObject()
                .put("id", current.id)
                .put("title", current.title)
                .put("artist", current.artist)
                .put("album", current.album)
                .put("durationMs", current.durationMs)
                .put("hash", current.hash)
                .put("isLocal", current.isLocal))
        }
        root.put("recentEvents", JSONArray().apply {
            events.forEach { event ->
                put(JSONObject()
                    .put("timeMs", event.timeMs)
                    .put("category", event.category)
                    .put("code", event.code)
                    .put("detail", event.detail)
                    .put("trackTitle", event.trackTitle)
                    .put("trackHash", event.trackHash))
            }
        })
        return root.toString(2)
    }
}

fun buildDiagnosticsSnapshot(
    state: PlayerSnapshot,
    events: List<DiagnosticEvent>,
    audioManager: AudioManager?,
    nowMs: Long = System.currentTimeMillis(),
): DiagnosticsSnapshot {
    val current = state.current
    val status = when {
        state.waitingForNetwork -> "waiting_for_network"
        state.isBuffering -> "buffering"
        state.isPlaying -> "playing"
        state.isPaused -> "paused"
        current != null -> "idle_with_track"
        else -> "idle"
    }
    val track = current?.let {
        DiagnosticTrack(
            id = if (it.isLocal) "local" else it.id,
            title = DiagnosticsRedactor.sanitize(it.title, 160),
            artist = DiagnosticsRedactor.sanitize(it.artist, 160),
            album = DiagnosticsRedactor.sanitize(it.album, 160),
            durationMs = it.durationMs,
            hash = if (it.isLocal) "" else it.hash.take(80),
            isLocal = it.isLocal,
        )
    }
    return DiagnosticsSnapshot(
        exportedAtMs = nowMs,
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        buildType = if (BuildConfig.DEBUG) "debug" else "release",
        androidSdk = Build.VERSION.SDK_INT,
        manufacturer = (Build.MANUFACTURER ?: "unknown").take(60),
        model = (Build.MODEL ?: "unknown").take(80),
        engineLabel = "Android MediaPlayer (android.media.MediaPlayer)",
        audioOutputs = audioOutputSummary(audioManager),
        audioParamsLabel = state.audioParamsLabel,
        streamLabel = state.streamLabel,
        playbackStatus = status,
        positionMs = state.positionMs,
        durationMs = state.durationMs,
        mode = state.mode.label,
        quality = state.quality.label,
        queueSize = state.queue.size,
        currentIndex = state.currentIndex,
        retryCount = state.retryCount,
        networkAvailable = state.networkAvailable,
        waitingForNetwork = state.waitingForNetwork,
        lastErrorKind = state.errorKind?.label,
        lastErrorMessage = DiagnosticsRedactor.sanitize(state.lastError.orEmpty(), 300).takeIf { it.isNotBlank() },
        lastErrorHint = DiagnosticsRedactor.sanitize(state.errorHint.orEmpty(), 300).takeIf { it.isNotBlank() },
        track = track,
        events = events.takeLast(120),
    )
}

private fun audioOutputSummary(audioManager: AudioManager?): String {
    if (audioManager == null) return "未知"
    val devices = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
        .getOrNull()
        .orEmpty()
    return devices.map { deviceName(it.type) }.distinct().joinToString("、").ifBlank { "未检测到" }
}

private fun deviceName(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "听筒"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳麦"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙通话"
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 音频"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> "线路输出"
    else -> "类型 $type"
}

fun formatDiagnosticTime(timeMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timeMs))
