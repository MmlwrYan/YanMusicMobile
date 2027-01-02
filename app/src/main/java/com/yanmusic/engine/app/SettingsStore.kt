package com.yanmusic.engine.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicBoolean

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "yan_music_settings",
    corruptionHandler = ReplaceFileCorruptionHandler {
        SettingsStore.recordSettingsCorruption()
        emptyPreferences()
    },
)

/** 桌面端 theme 的三种模式；默认 SYSTEM，与桌面 setting.ts 的 `theme: 'system'` 对齐。 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色");

    fun next(): ThemeMode = entries[(ordinal + 1) % entries.size]

    fun resolve(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

data class StoredSettings(
    val quality: AudioQuality = AudioQuality.HIGH,
    val playbackRate: Float = PlaybackRateSettings.DEFAULT,
    val audioEffect: AudioEffect = AudioEffect.NONE,
    val equalizerGains: List<Float> = EqualizerSettings.FLAT,
    val darkTheme: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoReceiveVip: Boolean = false,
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
)

/** 主题、音质等小型偏好用 DataStore；曲目表和播放状态在 Room。 */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    suspend fun load(): StoredSettings {
        val prefs = store.data.first()
        val storedMode = prefs[KEY_THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        }
        // 旧版本只有 dark_theme 布尔值：已有值时保留为显式 light/dark；完全新装才跟随系统。
        val themeMode = storedMode ?: when {
            prefs.contains(KEY_DARK_THEME) ->
                if (prefs[KEY_DARK_THEME] == true) ThemeMode.DARK else ThemeMode.LIGHT
            else -> ThemeMode.SYSTEM
        }
        return StoredSettings(
            quality = runCatching {
                AudioQuality.valueOf(prefs[KEY_QUALITY] ?: AudioQuality.HIGH.name)
            }.getOrDefault(AudioQuality.HIGH),
            playbackRate = PlaybackRateSettings.normalize(
                prefs[KEY_PLAYBACK_RATE] ?: PlaybackRateSettings.DEFAULT,
            ),
            audioEffect = AudioEffect.fromKey(prefs[KEY_AUDIO_EFFECT]),
            equalizerGains = EqualizerSettings.decode(prefs[KEY_EQUALIZER_GAINS]),
            darkTheme = themeMode == ThemeMode.DARK,
            themeMode = themeMode,
            autoReceiveVip = prefs[KEY_AUTO_RECEIVE_VIP] ?: false,
            accentMode = AccentMode.fromKey(prefs[KEY_ACCENT_MODE]),
            accentPresetId = AccentSettings.preset(prefs[KEY_ACCENT_PRESET]).id,
            accentCustomColor = prefs[KEY_ACCENT_CUSTOM]
                ?.let(AccentSettings::normalizeHex)
                ?: AccentSettings.DEFAULT_COLOR,
            globalAccent = prefs[KEY_GLOBAL_ACCENT] ?: true,
            globalFont = AppFont.normalizeGlobal(prefs[KEY_GLOBAL_FONT]),
            lyricFont = AppFont.normalizeLyric(prefs[KEY_LYRIC_FONT]),
            showLyricTranslation = prefs[KEY_SHOW_LYRIC_TRANSLATION] ?: false,
            showLyricRomanization = prefs[KEY_SHOW_LYRIC_ROMANIZATION] ?: false,
            lyricFontScale = LyricDisplaySettings.normalizeScale(
                prefs[KEY_LYRIC_FONT_SCALE] ?: LyricDisplaySettings.DEFAULT_SCALE,
            ),
            lyricFontWeightIndex = LyricDisplaySettings.normalizeWeightIndex(
                prefs[KEY_LYRIC_FONT_WEIGHT] ?: LyricDisplaySettings.DEFAULT_WEIGHT_INDEX,
            ),
            lyricPageBackgroundBlur = prefs[KEY_LYRIC_BLUR_BG] ?: false,
            lyricPageBackgroundRhythm = prefs[KEY_LYRIC_BLUR_RHYTHM] ?: false,
            lyricPlayedColor = LyricDisplaySettings.normalizeColor(prefs[KEY_LYRIC_PLAYED_COLOR]),
            lyricUnplayedColor = LyricDisplaySettings.normalizeColor(prefs[KEY_LYRIC_UNPLAYED_COLOR]),
            lyricFilterEnabled = prefs[KEY_LYRIC_FILTER_ENABLED] ?: false,
            lyricFilterPattern = LyricFilter.sanitizePattern(prefs[KEY_LYRIC_FILTER_PATTERN].orEmpty()),
            playlistSortOrder = PlaylistSortOrder.fromKey(prefs[KEY_PLAYLIST_SORT_ORDER]),
            showAudioQualityBadge = prefs[KEY_SHOW_AUDIO_QUALITY_BADGE] ?: true,
            showPlaylistCount = prefs[KEY_SHOW_PLAYLIST_COUNT] ?: true,
        )
    }

    suspend fun saveTheme(darkTheme: Boolean) {
        store.edit {
            it[KEY_DARK_THEME] = darkTheme
            it[KEY_THEME_MODE] = if (darkTheme) ThemeMode.DARK.name else ThemeMode.LIGHT.name
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        store.edit {
            it[KEY_DARK_THEME] = mode == ThemeMode.DARK
            it[KEY_THEME_MODE] = mode.name
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveQuality(quality: AudioQuality) {
        store.edit {
            it[KEY_QUALITY] = quality.name
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun savePlaybackRate(rate: Float) {
        store.edit {
            it[KEY_PLAYBACK_RATE] = PlaybackRateSettings.normalize(rate)
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveAudioEffect(effect: AudioEffect) {
        store.edit {
            it[KEY_AUDIO_EFFECT] = effect.apiValue
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveEqualizerGains(gains: List<Float>) {
        store.edit {
            it[KEY_EQUALIZER_GAINS] = EqualizerSettings.encode(gains)
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveAutoReceiveVip(enabled: Boolean) {
        store.edit {
            it[KEY_AUTO_RECEIVE_VIP] = enabled
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveAccent(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        globalAccent: Boolean,
    ) {
        val preset = AccentSettings.preset(presetId).id
        val custom = AccentSettings.normalizeHex(customColor) ?: AccentSettings.DEFAULT_COLOR
        store.edit {
            it[KEY_ACCENT_MODE] = mode.key
            it[KEY_ACCENT_PRESET] = preset
            it[KEY_ACCENT_CUSTOM] = custom
            it[KEY_GLOBAL_ACCENT] = globalAccent
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveFonts(globalFont: String, lyricFont: String) {
        store.edit {
            it[KEY_GLOBAL_FONT] = AppFont.normalizeGlobal(globalFont)
            it[KEY_LYRIC_FONT] = AppFont.normalizeLyric(lyricFont)
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveLyricDisplay(
        showTranslation: Boolean,
        fontScale: Float,
        fontWeightIndex: Int,
        backgroundBlur: Boolean,
    ) {
        store.edit {
            it[KEY_SHOW_LYRIC_TRANSLATION] = showTranslation
            it[KEY_LYRIC_FONT_SCALE] = LyricDisplaySettings.normalizeScale(fontScale)
            it[KEY_LYRIC_FONT_WEIGHT] = LyricDisplaySettings.normalizeWeightIndex(fontWeightIndex)
            it[KEY_LYRIC_BLUR_BG] = backgroundBlur
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveLyricColors(playedColor: String, unplayedColor: String) {
        store.edit {
            it[KEY_LYRIC_PLAYED_COLOR] = LyricDisplaySettings.normalizeColor(playedColor)
            it[KEY_LYRIC_UNPLAYED_COLOR] = LyricDisplaySettings.normalizeColor(unplayedColor)
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveLyricRomanization(enabled: Boolean) {
        store.edit {
            it[KEY_SHOW_LYRIC_ROMANIZATION] = enabled
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveLyricBackgroundRhythm(enabled: Boolean) {
        store.edit {
            it[KEY_LYRIC_BLUR_RHYTHM] = enabled
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveLyricFilter(enabled: Boolean, pattern: String) {
        store.edit {
            it[KEY_LYRIC_FILTER_ENABLED] = enabled
            it[KEY_LYRIC_FILTER_PATTERN] = LyricFilter.sanitizePattern(pattern)
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    /** 侧栏歌单排序方式（桌面 `settingStore.playlistSortOrder`）。 */
    suspend fun savePlaylistSortOrder(order: PlaylistSortOrder) {
        store.edit {
            it[KEY_PLAYLIST_SORT_ORDER] = order.key
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    /** 界面显示：播放器音质音效徽标与播放列表计数（桌面 `showAudioQualityBadge` / `showPlaylistCount`）。 */
    suspend fun saveInterfaceDisplay(showAudioQualityBadge: Boolean, showPlaylistCount: Boolean) {
        store.edit {
            it[KEY_SHOW_AUDIO_QUALITY_BADGE] = showAudioQualityBadge
            it[KEY_SHOW_PLAYLIST_COUNT] = showPlaylistCount
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun migrateLegacy(quality: AudioQuality, darkTheme: Boolean) {
        store.edit {
            it[KEY_QUALITY] = quality.name
            it[KEY_DARK_THEME] = darkTheme
            it[KEY_THEME_MODE] = if (darkTheme) ThemeMode.DARK.name else ThemeMode.LIGHT.name
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    /** 搜索历史：与桌面 `settingStore.searchHistory` 同语义，最多 20 条、新词前置。 */
    suspend fun loadSearchHistory(): List<String> =
        SearchHistory.decode(store.data.first()[KEY_SEARCH_HISTORY])

    suspend fun saveSearchHistory(history: List<String>) {
        store.edit {
            it[KEY_SEARCH_HISTORY] = SearchHistory.encode(history.take(SearchHistory.MAX_ITEMS))
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private val KEY_QUALITY = stringPreferencesKey("quality")
        private val KEY_PLAYBACK_RATE = floatPreferencesKey("playback_rate")
        private val KEY_AUDIO_EFFECT = stringPreferencesKey("audio_effect")
        private val KEY_EQUALIZER_GAINS = stringPreferencesKey("equalizer_gains")
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AUTO_RECEIVE_VIP = booleanPreferencesKey("auto_receive_vip")
        private val KEY_ACCENT_MODE = stringPreferencesKey("accent_mode")
        private val KEY_ACCENT_PRESET = stringPreferencesKey("accent_preset")
        private val KEY_ACCENT_CUSTOM = stringPreferencesKey("accent_custom_color")
        private val KEY_GLOBAL_ACCENT = booleanPreferencesKey("global_accent")
        private val KEY_GLOBAL_FONT = stringPreferencesKey("global_font")
        private val KEY_LYRIC_FONT = stringPreferencesKey("lyric_font")
        private val KEY_SHOW_LYRIC_TRANSLATION = booleanPreferencesKey("show_lyric_translation")
        private val KEY_SHOW_LYRIC_ROMANIZATION = booleanPreferencesKey("show_lyric_romanization")
        private val KEY_LYRIC_FONT_SCALE = floatPreferencesKey("lyric_font_scale")
        private val KEY_LYRIC_FONT_WEIGHT = intPreferencesKey("lyric_font_weight")
        private val KEY_LYRIC_BLUR_BG = booleanPreferencesKey("lyric_page_background_blur")
        private val KEY_LYRIC_BLUR_RHYTHM = booleanPreferencesKey("lyric_page_background_rhythm")
        private val KEY_LYRIC_PLAYED_COLOR = stringPreferencesKey("lyric_played_color")
        private val KEY_LYRIC_UNPLAYED_COLOR = stringPreferencesKey("lyric_unplayed_color")
        private val KEY_LYRIC_FILTER_ENABLED = booleanPreferencesKey("lyric_filter_enabled")
        private val KEY_LYRIC_FILTER_PATTERN = stringPreferencesKey("lyric_filter_pattern")
        private val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history")
        private val KEY_PLAYLIST_SORT_ORDER = stringPreferencesKey("playlist_sort_order")
        private val KEY_SHOW_AUDIO_QUALITY_BADGE = booleanPreferencesKey("show_audio_quality_badge")
        private val KEY_SHOW_PLAYLIST_COUNT = booleanPreferencesKey("show_playlist_count")
        private val KEY_SCHEMA_VERSION = intPreferencesKey("schema_version")
        private val settingsCorrupted = AtomicBoolean(false)

        internal fun recordSettingsCorruption() {
            settingsCorrupted.set(true)
        }

        internal fun consumeSettingsRecoveryNotice(): String? =
            if (settingsCorrupted.getAndSet(false)) {
                "本地设置文件损坏，已恢复默认设置；收藏与队列未受影响"
            } else {
                null
            }
    }
}
