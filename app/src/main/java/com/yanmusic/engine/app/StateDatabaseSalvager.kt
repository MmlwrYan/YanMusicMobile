package com.yanmusic.engine.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase

/**
 * 物理数据库读失败时的逐表抢救。
 *
 * 旧库先按只读方式逐表读取；一张表损坏或缺失时只丢弃该表，其他可读行仍交给新库。
 * 物理文件完全打不开时无法保留 Room 表，但 DataStore 设置和 legacy 快照不会在本类中被删除。
 */
internal object StateDatabaseSalvager {
    data class Result(
        val opened: Boolean,
        val tracks: List<TrackEntity>,
        val favorites: List<FavoriteEntity>,
        val recent: List<RecentEntity>,
        val queue: List<QueueEntity>,
        val playback: PlaybackStateEntity?,
        val damagedTables: Set<String>,
    ) {
        val hasAnyRows: Boolean
            get() = tracks.isNotEmpty() || favorites.isNotEmpty() || recent.isNotEmpty() ||
                queue.isNotEmpty() || playback != null
    }

    fun salvage(context: Context): Result {
        val file = context.getDatabasePath(StateDatabase.DATABASE_NAME)
        if (!file.exists()) {
            return Result(false, emptyList(), emptyList(), emptyList(), emptyList(), null, emptySet())
        }
        val raw = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        } catch (_: Throwable) {
            return Result(
                opened = false,
                tracks = emptyList(),
                favorites = emptyList(),
                recent = emptyList(),
                queue = emptyList(),
                playback = null,
                damagedTables = setOf("tracks", "favorites", "recent", "queue", "playback_state"),
            )
        }
        val damaged = linkedSetOf<String>()
        val tracks = readTracks(raw, damaged)
        val favorites = readFavorites(raw, damaged)
        val recent = readRecent(raw, damaged)
        val queue = readQueue(raw, damaged)
        val playback = readPlayback(raw, damaged)
        runCatching { raw.close() }
        return Result(true, tracks, favorites, recent, queue, playback, damaged)
    }

    private fun readTracks(raw: SQLiteDatabase, damaged: MutableSet<String>): List<TrackEntity> {
        val out = ArrayList<TrackEntity>()
        try {
            raw.rawQuery("SELECT * FROM tracks", null).use { cursor ->
                while (cursor.moveToNext()) {
                    try {
                        out += TrackEntity(
                            id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                            title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                            artist = cursor.getString(cursor.getColumnIndexOrThrow("artist")),
                            album = cursor.getString(cursor.getColumnIndexOrThrow("album")),
                            durationMs = cursor.getLong(cursor.getColumnIndexOrThrow("durationMs")),
                            hash = cursor.getString(cursor.getColumnIndexOrThrow("hash")),
                            highHash = cursor.getString(cursor.getColumnIndexOrThrow("highHash")),
                            losslessHash = cursor.getString(cursor.getColumnIndexOrThrow("losslessHash")),
                            coverUrl = cursor.getString(cursor.getColumnIndexOrThrow("coverUrl")),
                            localUri = cursor.getString(cursor.getColumnIndexOrThrow("localUri")),
                            freeHint = cursor.getInt(cursor.getColumnIndexOrThrow("freeHint")) != 0,
                            albumId = cursor.getString(cursor.getColumnIndexOrThrow("albumId")),
                            albumAudioId = cursor.getString(cursor.getColumnIndexOrThrow("albumAudioId")),
                        )
                    } catch (_: Throwable) {
                        damaged += "tracks"
                    }
                }
            }
        } catch (_: Throwable) {
            damaged += "tracks"
        }
        return out
    }

    private fun readFavorites(raw: SQLiteDatabase, damaged: MutableSet<String>): List<FavoriteEntity> {
        val out = ArrayList<FavoriteEntity>()
        try {
            raw.rawQuery("SELECT * FROM favorites ORDER BY sortOrder", null).use { cursor ->
                while (cursor.moveToNext()) {
                    try {
                        out += FavoriteEntity(
                            trackId = cursor.getString(cursor.getColumnIndexOrThrow("trackId")),
                            sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sortOrder")),
                        )
                    } catch (_: Throwable) {
                        damaged += "favorites"
                    }
                }
            }
        } catch (_: Throwable) {
            damaged += "favorites"
        }
        return out
    }

    private fun readRecent(raw: SQLiteDatabase, damaged: MutableSet<String>): List<RecentEntity> {
        val out = ArrayList<RecentEntity>()
        try {
            raw.rawQuery("SELECT * FROM recent ORDER BY sortOrder", null).use { cursor ->
                while (cursor.moveToNext()) {
                    try {
                        // v1 数据库没有历史元数据列；损坏重建/迁移失败时按旧语义保留为 0/1。
                        val playedAtIndex = cursor.getColumnIndex("playedAtMs")
                        val playCountIndex = cursor.getColumnIndex("playCount")
                        out += RecentEntity(
                            trackId = cursor.getString(cursor.getColumnIndexOrThrow("trackId")),
                            sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sortOrder")),
                            playedAtMs = if (playedAtIndex >= 0) cursor.getLong(playedAtIndex) else 0L,
                            playCount = if (playCountIndex >= 0) cursor.getInt(playCountIndex) else 1,
                        )
                    } catch (_: Throwable) {
                        damaged += "recent"
                    }
                }
            }
        } catch (_: Throwable) {
            damaged += "recent"
        }
        return out
    }

    private fun readQueue(raw: SQLiteDatabase, damaged: MutableSet<String>): List<QueueEntity> {
        val out = ArrayList<QueueEntity>()
        try {
            raw.rawQuery("SELECT * FROM queue ORDER BY sortOrder", null).use { cursor ->
                while (cursor.moveToNext()) {
                    try {
                        out += QueueEntity(
                            sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sortOrder")),
                            trackId = cursor.getString(cursor.getColumnIndexOrThrow("trackId")),
                        )
                    } catch (_: Throwable) {
                        damaged += "queue"
                    }
                }
            }
        } catch (_: Throwable) {
            damaged += "queue"
        }
        return out
    }

    private fun readPlayback(raw: SQLiteDatabase, damaged: MutableSet<String>): PlaybackStateEntity? {
        try {
            raw.rawQuery("SELECT * FROM playback_state WHERE id = 1", null).use { cursor ->
                if (!cursor.moveToFirst()) return null
                return PlaybackStateEntity(
                    id = 1,
                    currentTrackId = cursor.getStringOrNull("currentTrackId"),
                    currentIndex = cursor.getInt(cursor.getColumnIndexOrThrow("currentIndex")),
                    positionMs = cursor.getLong(cursor.getColumnIndexOrThrow("positionMs")),
                    mode = cursor.getString(cursor.getColumnIndexOrThrow("mode")),
                    forcedNextTrackId = cursor.getStringOrNull("forcedNextTrackId"),
                    forcedNextIndex = cursor.getIntOrNull("forcedNextIndex"),
                    updatedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow("updatedAtMs")),
                )
            }
        } catch (_: Throwable) {
            damaged += "playback_state"
        }
        return null
    }

    private fun android.database.Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun android.database.Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }
}
