package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 */
class UserPlaylistManager(private val auth: AuthManager) {
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(UserPlaylistUiState())
    val state: StateFlow<UserPlaylistUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var generation = 0L
    private var loadedForUser: Long = 0L

    fun load(userId: Long, force: Boolean = false) {
        if (userId <= 0L) {
            clear()
            return
        }
        val current = _state.value
        if (current.loading || (loadedForUser == userId && current.loaded && !force)) return
        val session = auth.sessionSnapshot() ?: return
        if (session.userId != userId) return
        val nextGeneration = ++generation
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val entries = client.userPlaylistEntries(device, session)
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

    fun clear() {
        job?.cancel()
        generation += 1
        loadedForUser = 0L
        _state.value = UserPlaylistUiState()
    }
}
