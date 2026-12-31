package com.yanmusic.engine.app

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface StateDao {
    @Query("SELECT * FROM tracks")
    suspend fun loadTracks(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query(
        "SELECT tracks.* FROM favorites INNER JOIN tracks ON tracks.id = favorites.trackId " +
            "ORDER BY favorites.sortOrder ASC",
    )
    suspend fun loadFavorites(): List<TrackEntity>

    @Query("DELETE FROM favorites")
    suspend fun clearFavorites()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorites(items: List<FavoriteEntity>)

    @Query(
        "SELECT tracks.* FROM recent INNER JOIN tracks ON tracks.id = recent.trackId " +
            "ORDER BY recent.sortOrder ASC",
    )
    suspend fun loadRecent(): List<TrackEntity>

    @Query(
        "SELECT tracks.*, recent.playedAtMs AS playedAtMs, recent.playCount AS playCount " +
            "FROM recent INNER JOIN tracks ON tracks.id = recent.trackId " +
            "ORDER BY recent.sortOrder ASC",
    )
    suspend fun loadRecentHistory(): List<RecentHistoryRow>

    @Query("DELETE FROM recent")
    suspend fun clearRecent()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecent(items: List<RecentEntity>)

    @Query(
        "SELECT tracks.* FROM queue INNER JOIN tracks ON tracks.id = queue.trackId " +
            "ORDER BY queue.sortOrder ASC",
    )
    suspend fun loadQueue(): List<TrackEntity>

    @Query("DELETE FROM queue")
    suspend fun clearQueue()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueue(items: List<QueueEntity>)

    @Query("SELECT * FROM playback_state WHERE id = 1")
    suspend fun loadPlayback(): PlaybackStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlayback(state: PlaybackStateEntity)

    @Query("UPDATE playback_state SET positionMs = :positionMs, updatedAtMs = :updatedAtMs WHERE id = 1")
    suspend fun updatePosition(positionMs: Long, updatedAtMs: Long)

    @Query("DELETE FROM tracks WHERE id NOT IN (SELECT trackId FROM favorites UNION SELECT trackId FROM recent UNION SELECT trackId FROM queue)")
    suspend fun deleteOrphanTracks()
}
