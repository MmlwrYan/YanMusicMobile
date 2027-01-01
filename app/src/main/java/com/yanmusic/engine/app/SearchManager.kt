package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 搜索页六个分类，顺序与桌面 `Search.vue` 的 Tab 一致。 */
enum class SearchCategory(val label: String) {
    Song("单曲"),
    Playlist("歌单"),
    Album("专辑"),
    Artist("歌手"),
    Lyric("歌词"),
    Mv("MV"),
}

/** 单个分类的搜索结果状态；各分类独立分页、独立失败与重试。 */
data class SearchTabState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val loaded: Boolean = false,
    val page: Int = 0,
    val hasMore: Boolean = true,
    val total: Int = 0,
)

/** 空查询页的热搜状态：分类来自 `/api/v3/search/hot_tab`，失败时由界面回退本地词条。 */
data class HotSearchState(
    val categories: List<HotSearchCategory> = emptyList(),
    val selectedIndex: Int = 0,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
) {
    val currentKeywords: List<HotSearchKeyword>
        get() = categories.getOrNull(selectedIndex)?.keywords.orEmpty()
}

/** 输入联想状态：`query` 为发起请求时的输入词，用于丢弃过期响应。 */
data class SuggestState(
    val query: String = "",
    val categories: List<SuggestCategory> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
)

data class SearchState(
    val query: String = "",
    val category: SearchCategory = SearchCategory.Song,
    val songs: SearchTabState<Track> = SearchTabState(),
    val playlists: SearchTabState<PublicPlaylist> = SearchTabState(),
    val albums: SearchTabState<SearchAlbum> = SearchTabState(),
    val artists: SearchTabState<SearchArtist> = SearchTabState(),
    val lyrics: SearchTabState<LyricSearchItem> = SearchTabState(),
    val mvs: SearchTabState<SearchMv> = SearchTabState(),
    val history: List<String> = emptyList(),
    val hot: HotSearchState = HotSearchState(),
    val suggestions: SuggestState = SuggestState(),
)

/**
 * 搜索六页签的数据加载器：单曲走原有 `/api/v3/search/song`，其余分类走
 * `complexsearch.kugou.com`（与桌面 `server/module/search.js` 相同接口）。
 * 切换分类时懒加载；同一关键词下各分类结果缓存，重新搜索会取消旧请求并清空缓存。
 *
 * 同时负责空查询页的搜索历史（DataStore 持久化，语义对齐桌面 `settingStore`）、
 * 热搜分类（`hot_tab`）与 300ms 防抖的输入联想（`getSearchTip`）。
 */
class SearchManager(
    private val auth: AuthManager,
    private val settingsStore: SettingsStore? = null,
) {
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private val jobs = mutableMapOf<SearchCategory, Job>()
    private val generations = mutableMapOf<SearchCategory, Long>()
    private var hotJob: Job? = null
    private var suggestJob: Job? = null
    private var historyJob: Job? = null

    init {
        scope.launch {
            val stored = runCatching { settingsStore?.loadSearchHistory() }.getOrNull().orEmpty()
            if (stored.isEmpty()) return@launch
            _state.update { if (it.history.isEmpty()) it.copy(history = stored) else it }
        }
    }

    fun submit(keyword: String) {
        val query = keyword.trim()
        if (query.isBlank()) return
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        SearchCategory.entries.forEach { generations[it] = (generations[it] ?: 0L) + 1 }
        suggestJob?.cancel()
        val prev = _state.value
        _state.value = SearchState(
            query = query,
            category = prev.category,
            history = prev.history,
            hot = prev.hot,
            suggestions = SuggestState(),
        )
        recordHistory(query)
        load(category = prev.category, page = 1, append = false)
    }

    /** 记录搜索历史：去重前置、最多 20 条，并异步写入 DataStore。 */
    fun recordHistory(keyword: String) {
        val normalized = SearchHistory.normalize(keyword)
        if (normalized.isBlank()) return
        val updated = SearchHistory.add(_state.value.history, normalized)
        _state.update { it.copy(history = updated) }
        persistHistory(updated)
    }

    fun removeHistory(keyword: String) {
        val updated = SearchHistory.remove(_state.value.history, keyword)
        if (updated == _state.value.history) return
        _state.update { it.copy(history = updated) }
        persistHistory(updated)
    }

    fun clearHistory() {
        if (_state.value.history.isEmpty()) return
        _state.update { it.copy(history = emptyList()) }
        persistHistory(emptyList())
    }

    private fun persistHistory(history: List<String>) {
        val store = settingsStore ?: return
        historyJob?.cancel()
        historyJob = scope.launch {
            runCatching { store.saveSearchHistory(history) }
        }
    }

    /** 加载热搜分类；`force` 为 true 时忽略已加载缓存重新请求。 */
    fun loadHot(force: Boolean = false) {
        val hot = _state.value.hot
        if (hot.loading || (hot.loaded && !force)) return
        hotJob?.cancel()
        _state.update { it.copy(hot = it.hot.copy(loading = true, error = null)) }
        hotJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val categories = client.searchHot(device, auth.sessionSnapshot())
                _state.update { state ->
                    val selected = if (categories.isEmpty()) {
                        0
                    } else {
                        state.hot.selectedIndex.coerceIn(0, categories.lastIndex)
                    }
                    state.copy(
                        hot = state.hot.copy(
                            categories = categories,
                            selectedIndex = selected,
                            loading = false,
                            loaded = true,
                            error = null,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (auth.sessionSnapshot() != null) auth.onAuthExpired()
                _state.update {
                    it.copy(hot = it.hot.copy(loading = false, loaded = true, error = null))
                }
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        hot = it.hot.copy(
                            loading = false,
                            loaded = true,
                            error = error.message ?: "热门搜索暂时不可用",
                        ),
                    )
                }
            }
        }
    }

    fun selectHotCategory(index: Int) {
        val hot = _state.value.hot
        if (hot.categories.isEmpty()) return
        val safe = index.coerceIn(0, hot.categories.lastIndex)
        if (safe == hot.selectedIndex) return
        _state.update { it.copy(hot = it.hot.copy(selectedIndex = safe)) }
    }

    /** 输入联想：300ms 防抖，过期响应按 `suggestions.query` 丢弃。 */
    fun suggest(keyword: String) {
        val trimmed = keyword.trim()
        suggestJob?.cancel()
        if (trimmed.isBlank()) {
            _state.update { it.copy(suggestions = SuggestState()) }
            return
        }
        val current = _state.value.suggestions
        if (current.query == trimmed && current.loaded) return
        _state.update { it.copy(suggestions = SuggestState(query = trimmed, loading = true)) }
        suggestJob = scope.launch {
            delay(SUGGEST_DEBOUNCE_MS)
            val categories = try {
                val device = auth.ensureDeviceRegistered()
                client.searchSuggest(device, auth.sessionSnapshot(), trimmed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (auth.sessionSnapshot() != null) auth.onAuthExpired()
                emptyList()
            } catch (error: Throwable) {
                emptyList()
            }
            _state.update { state ->
                if (state.suggestions.query != trimmed) {
                    state
                } else {
                    state.copy(
                        suggestions = SuggestState(
                            query = trimmed,
                            categories = categories,
                            loading = false,
                            loaded = true,
                        ),
                    )
                }
            }
        }
    }

    fun clearSuggestions() {
        suggestJob?.cancel()
        if (_state.value.suggestions != SuggestState()) {
            _state.update { it.copy(suggestions = SuggestState()) }
        }
    }

    fun selectCategory(category: SearchCategory) {
        val current = _state.value
        if (current.category == category) return
        _state.update { it.copy(category = category) }
        if (current.query.isBlank()) return
        val tab: SearchTabState<Any> = read(category, _state.value)
        if (!tab.loaded && !tab.loading) load(category, page = 1, append = false)
    }

    fun loadMore() {
        val current = _state.value
        if (current.query.isBlank()) return
        val category = current.category
        val tab: SearchTabState<Any> = read(category, current)
        if (tab.loading || tab.loadingMore || !tab.hasMore) return
        load(category, page = tab.page + 1, append = true)
    }

    fun retry() {
        val current = _state.value
        if (current.query.isBlank()) return
        val category = current.category
        val tab: SearchTabState<Any> = read(category, current)
        val nextPage = if (tab.items.isEmpty()) 1 else tab.page + 1
        load(category, page = nextPage, append = tab.items.isNotEmpty())
    }

    private fun load(category: SearchCategory, page: Int, append: Boolean) {
        val query = _state.value.query
        if (query.isBlank()) return
        val generation = (generations[category] ?: 0L) + 1
        generations[category] = generation
        jobs[category]?.cancel()
        update(category) { tab ->
            if (append) tab.copy(loadingMore = true, error = null) else tab.copy(loading = true, error = null)
        }
        jobs[category] = scope.launch {
            try {
                val device = if (category == SearchCategory.Song) null else auth.ensureDeviceRegistered()
                val session = auth.sessionSnapshot()
                val result: SearchPage<Any> = when (category) {
                    SearchCategory.Song -> {
                        val tracks = client.search(query, page)
                        SearchPage(items = tracks, total = 0)
                    }
                    SearchCategory.Playlist -> client.searchPlaylists(
                        device = device!!,
                        session = session,
                        keyword = query,
                        page = page,
                        pageSize = PAGE_SIZE,
                    )
                    SearchCategory.Album -> client.searchAlbums(
                        device = device!!,
                        session = session,
                        keyword = query,
                        page = page,
                        pageSize = PAGE_SIZE,
                    )
                    SearchCategory.Artist -> client.searchArtists(
                        device = device!!,
                        session = session,
                        keyword = query,
                        page = page,
                        pageSize = PAGE_SIZE,
                    )
                    SearchCategory.Lyric -> client.searchLyrics(
                        device = device!!,
                        session = session,
                        keyword = query,
                        page = page,
                        pageSize = PAGE_SIZE,
                    )
                    SearchCategory.Mv -> client.searchMvs(
                        device = device!!,
                        session = session,
                        keyword = query,
                        page = page,
                        pageSize = PAGE_SIZE,
                    )
                }
                if (generation != generations[category] || _state.value.query != query) return@launch
                val incoming = result.items
                update(category) { old ->
                    val merged = if (append) {
                        (old.items + incoming).distinctBy { itemKey(it) }
                    } else {
                        incoming.distinctBy { itemKey(it) }
                    }
                    val hasMore = when {
                        incoming.isEmpty() -> false
                        result.total > 0 -> page * PAGE_SIZE < result.total
                        else -> incoming.size >= PAGE_SIZE
                    }
                    old.copy(
                        items = merged,
                        loading = false,
                        loadingMore = false,
                        error = null,
                        loaded = true,
                        page = page,
                        hasMore = hasMore,
                        total = result.total,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (auth.sessionSnapshot() != null) auth.onAuthExpired()
                if (generation != generations[category]) return@launch
                update(category) {
                    it.copy(
                        loading = false,
                        loadingMore = false,
                        error = "登录状态异常，请重新登录后重试",
                    )
                }
            } catch (error: Throwable) {
                if (generation != generations[category]) return@launch
                update(category) {
                    it.copy(
                        loading = false,
                        loadingMore = false,
                        error = error.message ?: fallbackError(category),
                    )
                }
            }
        }
    }

    private fun itemKey(item: Any): String = when (item) {
        is Track -> item.id
        is PublicPlaylist -> item.specialId
        is SearchAlbum -> item.id
        is SearchArtist -> item.id
        is LyricSearchItem -> item.track.id
        is SearchMv -> item.hash
        else -> item.hashCode().toString()
    }

    private fun fallbackError(category: SearchCategory): String = when (category) {
        SearchCategory.Song -> "搜索失败，请稍后重试"
        SearchCategory.Playlist -> "歌单搜索暂时不可用，请稍后再试"
        SearchCategory.Album -> "专辑搜索暂时不可用，请稍后再试"
        SearchCategory.Artist -> "歌手搜索暂时不可用，请稍后再试"
        SearchCategory.Lyric -> "歌词搜索暂时不可用，请稍后再试"
        SearchCategory.Mv -> "MV 搜索暂时不可用，请稍后再试"
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> read(category: SearchCategory, state: SearchState): SearchTabState<T> =
        when (category) {
            SearchCategory.Song -> state.songs
            SearchCategory.Playlist -> state.playlists
            SearchCategory.Album -> state.albums
            SearchCategory.Artist -> state.artists
            SearchCategory.Lyric -> state.lyrics
            SearchCategory.Mv -> state.mvs
        } as SearchTabState<T>

    private fun updateTab(category: SearchCategory, state: SearchState, tab: SearchTabState<*>): SearchState =
        when (category) {
            SearchCategory.Song -> state.copy(songs = tab as SearchTabState<Track>)
            SearchCategory.Playlist -> state.copy(playlists = tab as SearchTabState<PublicPlaylist>)
            SearchCategory.Album -> state.copy(albums = tab as SearchTabState<SearchAlbum>)
            SearchCategory.Artist -> state.copy(artists = tab as SearchTabState<SearchArtist>)
            SearchCategory.Lyric -> state.copy(lyrics = tab as SearchTabState<LyricSearchItem>)
            SearchCategory.Mv -> state.copy(mvs = tab as SearchTabState<SearchMv>)
        }

    private fun update(category: SearchCategory, transform: (SearchTabState<Any>) -> SearchTabState<Any>) {
        _state.update { state ->
            val old = read<Any>(category, state)
            updateTab(category, state, transform(old))
        }
    }

    companion object {
        const val PAGE_SIZE = 30
        const val SUGGEST_DEBOUNCE_MS = 300L
    }
}
