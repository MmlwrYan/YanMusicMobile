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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StateRepositoryHistoryTest {
    @Test
    fun historyMetadataRoundTripsThroughRoom() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val track = Track(
            id = "kugou:history",
            title = "历史歌曲",
            artist = "歌手",
            hash = "history",
        )
        val playedAt = 1_767_000_000_123L
        val repository = StateRepository(context)
        // 真实设备上 v0.5 起迁移标记已存在；测试里先完成一次启动迁移，避免清空写入。
        repository.load()
        repository.saveHistory(listOf(HistoryEntry(track = track, playedAtMs = playedAt, playCount = 4)))

        val loaded = StateRepository(context).load()
        assertEquals(listOf(track), loaded.recent)
        assertEquals(1, loaded.history.size)
        assertEquals(playedAt, loaded.history[0].playedAtMs)
        assertEquals(4, loaded.history[0].playCount)
        assertEquals(track, loaded.history[0].track)

        // 模拟收藏切换时 saveLibrary 先写 recent、随后 saveHistory 恢复元数据的顺序。
        repository.saveLibrary(favorites = listOf(track), recent = listOf(track))
        repository.saveHistory(listOf(HistoryEntry(track = track, playedAtMs = playedAt, playCount = 5)))
        val again = StateRepository(context).load()
        assertEquals(5, again.history[0].playCount)
        assertEquals(playedAt, again.history[0].playedAtMs)
        assertEquals(listOf(track), again.favorites)
    }

    @Test
    fun v1RecentTableMigratesWithLegacyDefaults() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("yan_music_library", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("migration_v5_done", true)
            .commit()
        val file = context.getDatabasePath(StateDatabase.DATABASE_NAME)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tracks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, " +
                    "`hash` TEXT NOT NULL, `highHash` TEXT NOT NULL, `losslessHash` TEXT NOT NULL, " +
                    "`coverUrl` TEXT NOT NULL, `localUri` TEXT NOT NULL, `freeHint` INTEGER NOT NULL, " +
                    "`albumId` TEXT NOT NULL, `albumAudioId` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `favorites` (`trackId` TEXT NOT NULL, " +
                    "`sortOrder` INTEGER NOT NULL, PRIMARY KEY(`trackId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `recent` (`trackId` TEXT NOT NULL, " +
                    "`sortOrder` INTEGER NOT NULL, PRIMARY KEY(`trackId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `queue` (`sortOrder` INTEGER NOT NULL, " +
                    "`trackId` TEXT NOT NULL, PRIMARY KEY(`sortOrder`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `playback_state` (`id` INTEGER NOT NULL, " +
                    "`currentTrackId` TEXT, `currentIndex` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, " +
                    "`mode` TEXT NOT NULL, `forcedNextTrackId` TEXT, `forcedNextIndex` INTEGER, " +
                    "`updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'c445840f6df6ec527af477bea138f4e2')",
            )
            db.execSQL(
                "INSERT INTO tracks (id, title, artist, album, durationMs, hash, highHash, losslessHash, " +
                    "coverUrl, localUri, freeHint, albumId, albumAudioId) VALUES " +
                    "('kugou:migrated', '旧历史', '歌手', '', 1000, 'migrated', '', '', '', '', 0, '', '')",
            )
            db.execSQL("INSERT INTO recent (trackId, sortOrder) VALUES ('kugou:migrated', 0)")
            db.version = 1
        }

        val loaded = StateRepository(context).load()
        assertEquals(listOf("kugou:migrated"), loaded.recent.map { it.id })
        assertEquals(1, loaded.history.size)
        assertEquals(0L, loaded.history[0].playedAtMs)
        assertEquals(1, loaded.history[0].playCount)

        StateRepository(context).saveHistory(listOf(HistoryEntry(loaded.recent[0], 2_000L, 3)))
        val again = StateRepository(context).load()
        assertEquals(2_000L, again.history[0].playedAtMs)
        assertEquals(3, again.history[0].playCount)
    }
}
