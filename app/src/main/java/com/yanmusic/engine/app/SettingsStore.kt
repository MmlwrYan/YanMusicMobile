package com.yanmusic.engine.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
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

data class StoredSettings(
    val quality: AudioQuality = AudioQuality.HIGH,
    val darkTheme: Boolean = false,
    val autoReceiveVip: Boolean = false,
)

/** 主题、音质等小型偏好用 DataStore；曲目表和播放状态在 Room。 */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    suspend fun load(): StoredSettings {
        val prefs = store.data.first()
        return StoredSettings(
            quality = runCatching {
                AudioQuality.valueOf(prefs[KEY_QUALITY] ?: AudioQuality.HIGH.name)
            }.getOrDefault(AudioQuality.HIGH),
            darkTheme = prefs[KEY_DARK_THEME] ?: false,
            autoReceiveVip = prefs[KEY_AUTO_RECEIVE_VIP] ?: false,
        )
    }

    suspend fun saveTheme(darkTheme: Boolean) {
        store.edit {
            it[KEY_DARK_THEME] = darkTheme
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveQuality(quality: AudioQuality) {
        store.edit {
            it[KEY_QUALITY] = quality.name
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun saveAutoReceiveVip(enabled: Boolean) {
        store.edit {
            it[KEY_AUTO_RECEIVE_VIP] = enabled
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    suspend fun migrateLegacy(quality: AudioQuality, darkTheme: Boolean) {
        store.edit {
            it[KEY_QUALITY] = quality.name
            it[KEY_DARK_THEME] = darkTheme
            it[KEY_SCHEMA_VERSION] = SCHEMA_VERSION
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private val KEY_QUALITY = stringPreferencesKey("quality")
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        private val KEY_AUTO_RECEIVE_VIP = booleanPreferencesKey("auto_receive_vip")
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
