package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageMigrationTest {
    private val v04Track = Track(
        id = "kugou:abc",
        title = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
        hash = "abc",
        highHash = "def",
        losslessHash = "ghi",
        coverUrl = "https://imge.kugou.com/a.jpg",
        albumId = "966846",
        albumAudioId = "20505418",
    )
    private val localTrack = Track(
        id = "local:content://docs/audio.mp3",
        title = "本地音频",
        artist = "未知歌手",
        localUri = "content://docs/audio.mp3",
    )
    private val thirdTrack = Track(
        id = "kugou:third",
        title = "第三首",
        artist = "歌手",
        hash = "third",
        freeHint = true,
    )

    @Test
    fun v04SnapshotKeepsAllTablesOrderDuplicatesAndSettings() {
        val raw = LegacyRawSnapshot(
            favoritesJson = LibraryStore.encodeTracks(listOf(v04Track, localTrack)),
            recentJson = LibraryStore.encodeTracks(listOf(thirdTrack, v04Track)),
            queueJson = LibraryStore.encodeTracks(listOf(v04Track, thirdTrack, v04Track)),
            currentIndex = 2,
            positionMs = 91_250L,
            mode = PlayMode.SHUFFLE.name,
            quality = AudioQuality.LOSSLESS.name,
            darkTheme = true,
            forcedNextIndex = 1,
        )
        val state = LegacySnapshotParser.parse(raw)
        assertTrue(state.warnings.isEmpty())
        assertEquals(listOf(v04Track, localTrack), state.favorites)
        assertEquals(listOf(thirdTrack, v04Track), state.recent)
        assertEquals(listOf(v04Track, thirdTrack, v04Track), state.queue)
        assertEquals(2, state.currentIndex)
        assertEquals(91_250L, state.positionMs)
        assertEquals(PlayMode.SHUFFLE, state.mode)
        assertEquals(AudioQuality.LOSSLESS, state.quality)
        assertTrue(state.darkTheme)
        assertEquals(1, state.forcedNextIndex)
    }

    @Test
    fun v03SnapshotWithoutAlbumIdsDecodesWithDefaults() {
        val array = JSONArray().put(LibraryStore.encodeTrack(v04Track))
        array.getJSONObject(0).remove("albumId")
        array.getJSONObject(0).remove("albumAudioId")
        val state = LegacySnapshotParser.parse(
            LegacyRawSnapshot(
                favoritesJson = array.toString(),
                recentJson = null,
                queueJson = array.toString(),
                currentIndex = 0,
                positionMs = 1_000L,
                mode = null,
                quality = null,
                darkTheme = false,
                forcedNextIndex = -1,
            ),
        )
        assertTrue(state.warnings.isEmpty())
        assertEquals("", state.favorites.single().albumId)
        assertEquals("", state.favorites.single().albumAudioId)
        assertEquals(PlayMode.LIST_LOOP, state.mode)
        assertEquals(AudioQuality.HIGH, state.quality)
        assertNull(state.forcedNextIndex)
    }

    @Test
    fun corruptFavoritesTableDoesNotEraseRecentOrQueue() {
        val state = LegacySnapshotParser.parse(
            LegacyRawSnapshot(
                favoritesJson = "{not-json",
                recentJson = LibraryStore.encodeTracks(listOf(thirdTrack)),
                queueJson = LibraryStore.encodeTracks(listOf(v04Track, thirdTrack)),
                currentIndex = 1,
                positionMs = 2_000L,
                mode = PlayMode.LIST_LOOP.name,
                quality = AudioQuality.HIGH.name,
                darkTheme = false,
                forcedNextIndex = -1,
            ),
        )
        assertTrue(state.favorites.isEmpty())
        assertEquals(listOf(thirdTrack), state.recent)
        assertEquals(listOf(v04Track, thirdTrack), state.queue)
        assertEquals(1, state.currentIndex)
        assertTrue(state.warnings.single().contains("收藏"))
        assertTrue(state.warnings.single().contains("已重建该表"))
    }

    @Test
    fun malformedSingleEntryIsSkippedButValidEntriesSurvive() {
        val array = JSONArray()
            .put(JSONObject().put("title", "没有 id"))
            .put(LibraryStore.encodeTrack(v04Track))
            .put("not-an-object")
        val state = LegacySnapshotParser.parse(
            LegacyRawSnapshot(
                favoritesJson = null,
                recentJson = array.toString(),
                queueJson = null,
                currentIndex = -1,
                positionMs = 0L,
                mode = null,
                quality = null,
                darkTheme = false,
                forcedNextIndex = -1,
            ),
        )
        assertEquals(listOf(v04Track), state.recent)
        assertTrue(state.warnings.single().contains("2 条无法读取"))
        assertEquals(-1, state.currentIndex)
    }

    @Test
    fun invalidSettingsFallBackWithNoticeAndEmptyQueueIsSafe() {
        val state = LegacySnapshotParser.parse(
            LegacyRawSnapshot(
                favoritesJson = "[]",
                recentJson = "[]",
                queueJson = "[]",
                currentIndex = 8,
                positionMs = -50L,
                mode = "NO_SUCH_MODE",
                quality = "NO_SUCH_QUALITY",
                darkTheme = false,
                forcedNextIndex = 4,
            ),
        )
        assertEquals(-1, state.currentIndex)
        assertEquals(0L, state.positionMs)
        assertNull(state.forcedNextIndex)
        assertEquals(PlayMode.LIST_LOOP, state.mode)
        assertEquals(AudioQuality.HIGH, state.quality)
        assertEquals(2, state.warnings.size)
    }

    @Test
    fun runtimeLocalAvailabilityIsNotPersisted() {
        val encoded = LibraryStore.encodeTrack(localTrack.copy(localAvailable = false))
        assertFalse(encoded.has("localAvailable"))
        assertTrue(LibraryStore.decodeTrack(encoded)!!.localAvailable)
    }
}
