package com.yanmusic.engine.app

import org.json.JSONException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * 面向用户与重试策略的统一错误分类。
 *
 * `retryable` 只表示“可以安全地再试一次”，并不代表可以无限重试；每首歌每轮的次数由
 * `PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK` 约束。原始 HTTP/上游码只进入诊断事件，
 * 不作为界面主文案。
 */
enum class PlaybackErrorKind(
    val label: String,
    val retryable: Boolean,
    val autoSkipAllowed: Boolean = false,
) {
    OFFLINE("网络已离线", retryable = true),
    TIMEOUT("连接超时", retryable = true, autoSkipAllowed = true),
    NETWORK("网络连接失败", retryable = true, autoSkipAllowed = true),
    DNS_TLS("域名或安全连接失败", retryable = true, autoSkipAllowed = true),
    UPSTREAM_PROTOCOL("上游接口异常", retryable = false),
    UPSTREAM_UNAVAILABLE("上游服务暂时不可用", retryable = true, autoSkipAllowed = true),
    VERIFICATION("需要安全验证", retryable = false),
    AUTH_EXPIRED("登录已失效", retryable = false),
    RIGHTS("权益不足", retryable = false),
    REGION("地区受限", retryable = false),
    URL_EXPIRED("播放地址过期", retryable = true, autoSkipAllowed = true),
    CDN_REJECTED("CDN 拒绝请求", retryable = true, autoSkipAllowed = true),
    DECODE("音频解码失败", retryable = false),
    LOCAL_UNAVAILABLE("本地文件不可用", retryable = false),
    STORAGE("本地存储写入失败", retryable = false),
    ENGINE("播放器错误", retryable = false),
    UNKNOWN("未知错误", retryable = false),
}

data class PlaybackFailure(
    val kind: PlaybackErrorKind,
    val userMessage: String,
    val actionHint: String = kind.actionHint,
    val upstreamCode: Int? = null,
    val httpStatus: Int? = null,
    val diagnosticCode: String = "",
    val retryable: Boolean = kind.retryable,
    val forceFreshLease: Boolean = kind == PlaybackErrorKind.URL_EXPIRED ||
        kind == PlaybackErrorKind.CDN_REJECTED,
)

internal val PlaybackErrorKind.actionHint: String
    get() = when (this) {
        PlaybackErrorKind.OFFLINE -> "恢复网络后会尝试从此处继续"
        PlaybackErrorKind.TIMEOUT -> "网络较慢或服务无响应，请稍后重试"
        PlaybackErrorKind.NETWORK -> "请检查网络连接后重试"
        PlaybackErrorKind.DNS_TLS -> "请检查网络、系统时间或证书后重试"
        PlaybackErrorKind.UPSTREAM_PROTOCOL -> "酷狗接口可能已变更或返回缺字段，请稍后重试或检查更新"
        PlaybackErrorKind.UPSTREAM_UNAVAILABLE -> "酷狗服务暂时不可用，请稍后重试"
        PlaybackErrorKind.VERIFICATION -> "请在酷狗安全验证页完成验证后重试"
        PlaybackErrorKind.AUTH_EXPIRED -> "请重新扫码登录"
        PlaybackErrorKind.RIGHTS -> "当前账号没有这首歌的播放权益，可切换其他曲目"
        PlaybackErrorKind.REGION -> "当前地区暂不支持播放这首歌"
        PlaybackErrorKind.URL_EXPIRED -> "重试时会刷新当前曲目的播放地址"
        PlaybackErrorKind.CDN_REJECTED -> "音频 CDN 暂时拒绝，请稍后重试"
        PlaybackErrorKind.DECODE -> "无法解码这个音频，请尝试其他曲目"
        PlaybackErrorKind.LOCAL_UNAVAILABLE -> "请重新导入本地文件"
        PlaybackErrorKind.STORAGE -> "请清理存储空间后重试"
        PlaybackErrorKind.ENGINE -> "请稍后重试或切换曲目"
        PlaybackErrorKind.UNKNOWN -> "请稍后重试"
    }

private fun defaultMessage(kind: PlaybackErrorKind): String = when (kind) {
    PlaybackErrorKind.OFFLINE -> "网络已断开"
    PlaybackErrorKind.TIMEOUT -> "连接超时"
    PlaybackErrorKind.NETWORK -> "网络连接失败"
    PlaybackErrorKind.DNS_TLS -> "域名解析或安全连接失败"
    PlaybackErrorKind.UPSTREAM_PROTOCOL -> "酷狗接口响应异常"
    PlaybackErrorKind.UPSTREAM_UNAVAILABLE -> "酷狗服务暂时不可用"
    PlaybackErrorKind.VERIFICATION -> "需要完成酷狗安全验证"
    PlaybackErrorKind.AUTH_EXPIRED -> "登录已失效"
    PlaybackErrorKind.RIGHTS -> "当前账号无法播放这首歌"
    PlaybackErrorKind.REGION -> "当前地区无法播放这首歌"
    PlaybackErrorKind.URL_EXPIRED -> "播放地址已过期"
    PlaybackErrorKind.CDN_REJECTED -> "音频服务暂时拒绝了播放请求"
    PlaybackErrorKind.DECODE -> "无法解码这个音频"
    PlaybackErrorKind.LOCAL_UNAVAILABLE -> "本地文件不可用"
    PlaybackErrorKind.STORAGE -> "本地存储写入失败，本次改动可能未保存"
    PlaybackErrorKind.ENGINE -> "播放器暂时不可用"
    PlaybackErrorKind.UNKNOWN -> "播放遇到未知问题"
}

object PlaybackErrorPolicy {
    const val MAX_RETRIES_PER_TRACK = 2
    const val MAX_AUTO_SKIPS = 3
    const val MAX_PREFETCH_FAILURES = 3
    const val BASE_RETRY_DELAY_MS = 1_000L
    const val MAX_RETRY_DELAY_MS = 8_000L
    const val JITTER_FRACTION = 0.25
    const val LONG_OFFLINE_THRESHOLD_MS = 120_000L
    const val PREPARE_TIMEOUT_MS = 45_000L
    const val STALL_TIMEOUT_MS = 25_000L

    private val networkKinds = setOf(
        PlaybackErrorKind.NETWORK,
        PlaybackErrorKind.TIMEOUT,
        PlaybackErrorKind.DNS_TLS,
        PlaybackErrorKind.CDN_REJECTED,
    )

    fun classify(error: Throwable, networkAvailable: Boolean, local: Boolean = false): PlaybackFailure {
        val initialKind: PlaybackErrorKind = when (error) {
            is KugouAuthExpiredException -> PlaybackErrorKind.AUTH_EXPIRED
            is KugouSongUrlException -> kindForSongUrl(error)
            is KugouException -> error.kind.takeIf { it != PlaybackErrorKind.UNKNOWN } ?: PlaybackErrorKind.UNKNOWN
            is SocketTimeoutException -> PlaybackErrorKind.TIMEOUT
            is UnknownHostException -> PlaybackErrorKind.DNS_TLS
            is SSLException -> PlaybackErrorKind.DNS_TLS
            is ConnectException -> PlaybackErrorKind.NETWORK
            is InterruptedIOException -> PlaybackErrorKind.TIMEOUT
            is JSONException -> PlaybackErrorKind.UPSTREAM_PROTOCOL
            is IOException -> PlaybackErrorKind.NETWORK
            else -> PlaybackErrorKind.UNKNOWN
        }
        val kind = when {
            local && initialKind in networkKinds -> PlaybackErrorKind.UNKNOWN
            !networkAvailable && initialKind in networkKinds -> PlaybackErrorKind.OFFLINE
            else -> initialKind
        }
        val customMessage = when {
            kind == PlaybackErrorKind.RIGHTS &&
                !error.message.isNullOrBlank() -> error.message
            kind == PlaybackErrorKind.UNKNOWN &&
                error is KugouException &&
                !error.message.isNullOrBlank() -> error.message
            else -> null
        }
        val upstreamCode = when (error) {
            is KugouSongUrlException -> error.upstreamCode
            is KugouException -> error.upstreamCode
            else -> null
        }
        val httpStatus = (error as? KugouException)?.httpStatus
        val codeSummary = buildString {
            append(kind.name)
            upstreamCode?.let { append(" upstream=").append(it) }
            httpStatus?.let { append(" http=").append(it) }
            append(" exception=").append(error.javaClass.simpleName)
        }
        return PlaybackFailure(
            kind = kind,
            userMessage = customMessage ?: defaultMessage(kind),
            upstreamCode = upstreamCode,
            httpStatus = httpStatus,
            diagnosticCode = codeSummary,
        )
    }

    fun fromMediaError(
        what: Int,
        extra: Int,
        local: Boolean,
        networkAvailable: Boolean,
    ): PlaybackFailure {
        val kind = when {
            local -> PlaybackErrorKind.DECODE
            !networkAvailable -> PlaybackErrorKind.OFFLINE
            what == 100 -> PlaybackErrorKind.ENGINE
            extra == -110 -> PlaybackErrorKind.TIMEOUT
            extra == -1004 -> PlaybackErrorKind.URL_EXPIRED
            extra == -1007 || extra == -1010 || extra == -1005 -> PlaybackErrorKind.DECODE
            else -> PlaybackErrorKind.URL_EXPIRED
        }
        return PlaybackFailure(
            kind = kind,
            userMessage = defaultMessage(kind),
            diagnosticCode = "${kind.name} mediaWhat=$what mediaExtra=$extra",
            retryable = kind.retryable,
        )
    }

    /** 仅用于音频输出/播放器未给出可解码错误码时的分类。 */
    fun engineError(message: String, local: Boolean, networkAvailable: Boolean): PlaybackFailure {
        val kind = when {
            local -> PlaybackErrorKind.DECODE
            !networkAvailable -> PlaybackErrorKind.OFFLINE
            else -> PlaybackErrorKind.URL_EXPIRED
        }
        return PlaybackFailure(
            kind = kind,
            userMessage = if (kind == PlaybackErrorKind.DECODE) message.ifBlank { defaultMessage(kind) } else defaultMessage(kind),
            diagnosticCode = "${kind.name} engineError",
            retryable = kind.retryable,
        )
    }

    fun httpFailure(host: String, status: Int): PlaybackFailure {
        val kind = when {
            host.contains("trackercdn") && (status == 403 || status == 404 || status == 410) ->
                PlaybackErrorKind.CDN_REJECTED
            status == 401 || status == 403 -> PlaybackErrorKind.UPSTREAM_PROTOCOL
            status == 429 || status >= 500 -> PlaybackErrorKind.UPSTREAM_UNAVAILABLE
            status == 404 || status == 410 -> PlaybackErrorKind.UPSTREAM_PROTOCOL
            else -> PlaybackErrorKind.UPSTREAM_PROTOCOL
        }
        return PlaybackFailure(
            kind = kind,
            userMessage = defaultMessage(kind),
            httpStatus = status,
            diagnosticCode = "${kind.name} http=$status host=${safeHost(host)}",
        )
    }

    fun isOfflineOrNetworkFailure(failure: PlaybackFailure, networkAvailable: Boolean): Boolean =
        failure.kind == PlaybackErrorKind.OFFLINE ||
            (!networkAvailable && failure.kind in networkKinds)

    /** 指数退避的基准：1s、2s、4s，封顶 8s。 */
    fun backoffBaseMs(attempt: Int): Long {
        val shift = (attempt - 1).coerceIn(0, 4)
        return (BASE_RETRY_DELAY_MS shl shift).coerceAtMost(MAX_RETRY_DELAY_MS)
    }

    /** 在 ±25% 内抖动，避免大量任务在同一时刻重试。 */
    fun backoffMs(attempt: Int, jitterFraction: Double): Long {
        val bounded = jitterFraction.coerceIn(-JITTER_FRACTION, JITTER_FRACTION)
        return (backoffBaseMs(attempt) * (1.0 + bounded)).roundToLong().coerceAtLeast(100L)
    }

    fun retryDelayMs(attempt: Int, random: Random = Random.Default): Long =
        backoffMs(attempt, random.nextDouble(-JITTER_FRACTION, JITTER_FRACTION))

    /** 预取只是优化；失败后最多再试到 [MAX_PREFETCH_FAILURES]，冷却后交给正式切歌流程。 */
    fun prefetchRetryDelayMs(failureCount: Int): Long =
        (2_000L shl (failureCount - 1).coerceIn(0, 4)).coerceAtMost(30_000L)

    /** 短时离线恢复可以自动继续；达到阈值后只提示用户手动继续，不自动出声。 */
    fun shouldAutoResumeAfterOffline(offlineMs: Long): Boolean =
        offlineMs >= 0L && offlineMs < LONG_OFFLINE_THRESHOLD_MS

    private fun kindForSongUrl(error: KugouSongUrlException): PlaybackErrorKind = when (error.failure) {
        SongUrlFailure.RIGHTS -> PlaybackErrorKind.RIGHTS
        SongUrlFailure.LOGIN_EXPIRED -> PlaybackErrorKind.AUTH_EXPIRED
        SongUrlFailure.VERIFICATION -> PlaybackErrorKind.VERIFICATION
        SongUrlFailure.REGION -> PlaybackErrorKind.REGION
        SongUrlFailure.UPSTREAM -> PlaybackErrorKind.UPSTREAM_PROTOCOL
        SongUrlFailure.NETWORK -> PlaybackErrorKind.NETWORK
        SongUrlFailure.UNAVAILABLE -> when (error.upstreamCode) {
            20006, 20010 -> PlaybackErrorKind.UPSTREAM_PROTOCOL
            else -> PlaybackErrorKind.UPSTREAM_UNAVAILABLE
        }
    }

    private fun safeHost(host: String): String {
        return host.lowercase().take(80).filter { it.isLetterOrDigit() || it == '.' || it == '-' }
    }
}
