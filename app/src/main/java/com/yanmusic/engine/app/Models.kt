package com.yanmusic.engine.app

/** 用户在设置里选择的最高音质。实际拿到的档位可能更低，以 [StreamLease] 为准。 */
enum class AudioQuality(val label: String) {
    STANDARD("标准"),
    HIGH("HQ"),
    LOSSLESS("无损");

    fun next(): AudioQuality = entries[(ordinal + 1) % entries.size]
}

/**
 * 曲目身份与展示信息。
 *
 * 队列、收藏和历史只保存本类型，不保存随时会过期的播放地址。
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val hash: String = "",
    val highHash: String = "",
    val losslessHash: String = "",
    val coverUrl: String = "",
    val localUri: String = "",
    val freeHint: Boolean = false,
    val albumId: String = "",
    val albumAudioId: String = "",
    /** 运行时 SAF/文件可用性；不落盘，重启后重新探测。 */
    val localAvailable: Boolean = true,
) {
    val isLocal: Boolean get() = localUri.isNotBlank()
}

enum class PlayMode(val label: String) {
    LIST_LOOP("列表循环"),
    SINGLE_LOOP("单曲循环"),
    SHUFFLE("随机播放");

    fun next(): PlayMode = entries[(ordinal + 1) % entries.size]
}

data class LyricChar(
    val startMs: Long,
    val durationMs: Long = 0L,
    val text: String,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
    val romanized: String = "",
    val characters: List<LyricChar> = emptyList(),
)

/** 播放页歌词区的运行时状态；不写入 Room，重启后按需重新加载。 */
enum class LyricLoadState {
    IDLE,
    LOADING,
    LOADED,
    EMPTY,
    INSTRUMENTAL,
    FAILED,
}

data class PublicPlaylist(
    val specialId: String,
    val name: String,
    val coverUrl: String = "",
    val creator: String = "",
    val intro: String = "",
    val songCount: Int = 0,
    val playCount: Long = 0L,
)

data class PlaylistSongsPage(
    val tracks: List<Track>,
    val total: Int,
)

/** 一次取链的结果。它只在本次播放/重试期间有效。 */
data class StreamLease(
    val url: String,
    val quality: AudioQuality,
    val bitRate: Int,
    val contentType: String,
    val isTrialHint: Boolean = false,
)

data class PlayerSnapshot(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val mode: PlayMode = PlayMode.LIST_LOOP,
    val quality: AudioQuality = AudioQuality.HIGH,
    val streamLabel: String = "",
    val lyrics: List<LyricLine> = emptyList(),
    val lyricIndex: Int = -1,
    val lyricState: LyricLoadState = LyricLoadState.IDLE,
    val networkAvailable: Boolean = true,
    val waitingForNetwork: Boolean = false,
    val errorKind: PlaybackErrorKind? = null,
    val errorHint: String? = null,
    val retryCount: Int = 0,
    val audioParamsLabel: String = "",
    val lastError: String? = null,
) {
    val current: Track? get() = queue.getOrNull(currentIndex)
}

data class LibrarySnapshot(
    val favorites: List<Track> = emptyList(),
    val recent: List<Track> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
)

/** 本机播放历史：最后一次播放时间与累计播放次数；未迁移的旧记录为 0 次时间/1 次播放。 */
data class HistoryEntry(
    val track: Track,
    val playedAtMs: Long = 0L,
    val playCount: Int = 1,
)
