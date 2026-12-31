package com.yanmusic.engine.app

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Index
import androidx.room.PrimaryKey

/** 曲目身份与展示快照。播放地址、登录凭据和原始响应不进入本地数据库。 */
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val hash: String,
    val highHash: String,
    val losslessHash: String,
    val coverUrl: String,
    val localUri: String,
    val freeHint: Boolean,
    val albumId: String,
    val albumAudioId: String,
) {
    fun toTrack(): Track = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        hash = hash,
        highHash = highHash,
        losslessHash = losslessHash,
        coverUrl = coverUrl,
        localUri = localUri,
        freeHint = freeHint,
        albumId = albumId,
        albumAudioId = albumAudioId,
    )
}

fun Track.toEntity(): TrackEntity = TrackEntity(
    id = id,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    hash = hash,
    highHash = highHash,
    losslessHash = losslessHash,
    coverUrl = coverUrl,
    localUri = localUri,
    freeHint = freeHint,
    albumId = albumId,
    albumAudioId = albumAudioId,
)

@Entity(tableName = "favorites", indices = [Index(value = ["trackId"])])
data class FavoriteEntity(
    @PrimaryKey val trackId: String,
    val sortOrder: Int,
)

@Entity(tableName = "recent", indices = [Index(value = ["trackId"])])
data class RecentEntity(
    @PrimaryKey val trackId: String,
    val sortOrder: Int,
    @ColumnInfo(defaultValue = "0") val playedAtMs: Long = 0L,
    @ColumnInfo(defaultValue = "1") val playCount: Int = 1,
)

/** recent 与 tracks 的连接结果：曲目快照 + 历史元数据。 */
data class RecentHistoryRow(
    @Embedded val track: TrackEntity,
    val playedAtMs: Long,
    val playCount: Int,
)

@Entity(tableName = "queue", indices = [Index(value = ["trackId"])])
data class QueueEntity(
    @PrimaryKey val sortOrder: Int,
    val trackId: String,
)

/** 单行播放状态；队列顺序在 queue 表，当前曲目用 trackId + index 双重定位。 */
@Entity(tableName = "playback_state")
data class PlaybackStateEntity(
    @PrimaryKey val id: Int = 1,
    val currentTrackId: String?,
    val currentIndex: Int,
    val positionMs: Long,
    val mode: String,
    val forcedNextTrackId: String?,
    val forcedNextIndex: Int?,
    val updatedAtMs: Long,
)
