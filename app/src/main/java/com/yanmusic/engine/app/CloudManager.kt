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

data class CloudUiState(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
    val songs: List<CloudSong> = emptyList(),
    val total: Int = 0,
    val capacityBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val deleting: Boolean = false,
    val message: String? = null,
)

/**
 * 我的云盘状态：需要登录；列表/容量来自加密 `/v1/get_list`，按 page/pagesize 加载更多，
 * 删除只接受带 kv_id 的条目（缺少文件标识的条目保留并不可删，不伪造成功）。会话变化清空状态。
 */
class CloudManager(
    private val auth: AuthManager,
    private val client: KugouClient = KugouClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(CloudUiState())
    val state: StateFlow<CloudUiState> = _state.asStateFlow()

    private var lastUserId: Long? = null
    private var listJob: Job? = null
    private var deleteJob: Job? = null
    private var listGeneration = 0L
    private var deleteGeneration = 0L

    fun onSession(userId: Long?) {
        if (lastUserId == userId) return
        lastUserId = userId
        listGeneration++
        deleteGeneration++
        listJob?.cancel()
        deleteJob?.cancel()
        listJob = null
        deleteJob = null
        _state.value = CloudUiState()
    }

    fun load(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.loading || current.loadingMore || (current.loaded && !force)) return
        val generation = ++listGeneration
        listJob?.cancel()
        _state.update { it.copy(loading = true, error = null, message = null) }
        listJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.cloudList(device, session, 1, 30)
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        songs = page.songs,
                        total = page.total,
                        capacityBytes = page.capacityBytes,
                        availableBytes = page.availableBytes,
                        page = 1,
                        hasMore = page.songs.size >= 30 && page.songs.size < page.total,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == listGeneration) {
                    _state.update { it.copy(loading = false, error = "登录已失效，请重新登录") }
                }
            } catch (error: Throwable) {
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "云盘加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun loadMore() {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        val generation = listGeneration
        _state.update { it.copy(loadingMore = true, error = null) }
        listJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.cloudList(device, session, nextPage, 30)
                if (generation != listGeneration) return@launch
                _state.update { state ->
                    val old = state.songs
                    val merged = old + page.songs.filter { item ->
                        old.none { it.track.id == item.track.id }
                    }
                    state.copy(
                        songs = merged,
                        total = page.total,
                        capacityBytes = page.capacityBytes,
                        availableBytes = page.availableBytes,
                        page = nextPage,
                        loadingMore = false,
                        hasMore = page.songs.size >= 30 && merged.size < page.total,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == listGeneration) {
                    _state.update {
                        it.copy(loadingMore = false, error = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loadingMore = false,
                        error = error.message ?: "加载更多云盘歌曲失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun delete(song: CloudSong) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(error = "请先登录后删除云盘歌曲") }
            return
        }
        if (song.fileId.isBlank()) {
            _state.update { it.copy(error = "缺少云盘文件标识，无法删除") }
            return
        }
        val current = _state.value
        if (current.deleting || current.loading || current.loadingMore) return
        val generation = ++deleteGeneration
        _state.update { it.copy(deleting = true, error = null, message = null) }
        deleteJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.cloudDelete(
                    device = device,
                    session = session,
                    targets = listOf(song.fileId to song.track.albumAudioId),
                )
                if (generation != deleteGeneration) return@launch
                _state.update { state ->
                    state.copy(
                        deleting = false,
                        songs = state.songs.filterNot { it.track.id == song.track.id },
                        total = (state.total - 1).coerceAtLeast(0),
                        message = "已从云盘删除",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == deleteGeneration) {
                    _state.update {
                        it.copy(deleting = false, error = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != deleteGeneration) return@launch
                _state.update {
                    it.copy(
                        deleting = false,
                        error = error.message ?: "删除云盘歌曲失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}
