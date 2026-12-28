package com.yanmusic.engine.app

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        FavoriteEntity::class,
        RecentEntity::class,
        QueueEntity::class,
        PlaybackStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class StateDatabase : RoomDatabase() {
    abstract fun stateDao(): StateDao

    companion object {
        const val DATABASE_NAME = "yan_music_state.db"
        const val SCHEMA_VERSION = 1

        fun open(context: Context): StateDatabase =
            Room.databaseBuilder(context.applicationContext, StateDatabase::class.java, DATABASE_NAME)
                .build()
    }
}
