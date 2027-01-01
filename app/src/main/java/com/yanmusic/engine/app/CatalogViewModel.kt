package com.yanmusic.engine.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class ChartSpec(
    val id: String,
    val name: String,
    val subtitle: String,
)

data class BrowseUi(
    val selectedChart: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val tracks: List<Track> = emptyList(),
)

data class SearchUi(
    val query: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val results: List<Track> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = true,
)

/**
 * 首页榜单、免费可播推荐和搜索的页面状态。
 * 所有内容都来自酷狗实时接口，不保留虚构歌曲。
 */
class CatalogViewModel(private val auth: AuthManager? = null) : ViewModel() {
    private val client = KugouClient()

    val charts = listOf(
        ChartSpec("8888", "酷狗TOP500", "热歌风向标"),
        ChartSpec("31308", "内地榜", "华语内地新声"),
        ChartSpec("33160", "电音榜", "电子音乐现场"),
    )

    var browse by mutableStateOf(BrowseUi())
        private set
    var freePicks by mutableStateOf<List<Track>>(emptyList())
        private set
    var freePicksLoading by mutableStateOf(false)
        private set
    var freePicksError by mutableStateOf<String?>(null)
        private set
    var search by mutableStateOf(SearchUi())
        private set
    var playlists by mutableStateOf<List<PublicPlaylist>>(emptyList())
        private set
    var playlistsLoading by mutableStateOf(false)
        private set
    var playlistsError by mutableStateOf<String?>(null)
        private set
    var openedPlaylist by mutableStateOf<PublicPlaylist?>(null)
        private set
    var playlistTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var playlistLoading by mutableStateOf(false)
        private set
    var playlistError by mutableStateOf<String?>(null)
        private set
    var playlistPage by mutableStateOf(0)
        private set
    var playlistHasMore by mutableStateOf(false)
        private set

    private var chartJob: Job? = null
    private var freeJob: Job? = null
    private var searchJob: Job? = null
    private var playlistsJob: Job? = null
    private var playlistJob: Job? = null

    init {
        selectChart(0, force = true)
        loadFreePicks()
        loadPlaylists()
    }

    fun selectChart(index: Int, force: Boolean = false) {
        val safe = index.coerceIn(0, charts.lastIndex)
        if (!force && browse.selectedChart == safe && browse.tracks.isNotEmpty()) return
        chartJob?.cancel()
        browse = browse.copy(selectedChart = safe, loading = true, error = null, tracks = emptyList())
        chartJob = viewModelScope.launch {
            try {
                val tracks = client.chart(charts[safe].id, 1)
                browse = BrowseUi(selectedChart = safe, loading = false, tracks = tracks)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                browse = browse.copy(loading = false, error = userError(error, "榜单暂时加载失败"))
            }
        }
    }

    fun loadFreePicks() {
        freeJob?.cancel()
        freePicksLoading = true
        freePicksError = null
        freeJob = viewModelScope.launch {
            try {
                // 搜索结果的付费标记只是参考；这里实际尝试一次匿名取链，筛出此刻确实可播的曲目。
                val candidates = (
                    client.search("纯音乐", 1) +
                        client.search("轻音乐", 1) +
                        client.search("钢琴曲", 1)
                    )
                    .distinctBy { it.id }
                    .sortedByDescending { it.freeHint }
                    .take(16)
                val playable = coroutineScope {
                    candidates.map { track ->
                        async(Dispatchers.IO) {
                            try {
                                client.resolve(track, AudioQuality.STANDARD)
                                track.copy(freeHint = true)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }.take(8)
                val result = playable
                freePicks = result
                freePicksLoading = false
                freePicksError = if (result.isEmpty()) "当前没有找到免费可播曲目" else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                freePicksLoading = false
                freePicksError = userError(error, "免费推荐暂时加载失败")
            }
        }
    }

    fun search(keyword: String) {
        val query = keyword.trim()
        if (query.isBlank()) return
        searchJob?.cancel()
        search = SearchUi(query = query, loading = true)
        searchJob = viewModelScope.launch {
            try {
                val tracks = client.search(query, 1)
                search = SearchUi(
                    query = query,
                    loading = false,
                    results = tracks,
                    page = 1,
                    hasMore = tracks.size >= PAGE_SIZE,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                search = SearchUi(query = query, loading = false, error = userError(error, "搜索失败"))
            }
        }
    }

    fun loadPlaylists() {
        playlistsJob?.cancel()
        playlistsLoading = true
        playlistsError = null
        playlistsJob = viewModelScope.launch {
            try {
                playlists = client.playlists().take(12)
                playlistsLoading = false
                if (playlists.isEmpty()) playlistsError = "暂时没有加载到公开歌单"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                playlistsLoading = false
                playlistsError = userError(error, "公开歌单暂时加载失败")
            }
        }
    }

    fun openPlaylist(playlist: PublicPlaylist) {
        playlistJob?.cancel()
        openedPlaylist = playlist
        playlistTracks = emptyList()
        playlistLoading = false
        playlistError = null
        playlistPage = 0
        playlistHasMore = false
        loadPlaylistPage(playlist, 1)
    }

    fun closePlaylist() {
        playlistJob?.cancel()
        openedPlaylist = null
        playlistTracks = emptyList()
        playlistLoading = false
        playlistError = null
        playlistPage = 0
        playlistHasMore = false
    }

    fun loadMorePlaylist() {
        val playlist = openedPlaylist ?: return
        if (playlistLoading || !playlistHasMore) return
        loadPlaylistPage(playlist, playlistPage + 1)
    }

    fun retryPlaylist() {
        val playlist = openedPlaylist ?: return
        loadPlaylistPage(playlist, if (playlistPage == 0) 1 else playlistPage + 1)
    }

    /** 从歌单删除成功后本地移除该行并同步数量，避免整页重载闪动。 */
    fun removePlaylistTrack(trackId: String) {
        val before = playlistTracks.size
        playlistTracks = playlistTracks.filterNot { it.id == trackId }
        if (playlistTracks.size == before) return
        openedPlaylist = openedPlaylist?.let { playlist ->
            if (playlist.songCount > 0) playlist.copy(songCount = (playlist.songCount - 1).coerceAtLeast(0)) else playlist
        }
    }

    private fun loadPlaylistPage(playlist: PublicPlaylist, page: Int) {
        playlistJob?.cancel()
        playlistLoading = true
        playlistError = null
        playlistJob = viewModelScope.launch {
            try {
                val result = if (playlist.listId.isNotBlank()) {
                    val manager = auth
                        ?: throw KugouException(
                            "账号歌单需要登录后才能加载",
                            PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
                        )
                    val device = manager.ensureDeviceRegistered()
                    client.userPlaylistSongs(
                        device = device,
                        session = manager.sessionSnapshot(),
                        listId = playlist.listId,
                        page = page,
                    )
                } else {
                    val manager = auth
                    val device = if (manager != null) {
                        runCatching { manager.ensureDeviceRegistered() }.getOrNull()
                    } else null
                    client.publicPlaylistSongs(
                        device = device,
                        session = manager?.sessionSnapshot(),
                        collectionId = playlist.specialId,
                        page = page,
                    )
                }
                if (openedPlaylist?.specialId != playlist.specialId) return@launch
                playlistTracks = if (page == 1) {
                    result.tracks
                } else {
                    (playlistTracks + result.tracks).distinctBy { it.id }
                }
                playlistPage = page
                playlistHasMore = playlistTracks.size < result.total && result.tracks.isNotEmpty()
                playlistLoading = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                playlistLoading = false
                playlistError = userError(error, "歌单歌曲暂时加载失败")
            }
        }
    }

    fun loadMoreSearch() {
        val current = search
        if (current.loading || !current.hasMore || current.query.isBlank()) return
        search = current.copy(loading = true, error = null)
        searchJob = viewModelScope.launch {
            try {
                val nextPage = current.page + 1
                val more = client.search(current.query, nextPage)
                search = current.copy(
                    loading = false,
                    results = (current.results + more).distinctBy { it.id },
                    page = nextPage,
                    hasMore = more.size >= PAGE_SIZE,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                search = current.copy(loading = false, error = userError(error, "加载更多失败"))
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 30

        private fun userError(error: Throwable, fallback: String): String {
            val failure = PlaybackErrorPolicy.classify(error, networkAvailable = true)
            return if (failure.kind == PlaybackErrorKind.UNKNOWN && failure.userMessage == "播放遇到未知问题") {
                fallback
            } else {
                "${failure.userMessage}。${failure.actionHint}"
            }
        }
    }
}
