package com.yanmusic.engine.app

import android.content.Intent
import com.yanmusic.engine.demo.BuildConfig
import kotlinx.coroutines.delay

/**
 * 仅 Debug 构建使用的故障注入开关，来源是 MusicActivity 的测试 Intent extras。
 * Release 中 [BuildConfig.DEBUG] 为 false，所有读取都直接返回空；不提供界面入口。
 *
 * 支持的 resolve 故障：timeout / http403 / http503 / missing / cdn / region / rights / auth / decode。
 * 这些在解析器边界模拟真实上游失败，用于验证错误分类、重试预算、退避和 UI；不改变真实 Release 行为。
 */
object DebugFaults {
    private val pendingResolveFaults = ArrayDeque<String>()
    private var resolveDelayMs = 0L
    private var resolveDelayRemaining = 0
    private var cdnFailureAfterMs = 0L

    @Synchronized
    fun configureFromIntent(intent: Intent?) {
        pendingResolveFaults.clear()
        if (!BuildConfig.DEBUG || intent == null) return
        val spec = intent.getStringExtra("debug_resolve_fault").orEmpty()
        for (part in spec.split(',')) {
            val pieces = part.trim().split(':')
            val kind = pieces.getOrNull(0)?.trim().orEmpty()
            val count = pieces.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 1
            if (kind.isNotEmpty()) repeat(count) { pendingResolveFaults.addLast(kind) }
        }
        resolveDelayMs = intent.getLongExtra("debug_resolve_delay_ms", 0L).coerceIn(0L, 30_000L)
        resolveDelayRemaining = if (resolveDelayMs > 0L) {
            intent.getIntExtra("debug_resolve_delay_count", 1).coerceIn(1, 20)
        } else {
            0
        }
        cdnFailureAfterMs = intent.getLongExtra("debug_cdn_fail_after_ms", 0L).coerceIn(0L, 120_000L)
    }

    @Synchronized
    fun clear() {
        pendingResolveFaults.clear()
        resolveDelayMs = 0L
        resolveDelayRemaining = 0
        cdnFailureAfterMs = 0L
    }

    suspend fun applyResolveDelay() {
        val waitMs = synchronized(this) {
            if (!BuildConfig.DEBUG || resolveDelayRemaining <= 0) {
                0L
            } else {
                resolveDelayRemaining--
                resolveDelayMs
            }
        }
        if (waitMs > 0L) delay(waitMs)
    }

    @Synchronized
    fun nextResolveFailure(): Throwable? {
        if (!BuildConfig.DEBUG) return null
        return when (pendingResolveFaults.removeFirstOrNull()) {
            "timeout" -> KugouException("连接超时", PlaybackErrorKind.TIMEOUT)
            "http403" -> PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 403).let { failure ->
                KugouException(failure.userMessage, failure.kind, httpStatus = failure.httpStatus)
            }
            "http503" -> PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 503).let { failure ->
                KugouException(failure.userMessage, failure.kind, httpStatus = failure.httpStatus)
            }
            "missing" -> KugouException(
                "酷狗播放接口返回缺字段",
                PlaybackErrorKind.UPSTREAM_PROTOCOL,
                upstreamCode = 20010,
            )
            "cdn" -> KugouException(
                "音频服务暂时拒绝了播放请求",
                PlaybackErrorKind.CDN_REJECTED,
                httpStatus = 403,
            )
            "region" -> KugouSongUrlException("这首歌在当前地区无法播放", SongUrlFailure.REGION)
            "rights" -> KugouSongUrlException(
                "这首歌需要会员或购买权益，当前账号暂时无法播放",
                SongUrlFailure.RIGHTS,
                35104,
            )
            "auth" -> KugouAuthExpiredException()
            "decode" -> KugouException("无法解码这个音频", PlaybackErrorKind.DECODE)
            else -> null
        }
    }

    @Synchronized
    fun nextCdnFailureDelayMs(): Long? {
        if (!BuildConfig.DEBUG || cdnFailureAfterMs <= 0L) return null
        val delayMs = cdnFailureAfterMs
        cdnFailureAfterMs = 0L
        return delayMs
    }
}
