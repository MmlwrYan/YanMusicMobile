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

data class ArtistUiState(
    val artistId: String = "",
    val detail: ArtistProfile? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val songs: ExploreListState<Track> = ExploreListState(),
    val sort: String = "new",
    val followUpdating: Boolean = false,
    val followError: String? = null,
    val message: String? = null,
)

/**
 * 歌手详情状态机：资料与歌曲独立加载；歌曲支持最新/最热切换与分页；关注/取消关注调用
 * 真实上游并只在成功后更新状态（失败保留原状态并给出错误）。关闭/切换歌手会取消任务。
 */
class ArtistManager(
    private val auth: AuthManager,
    private val client: KugouClient = KugouClient(),
    private val favorites: FavoritesManager? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(ArtistUiState())
    val state: StateFlow<ArtistUiState> = _state.asStateFlow()

    private var detailJob: Job? = null
    private var songsJob: Job? = null
    private var followJob: Job? = null
    private var detailGeneration = 0L
    private var songsGeneration = 0L
    private var followGeneration = 0L

    fun openArtist(artistId: String) {
        if (artistId.isBlank()) return
        detailGeneration++
        songsGeneration++
        followGeneration++
        detailJob?.cancel()
        songsJob?.cancel()
        followJob?.cancel()
        _state.value = ArtistUiState(artistId = artistId)
        loadDetail(artistId)
        loadSongs(artistId, "new", page = 1, append = false)
    }

    fun refreshDetail() {
        val id = _state.value.artistId
        if (id.isNotBlank()) loadDetail(id)
    }

    private fun loadDetail(artistId: String) {
        val generation = ++detailGeneration
        detailJob?.cancel()
        _state.update { it.copy(detailLoading = true, detailError = null) }
        detailJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val profile = client.artistDetail(device, auth.sessionSnapshot(), artistId)
                if (generation != detailGeneration || _state.value.artistId != artistId) return@launch
                _state.update {
                    it.copy(
                        detail = profile ?: it.detail,
                        detailLoading = false,
                        detailError = if (profile == null) "未找到歌手信息" else null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == detailGeneration) {
                    _state.update {
                        it.copy(
                            detailLoading = false,
                            detailError = "登录状态异常，请重新登录后重试",
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != detailGeneration) return@launch
                _state.update {
                    it.copy(
                        detailLoading = false,
                        detailError = error.message ?: "歌手详情加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    private fun loadSongs(artistId: String, sort: String, page: Int, append: Boolean) {
        val generation = ++songsGeneration
        songsJob?.cancel()
        _state.update {
            it.copy(
                songs = if (append) {
                    it.songs.copy(loadingMore = true, error = null)
                } else {
                    ExploreListState(loading = true)
                },
            )
        }
        songsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val result = client.artistSongs(
                    device = device,
                    session = auth.sessionSnapshot(),
                    artistId = artistId,
                    page = page,
                    pageSize = 30,
                    sort = sort,
                )
                if (generation != songsGeneration || _state.value.artistId != artistId) return@launch
                _state.update { state ->
                    if (append) {
                        val old = state.songs
                        val merged = old.items + result.tracks.filter { item ->
                            old.items.none { it.id == item.id }
                        }
                        state.copy(
                            songs = old.copy(
                                items = merged,
                                page = page,
                                loadingMore = false,
                                loaded = true,
                                hasMore = result.hasMore && result.tracks.isNotEmpty(),
                            ),
                        )
                    } else {
                        state.copy(
                            songs = ExploreListState(
                                items = result.tracks,
                                loaded = true,
                                page = page,
                                hasMore = result.hasMore,
                            ),
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == songsGeneration) {
                    _state.update {
                        it.copy(
                            songs = it.songs.copy(
                                loading = false,
                                loadingMore = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != songsGeneration) return@launch
                _state.update {
                    it.copy(
                        songs = it.songs.copy(
                            loading = false,
                            loadingMore = false,
                            error = error.message ?: "歌手歌曲加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun setSort(sort: String) {
        if (sort != "new" && sort != "hot") return
        val state = _state.value
        if (state.artistId.isBlank() || state.sort == sort) return
        _state.update { it.copy(sort = sort) }
        loadSongs(state.artistId, sort, page = 1, append = false)
    }

    fun loadMoreSongs() {
        val state = _state.value
        if (state.artistId.isBlank() || state.songs.loading || state.songs.loadingMore || !state.songs.hasMore) return
        loadSongs(state.artistId, state.sort, state.songs.page + 1, append = true)
    }

    fun retrySongs() {
        val state = _state.value
        if (state.artistId.isBlank()) return
        loadSongs(state.artistId, state.sort, page = 1, append = false)
    }

    fun toggleFollow() {
        val state = _state.value
        val detail = state.detail ?: return
        if (state.followUpdating) return
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(followError = "请先登录后关注歌手") }
            return
        }
        val target = !detail.isFollowed
        val generation = ++followGeneration
        followJob?.cancel()
        _state.update { it.copy(followUpdating = true, followError = null, message = null) }
        followJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.setArtistFollow(device, session, state.artistId, target)
                if (generation != followGeneration || _state.value.artistId != state.artistId) return@launch
                _state.update { current ->
                    val updated = current.detail?.copy(
                        isFollowed = target,
                        fansCount = (current.detail.fansCount + if (target) 1 else -1).coerceAtLeast(0),
                    )
                    current.copy(
                        detail = updated,
                        followUpdating = false,
                        message = if (target) "已关注" else "已取消关注",
                    )
                }
                favorites?.onArtistFollowChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == followGeneration) {
                    _state.update {
                        it.copy(
                            followUpdating = false,
                            followError = "登录状态异常，请重新登录后重试",
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != followGeneration) return@launch
                _state.update {
                    it.copy(
                        followUpdating = false,
                        followError = error.message ?: "操作失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun clearFeedback() {
        _state.update { it.copy(message = null, followError = null) }
    }

    fun closeArtist() {
        detailGeneration++
        songsGeneration++
        followGeneration++
        detailJob?.cancel()
        songsJob?.cancel()
        followJob?.cancel()
        _state.value = ArtistUiState()
    }

    private fun handleAuthExpired() {
        if (auth.sessionSnapshot() != null) auth.onAuthExpired()
    }
}
