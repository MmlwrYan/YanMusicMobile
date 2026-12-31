package com.yanmusic.engine.app

import org.json.JSONException
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackErrorsTest {
    @Test
    fun networkErrorsRespectAvailabilityAndLocalFlag() {
        assertEquals(
            PlaybackErrorKind.OFFLINE,
            PlaybackErrorPolicy.classify(UnknownHostException("x"), networkAvailable = false).kind,
        )
        assertEquals(
            PlaybackErrorKind.DNS_TLS,
            PlaybackErrorPolicy.classify(UnknownHostException("x"), networkAvailable = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.DNS_TLS,
            PlaybackErrorPolicy.classify(SSLHandshakeException("x"), networkAvailable = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.TIMEOUT,
            PlaybackErrorPolicy.classify(SocketTimeoutException("x"), networkAvailable = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.NETWORK,
            PlaybackErrorPolicy.classify(ConnectException("x"), networkAvailable = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.OFFLINE,
            PlaybackErrorPolicy.classify(SocketTimeoutException("x"), networkAvailable = false).kind,
        )
        assertEquals(
            PlaybackErrorKind.UNKNOWN,
            PlaybackErrorPolicy.classify(UnknownHostException("x"), networkAvailable = true, local = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.UPSTREAM_PROTOCOL,
            PlaybackErrorPolicy.classify(JSONException("bad json"), networkAvailable = true).kind,
        )
    }

    @Test
    fun kugouExceptionsKeepClassificationAndDiagnosticCodes() {
        val protocol = PlaybackErrorPolicy.classify(
            KugouException("缺字段", PlaybackErrorKind.UPSTREAM_PROTOCOL, httpStatus = 502, upstreamCode = 7),
            networkAvailable = true,
        )
        assertEquals(PlaybackErrorKind.UPSTREAM_PROTOCOL, protocol.kind)
        assertEquals(502, protocol.httpStatus)
        assertEquals(7, protocol.upstreamCode)
        assertTrue(protocol.diagnosticCode.contains("UPSTREAM_PROTOCOL"))
        assertTrue(protocol.diagnosticCode.contains("upstream=7"))
        assertTrue(protocol.diagnosticCode.contains("http=502"))
        assertFalse(protocol.retryable)

        val auth = PlaybackErrorPolicy.classify(KugouAuthExpiredException(), networkAvailable = true)
        assertEquals(PlaybackErrorKind.AUTH_EXPIRED, auth.kind)
        assertFalse(auth.retryable)

        val rights = PlaybackErrorPolicy.classify(
            KugouException("本曲为会员专享", PlaybackErrorKind.RIGHTS),
            networkAvailable = true,
        )
        assertEquals(PlaybackErrorKind.RIGHTS, rights.kind)
        assertEquals("本曲为会员专享", rights.userMessage)

        val unknown = PlaybackErrorPolicy.classify(
            KugouException("可解释的未知错误"),
            networkAvailable = true,
        )
        assertEquals(PlaybackErrorKind.UNKNOWN, unknown.kind)
        assertEquals("可解释的未知错误", unknown.userMessage)
    }

    @Test
    fun songUrlFailuresMapToUserFacingKinds() {
        fun kind(failure: SongUrlFailure, code: Int? = null) = PlaybackErrorPolicy.classify(
            KugouSongUrlException("x", failure, code),
            networkAvailable = true,
        ).kind

        assertEquals(PlaybackErrorKind.RIGHTS, kind(SongUrlFailure.RIGHTS))
        assertEquals(PlaybackErrorKind.AUTH_EXPIRED, kind(SongUrlFailure.LOGIN_EXPIRED))
        assertEquals(PlaybackErrorKind.VERIFICATION, kind(SongUrlFailure.VERIFICATION))
        assertEquals(PlaybackErrorKind.REGION, kind(SongUrlFailure.REGION))
        assertEquals(PlaybackErrorKind.UPSTREAM_PROTOCOL, kind(SongUrlFailure.UPSTREAM))
        assertEquals(PlaybackErrorKind.NETWORK, kind(SongUrlFailure.NETWORK))
        assertEquals(PlaybackErrorKind.UPSTREAM_PROTOCOL, kind(SongUrlFailure.UNAVAILABLE, 20006))
        assertEquals(PlaybackErrorKind.UPSTREAM_PROTOCOL, kind(SongUrlFailure.UNAVAILABLE, 20010))
        assertEquals(PlaybackErrorKind.UPSTREAM_UNAVAILABLE, kind(SongUrlFailure.UNAVAILABLE, 12345))
        assertEquals(PlaybackErrorKind.UPSTREAM_UNAVAILABLE, kind(SongUrlFailure.UNAVAILABLE))
    }

    @Test
    fun mediaPlayerErrorsMapByExtraCode() {
        fun kind(what: Int, extra: Int, local: Boolean = false, online: Boolean = true) =
            PlaybackErrorPolicy.fromMediaError(what, extra, local, online).kind

        assertEquals(PlaybackErrorKind.URL_EXPIRED, kind(1, -1004))
        assertEquals(PlaybackErrorKind.TIMEOUT, kind(1, -110))
        assertEquals(PlaybackErrorKind.DECODE, kind(1, -1007))
        assertEquals(PlaybackErrorKind.DECODE, kind(1, -1010))
        assertEquals(PlaybackErrorKind.DECODE, kind(1, -1005))
        assertEquals(PlaybackErrorKind.ENGINE, kind(100, 0))
        assertEquals(PlaybackErrorKind.DECODE, kind(1, -1004, local = true))
        assertEquals(PlaybackErrorKind.OFFLINE, kind(1, -1004, online = false))
        assertEquals(PlaybackErrorKind.DECODE, kind(1, -1004, local = true, online = false))
        assertTrue(PlaybackErrorPolicy.fromMediaError(1, -1004, false, true).forceFreshLease)
    }

    @Test
    fun engineErrorUsesLocalOfflineAndOnlineBranches() {
        assertEquals(
            PlaybackErrorKind.DECODE,
            PlaybackErrorPolicy.engineError("x", local = true, networkAvailable = true).kind,
        )
        assertEquals(
            PlaybackErrorKind.OFFLINE,
            PlaybackErrorPolicy.engineError("x", local = false, networkAvailable = false).kind,
        )
        assertEquals(
            PlaybackErrorKind.URL_EXPIRED,
            PlaybackErrorPolicy.engineError("x", local = false, networkAvailable = true).kind,
        )
    }

    @Test
    fun httpFailuresSeparateCdnRejectionFromGatewayProblems() {
        assertEquals(
            PlaybackErrorKind.CDN_REJECTED,
            PlaybackErrorPolicy.httpFailure("trackercdn.kugou.com", 403).kind,
        )
        assertEquals(
            PlaybackErrorKind.CDN_REJECTED,
            PlaybackErrorPolicy.httpFailure("trackercdn.kugou.com", 404).kind,
        )
        assertEquals(
            PlaybackErrorKind.CDN_REJECTED,
            PlaybackErrorPolicy.httpFailure("trackercdn.kugou.com", 410).kind,
        )
        assertEquals(
            PlaybackErrorKind.UPSTREAM_PROTOCOL,
            PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 403).kind,
        )
        assertEquals(
            PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
            PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 429).kind,
        )
        assertEquals(
            PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
            PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 503).kind,
        )
        assertEquals(
            PlaybackErrorKind.UPSTREAM_PROTOCOL,
            PlaybackErrorPolicy.httpFailure("gateway.kugou.com", 404).kind,
        )
        val failure = PlaybackErrorPolicy.httpFailure("trackercdn.kugou.com", 403)
        assertEquals(403, failure.httpStatus)
        assertTrue(failure.diagnosticCode.contains("host=trackercdn.kugou.com"))
        assertFalse(failure.diagnosticCode.contains("?"))
    }

    @Test
    fun retryBackoffIsExponentialCappedAndJittered() {
        assertEquals(1_000L, PlaybackErrorPolicy.backoffBaseMs(1))
        assertEquals(2_000L, PlaybackErrorPolicy.backoffBaseMs(2))
        assertEquals(4_000L, PlaybackErrorPolicy.backoffBaseMs(3))
        assertEquals(8_000L, PlaybackErrorPolicy.backoffBaseMs(4))
        assertEquals(8_000L, PlaybackErrorPolicy.backoffBaseMs(100))
        assertEquals(750L, PlaybackErrorPolicy.backoffMs(1, -0.25))
        assertEquals(1_250L, PlaybackErrorPolicy.backoffMs(1, 0.25))
        assertEquals(750L, PlaybackErrorPolicy.backoffMs(1, -0.9))
        assertEquals(1_250L, PlaybackErrorPolicy.backoffMs(1, 0.9))
        assertEquals(2, PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK)
        assertEquals(3, PlaybackErrorPolicy.MAX_AUTO_SKIPS)

        val random = Random(42)
        repeat(50) {
            val delay = PlaybackErrorPolicy.retryDelayMs(1, random)
            assertTrue(delay in 750L..1_250L, "delay=$delay")
        }
        val capped = PlaybackErrorPolicy.retryDelayMs(12, random)
        assertTrue(capped in 6_000L..10_000L, "delay=$capped")
    }

    @Test
    fun longOfflineNeverAutoResumes() {
        assertTrue(PlaybackErrorPolicy.shouldAutoResumeAfterOffline(0L))
        assertTrue(
            PlaybackErrorPolicy.shouldAutoResumeAfterOffline(
                PlaybackErrorPolicy.LONG_OFFLINE_THRESHOLD_MS - 1,
            ),
        )
        assertFalse(
            PlaybackErrorPolicy.shouldAutoResumeAfterOffline(
                PlaybackErrorPolicy.LONG_OFFLINE_THRESHOLD_MS,
            ),
        )
        assertFalse(PlaybackErrorPolicy.shouldAutoResumeAfterOffline(10_000_000L))
        assertFalse(PlaybackErrorPolicy.shouldAutoResumeAfterOffline(-1L))
        assertEquals(120_000L, PlaybackErrorPolicy.LONG_OFFLINE_THRESHOLD_MS)
    }

    @Test
    fun prefetchFailuresUseBoundedBackoff() {
        assertEquals(2_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(1))
        assertEquals(4_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(2))
        assertEquals(8_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(3))
        assertEquals(16_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(4))
        assertEquals(30_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(5))
        assertEquals(30_000L, PlaybackErrorPolicy.prefetchRetryDelayMs(50))
        assertEquals(3, PlaybackErrorPolicy.MAX_PREFETCH_FAILURES)
    }

    @Test
    fun retryableAndSkipPermissionsMatchErrorKind() {
        assertTrue(PlaybackErrorKind.TIMEOUT.retryable)
        assertTrue(PlaybackErrorKind.TIMEOUT.autoSkipAllowed)
        assertTrue(PlaybackErrorKind.OFFLINE.retryable)
        assertFalse(PlaybackErrorKind.OFFLINE.autoSkipAllowed)
        assertFalse(PlaybackErrorKind.RIGHTS.retryable)
        assertFalse(PlaybackErrorKind.AUTH_EXPIRED.retryable)
        assertFalse(PlaybackErrorKind.VERIFICATION.retryable)
        assertFalse(PlaybackErrorKind.DECODE.autoSkipAllowed)
        assertTrue(PlaybackErrorKind.URL_EXPIRED.retryable)
        assertTrue(PlaybackErrorKind.URL_EXPIRED.autoSkipAllowed)

        val expired = PlaybackErrorPolicy.classify(
            KugouException("x", PlaybackErrorKind.URL_EXPIRED),
            networkAvailable = true,
        )
        assertTrue(expired.forceFreshLease)
        val rights = PlaybackErrorPolicy.classify(KugouException("x", PlaybackErrorKind.RIGHTS), true)
        assertFalse(rights.forceFreshLease)
        assertNull(rights.upstreamCode)
    }

    @Test
    fun offlineOrNetworkFailureOnlyWaitsForRecoverableConnectivity() {
        assertTrue(
            PlaybackErrorPolicy.isOfflineOrNetworkFailure(
                PlaybackFailure(PlaybackErrorKind.OFFLINE, "x"),
                networkAvailable = true,
            ),
        )
        assertTrue(
            PlaybackErrorPolicy.isOfflineOrNetworkFailure(
                PlaybackFailure(PlaybackErrorKind.TIMEOUT, "x"),
                networkAvailable = false,
            ),
        )
        assertFalse(
            PlaybackErrorPolicy.isOfflineOrNetworkFailure(
                PlaybackFailure(PlaybackErrorKind.TIMEOUT, "x"),
                networkAvailable = true,
            ),
        )
        assertFalse(
            PlaybackErrorPolicy.isOfflineOrNetworkFailure(
                PlaybackFailure(PlaybackErrorKind.RIGHTS, "x"),
                networkAvailable = false,
            ),
        )
    }
}
