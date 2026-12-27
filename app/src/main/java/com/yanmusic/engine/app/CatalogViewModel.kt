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
class CatalogViewModel : ViewModel() {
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

    private var chartJob: Job? = null
    private var freeJob: Job? = null
    private var searchJob: Job? = null

    init {
        selectChart(0, force = true)
        loadFreePicks()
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
                browse = browse.copy(loading = false, error = error.message ?: "榜单暂时加载失败")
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
                freePicksError = error.message ?: "免费推荐暂时加载失败"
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
                search = SearchUi(query = query, loading = false, error = error.message ?: "搜索失败")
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
                search = current.copy(loading = false, error = error.message ?: "加载更多失败")
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 30
    }
}
