package com.yanmusic.engine.app

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        FavoriteEntity::class,
        RecentEntity::class,
        QueueEntity::class,
        PlaybackStateEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class StateDatabase : RoomDatabase() {
    abstract fun stateDao(): StateDao

    companion object {
        const val DATABASE_NAME = "yan_music_state.db"
        const val SCHEMA_VERSION = 2

        /** v1 → v2：为最近播放增加最后播放时间与累计播放次数；旧记录按 0 时间、1 次播放保留。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE recent ADD COLUMN playedAtMs INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE recent ADD COLUMN playCount INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun open(context: Context): StateDatabase =
            Room.databaseBuilder(context.applicationContext, StateDatabase::class.java, DATABASE_NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
