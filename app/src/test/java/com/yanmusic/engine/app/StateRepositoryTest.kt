package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = StateRepositoryTest.TestApplication::class)
class StateRepositoryTest {
    class TestApplication : Application()

    @Test
    fun legacyMigrationThenRoomAndDataStoreRoundTrip() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = Track(
            id = "kugou:first",
            title = "第一首",
            artist = "歌手甲",
            durationMs = 200_000L,
            hash = "first",
            albumId = "11",
            albumAudioId = "22",
        )
        val second = Track(
            id = "kugou:second",
            title = "第二首",
            artist = "歌手乙",
            hash = "second",
            freeHint = true,
        )
        val legacy = context.getSharedPreferences("yan_music_library", Context.MODE_PRIVATE)
        legacy.edit()
            .putString("favorites_v1", LibraryStore.encodeTracks(listOf(first)))
            .putString("recent_v1", LibraryStore.encodeTracks(listOf(second, first)))
            .putString("queue_v1", LibraryStore.encodeTracks(listOf(first, second)))
            .putInt("current_index", 1)
            .putLong("position_ms", 4_321L)
            .putString("play_mode", PlayMode.SHUFFLE.name)
            .putString("quality", AudioQuality.STANDARD.name)
            .putBoolean("dark_theme", true)
            .putInt("forced_next_index", 1)
            .commit()

        val repository = StateRepository(context)
        val migrated = repository.load()
        assertTrue(migrated.warnings.isEmpty())
        assertEquals(listOf(first), migrated.favorites)
        assertEquals(listOf(second, first), migrated.recent)
        assertEquals(listOf(first, second), migrated.queue)
        assertEquals(1, migrated.currentIndex)
        assertEquals(4_321L, migrated.positionMs)
        assertEquals(PlayMode.SHUFFLE, migrated.mode)
        assertEquals(AudioQuality.STANDARD, migrated.quality)
        assertTrue(migrated.darkTheme)
        assertEquals(1, migrated.forcedNextIndex)
        assertTrue(legacy.getBoolean("migration_v5_done", false))

        repository.saveLibrary(favorites = listOf(second), recent = listOf(first, second))
        repository.savePlayer(
            PlayerSnapshot(
                queue = listOf(first, second, first),
                currentIndex = 2,
                positionMs = 7_777L,
                durationMs = 200_000L,
                mode = PlayMode.SINGLE_LOOP,
                quality = AudioQuality.LOSSLESS,
            ),
            forcedNextIndex = 1,
        )
        repository.savePosition(8_888L)
        repository.saveTheme(false)
        repository.saveQuality(AudioQuality.LOSSLESS)

        val reopened = StateRepository(context).load()
        assertTrue(reopened.warnings.isEmpty())
        assertEquals(listOf(second), reopened.favorites)
        assertEquals(listOf(first, second), reopened.recent)
        assertEquals(listOf(first, second, first), reopened.queue)
        assertEquals(2, reopened.currentIndex)
        assertEquals(8_888L, reopened.positionMs)
        assertEquals(PlayMode.SINGLE_LOOP, reopened.mode)
        assertEquals(AudioQuality.LOSSLESS, reopened.quality)
        assertFalse(reopened.darkTheme)
        assertEquals(1, reopened.forcedNextIndex)
    }

    @Test
    fun missingFavoritesTableIsRebuiltWithoutLosingOtherTables() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = StateRepository(context)
        repository.load()
        val track = Track(
            id = "kugou:keep",
            title = "保留",
            artist = "歌手",
            durationMs = 180_000L,
            hash = "keep",
        )
        repository.saveLibrary(favorites = listOf(track), recent = listOf(track))
        repository.savePlayer(
            PlayerSnapshot(
                queue = listOf(track),
                currentIndex = 0,
                positionMs = 1_234L,
                durationMs = 180_000L,
                mode = PlayMode.SHUFFLE,
            ),
            forcedNextIndex = null,
        )

        val dbFile = context.getDatabasePath(StateDatabase.DATABASE_NAME)
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE favorites")
        }

        val loaded = repository.load()
        assertTrue(loaded.favorites.isEmpty())
        assertEquals(listOf(track), loaded.recent)
        assertEquals(listOf(track), loaded.queue)
        assertEquals(0, loaded.currentIndex)
        assertEquals(1_234L, loaded.positionMs)
        assertEquals(PlayMode.SHUFFLE, loaded.mode)
        assertTrue(loaded.warnings.any { it.contains("本地数据库部分损坏") && it.contains("收藏") })
    }
}
