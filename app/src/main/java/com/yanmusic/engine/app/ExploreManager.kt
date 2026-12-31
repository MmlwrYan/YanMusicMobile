package com.yanmusic.engine.app

import android.content.Context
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

data class ExploreUiState(
    val newSongs: ExploreListState<Track> = ExploreListState(),
    val ranks: ExploreListState<ExploreRank> = ExploreListState(),
    val rankSongs: ExploreListState<Track> = ExploreListState(),
    val selectedRankId: String = "",
    val albums: ExploreListState<ExploreAlbum> = ExploreListState(),
    val albumType: String = "all",
    val artists: ExploreListState<ExploreArtist> = ExploreListState(),
    val artistGroups: List<ExploreArtistGroup> = emptyList(),
    val playlistTags: ExploreListState<ExplorePlaylistTag> = ExploreListState(),
    val playlists: ExploreListState<PublicPlaylist> = ExploreListState(),
    val playlistCategoryId: String = "0",
)

/**
 * “探索发现”的数据加载器：五个页签的数据各自独立加载、取消与失败重试，互不阻塞。
 * 公共接口使用匿名设备即可请求；登录时带上会话，遇到 20018 交给 AuthManager 处理失效。
 */
class ExploreManager(
    context: Context,
    private val auth: AuthManager,
) {
    @Suppress("unused")
    private val appContext = context.applicationContext
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ExploreUiState())
    val state: StateFlow<ExploreUiState> = _state.asStateFlow()

    private var newSongsJob: Job? = null
    private var ranksJob: Job? = null
    private var rankSongsJob: Job? = null
    private var albumsJob: Job? = null
    private var artistsJob: Job? = null
    private var tagsJob: Job? = null
    private var playlistsJob: Job? = null
    private var newSongsGeneration = 0L
    private var ranksGeneration = 0L
    private var rankSongsGeneration = 0L
    private var albumsGeneration = 0L
    private var artistsGeneration = 0L
    private var tagsGeneration = 0L
    private var playlistsGeneration = 0L

    fun loadNewSongs(force: Boolean = false) {
        val current = _state.value.newSongs
        if (current.loading || (current.loaded && !force)) return
        val generation = ++newSongsGeneration
        newSongsJob?.cancel()
        _state.update { it.copy(newSongs = current.copy(loading = true, error = null)) }
        newSongsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val tracks = client.exploreNewSongs(device, auth.sessionSnapshot(), 1, 30)
                if (generation != newSongsGeneration) return@launch
                _state.update {
                    it.copy(
                        newSongs = ExploreListState(items = tracks, loaded = true, page = 1),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == newSongsGeneration) {
                    _state.update {
                        it.copy(
                            newSongs = it.newSongs.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != newSongsGeneration) return@launch
                _state.update {
                    it.copy(
                        newSongs = it.newSongs.copy(
                            loading = false,
                            error = error.message ?: "新歌速递加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadRanks(force: Boolean = false) {
        val current = _state.value.ranks
        if (current.loading || (current.loaded && !force)) return
        val generation = ++ranksGeneration
        ranksJob?.cancel()
        _state.update { it.copy(ranks = current.copy(loading = true, error = null)) }
        ranksJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val ranks = client.exploreRanks(device, auth.sessionSnapshot())
                if (generation != ranksGeneration) return@launch
                _state.update { it.copy(ranks = ExploreListState(items = ranks, loaded = true, page = 1)) }
                val selected = _state.value.selectedRankId
                val target = ranks.firstOrNull { it.id == selected } ?: ranks.firstOrNull()
                if (target != null) {
                    _state.update { it.copy(selectedRankId = target.id) }
                    if (target.id != selected) loadRankSongs(target.id, force = true)
                } else {
                    _state.update { it.copy(rankSongs = ExploreListState(loaded = true)) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == ranksGeneration) {
                    _state.update {
                        it.copy(ranks = it.ranks.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != ranksGeneration) return@launch
                _state.update {
                    it.copy(
                        ranks = it.ranks.copy(
                            loading = false,
                            error = error.message ?: "排行榜加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun selectRank(rankId: String) {
        if (rankId.isBlank()) return
        val state = _state.value
        if (state.selectedRankId == rankId && (state.rankSongs.loading || state.rankSongs.loaded)) return
        _state.update { it.copy(selectedRankId = rankId) }
        loadRankSongs(rankId, force = true)
    }

    private fun loadRankSongs(rankId: String, force: Boolean) {
        val current = _state.value.rankSongs
        if (!force && (current.loading || current.loaded)) return
        val generation = ++rankSongsGeneration
        rankSongsJob?.cancel()
        _state.update {
            it.copy(rankSongs = ExploreListState(loading = true, page = 0))
        }
        rankSongsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.exploreRankSongs(
                    device = device,
                    session = auth.sessionSnapshot(),
                    rankId = rankId,
                    page = 1,
                    pageSize = 100,
                )
                if (generation != rankSongsGeneration || _state.value.selectedRankId != rankId) return@launch
                _state.update {
                    it.copy(
                        rankSongs = ExploreListState(
                            items = page.tracks,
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
                if (generation == rankSongsGeneration) {
                    _state.update {
                        it.copy(rankSongs = it.rankSongs.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != rankSongsGeneration) return@launch
                _state.update {
                    it.copy(
                        rankSongs = it.rankSongs.copy(
                            loading = false,
                            error = error.message ?: "榜单歌曲加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadMoreRankSongs() {
        val current = _state.value.rankSongs
        val rankId = _state.value.selectedRankId
        if (rankId.isBlank() || current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        val generation = rankSongsGeneration
        _state.update { it.copy(rankSongs = current.copy(loadingMore = true, error = null)) }
        rankSongsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.exploreRankSongs(
                    device = device,
                    session = auth.sessionSnapshot(),
                    rankId = rankId,
                    page = nextPage,
                    pageSize = 100,
                )
                if (generation != rankSongsGeneration || _state.value.selectedRankId != rankId) return@launch
                _state.update { state ->
                    val old = state.rankSongs
                    val merged = old.items + page.tracks.filter { item -> old.items.none { it.id == item.id } }
                    state.copy(
                        rankSongs = old.copy(
                            items = merged,
                            page = nextPage,
                            loadingMore = false,
                            hasMore = page.hasMore && page.tracks.isNotEmpty(),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == rankSongsGeneration) {
                    _state.update {
                        it.copy(rankSongs = it.rankSongs.copy(loadingMore = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != rankSongsGeneration) return@launch
                _state.update {
                    it.copy(
                        rankSongs = it.rankSongs.copy(
                            loadingMore = false,
                            error = error.message ?: "加载更多榜单歌曲失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadAlbums(force: Boolean = false) {
        val current = _state.value.albums
        if (current.loading || (current.loaded && !force)) return
        val generation = ++albumsGeneration
        albumsJob?.cancel()
        val type = _state.value.albumType
        _state.update { it.copy(albums = current.copy(loading = true, error = null)) }
        albumsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val albums = client.exploreNewAlbums(device, auth.sessionSnapshot(), type = type, page = 1, pageSize = 30)
                if (generation != albumsGeneration) return@launch
                _state.update { it.copy(albums = ExploreListState(items = albums, loaded = true, page = 1)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == albumsGeneration) {
                    _state.update {
                        it.copy(albums = it.albums.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != albumsGeneration) return@launch
                _state.update {
                    it.copy(
                        albums = it.albums.copy(
                            loading = false,
                            error = error.message ?: "新碟上架加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun selectAlbumType(type: String) {
        if (_state.value.albumType == type) return
        _state.update {
            it.copy(albumType = type, albums = ExploreListState())
        }
        loadAlbums(force = true)
    }

    fun loadArtists(force: Boolean = false) {
        val current = _state.value.artists
        if (current.loading || (current.loaded && !force)) return
        val generation = ++artistsGeneration
        artistsJob?.cancel()
        _state.update { it.copy(artists = current.copy(loading = true, error = null)) }
        artistsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.exploreArtists(device, auth.sessionSnapshot())
                if (generation != artistsGeneration) return@launch
                _state.update {
                    it.copy(
                        artists = ExploreListState(items = page.all, loaded = true, page = 1),
                        artistGroups = page.groups,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == artistsGeneration) {
                    _state.update {
                        it.copy(artists = it.artists.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != artistsGeneration) return@launch
                _state.update {
                    it.copy(
                        artists = it.artists.copy(
                            loading = false,
                            error = error.message ?: "歌手列表加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadPlaylistTags(force: Boolean = false) {
        val current = _state.value.playlistTags
        if (current.loading || (current.loaded && !force)) return
        val generation = ++tagsGeneration
        tagsJob?.cancel()
        _state.update { it.copy(playlistTags = current.copy(loading = true, error = null)) }
        tagsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val tags = client.explorePlaylistTags(device, auth.sessionSnapshot())
                if (generation != tagsGeneration) return@launch
                _state.update {
                    it.copy(playlistTags = ExploreListState(items = tags, loaded = true, page = 1))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == tagsGeneration) {
                    _state.update {
                        it.copy(playlistTags = it.playlistTags.copy(loading = false, error = "登录状态异常，请重新登录后重试"))
                    }
                }
            } catch (error: Throwable) {
                if (generation != tagsGeneration) return@launch
                _state.update {
                    it.copy(
                        playlistTags = it.playlistTags.copy(
                            loading = false,
                            error = error.message ?: "歌单分类加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadPlaylists(force: Boolean = false) {
        val current = _state.value.playlists
        if (current.loading || (current.loaded && !force)) return
        val generation = ++playlistsGeneration
        val categoryId = _state.value.playlistCategoryId
        playlistsJob?.cancel()
        _state.update { it.copy(playlists = current.copy(loading = true, error = null)) }
        playlistsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val playlists = client.exploreCategoryPlaylists(
                    device = device,
                    session = auth.sessionSnapshot(),
                    categoryId = categoryId,
                    page = 1,
                    pageSize = 30,
                )
                if (generation != playlistsGeneration || _state.value.playlistCategoryId != categoryId) {
                    return@launch
                }
                _state.update {
                    it.copy(playlists = ExploreListState(items = playlists, loaded = true, page = 1))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                handleAuthExpired()
                if (generation == playlistsGeneration) {
                    _state.update {
                        it.copy(
                            playlists = it.playlists.copy(
                                loading = false,
                                error = "登录状态异常，请重新登录后重试",
                            ),
                        )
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

    fun selectPlaylistCategory(categoryId: String) {
        if (categoryId.isBlank() || _state.value.playlistCategoryId == categoryId) return
        _state.update {
            it.copy(
                playlistCategoryId = categoryId,
                playlists = ExploreListState(),
            )
        }
        loadPlaylists(force = true)
    }

    private fun handleAuthExpired() {
        if (auth.sessionSnapshot() != null) auth.onAuthExpired()
    }
}
