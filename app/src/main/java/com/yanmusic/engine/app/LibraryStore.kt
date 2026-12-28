package com.yanmusic.engine.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class StoredState(
    val favorites: List<Track> = emptyList(),
    val recent: List<Track> = emptyList(),
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val mode: PlayMode = PlayMode.LIST_LOOP,
    val quality: AudioQuality = AudioQuality.HIGH,
    val darkTheme: Boolean = false,
    val forcedNextIndex: Int? = null,
)

/**
 * 本地状态仓库。只保存曲目身份、展示快照和偏好，绝不保存播放地址或凭据。
 */
class LibraryStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yan_music_library", Context.MODE_PRIVATE)

    fun load(): StoredState {
        val favorites = readTracks(KEY_FAVORITES)
        val recent = readTracks(KEY_RECENT)
        val queue = readTracks(KEY_QUEUE)
        val storedIndex = prefs.getInt(KEY_CURRENT_INDEX, -1)
        val index = if (storedIndex in queue.indices) storedIndex else if (queue.isNotEmpty()) 0 else -1
        val storedForcedNext = prefs.getInt(KEY_FORCED_NEXT, -1)
        return StoredState(
            favorites = favorites,
            recent = recent,
            queue = queue,
            currentIndex = index,
            positionMs = prefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L),
            mode = runCatching { PlayMode.valueOf(prefs.getString(KEY_MODE, PlayMode.LIST_LOOP.name)!!) }
                .getOrDefault(PlayMode.LIST_LOOP),
            quality = runCatching { AudioQuality.valueOf(prefs.getString(KEY_QUALITY, AudioQuality.HIGH.name)!!) }
                .getOrDefault(AudioQuality.HIGH),
            darkTheme = prefs.getBoolean(KEY_DARK_THEME, false),
            forcedNextIndex = storedForcedNext.takeIf { it in queue.indices },
        )
    }

    fun saveLibrary(favorites: List<Track>, recent: List<Track>) {
        prefs.edit()
            .putString(KEY_FAVORITES, encodeTracks(favorites))
            .putString(KEY_RECENT, encodeTracks(recent))
            .apply()
    }

    fun savePlayer(snapshot: PlayerSnapshot, forcedNextIndex: Int? = null) {
        prefs.edit()
            .putString(KEY_QUEUE, encodeTracks(snapshot.queue))
            .putInt(KEY_CURRENT_INDEX, snapshot.currentIndex)
            .putLong(KEY_POSITION, snapshot.positionMs.coerceAtLeast(0L))
            .putString(KEY_MODE, snapshot.mode.name)
            .putString(KEY_QUALITY, snapshot.quality.name)
            .putInt(KEY_FORCED_NEXT, forcedNextIndex ?: -1)
            .apply()
    }

    fun savePosition(positionMs: Long) {
        prefs.edit().putLong(KEY_POSITION, positionMs.coerceAtLeast(0L)).apply()
    }

    fun saveTheme(darkTheme: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, darkTheme).apply()
    }

    private fun readTracks(key: String): List<Track> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let(::decodeTrack)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY_FAVORITES = "favorites_v1"
        private const val KEY_RECENT = "recent_v1"
        private const val KEY_QUEUE = "queue_v1"
        private const val KEY_CURRENT_INDEX = "current_index"
        private const val KEY_POSITION = "position_ms"
        private const val KEY_MODE = "play_mode"
        private const val KEY_QUALITY = "quality"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_FORCED_NEXT = "forced_next_index"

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
