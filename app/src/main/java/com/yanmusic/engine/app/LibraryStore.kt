package com.yanmusic.engine.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

data class StoredState(
    val favorites: List<Track> = emptyList(),
    val recent: List<Track> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val mode: PlayMode = PlayMode.LIST_LOOP,
    val quality: AudioQuality = AudioQuality.HIGH,
    val playbackRate: Float = PlaybackRateSettings.DEFAULT,
    val audioEffect: AudioEffect = AudioEffect.NONE,
    val equalizerGains: List<Float> = EqualizerSettings.FLAT,
    val darkTheme: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentMode: AccentMode = AccentMode.COVER,
    val accentPresetId: String = "default",
    val accentCustomColor: String = AccentSettings.DEFAULT_COLOR,
    val globalAccent: Boolean = true,
    val globalFont: String = "system-ui",
    val lyricFont: String = AppFont.FOLLOW,
    val showLyricTranslation: Boolean = false,
    val showLyricRomanization: Boolean = false,
    val lyricFontScale: Float = LyricDisplaySettings.DEFAULT_SCALE,
    val lyricFontWeightIndex: Int = LyricDisplaySettings.DEFAULT_WEIGHT_INDEX,
    val lyricPageBackgroundBlur: Boolean = false,
    val lyricPageBackgroundRhythm: Boolean = false,
    val lyricPlayedColor: String = "",
    val lyricUnplayedColor: String = "",
    val lyricFilterEnabled: Boolean = false,
    val lyricFilterPattern: String = "",
    val playlistSortOrder: PlaylistSortOrder = PlaylistSortOrder.DEFAULT,
    val showAudioQualityBadge: Boolean = true,
    val showPlaylistCount: Boolean = true,
    val forcedNextIndex: Int? = null,
    val warnings: List<String> = emptyList(),
)

/**
 * 持久化门面：启动时同步读取一次 Room/DataStore，之后所有写入按顺序异步落到 IO。
 *
 * 启动读取阻塞当前主线程等待 IO 线程完成，只涉及本地小表；这样 PlaybackManager 在构造时
 * 就能拿到完整状态并保持进程级唯一真相。高频进度由调用方节流为 5 秒一次，并在暂停、切歌、
 * 退到后台时补写。写入失败不会崩溃，只提示“本次改动可能未保存”。
 */
class LibraryStore(
    context: Context,
    private val repository: StateBackend = StateRepository(context),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writes = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()
    private var lastWriteErrorAtMs = 0L

    private val initial: StoredState = try {
        runBlocking(Dispatchers.IO) { repository.load() }
    } catch (_: Throwable) {
        StoredState(warnings = listOf("本地数据读取失败，已使用空状态启动；旧数据保留在本机"))
    }

    init {
        scope.launch {
            for (write in writes) {
                try {
                    write()
                } catch (_: Throwable) {
                    val now = System.currentTimeMillis()
                    if (now - lastWriteErrorAtMs >= 5_000L) {
                        lastWriteErrorAtMs = now
                        _messages.tryEmit("本地存储写入失败，本次改动可能未保存")
                    }
                }
            }
        }
    }

    fun load(): StoredState = initial

    fun saveLibrary(favorites: List<Track>, recent: List<Track>) {
        val favoriteSnapshot = favorites.toList()
        val recentSnapshot = recent.toList()
        enqueue { repository.saveLibrary(favoriteSnapshot, recentSnapshot) }
    }

    fun saveHistory(entries: List<HistoryEntry>) {
        val snapshot = entries.distinctBy { it.track.id }
        enqueue { repository.saveHistory(snapshot) }
    }

    fun saveAccent(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        globalAccent: Boolean,
    ) {
        enqueue { repository.saveAccent(mode, presetId, customColor, globalAccent) }
    }

    fun saveFonts(globalFont: String, lyricFont: String) {
        enqueue { repository.saveFonts(globalFont, lyricFont) }
    }

    fun saveLyricDisplay(
        showTranslation: Boolean,
        fontScale: Float,
        fontWeightIndex: Int,
        backgroundBlur: Boolean,
    ) {
        enqueue { repository.saveLyricDisplay(showTranslation, fontScale, fontWeightIndex, backgroundBlur) }
    }

    fun saveLyricColors(playedColor: String, unplayedColor: String) {
        enqueue { repository.saveLyricColors(playedColor, unplayedColor) }
    }

    fun saveLyricRomanization(enabled: Boolean) {
        enqueue { repository.saveLyricRomanization(enabled) }
    }

    fun saveLyricBackgroundRhythm(enabled: Boolean) {
        enqueue { repository.saveLyricBackgroundRhythm(enabled) }
    }

    fun saveLyricFilter(enabled: Boolean, pattern: String) {
        enqueue { repository.saveLyricFilter(enabled, pattern) }
    }

    fun savePlaylistSortOrder(order: PlaylistSortOrder) {
        enqueue { repository.savePlaylistSortOrder(order) }
    }

    fun saveInterfaceDisplay(showAudioQualityBadge: Boolean, showPlaylistCount: Boolean) {
        enqueue { repository.saveInterfaceDisplay(showAudioQualityBadge, showPlaylistCount) }
    }

    fun savePlayer(snapshot: PlayerSnapshot, forcedNextIndex: Int? = null) {
        val snapshotCopy = snapshot.copy(
            lyrics = emptyList(),
            streamLabel = "",
            audioParamsLabel = "",
            lastError = null,
            errorKind = null,
            errorHint = null,
            waitingForNetwork = false,
            retryCount = 0,
        )
        enqueue { repository.savePlayer(snapshotCopy, forcedNextIndex) }
    }

    fun savePosition(positionMs: Long) {
        enqueue { repository.savePosition(positionMs) }
    }

    fun saveTheme(darkTheme: Boolean) {
        enqueue { repository.saveTheme(darkTheme) }
    }

    fun saveThemeMode(themeMode: ThemeMode) {
        enqueue { repository.saveThemeMode(themeMode) }
    }

    fun saveQuality(quality: AudioQuality) {
        enqueue { repository.saveQuality(quality) }
    }

    fun savePlaybackRate(rate: Float) {
        val normalized = PlaybackRateSettings.normalize(rate)
        enqueue { repository.savePlaybackRate(normalized) }
    }

    fun saveAudioEffect(effect: AudioEffect) {
        enqueue { repository.saveAudioEffect(effect) }
    }

    fun saveEqualizerGains(gains: List<Float>) {
        val normalized = EqualizerSettings.normalizeGains(gains)
        enqueue { repository.saveEqualizerGains(normalized) }
    }

    private fun enqueue(write: suspend () -> Unit) {
        if (!writes.trySend(write).isSuccess) {
            _messages.tryEmit("本地存储繁忙，本次改动可能未保存")
        }
    }

    companion object {
        fun encodeTracks(tracks: List<Track>): String {
            val array = JSONArray()
            for (track in tracks) array.put(encodeTrack(track))
            return array.toString()
        }

        fun encodeTrack(track: Track): JSONObject = JSONObject()
            .put("id", track.id)
            .put("title", track.title)
            .put("artist", track.artist)
            .put("album", track.album)
            .put("durationMs", track.durationMs)
            .put("hash", track.hash)
            .put("highHash", track.highHash)
            .put("losslessHash", track.losslessHash)
            .put("coverUrl", track.coverUrl)
            .put("localUri", track.localUri)
            .put("freeHint", track.freeHint)
            .put("albumId", track.albumId)
            .put("albumAudioId", track.albumAudioId)

        fun decodeTrack(obj: JSONObject): Track? {
            val id = obj.optString("id")
            val title = obj.optString("title")
            if (id.isBlank() || title.isBlank()) return null
            return Track(
                id = id,
                title = title,
                artist = obj.optString("artist", "未知歌手"),
                album = obj.optString("album"),
                durationMs = obj.optLong("durationMs", 0L),
                hash = obj.optString("hash"),
                highHash = obj.optString("highHash"),
                losslessHash = obj.optString("losslessHash"),
                coverUrl = obj.optString("coverUrl"),
                localUri = obj.optString("localUri"),
                freeHint = obj.optBoolean("freeHint"),
                albumId = obj.optString("albumId"),
                albumAudioId = obj.optString("albumAudioId"),
            )
        }
    }
}
