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

/** 首页“推荐歌单”的分类，与桌面 `Home.vue` 的 `RECOMMEND_PLAYLIST_CATEGORIES` 一致。 */
enum class RecommendCategory(val id: String, val label: String) {
    Recommend("0", "推荐"),
    HiRes("11292", "Hi-Res"),
}

data class HomeUiState(
    val category: RecommendCategory = RecommendCategory.Recommend,
    val playlists: ExploreListState<PublicPlaylist> = ExploreListState(),
    val featured: ExploreListState<PublicPlaylist> = ExploreListState(),
)

/**
 * 首页登录后/匿名通用的“推荐歌单（推荐 / Hi-Res 分类）”与“编辑精选”数据加载器。
 * 与桌面 `Home.vue` 对齐：推荐歌单走 `/v2/special_recommend`（categoryid 0 / 11292），
 * 编辑精选走 `/v1/daily_recommend`。
 */
class HomeManager(private val auth: AuthManager) {
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var playlistsJob: Job? = null
    private var featuredJob: Job? = null
    private var playlistsGeneration = 0L
    private var featuredGeneration = 0L

    fun loadPlaylists(force: Boolean = false) {
        val current = _state.value.playlists
        if (current.loading || (current.loaded && !force)) return
        val category = _state.value.category
        val generation = ++playlistsGeneration
        playlistsJob?.cancel()
        _state.update { it.copy(playlists = current.copy(loading = true, error = null)) }
        playlistsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val items = client.exploreCategoryPlaylists(
                    device = device,
                    session = auth.sessionSnapshot(),
                    categoryId = category.id,
                    page = 1,
                    pageSize = 12,
                )
                if (generation != playlistsGeneration || _state.value.category != category) return@launch
                _state.update {
                    it.copy(playlists = ExploreListState(items = items, loaded = true, page = 1))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == playlistsGeneration) {
                    _state.update {
                        it.copy(playlists = it.playlists.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != playlistsGeneration) return@launch
                _state.update {
                    it.copy(
                        playlists = it.playlists.copy(
                            loading = false,
                            error = error.message ?: "推荐歌单加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun selectCategory(category: RecommendCategory) {
        if (_state.value.category == category) return
        _state.update { it.copy(category = category, playlists = ExploreListState()) }
        loadPlaylists(force = true)
    }

    fun loadFeatured(force: Boolean = false) {
        val current = _state.value.featured
        if (current.loading || (current.loaded && !force)) return
        val generation = ++featuredGeneration
        featuredJob?.cancel()
        _state.update { it.copy(featured = current.copy(loading = true, error = null)) }
        featuredJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val items = client.topIp(device, auth.sessionSnapshot())
                if (generation != featuredGeneration) return@launch
                _state.update {
                    it.copy(featured = ExploreListState(items = items, loaded = true, page = 1))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == featuredGeneration) {
                    _state.update {
                        it.copy(featured = it.featured.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != featuredGeneration) return@launch
                _state.update {
                    it.copy(
                        featured = it.featured.copy(
                            loading = false,
                            error = error.message ?: "编辑精选加载失败，请稍后重试",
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
