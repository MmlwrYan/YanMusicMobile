package com.yanmusic.engine.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import java.io.File

interface StateBackend {
    suspend fun load(): StoredState
    suspend fun saveLibrary(favorites: List<Track>, recent: List<Track>)
    /** 保存历史元数据；测试假实现可以沿用 saveLibrary 的默认行为。 */
    suspend fun saveHistory(entries: List<HistoryEntry>) {}
    suspend fun saveAccent(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        globalAccent: Boolean,
    ) {}
    suspend fun saveFonts(globalFont: String, lyricFont: String) {}
    suspend fun saveLyricDisplay(
        showTranslation: Boolean,
        fontScale: Float,
        fontWeightIndex: Int,
        backgroundBlur: Boolean,
    ) {}
    suspend fun saveLyricColors(playedColor: String, unplayedColor: String) {}
    suspend fun saveLyricRomanization(enabled: Boolean) {}
    suspend fun saveLyricBackgroundRhythm(enabled: Boolean) {}
    suspend fun saveLyricFilter(enabled: Boolean, pattern: String) {}
    suspend fun savePlayer(snapshot: PlayerSnapshot, forcedNextIndex: Int?)
    suspend fun savePosition(positionMs: Long)
    suspend fun saveTheme(darkTheme: Boolean)
    suspend fun saveThemeMode(themeMode: ThemeMode) {
        saveTheme(themeMode == ThemeMode.DARK)
    }
    suspend fun saveQuality(quality: AudioQuality)
    suspend fun savePlaybackRate(rate: Float) {}
    suspend fun saveAudioEffect(effect: AudioEffect) {}
    suspend fun saveEqualizerGains(gains: List<Float>) {}
    suspend fun savePlaylistSortOrder(order: PlaylistSortOrder) {}
    suspend fun saveInterfaceDisplay(showAudioQualityBadge: Boolean, showPlaylistCount: Boolean) {}
}

/**
 * Room + DataStore 的持久化实现。
 *
 * 曲目身份/展示、收藏、最近播放、队列顺序和播放状态进 Room；主题/音质进 DataStore。
 * 不存播放地址、Cookie、账号 token 或原始响应。首次加载会把 v0.1–v0.4 的
 * SharedPreferences 快照按表迁移，旧文件永久保留作为回退，迁移成功才写标记。
 */
class StateRepository(context: Context) : StateBackend {
    private val appContext = context.applicationContext
    private val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
    private val settings = SettingsStore(appContext)
    private var database = StateDatabase.open(appContext)
    private var dao = database.stateDao()

    override suspend fun load(): StoredState {
        val migration = migrateLegacyIfNeeded()
        if (migration.fallback != null) return migration.fallback

        val warnings = migration.warnings.toMutableList()
        SettingsStore.consumeSettingsRecoveryNotice()?.let(warnings::add)
        val settingsSnapshot = try {
            settings.load()
        } catch (_: Throwable) {
            warnings += "本地设置读取失败，已使用默认设置；收藏、队列未受影响"
            StoredSettings()
        }
        return try {
            if (isDatabaseCorrupt()) {
                val recovered = rebuildDatabase(settingsSnapshot)
                warnings += recovered.message
                recovered.state.copy(warnings = warnings)
            } else {
                loadRoom(settingsSnapshot).copy(warnings = warnings)
            }
        } catch (_: Throwable) {
            val recovered = rebuildDatabase(settingsSnapshot)
            warnings += recovered.message
            recovered.state.copy(warnings = warnings)
        }
    }

    /**
     * Room 的底层 SQLiteOpenHelper 遇到损坏会自动删除数据库文件并静默重建。
     * 因此先只读执行 integrity_check，确保物理损坏由本仓库抢救并向用户报告，而不是无声丢数据。
     */
    private fun isDatabaseCorrupt(): Boolean {
        val file = appContext.getDatabasePath(StateDatabase.DATABASE_NAME)
        if (!file.exists()) return false
        if (file.length() < 100L) return true
        val raw = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        } catch (_: Throwable) {
            return true
        }
        return try {
            raw.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                var ok = true
                while (cursor.moveToNext()) {
                    val value = cursor.getString(0)
                    if (!value.equals("ok", ignoreCase = true)) {
                        ok = false
                        break
                    }
                }
                !ok
            }
        } catch (_: Throwable) {
            true
        } finally {
            runCatching { raw.close() }
        }
    }

    override suspend fun saveLibrary(favorites: List<Track>, recent: List<Track>) {
        val safeFavorites = favorites.distinctBy { it.id }
        val safeRecent = recent.distinctBy { it.id }
        database.withTransaction {
            val tracks = (safeFavorites + safeRecent).map { it.toEntity() }
            if (tracks.isNotEmpty()) dao.upsertTracks(tracks)
            dao.clearFavorites()
            if (safeFavorites.isNotEmpty()) {
                dao.insertFavorites(safeFavorites.mapIndexed { index, track -> FavoriteEntity(track.id, index) })
            }
            dao.clearRecent()
            if (safeRecent.isNotEmpty()) {
                dao.insertRecent(safeRecent.mapIndexed { index, track -> RecentEntity(track.id, index) })
            }
            dao.deleteOrphanTracks()
        }
    }

    override suspend fun saveHistory(entries: List<HistoryEntry>) {
        val safe = entries.distinctBy { it.track.id }
        database.withTransaction {
            if (safe.isNotEmpty()) dao.upsertTracks(safe.map { it.track.toEntity() })
            dao.clearRecent()
            if (safe.isNotEmpty()) {
                dao.insertRecent(
                    safe.mapIndexed { index, entry ->
                        RecentEntity(
                            trackId = entry.track.id,
                            sortOrder = index,
                            playedAtMs = entry.playedAtMs.coerceAtLeast(0L),
                            playCount = entry.playCount.coerceAtLeast(1),
                        )
                    },
                )
            }
            dao.deleteOrphanTracks()
        }
    }

    override suspend fun savePlayer(snapshot: PlayerSnapshot, forcedNextIndex: Int?) {
        val queue = snapshot.queue
        database.withTransaction {
            if (queue.isNotEmpty()) dao.upsertTracks(queue.map { it.toEntity() })
            dao.clearQueue()
            if (queue.isNotEmpty()) {
                dao.insertQueue(queue.mapIndexed { index, track -> QueueEntity(index, track.id) })
            }
            dao.upsertPlayback(snapshot.toPlaybackEntity(forcedNextIndex))
            dao.deleteOrphanTracks()
        }
    }

    override suspend fun savePosition(positionMs: Long) {
        dao.updatePosition(positionMs.coerceAtLeast(0L), System.currentTimeMillis())
    }

    override suspend fun saveTheme(darkTheme: Boolean) = settings.saveTheme(darkTheme)

    override suspend fun saveThemeMode(themeMode: ThemeMode) = settings.saveThemeMode(themeMode)

    override suspend fun saveAccent(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        globalAccent: Boolean,
    ) = settings.saveAccent(mode, presetId, customColor, globalAccent)

    override suspend fun saveFonts(globalFont: String, lyricFont: String) =
        settings.saveFonts(globalFont, lyricFont)

    override suspend fun saveLyricDisplay(
        showTranslation: Boolean,
        fontScale: Float,
        fontWeightIndex: Int,
        backgroundBlur: Boolean,
    ) = settings.saveLyricDisplay(showTranslation, fontScale, fontWeightIndex, backgroundBlur)

    override suspend fun saveLyricColors(playedColor: String, unplayedColor: String) =
        settings.saveLyricColors(playedColor, unplayedColor)

    override suspend fun saveLyricRomanization(enabled: Boolean) =
        settings.saveLyricRomanization(enabled)

    override suspend fun saveLyricBackgroundRhythm(enabled: Boolean) =
        settings.saveLyricBackgroundRhythm(enabled)

    override suspend fun saveLyricFilter(enabled: Boolean, pattern: String) =
        settings.saveLyricFilter(enabled, pattern)

    override suspend fun saveQuality(quality: AudioQuality) = settings.saveQuality(quality)

    override suspend fun savePlaybackRate(rate: Float) = settings.savePlaybackRate(rate)

    override suspend fun saveAudioEffect(effect: AudioEffect) = settings.saveAudioEffect(effect)

    override suspend fun saveEqualizerGains(gains: List<Float>) =
        settings.saveEqualizerGains(gains)

    override suspend fun savePlaylistSortOrder(order: PlaylistSortOrder) =
        settings.savePlaylistSortOrder(order)

    override suspend fun saveInterfaceDisplay(showAudioQualityBadge: Boolean, showPlaylistCount: Boolean) =
        settings.saveInterfaceDisplay(showAudioQualityBadge, showPlaylistCount)

    private suspend fun loadRoom(settingsSnapshot: StoredSettings): StoredState {
        val favorites = dao.loadFavorites().map(TrackEntity::toTrack)
        val recentRows = dao.loadRecentHistory()
        val recent = recentRows.map { it.track.toTrack() }
        val history = recentRows.map {
            HistoryEntry(
                track = it.track.toTrack(),
                playedAtMs = it.playedAtMs.coerceAtLeast(0L),
                playCount = it.playCount.coerceAtLeast(1),
            )
        }
        val queue = dao.loadQueue().map(TrackEntity::toTrack)
        val playback = dao.loadPlayback()
        val currentIndex = playback?.let { stored ->
            stored.currentIndex.takeIf {
                it in queue.indices && (stored.currentTrackId == null || queue[it].id == stored.currentTrackId)
            } ?: stored.currentTrackId?.let { id -> queue.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        } ?: if (queue.isNotEmpty()) 0 else -1
        val forcedNextIndex = playback?.let { stored ->
            stored.forcedNextIndex?.takeIf {
                it in queue.indices && (stored.forcedNextTrackId == null || queue[it].id == stored.forcedNextTrackId)
            } ?: stored.forcedNextTrackId?.let { id -> queue.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        }
        val current = queue.getOrNull(currentIndex)
        val duration = current?.durationMs ?: 0L
        val position = (playback?.positionMs ?: 0L).coerceAtLeast(0L).let {
            if (duration > 0L) it.coerceAtMost(duration) else it
        }
        val mode = runCatching {
            PlayMode.valueOf(playback?.mode ?: PlayMode.LIST_LOOP.name)
        }.getOrDefault(PlayMode.LIST_LOOP)
        return StoredState(
            favorites = favorites,
            recent = recent,
            history = history,
            queue = queue,
            currentIndex = currentIndex,
            positionMs = position,
            mode = mode,
            quality = settingsSnapshot.quality,
            playbackRate = settingsSnapshot.playbackRate,
            audioEffect = settingsSnapshot.audioEffect,
            equalizerGains = settingsSnapshot.equalizerGains,
            darkTheme = settingsSnapshot.darkTheme,
            themeMode = settingsSnapshot.themeMode,
            accentMode = settingsSnapshot.accentMode,
            accentPresetId = settingsSnapshot.accentPresetId,
            accentCustomColor = settingsSnapshot.accentCustomColor,
            globalAccent = settingsSnapshot.globalAccent,
            globalFont = settingsSnapshot.globalFont,
            lyricFont = settingsSnapshot.lyricFont,
            showLyricTranslation = settingsSnapshot.showLyricTranslation,
            showLyricRomanization = settingsSnapshot.showLyricRomanization,
            lyricFontScale = settingsSnapshot.lyricFontScale,
            lyricFontWeightIndex = settingsSnapshot.lyricFontWeightIndex,
            lyricPageBackgroundBlur = settingsSnapshot.lyricPageBackgroundBlur,
            lyricPageBackgroundRhythm = settingsSnapshot.lyricPageBackgroundRhythm,
            lyricPlayedColor = settingsSnapshot.lyricPlayedColor,
            lyricUnplayedColor = settingsSnapshot.lyricUnplayedColor,
            lyricFilterEnabled = settingsSnapshot.lyricFilterEnabled,
            lyricFilterPattern = settingsSnapshot.lyricFilterPattern,
            playlistSortOrder = settingsSnapshot.playlistSortOrder,
            showAudioQualityBadge = settingsSnapshot.showAudioQualityBadge,
            showPlaylistCount = settingsSnapshot.showPlaylistCount,
            forcedNextIndex = forcedNextIndex,
        )
    }

    private suspend fun rebuildDatabase(settingsSnapshot: StoredSettings): RecoveredState {
        runCatching { database.close() }
        val salvage = StateDatabaseSalvager.salvage(appContext)
        val dbFile = appContext.getDatabasePath(StateDatabase.DATABASE_NAME)
        if (dbFile.exists()) {
            val quarantine = File(
                dbFile.parentFile,
                "${dbFile.name}.corrupt-${System.currentTimeMillis()}",
            )
            if (!runCatching { dbFile.renameTo(quarantine) }.getOrDefault(false)) {
                runCatching { dbFile.copyTo(quarantine, overwrite = true) }
                dbFile.delete()
            }
        }
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            File(dbFile.path + suffix).delete()
        }
        database = StateDatabase.open(appContext)
        dao = database.stateDao()
        if (salvage.hasAnyRows) {
            database.withTransaction {
                if (salvage.tracks.isNotEmpty()) dao.upsertTracks(salvage.tracks)
                if (salvage.favorites.isNotEmpty()) dao.insertFavorites(salvage.favorites)
                if (salvage.recent.isNotEmpty()) dao.insertRecent(salvage.recent)
                if (salvage.queue.isNotEmpty()) dao.insertQueue(salvage.queue)
                salvage.playback?.let { dao.upsertPlayback(it) }
                dao.deleteOrphanTracks()
            }
        }
        val message = when {
            !salvage.opened || salvage.damagedTables.size >= 5 ->
                "本地数据库无法读取，已隔离并重建；收藏、最近播放、队列和播放进度无法恢复；主题/音质设置仍保留"
            salvage.damagedTables.isNotEmpty() -> {
                val names = salvage.damagedTables.joinToString("、") { tableName ->
                    when (tableName) {
                        "tracks" -> "曲目快照"
                        "favorites" -> "收藏"
                        "recent" -> "最近播放"
                        "queue" -> "播放队列"
                        "playback_state" -> "播放状态"
                        else -> tableName
                    }
                }
                "本地数据库部分损坏：$names 已重建，其余可读表已保留"
            }
            else -> "本地数据库读取失败，已隔离旧文件并重建；可读表已尽量保留"
        }
        return RecoveredState(loadRoom(settingsSnapshot), message)
    }

    private suspend fun migrateLegacyIfNeeded(): MigrationResult {
        if (legacyPrefs.getBoolean(KEY_MIGRATION_DONE, false)) {
            return MigrationResult(warnings = emptyList(), fallback = null)
        }
        val raw = LegacyRawSnapshot(
            favoritesJson = legacyPrefs.getString(KEY_FAVORITES, null),
            recentJson = legacyPrefs.getString(KEY_RECENT, null),
            queueJson = legacyPrefs.getString(KEY_QUEUE, null),
            currentIndex = legacyPrefs.getInt(KEY_CURRENT_INDEX, -1),
            positionMs = legacyPrefs.getLong(KEY_POSITION, 0L),
            mode = legacyPrefs.getString(KEY_MODE, null),
            quality = legacyPrefs.getString(KEY_QUALITY, null),
            darkTheme = legacyPrefs.getBoolean(KEY_DARK_THEME, false),
            forcedNextIndex = legacyPrefs.getInt(KEY_FORCED_NEXT, -1),
        )
        val parsed = LegacySnapshotParser.parse(raw)
        return try {
            database.withTransaction { writeAll(parsed) }
            settings.migrateLegacy(parsed.quality, parsed.darkTheme)
            legacyPrefs.edit().putBoolean(KEY_MIGRATION_DONE, true).commit()
            MigrationResult(warnings = parsed.warnings, fallback = null)
        } catch (_: Throwable) {
            // 旧 SharedPreferences 始终保留；本轮先用旧快照继续显示，下次启动重试迁移。
            MigrationResult(
                warnings = parsed.warnings,
                fallback = parsed.copy(
                    warnings = parsed.warnings + "旧版本本地数据迁移失败，旧数据已保留并将在下次启动重试",
                    themeMode = if (parsed.darkTheme) ThemeMode.DARK else ThemeMode.LIGHT,
                    history = parsed.recent.map { track -> HistoryEntry(track = track) },
                ),
            )
        }
    }

    private suspend fun writeAll(state: StoredState) {
        val favorites = state.favorites.distinctBy { it.id }
        val recent = state.recent.distinctBy { it.id }
        val history = state.history.ifEmpty {
            recent.map { track -> HistoryEntry(track = track) }
        }.distinctBy { it.track.id }
        val queue = state.queue
        val tracks = (favorites + recent + history.map { it.track } + queue).distinctBy { it.id }
        if (tracks.isNotEmpty()) dao.upsertTracks(tracks.map { it.toEntity() })
        dao.clearFavorites()
        if (favorites.isNotEmpty()) {
            dao.insertFavorites(favorites.mapIndexed { index, track -> FavoriteEntity(track.id, index) })
        }
        dao.clearRecent()
        if (history.isNotEmpty()) {
            dao.insertRecent(
                history.mapIndexed { index, entry ->
                    RecentEntity(
                        trackId = entry.track.id,
                        sortOrder = index,
                        playedAtMs = entry.playedAtMs.coerceAtLeast(0L),
                        playCount = entry.playCount.coerceAtLeast(1),
                    )
                },
            )
        }
        dao.clearQueue()
        if (queue.isNotEmpty()) {
            dao.insertQueue(queue.mapIndexed { index, track -> QueueEntity(index, track.id) })
        }
        dao.upsertPlayback(state.toPlaybackEntity(state.forcedNextIndex))
        dao.deleteOrphanTracks()
    }

    private fun StoredState.toPlaybackEntity(forcedNextIndex: Int?): PlaybackStateEntity =
        PlaybackStateEntity(
            id = 1,
            currentTrackId = queue.getOrNull(currentIndex)?.id,
            currentIndex = currentIndex,
            positionMs = positionMs.coerceAtLeast(0L),
            mode = mode.name,
            forcedNextTrackId = forcedNextIndex?.let(queue::getOrNull)?.id,
            forcedNextIndex = forcedNextIndex,
            updatedAtMs = System.currentTimeMillis(),
        )

    private fun PlayerSnapshot.toPlaybackEntity(forcedNextIndex: Int?): PlaybackStateEntity =
        PlaybackStateEntity(
            id = 1,
            currentTrackId = queue.getOrNull(currentIndex)?.id,
            currentIndex = currentIndex,
            positionMs = positionMs.coerceAtLeast(0L),
            mode = mode.name,
            forcedNextTrackId = forcedNextIndex?.let(queue::getOrNull)?.id,
            forcedNextIndex = forcedNextIndex,
            updatedAtMs = System.currentTimeMillis(),
        )

    private data class MigrationResult(
        val warnings: List<String>,
        val fallback: StoredState?,
    )

    private data class RecoveredState(
        val state: StoredState,
        val message: String,
    )

    private companion object {
        const val LEGACY_PREFS = "yan_music_library"
        const val KEY_FAVORITES = "favorites_v1"
        const val KEY_RECENT = "recent_v1"
        const val KEY_QUEUE = "queue_v1"
        const val KEY_CURRENT_INDEX = "current_index"
        const val KEY_POSITION = "position_ms"
        const val KEY_MODE = "play_mode"
        const val KEY_QUALITY = "quality"
        const val KEY_DARK_THEME = "dark_theme"
        const val KEY_FORCED_NEXT = "forced_next_index"
        const val KEY_MIGRATION_DONE = "migration_v5_done"
    }
}
