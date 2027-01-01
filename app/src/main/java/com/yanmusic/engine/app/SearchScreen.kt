package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 搜索页：对照桌面 `Search.vue` 的六个分类页签（单曲 / 歌单 / 专辑 / 歌手 / 歌词 / MV）。
 * 每个分类独立分页、独立错误与重试；歌单打开真实歌单详情，专辑/歌手/MV 分别进入对应详情与播放页。
 */
@Composable
fun SearchScreen(
    search: SearchManager,
    catalog: CatalogViewModel,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    columns: Int,
    onOpenPlayer: () -> Unit,
    authState: AuthUiState,
    onOpenAlbum: (PurchasedAlbum) -> Unit,
    onCloseAlbum: () -> Unit,
    onLoadMoreAlbumSongs: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenMv: (SearchMv) -> Unit,
) {
    val palette = YanTheme.palette
    val focusManager = LocalFocusManager.current
    val ui by search.state.collectAsState()
    var query by rememberSaveable { mutableStateOf(ui.query) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    val trimmedQuery = query.trim()
    val typing = query.isNotBlank() && trimmedQuery != ui.query
    val runSearch: () -> Unit = {
        focusManager.clearFocus()
        val keyword = query.trim()
        query = keyword
        search.submit(keyword)
    }
    val pickKeyword: (String) -> Unit = { keyword ->
        query = keyword
        focusManager.clearFocus()
        search.submit(keyword)
    }

    val openedAlbum = authState.albumDetail.album
    if (openedAlbum != null) {
        PurchasedAlbumDetail(
            album = openedAlbum,
            detail = authState.albumDetail,
            state = state,
            manager = manager,
            horizontalPadding = horizontalPadding,
            onBack = onCloseAlbum,
            onOpenPlayer = onOpenPlayer,
            onRetryAlbum = onOpenAlbum,
            onLoadMore = onLoadMoreAlbumSongs,
            onMore = { actionTrack = it },
        )
        return
    }

    catalog.openedPlaylist?.let { playlist ->
        PlaylistDetailScreen(
            playlist = playlist,
            catalog = catalog,
            state = state,
            manager = manager,
            horizontalPadding = horizontalPadding,
            onOpenPlayer = onOpenPlayer,
        )
        return
    }

    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 10.dp),
    ) {
        Text(
            text = "搜索",
            color = palette.textPrimary,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
        )
        Text(
            text = "搜索酷狗真实曲库，点击结果即可播放",
            color = palette.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
        )
        SearchBar(
            query = query,
            onQueryChange = { value ->
                query = value
                search.suggest(value)
            },
            onSearch = runSearch,
            onClear = {
                query = ""
                search.clearSuggestions()
            },
        )
        when {
            typing -> {
                Spacer(Modifier.height(12.dp))
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    SearchSuggestionsPanel(
                        suggestions = ui.suggestions,
                        query = trimmedQuery,
                        onPick = pickKeyword,
                    )
                }
            }
            // 输入框被清空时回到发现页（历史搜索 / 热门搜索），而不是继续展示上一次的搜索结果
            query.isBlank() -> {
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    SearchDiscovery(search = search, ui = ui, onPick = pickKeyword)
                }
            }
            else -> {
                Spacer(Modifier.height(12.dp))
                YanSegmentedTabs(
                    labels = SearchCategory.entries.map { it.label },
                    selectedIndex = ui.category.ordinal,
                    onSelect = { search.selectCategory(SearchCategory.entries[it]) },
                )
                Spacer(Modifier.height(12.dp))
                SearchResultsHeader(
                    ui = ui,
                    state = state,
                    manager = manager,
                    onOpenPlayer = onOpenPlayer,
                    onRetry = { search.retry() },
                )
                Spacer(Modifier.height(6.dp))
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    SearchResults(
                        ui = ui,
                        state = state,
                        manager = manager,
                        columns = columns,
                        search = search,
                        onOpenPlayer = onOpenPlayer,
                        onMore = { actionTrack = it },
                        onOpenPlaylist = { catalog.openPlaylist(it) },
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onOpenMv = onOpenMv,
                    )
                }
            }
        }
    }
}

private val DefaultHotKeywords = listOf(
    HotSearchKeyword("纯音乐"),
    HotSearchKeyword("周杰伦"),
    HotSearchKeyword("轻音乐"),
    HotSearchKeyword("电音"),
    HotSearchKeyword("经典老歌"),
)

/**
 * 空查询页：对照桌面 `SearchDiscovery.vue` 的“历史搜索”与“热门搜索”。
 * 历史来自本地 DataStore；热门搜索来自 `/api/v3/search/hot_tab` 的分类与关键词，
 * 上游不可用时回退到默认词条。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchDiscovery(
    search: SearchManager,
    ui: SearchState,
    onPick: (String) -> Unit,
) {
    val palette = YanTheme.palette
    LaunchedEffect(Unit) { search.loadHot() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        if (ui.history.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "历史搜索",
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { search.clearHistory() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TablerIcons.Trash,
                        contentDescription = "清除搜索历史",
                        tint = palette.textTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ui.history.forEach { keyword ->
                    HistoryChip(
                        keyword = keyword,
                        onClick = { onPick(keyword) },
                        onRemove = { search.removeHistory(keyword) },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.LocalFireDepartment,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = "热门搜索",
                color = palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 7.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        val hot = ui.hot
        if (hot.loading && hot.categories.isEmpty()) {
            Text(
                text = "加载中…",
                color = palette.textSecondary,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        } else {
            if (hot.categories.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    hot.categories.forEachIndexed { index, category ->
                        val active = index == hot.selectedIndex
                        Text(
                            text = category.name,
                            color = if (active) palette.accent else palette.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) palette.accentSoft else Color.Transparent)
                                .clickable { search.selectHotCategory(index) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            val keywords = if (hot.categories.isNotEmpty()) hot.currentKeywords else DefaultHotKeywords
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                keywords.forEach { item ->
                    val label = if (item.reason.isNotBlank() && item.reason != item.keyword) {
                        "${item.keyword} • ${item.reason}"
                    } else {
                        item.keyword
                    }
                    YanChip(
                        text = label,
                        selected = false,
                        onClick = { onPick(item.keyword) },
                    )
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        SearchHintCard()
    }
}

@Composable
private fun HistoryChip(
    keyword: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(palette.card.copy(alpha = 0.76f))
            .border(1.dp, palette.border.copy(alpha = 0.9f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_BUTTON, onClick = onClick)
            .padding(start = 11.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.History,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = keyword,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "删除历史记录 $keyword",
                tint = palette.textTertiary,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/** 输入联想下拉：分组展示 `getSearchTip` 的建议，点击即搜索；过期响应按 query 丢弃。 */
@Composable
private fun SearchSuggestionsPanel(
    suggestions: SuggestState,
    query: String,
    onPick: (String) -> Unit,
) {
    val palette = YanTheme.palette
    val stale = suggestions.query != query
    val loading = stale || suggestions.loading
    val categories = if (stale) emptyList() else suggestions.categories
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (loading && categories.isEmpty()) {
            item(key = "suggestLoading") {
                Text(
                    text = "正在获取建议…",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                )
            }
        } else if (categories.isEmpty()) {
            item(key = "suggestEmpty") {
                Text(
                    text = "暂无建议",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                )
            }
        } else {
            categories.forEach { category ->
                item(key = "suggestGroup:${category.label}") {
                    Text(
                        text = category.label,
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
                items(
                    count = category.suggestions.size,
                    key = { index -> "suggest:${category.label}:${category.suggestions[index]}" },
                ) { index ->
                    val text = category.suggestions[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(text) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = palette.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = text,
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsHeader(
    ui: SearchState,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    onOpenPlayer: () -> Unit,
    onRetry: () -> Unit,
) {
    val palette = YanTheme.palette
    val tab = ui.tabFor(ui.category)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(palette.accent, palette.secondary))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.StarBorder,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                text = "“${ui.query}”的${ui.category.label}结果",
                color = palette.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    tab.loading && tab.items.isEmpty() -> "正在搜索…"
                    tab.error != null && tab.items.isEmpty() -> "加载失败"
                    tab.items.isEmpty() -> "没有找到结果"
                    tab.total > 0 -> "共 ${tab.total} 条 · 已加载 ${tab.items.size} 条"
                    else -> "已加载 ${tab.items.size} 条"
                },
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        val playable = when (ui.category) {
            SearchCategory.Song -> (tab as SearchTabState<Track>).items
            SearchCategory.Lyric -> (tab as SearchTabState<LyricSearchItem>).items.map { it.track }
            else -> emptyList()
        }
        if (playable.isNotEmpty()) {
            YanPillButton(
                text = "播放全部",
                icon = Icons.Rounded.PlayArrow,
                onClick = {
                    manager.playQueue(playable, 0)
                    onOpenPlayer()
                },
            )
        }
        if (tab.error != null && tab.items.isEmpty()) {
            YanPillButton(text = "重试", filled = false, onClick = onRetry)
        }
    }
}

@Composable
private fun SearchResults(
    ui: SearchState,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    columns: Int,
    search: SearchManager,
    onOpenPlayer: () -> Unit,
    onMore: (Track) -> Unit,
    onOpenPlaylist: (PublicPlaylist) -> Unit,
    onOpenAlbum: (PurchasedAlbum) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenMv: (SearchMv) -> Unit,
) {
    val palette = YanTheme.palette
    val category = ui.category
    val tab: SearchTabState<*> = ui.tabFor(category)
    val loading = tab.loading
    val loadingMore = tab.loadingMore
    val error = tab.error
    val loaded = tab.loaded
    val hasMore = tab.hasMore
    val items = tab.items

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (loading && items.isEmpty()) {
            item(key = "searchLoading") { YanLoadingRows(rows = 5) }
        }
        error?.let { message ->
            item(key = "searchError") {
                YanInlineMessage(
                    text = message,
                    actionLabel = "重试",
                    onAction = { search.retry() },
                )
            }
        }
        if (!loading && error == null && loaded && items.isEmpty()) {
            item(key = "searchEmpty") {
                YanInlineMessage("没有找到“${ui.query}”相关的${category.label}，换个关键词或分类试试。")
            }
        }
        when (category) {
            SearchCategory.Song -> {
                val tracks = (tab as SearchTabState<Track>).items
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> "searchSong:${track.id}" },
                ) { index, track ->
                    YanSongRow(
                        track = track,
                        current = state.current?.id == track.id,
                        showAlbum = true,
                        onMore = { onMore(track) },
                        onClick = {
                            manager.playQueue(tracks, index)
                            onOpenPlayer()
                        },
                    )
                }
            }
            SearchCategory.Lyric -> {
                val lyrics = (tab as SearchTabState<LyricSearchItem>).items
                val queue = lyrics.map { it.track }
                itemsIndexed(
                    items = lyrics,
                    key = { _, item -> "searchLyric:${item.track.id}" },
                ) { index, item ->
                    LyricSearchRow(
                        item = item,
                        current = state.current?.id == item.track.id,
                        onClick = {
                            manager.playQueue(queue, index)
                            onOpenPlayer()
                        },
                        onMore = { onMore(item.track) },
                    )
                }
            }
            SearchCategory.Playlist -> {
                val playlists = (tab as SearchTabState<PublicPlaylist>).items
                searchGrid(
                    items = playlists,
                    columns = columns,
                    key = { "searchPlaylist:${it.specialId}" },
                ) { playlist ->
                    SearchCoverCard(
                        coverUrl = playlist.coverUrl,
                        title = playlist.name,
                        subtitle = playlist.creator,
                        badge = playlist.songCount.takeIf { it > 0 }?.let { "$it 首" },
                        onClick = { onOpenPlaylist(playlist) },
                    )
                }
            }
            SearchCategory.Album -> {
                val albums = (tab as SearchTabState<SearchAlbum>).items
                searchGrid(
                    items = albums,
                    columns = columns,
                    key = { "searchAlbum:${it.id}" },
                ) { album ->
                    SearchCoverCard(
                        coverUrl = album.coverUrl,
                        title = album.name,
                        subtitle = buildString {
                            append(album.artist)
                            if (album.songCount > 0) append(" · ${album.songCount} 首")
                            if (album.publishDate.isNotBlank()) append(" · ${album.publishDate}")
                        },
                        onClick = {
                            onOpenAlbum(
                                PurchasedAlbum(
                                    id = album.id,
                                    name = album.name,
                                    artist = album.artist,
                                    coverUrl = album.coverUrl,
                                ),
                            )
                        },
                    )
                }
            }
            SearchCategory.Artist -> {
                val artists = (tab as SearchTabState<SearchArtist>).items
                searchGrid(
                    items = artists,
                    columns = columns,
                    key = { "searchArtist:${it.id}" },
                ) { artist ->
                    SearchCoverCard(
                        coverUrl = artist.coverUrl,
                        title = artist.name,
                        subtitle = buildString {
                            if (artist.songCount > 0) append("${artist.songCount} 首歌曲")
                            if (artist.albumCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${artist.albumCount} 张专辑")
                            }
                        }.ifBlank { "歌手" },
                        circular = true,
                        onClick = { onOpenArtist(artist.id) },
                    )
                }
            }
            SearchCategory.Mv -> {
                val mvs = (tab as SearchTabState<SearchMv>).items
                searchGrid(
                    items = mvs,
                    columns = columns,
                    key = { "searchMv:${it.hash}" },
                ) { mv ->
                    SearchCoverCard(
                        coverUrl = mv.coverUrl,
                        title = mv.name,
                        subtitle = buildString {
                            append(mv.artist)
                            if (mv.publishDate.isNotBlank()) append(" · ${mv.publishDate}")
                        },
                        badge = mv.durationMs.takeIf { it > 0 }?.let { formatDuration(it) },
                        aspect = 16f / 9f,
                        onClick = { onOpenMv(mv) },
                    )
                }
            }
        }
        if (items.isNotEmpty() && error == null) {
            item(key = "searchFooter") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        loadingMore -> CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        hasMore -> YanPillButton(
                            text = "加载更多",
                            filled = false,
                            onClick = { search.loadMore() },
                        )
                        else -> Text(
                            text = "没有更多了",
                            color = palette.textTertiary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

private fun <T> LazyListScope.searchGrid(
    items: List<T>,
    columns: Int,
    key: (T) -> String,
    content: @Composable (T) -> Unit,
) {
    val cols = columns.coerceIn(2, 4)
    val rows = items.chunked(cols)
    itemsIndexed(
        items = rows,
        key = { index, row -> "gridRow:$index:${key(row.first())}" },
    ) { _, row ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            row.forEach { item ->
                Box(modifier = Modifier.weight(1f)) {
                    content(item)
                }
            }
            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SearchCoverCard(
    coverUrl: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    circular: Boolean = false,
    aspect: Float = 1f,
    badge: String? = null,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.card.copy(alpha = 0.9f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_CARD, onClick = onClick)
            .padding(8.dp),
    ) {
        Box {
            if (circular) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CoverArt(
                        url = coverUrl,
                        title = title,
                        modifier = Modifier.fillMaxWidth(0.78f).aspectRatio(1f),
                        shape = CircleShape,
                    )
                }
            } else {
                CoverArt(
                    url = coverUrl,
                    title = title,
                    modifier = Modifier.fillMaxWidth().aspectRatio(aspect),
                    shape = RoundedCornerShape(11.dp),
                )
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun LyricSearchRow(
    item: LyricSearchItem,
    current: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val palette = YanTheme.palette
    val track = item.track
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (current) palette.accentSoft else Color.Transparent)
            .yanClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = track.coverUrl,
            title = track.title,
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(11.dp),
        )
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (current) palette.accent else palette.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                color = palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (item.snippet.isNotBlank()) {
                Text(
                    text = item.snippet,
                    color = palette.accent,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatDuration(track.durationMs),
                color = palette.textTertiary,
                fontSize = 11.5.sp,
            )
            IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "《${track.title}》的更多操作",
                    tint = palette.textTertiary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (palette.isDark) 8.dp else 4.dp, shape, clip = false)
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.85f), shape)
            .padding(start = 13.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(9.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isBlank()) {
                Text(
                    text = "搜索歌曲、歌手、歌单、专辑、歌词、MV",
                    color = palette.textTertiary,
                    fontSize = 15.sp,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotBlank()) {
            IconButton(onClick = onClear, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清空搜索内容",
                    tint = palette.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        YanPillButton(text = "搜索", onClick = onSearch)
    }
}

@Composable
private fun SearchHintCard() {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.70f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(palette.accent, palette.secondary))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.TravelExplore,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(
                text = "在线内容只来自酷狗",
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "支持单曲、歌单、专辑、歌手、歌词与 MV 六类搜索；匿名不可播或需要会员的歌曲会如实提示原因。",
                color = palette.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** 当前分类对应的结果状态（供标题区与列表区共享）。 */
private fun SearchState.tabFor(category: SearchCategory): SearchTabState<*> = when (category) {
    SearchCategory.Song -> songs
    SearchCategory.Playlist -> playlists
    SearchCategory.Album -> albums
    SearchCategory.Artist -> artists
    SearchCategory.Lyric -> lyrics
    SearchCategory.Mv -> mvs
}
