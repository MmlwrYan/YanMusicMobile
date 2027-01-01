package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UserPlaylistUiState(
    val entries: List<UserPlaylistEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val loaded: Boolean = false,
) {
    val created: List<UserPlaylistEntry> get() = entries.filter { it.isOwner }
    val favorited: List<UserPlaylistEntry> get() = entries.filter { !it.isOwner }
}

/**
 * 侧栏歌单区数据：登录后读取账号下的自建歌单与收藏歌单（`/v7/get_all_list`）。
 * 退出登录或会话失效时清空，不保留上一个账号的歌单。
 *
 * 写操作（新建 / 删除 / 取消收藏 / 加歌 / 删歌）与桌面 `playlistStore` 对齐：
 * 成功后强制刷新列表并通过 [messages] 提示结果；失败提示错误原因，登录失效时触发重新登录。
 */
class UserPlaylistManager(private val auth: AuthManager) {
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(UserPlaylistUiState())
    val state: StateFlow<UserPlaylistUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private var job: Job? = null
    private var mutationJob: Job? = null
    private var generation = 0L
    private var loadedForUser: Long = 0L

    fun load(userId: Long, force: Boolean = false) {
        if (userId <= 0L) {
            clear()
            return
        }
        val current = _state.value
        if (!force && (current.loading || (loadedForUser == userId && current.loaded))) return
        val session = auth.sessionSnapshot() ?: return
        if (session.userId != userId) return
        startLoad(userId, session, waitForChangeFrom = null)
    }

    /**
     * 拉取账号歌单列表。上游 `get_all_list` 对刚发生的写操作有约 1~3 秒的最终一致性延迟，
     * 因此写操作后的刷新会以 [waitForChangeFrom] 为基准轮询，直到列表变化或重试耗尽。
     */
    private fun startLoad(
        userId: Long,
        session: KugouSession,
        waitForChangeFrom: List<UserPlaylistEntry>?,
    ) {
        val nextGeneration = ++generation
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                var entries = client.userPlaylistEntries(device, session)
                if (waitForChangeFrom != null) {
                    var attempt = 1
                    while (entries == waitForChangeFrom && attempt < MUTATION_REFRESH_ATTEMPTS) {
                        delay(MUTATION_REFRESH_DELAY_MS)
                        entries = client.userPlaylistEntries(device, session)
                        attempt += 1
                    }
                }
                if (nextGeneration != generation || auth.sessionSnapshot()?.userId != userId) return@launch
                loadedForUser = userId
                _state.value = UserPlaylistUiState(entries = entries, loaded = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (auth.sessionSnapshot() != null) auth.onAuthExpired()
                if (nextGeneration == generation) {
                    _state.update { it.copy(loading = false, error = "登录状态异常，请重新登录后重试") }
                }
            } catch (error: Throwable) {
                if (nextGeneration != generation) return@launch
                _state.update {
                    it.copy(loading = false, error = error.message ?: "歌单列表加载失败，请稍后重试")
                }
            }
        }
    }

    /** 新建自建歌单（名称 + 是否隐私），成功后刷新列表并提示“创建歌单成功”。 */
    fun createPlaylist(name: String, isPrivate: Boolean, onResult: (Boolean) -> Unit = {}) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) {
            onResult(false)
            return
        }
        runMutation(
            successMessage = "创建歌单成功",
            failureMessage = "创建歌单失败，请稍后重试",
            onResult = onResult,
        ) { device, session ->
            client.createPlaylist(device, session, trimmed, isPrivate)
        }
    }

    /** 删除自建歌单或取消收藏歌单；默认歌单（默认收藏 / 我喜欢）不可移除。 */
    fun deletePlaylist(entry: UserPlaylistEntry, onResult: (Boolean) -> Unit = {}) {
        if (!entry.canRemove) {
            onResult(false)
            return
        }
        val owned = entry.isOwner
        runMutation(
            successMessage = if (owned) "已删除歌单" else "已取消收藏",
            failureMessage = if (owned) "删除歌单失败，请稍后重试" else "取消收藏失败，请稍后重试",
            onResult = onResult,
        ) { device, session ->
            client.deletePlaylist(device, session, entry.listId.ifBlank { entry.gid })
        }
    }

    /** 把歌曲添加到指定自建歌单，成功后刷新列表并提示“添加成功”。 */
    fun addSongToPlaylist(listId: String, track: Track, onResult: (Boolean) -> Unit = {}) {
        if (listId.isBlank() || track.hash.isBlank()) {
            _messages.tryEmit("添加到歌单失败，请稍后重试")
            onResult(false)
            return
        }
        runMutation(
            successMessage = "添加成功",
            failureMessage = "添加到歌单失败，请稍后重试",
            onResult = onResult,
        ) { device, session ->
            client.addPlaylistSongs(device, session, listId, listOf(track))
        }
    }

    /** 从自建歌单移除歌曲：`fileid` 取歌单条目序号（`playlistFileId`），缺失时回退 `albumAudioId`。 */
    fun removeSongFromPlaylist(listId: String, track: Track, onResult: (Boolean) -> Unit = {}) {
        val fileId = track.playlistFileId.ifBlank { track.albumAudioId }
        if (listId.isBlank() || fileId.isBlank()) {
            _messages.tryEmit("从歌单删除失败，请稍后重试")
            onResult(false)
            return
        }
        runMutation(
            successMessage = "已从歌单删除",
            failureMessage = "从歌单删除失败，请稍后重试",
            onResult = onResult,
        ) { device, session ->
            client.removePlaylistSongs(device, session, listId, listOf(fileId))
        }
    }

    private fun runMutation(
        successMessage: String,
        failureMessage: String,
        onResult: (Boolean) -> Unit,
        block: suspend (KugouDevice, KugouSession) -> Unit,
    ) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _messages.tryEmit("请先登录后再操作")
            onResult(false)
            return
        }
        if (mutationJob?.isActive == true) {
            onResult(false)
            return
        }
        mutationJob = scope.launch {
            var success = false
            try {
                val device = auth.ensureDeviceRegistered()
                block(device, session)
                success = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (auth.sessionSnapshot() != null) auth.onAuthExpired()
                _messages.tryEmit("登录状态异常，请重新登录后重试")
            } catch (error: Throwable) {
                _messages.tryEmit(error.message?.takeIf { it.isNotBlank() } ?: failureMessage)
            }
            if (success) {
                _messages.tryEmit(successMessage)
                reload(session)
            }
            onResult(success)
        }
    }

    private fun reload(session: KugouSession) {
        loadedForUser = 0L
        startLoad(session.userId, session, waitForChangeFrom = _state.value.entries)
    }

    fun clear() {
        job?.cancel()
        mutationJob?.cancel()
        generation += 1
        loadedForUser = 0L
        _state.value = UserPlaylistUiState()
    }

    private companion object {
        const val MUTATION_REFRESH_ATTEMPTS = 5
        const val MUTATION_REFRESH_DELAY_MS = 700L
    }
}
