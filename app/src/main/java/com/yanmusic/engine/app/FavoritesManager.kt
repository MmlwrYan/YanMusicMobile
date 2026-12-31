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

data class FavoritesUiState(
    val followedSingers: ExploreListState<FollowedProfile> = ExploreListState(),
    val followedUsers: ExploreListState<FollowedProfile> = ExploreListState(),
    val albums: ExploreListState<FavoriteAlbum> = ExploreListState(),
    val videos: ExploreListState<FollowedVideo> = ExploreListState(),
)

/**
 * “我最喜爱”的账号分类状态：关注歌手/用户来自同一次 `/v4/follow_list` 请求，收藏专辑
 * 来自 `/v7/get_all_list` 的 source=2 条目，收藏视频走分页接口。各分类独立加载、重试与取消；
 * 会话切换时清空，避免把上一个账号的关注/收藏显示给下一个账号。
 */
class FavoritesManager(
    private val auth: AuthManager,
    private val client: KugouClient = KugouClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(FavoritesUiState())
    val state: StateFlow<FavoritesUiState> = _state.asStateFlow()

    private var lastUserId: Long? = null
    private var followJob: Job? = null
    private var albumsJob: Job? = null
    private var videosJob: Job? = null
    private var followGeneration = 0L
    private var albumsGeneration = 0L
    private var videosGeneration = 0L

    /** 由收藏页在会话变化时调用；同一用户重复调用不会清空。 */
    fun onSession(userId: Long?) {
        if (lastUserId == userId) return
        lastUserId = userId
        followGeneration++
        albumsGeneration++
        videosGeneration++
        followJob?.cancel()
        albumsJob?.cancel()
        videosJob?.cancel()
        followJob = null
        albumsJob = null
        videosJob = null
        _state.value = FavoritesUiState()
    }

    fun loadFollowed(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value.followedSingers
        if (current.loading || (current.loaded && !force)) return
        val generation = ++followGeneration
        followJob?.cancel()
        _state.update {
            it.copy(
                followedSingers = it.followedSingers.copy(loading = true, error = null),
                followedUsers = it.followedUsers.copy(loading = true, error = null),
            )
        }
        followJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val result = client.userFollowed(device, session)
                if (generation != followGeneration) return@launch
                _state.update {
                    it.copy(
                        followedSingers = ExploreListState(
                            items = result.singers,
                            loaded = true,
                            page = 1,
                        ),
                        followedUsers = ExploreListState(
                            items = result.users,
                            loaded = true,
                            page = 1,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == followGeneration) {
                    _state.update {
                        it.copy(
                            followedSingers = it.followedSingers.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                            followedUsers = it.followedUsers.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != followGeneration) return@launch
                _state.update {
                    it.copy(
                        followedSingers = it.followedSingers.copy(
                            loading = false,
                            error = error.message ?: "关注列表加载失败，请稍后重试",
                        ),
                        followedUsers = it.followedUsers.copy(
                            loading = false,
                            error = error.message ?: "关注列表加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    /** 歌手关注状态变化后失效并（如已加载过）重新拉取关注列表，避免展示旧状态。 */
    fun onArtistFollowChanged() {
        val wasLoaded = _state.value.followedSingers.loaded || _state.value.followedUsers.loaded
        followGeneration++
        followJob?.cancel()
        followJob = null
        _state.update {
            it.copy(
                followedSingers = ExploreListState(),
                followedUsers = ExploreListState(),
            )
        }
        if (wasLoaded) loadFollowed(force = true)
    }

    fun loadAlbums(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value.albums
        if (current.loading || (current.loaded && !force)) return
        val generation = ++albumsGeneration
        albumsJob?.cancel()
        _state.update { it.copy(albums = current.copy(loading = true, error = null)) }
        albumsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val all = ArrayList<FavoriteAlbum>()
                var page = 1
                // 桌面会逐页取完用户歌单再按 source===2 过滤；这里同样取完，但有页数上限保护。
                while (page <= 20) {
                    val result = client.userFavoritePlaylists(device, session, page, 30)
                    all += result.albums
                    if (result.rawCount < 30) break
                    page++
                }
                if (generation != albumsGeneration) return@launch
                _state.update {
                    it.copy(
                        albums = ExploreListState(
                            items = all.distinctBy { album -> album.id },
                            loaded = true,
                            page = page,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == albumsGeneration) {
                    _state.update {
                        it.copy(
                            albums = it.albums.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != albumsGeneration) return@launch
                _state.update {
                    it.copy(
                        albums = it.albums.copy(
                            loading = false,
                            error = error.message ?: "收藏专辑加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadVideos(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value.videos
        if (current.loading || (current.loaded && !force)) return
        val generation = ++videosGeneration
        videosJob?.cancel()
        _state.update { it.copy(videos = current.copy(loading = true, error = null)) }
        videosJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.userCollectedVideos(device, session, 1, 30)
                if (generation != videosGeneration) return@launch
                _state.update {
                    it.copy(
                        videos = ExploreListState(
                            items = page.videos,
                            loaded = true,
                            page = 1,
                            hasMore = page.hasMore,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == videosGeneration) {
                    _state.update {
                        it.copy(
                            videos = it.videos.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != videosGeneration) return@launch
                _state.update {
                    it.copy(
                        videos = it.videos.copy(
                            loading = false,
                            error = error.message ?: "收藏视频加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadMoreVideos() {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value.videos
        if (current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        val generation = videosGeneration
        _state.update { it.copy(videos = current.copy(loadingMore = true, error = null)) }
        videosJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.userCollectedVideos(device, session, nextPage, 30)
                if (generation != videosGeneration) return@launch
                _state.update { state ->
                    val old = state.videos
                    val merged = old.items + page.videos.filter { item -> old.items.none { it.id == item.id } }
                    state.copy(
                        videos = old.copy(
                            items = merged,
                            page = nextPage,
                            loadingMore = false,
                            hasMore = page.hasMore && page.videos.isNotEmpty(),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == videosGeneration) {
                    _state.update {
                        it.copy(
                            videos = it.videos.copy(
                                loadingMore = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != videosGeneration) return@launch
                _state.update {
                    it.copy(
                        videos = it.videos.copy(
                            loadingMore = false,
                            error = error.message ?: "加载更多收藏视频失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    private fun handleAuthExpired() {
        if (auth.sessionSnapshot() != null) auth.onAuthExpired()
    }
}
