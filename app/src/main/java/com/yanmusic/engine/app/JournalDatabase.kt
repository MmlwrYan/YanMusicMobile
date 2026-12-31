package com.yanmusic.engine.app

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 听歌档案独立数据库：与主状态库分开，避免把 v0.1–v0.8 的 Room 升级链与新档案表耦合。
 * 事件上限 2000，另存一次性基线标记（清空事件后保持 true，避免历史被重新填回）。
 */
@Entity(tableName = "journal_events", indices = [Index(value = ["playedAtMs"])])
data class JournalEventEntity(
    @PrimaryKey val id: String,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val playedAtMs: Long,
    val source: String,
    val synthetic: Boolean,
    val baselinePlayCount: Int,
    val mood: String,
)

@Entity(tableName = "journal_meta")
data class JournalMetaEntity(
    @PrimaryKey val id: Int = 1,
    val baselineSynthesized: Boolean,
)

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal_events ORDER BY playedAtMs DESC")
    suspend fun loadEvents(): List<JournalEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<JournalEventEntity>)

    @Query("DELETE FROM journal_events")
    suspend fun clearEvents()

    @Query(
        "DELETE FROM journal_events WHERE id NOT IN (" +
            "SELECT id FROM journal_events ORDER BY playedAtMs DESC LIMIT :max)",
    )
    suspend fun trimTo(max: Int)

    @Query("SELECT * FROM journal_meta WHERE id = 1")
    suspend fun loadMeta(): JournalMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: JournalMetaEntity)
}

@Database(
    entities = [JournalEventEntity::class, JournalMetaEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao

    companion object {
        const val DATABASE_NAME = "yan_music_journal.db"

        fun open(context: Context): JournalDatabase =
            Room.databaseBuilder(context.applicationContext, JournalDatabase::class.java, DATABASE_NAME)
                .build()
    }
}

internal fun JournalPlayEvent.toEntity(): JournalEventEntity = JournalEventEntity(
    id = id,
    songKey = songKey,
    title = title,
    artist = artist,
    album = album,
    durationSec = durationSec,
    playedAtMs = playedAtMs,
    source = source,
    synthetic = synthetic,
    baselinePlayCount = baselinePlayCount,
    mood = mood,
)

internal fun JournalEventEntity.toModel(): JournalPlayEvent = JournalPlayEvent(
    id = id,
    songKey = songKey,
    title = title,
    artist = artist,
    album = album,
    durationSec = durationSec,
    playedAtMs = playedAtMs,
    source = source,
    synthetic = synthetic,
    baselinePlayCount = baselinePlayCount,
    mood = mood,
)
