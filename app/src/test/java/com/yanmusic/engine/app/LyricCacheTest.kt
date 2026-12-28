package com.yanmusic.engine.app

import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricCacheTest {
    private fun tempDir(): File = Files.createTempDirectory("yan-lyric-cache").toFile()

    @Test
    fun entriesExpireAfterTtl() {
        val root = tempDir()
        try {
            var now = 1_700_000_000_000L
            val cache = LyricCache(root, maxEntries = 4, ttlMs = 5_000L, clock = { now })
            val key = "track:dur"
            val lines = listOf(LyricLine(100L, "主歌词", "translation"))
            assertTrue(cache.put(key, LyricLoadState.LOADED, lines))
            now += 4_999L
            assertEquals(lines, cache.get(key)?.lines)
            now += 2L
            assertNull(cache.get(key))
            assertEquals(0, cache.size())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cacheIsBoundedAndEvictsLeastRecentlyUsed() {
        val root = tempDir()
        try {
            var now = 1_700_000_000_000L
            val cache = LyricCache(root, maxEntries = 2, ttlMs = 60_000L, clock = { now })
            fun lines(id: String) = listOf(LyricLine(0L, "歌词-$id"))
            assertTrue(cache.put("k1", LyricLoadState.LOADED, lines("1")))
            now += 1_000L
            assertTrue(cache.put("k2", LyricLoadState.LOADED, lines("2")))
            assertEquals(2, cache.size())
            now += 1_000L
            assertNotNull(cache.get("k1"))
            now += 1_000L
            assertTrue(cache.put("k3", LyricLoadState.LOADED, lines("3")))
            assertEquals(2, cache.size())
            assertNotNull(cache.get("k1"))
            assertNull(cache.get("k2"))
            assertNotNull(cache.get("k3"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun clearRemovesFilesAndRejectsLateResultsFromOldEpoch() {
        val root = tempDir()
        try {
            var now = 1_700_000_000_000L
            val cache = LyricCache(root, maxEntries = 5, ttlMs = 60_000L, clock = { now })
            val lines = listOf(LyricLine(0L, "旧歌词"))
            assertTrue(cache.put("k1", LyricLoadState.LOADED, lines))
            val oldEpoch = cache.epoch()
            cache.clear()
            assertEquals(0, cache.size())
            assertNull(cache.get("k1"))
            assertFalse(cache.put("k1", LyricLoadState.LOADED, lines, epoch = oldEpoch))
            assertNull(cache.get("k1"))
            assertTrue(cache.put("k1", LyricLoadState.LOADED, lines, epoch = cache.epoch()))
            assertNotNull(cache.get("k1"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun corruptFilesAreIgnoredAndRemoved() {
        val root = tempDir()
        try {
            var now = 1_700_000_000_000L
            val cache = LyricCache(root, maxEntries = 5, ttlMs = 60_000L, clock = { now })
            assertTrue(cache.put("k1", LyricLoadState.LOADED, listOf(LyricLine(0L, "正常"))))
            val file = root.listFiles()?.singleOrNull { it.extension == "json" }
            assertNotNull(file)
            file.writeText("{ this is not json")
            assertNull(cache.get("k1"))
            assertFalse(file.exists())
            assertEquals(0, cache.size())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failedIsNotCachedWhileEmptyAndInstrumentalAre() {
        val root = tempDir()
        try {
            val cache = LyricCache(root, maxEntries = 5, ttlMs = 60_000L)
            assertFalse(cache.put("failed", LyricLoadState.FAILED, emptyList()))
            assertNull(cache.get("failed"))
            assertTrue(cache.put("empty", LyricLoadState.EMPTY, emptyList()))
            assertTrue(cache.put("inst", LyricLoadState.INSTRUMENTAL, emptyList()))
            assertEquals(LyricLoadState.EMPTY, cache.get("empty")?.state)
            assertEquals(LyricLoadState.INSTRUMENTAL, cache.get("inst")?.state)
            assertFalse(cache.put("bad-loaded", LyricLoadState.LOADED, emptyList()))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun keyIncludesDurationSoDifferentRecordingsDoNotCollide() {
        val root = tempDir()
        try {
            val cache = LyricCache(root)
            val a = Track(id = "k", title = "t", artist = "a", hash = "ABC", durationMs = 200_000L)
            val b = a.copy(durationMs = 205_000L)
            assertEquals("abc:200000", cache.keyFor(a))
            assertEquals("abc:205000", cache.keyFor(b))
            assertNull(cache.keyFor(a.copy(hash = "")))
            assertEquals(null, cache.keyFor(a.copy(hash = "  ")))
        } finally {
            root.deleteRecursively()
        }
    }
}
