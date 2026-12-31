package com.yanmusic.engine.app

import android.app.Application
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DiagnosticsTest {
    private val onlineTrack = Track(
        id = "kugou:abc",
        title = "晴天 token=title-secret",
        artist = "周杰伦",
        hash = "HASH123",
    )
    private val localTrack = Track(
        id = "local:1",
        title = "本地录音",
        artist = "自己",
        localUri = "content://media/external/audio/media/1",
    )

    @Test
    fun urlsAreReducedToSchemeHostAndPath() {
        assertEquals(
            "https://cdn.example.com/path/audio.mp3",
            DiagnosticsRedactor.sanitize("https://cdn.example.com/path/audio.mp3?sign=abc&token=xyz#frag"),
        )
        assertEquals("<local-content-uri>", DiagnosticsRedactor.sanitize("content://media/external/audio/media/1"))
        assertEquals(
            "connect https://host.example/a ok",
            DiagnosticsRedactor.sanitize("connect https://user:pass@host.example/a?k=v ok"),
        )
    }

    @Test
    fun sensitivePairsAndCookiesAreRedacted() {
        val raw = "token=abc123 dfid=22 mid=33 signature=44 accesskey=55 qrcode=66 " +
            "userid=77 guid=88 password=99 secret=10 authorization:BearerXYZ Cookie: a=1; b=2"
        val safe = DiagnosticsRedactor.sanitize(raw)
        listOf("abc123", "22", "33", "44", "55", "66", "77", "88", "99", "BearerXYZ", "a=1").forEach {
            assertFalse(safe.contains(it), "leaked '$it' in: $safe")
        }
        assertTrue(safe.contains("<redacted>"))
        assertTrue(safe.contains("Cookie=<redacted>"))
    }

    @Test
    fun controlCharactersAreFlattenedAndLengthIsBounded() {
        val collapsed = DiagnosticsRedactor.sanitize("line1\nline2\tline3\rline4")
        assertEquals("line1 line2 line3 line4", collapsed)
        assertEquals(11, DiagnosticsRedactor.sanitize("abcdefghijklmnopqrstuvwxyz", 10).length)
        assertTrue(DiagnosticsRedactor.sanitize("x".repeat(100), 10).endsWith("…"))
        assertEquals("", DiagnosticsRedactor.sanitize(""))
    }

    @Test
    fun diagnosticRingIsBoundedAndSanitized() {
        var now = 1_000L
        val log = DiagnosticLog(clock = { now++ })
        repeat(130) { index ->
            log.record(
                "failure",
                "code-$index token=code-secret",
                "detail-$index signature=detail-secret",
                if (index % 2 == 0) onlineTrack else localTrack,
            )
        }
        val events = log.snapshot()
        assertEquals(120, events.size)
        assertEquals("code-10 token=<redacted>", events.first().code)
        assertEquals("code-129 token=<redacted>", events.last().code)
        assertTrue(events.all { it.detail.contains("<redacted>") })
        assertFalse(events.any { it.code.contains("code-secret") || it.detail.contains("detail-secret") })
        assertEquals(onlineTrack.title.replace("title-secret", "<redacted>"), events.first().trackTitle)
        assertTrue(events.first().trackHash == "HASH123")
        assertTrue(events.last().trackHash.isEmpty())
        assertEquals(1_010L, events.first().timeMs)
        assertEquals(1_129L, events.last().timeMs)

        log.clear()
        assertTrue(log.snapshot().isEmpty())
    }

    @Test
    fun diagnosticRingHonoursSmallConfiguredLimit() {
        val log = DiagnosticLog(maxEntries = 2)
        repeat(25) { log.record("cat", "event-$it") }
        assertEquals(10, log.snapshot().size)
        assertEquals("event-15", log.snapshot().first().code)
    }

    @Test
    fun snapshotOfOfflineLocalTrackIsSanitizedAndUsesLocalIdentity() {
        var now = 5_000L
        val log = DiagnosticLog(clock = { now++ })
        log.record("failure", "OFFLINE", "token=event-secret", localTrack)
        val state = PlayerSnapshot(
            queue = listOf(localTrack),
            currentIndex = 0,
            isPaused = false,
            positionMs = 12_000L,
            durationMs = 60_000L,
            waitingForNetwork = true,
            networkAvailable = false,
            errorKind = PlaybackErrorKind.OFFLINE,
            errorHint = "恢复网络后会尝试从此处继续",
            retryCount = 2,
            lastError = "token=state-secret",
        )
        val snapshot = buildDiagnosticsSnapshot(state, log.snapshot(), audioManager = null, nowMs = 6_000L)
        val json = snapshot.toJson()
        val root = JSONObject(json)

        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals("waiting_for_network", root.getJSONObject("playback").getString("status"))
        assertEquals(2, root.getJSONObject("playback").getInt("retryCount"))
        assertFalse(root.getJSONObject("playback").getBoolean("networkAvailable"))
        assertTrue(root.getJSONObject("playback").getBoolean("waitingForNetwork"))
        assertEquals("网络已离线", root.getJSONObject("playback").getString("lastErrorKind"))
        assertEquals("local", root.getJSONObject("currentTrack").getString("id"))
        assertTrue(root.getJSONObject("currentTrack").getBoolean("isLocal"))
        assertEquals("", root.getJSONObject("currentTrack").getString("hash"))
        assertEquals("debug", root.getJSONObject("app").getString("buildType"))
        assertEquals("未知", root.getJSONObject("engine").getString("audioOutputs"))
        assertEquals("OFFLINE", root.getJSONArray("recentEvents").getJSONObject(0).getString("code"))

        listOf("state-secret", "event-secret", "content://media", "localUri").forEach {
            assertFalse(json.contains(it), "diagnostics leaked '$it'")
        }
    }

    @Test
    fun snapshotKeepsOnlineIdentityButNotPlaybackUrl() {
        val state = PlayerSnapshot(
            queue = listOf(onlineTrack),
            currentIndex = 0,
            isPlaying = true,
            positionMs = 3_000L,
            durationMs = 200_000L,
            streamLabel = "标准音质",
            quality = AudioQuality.LOSSLESS,
        )
        val snapshot = buildDiagnosticsSnapshot(state, emptyList(), audioManager = null, nowMs = 1L)
        val root = JSONObject(snapshot.toJson())
        assertEquals("kugou:abc", root.getJSONObject("currentTrack").getString("id"))
        assertEquals("HASH123", root.getJSONObject("currentTrack").getString("hash"))
        assertEquals("playing", root.getJSONObject("playback").getString("status"))
        assertEquals("无损", root.getJSONObject("playback").getString("qualityPreference"))
        assertEquals(1, root.getJSONObject("playback").getInt("queueSize"))
        assertEquals(1, snapshot.queueSize)
        assertFalse(root.toString().contains("https://"))
        assertFalse(root.toString().contains("content://"))
    }
}
