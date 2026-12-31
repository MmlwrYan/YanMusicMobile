package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * “探索发现”：对照桌面 `Explore.vue` 的五个页签（歌单 / 排行榜 / 新碟上架 / 新歌速递 / 歌手）。
 * 每个页签的加载、错误、空态与重试相互独立。歌单可打开真实歌单详情；排行榜可切换榜单并播放。
 * 新碟与歌手目前只展示真实上游数据（专辑详情/歌手详情尚未移植），因此不提供点击，避免死按钮。
 * 歌单分类暂未实现，当前显示公开推荐歌单。
 */
@Composable
fun ExploreScreen(
    explore: ExploreManager,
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
) {
    val palette = YanTheme.palette
    val ui by explore.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(0) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })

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

    LaunchedEffect(tab) {
        when (tab) {
            0 -> {
                explore.loadPlaylists()
                explore.loadPlaylistTags()
            }
            1 -> explore.loadRanks()
            2 -> explore.loadAlbums()
            3 -> explore.loadNewSongs()
            4 -> explore.loadArtists()
        }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 10.dp),
    ) {
        Text(
            text = "探索发现",
            color = palette.textPrimary,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
        )
        Text(
            text = "歌单、榜单、新碟、新歌与歌手",
            color = palette.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        ExploreTabRow(tab = tab, onSelect = { tab = it })
        Spacer(Modifier.height(2.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                0 -> ExplorePlaylistsTab(
                    state = ui.playlists,
                    tags = ui.playlistTags,
                    selectedCategory = ui.playlistCategoryId,
                    columns = columns,
                    onRetry = { explore.loadPlaylists(true) },
                    onOpen = { catalog.openPlaylist(it) },
                    onSelectCategory = { explore.selectPlaylistCategory(it) },
                    onRetryTags = { explore.loadPlaylistTags(true) },
                )
                1 -> ExploreRanksTab(
                    ui = ui,
                    explore = explore,
                    state = state,
                    manager = manager,
                    onOpenPlayer = onOpenPlayer,
                    onMore = { actionTrack = it },
                )
                2 -> ExploreAlbumsTab(
                    ui = ui,
                    explore = explore,
                    columns = columns,
                    onOpenAlbum = { album ->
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
                3 -> ExploreNewSongsTab(
                    state = ui.newSongs,
                    state2 = state,
                    manager = manager,
                    onOpenPlayer = onOpenPlayer,
                    onMore = { actionTrack = it },
                    onRetry = { explore.loadNewSongs(true) },
                )
                4 -> ExploreArtistsTab(
                    ui = ui,
                    columns = columns,
                    onRetry = { explore.loadArtists(true) },
                    onOpenArtist = onOpenArtist,
                )
            }
        }
    }
}

@Composable
private fun ExploreTabRow(tab: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("歌单", "排行榜", "新碟上架", "新歌速递", "歌手")
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { index, label ->
            YanChip(text = label, selected = tab == index, onClick = { onSelect(index) })
        }
    }
}

@Composable
private fun ExplorePlaylistsTab(
    state: ExploreListState<PublicPlaylist>,
    tags: ExploreListState<ExplorePlaylistTag>,
    selectedCategory: String,
    columns: Int,
    onRetry: () -> Unit,
    onOpen: (PublicPlaylist) -> Unit,
    onSelectCategory: (String) -> Unit,
    onRetryTags: () -> Unit,
) {
    val palette = YanTheme.palette
    val categories = (listOf("0" to "推荐") + tags.items.map { it.id to it.name })
        .distinctBy { it.first }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item(key = "playlistCategories") {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                categories.forEach { (id, label) ->
                    YanChip(
                        text = label,
                        selected = selectedCategory == id,
                        onClick = { onSelectCategory(id) },
                    )
                }
            }
        }
        tags.error?.let { error ->
            item(key = "playlistTagsError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = onRetryTags,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "playlistHeader") {
            YanSectionTitle(
                title = "推荐歌单",
                subtitle = if (state.items.isNotEmpty()) "当前分类共 ${state.items.size} 个歌单" else null,
            )
        }
        state.error?.let { error ->
            item(key = "playlistError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = onRetry)
            }
        }
        when {
            state.loading && state.items.isEmpty() -> item(key = "playlistLoading") {
                YanLoadingRows(rows = 5)
            }
            !state.loading && state.error == null && state.loaded && state.items.isEmpty() ->
                item(key = "playlistEmpty") {
                    ExploreEmptyState(
                        title = "暂时没有推荐歌单",
                        subtitle = "稍后刷新再试试。",
                        icon = Icons.Rounded.QueueMusic,
                    )
                }
        }
        val cols = columns.coerceIn(2, 4)
        val rows = state.items.chunked(cols)
        itemsIndexed(items = rows, key = { index, _ -> "playlistRow:$index" }) { _, row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { playlist ->
                    ExplorePlaylistCard(
                        playlist = playlist,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(playlist) },
                    )
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (state.loading && state.items.isNotEmpty()) {
            item(key = "playlistRefreshing") {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExplorePlaylistCard(
    playlist: PublicPlaylist,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.card.copy(alpha = 0.9f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        CoverArt(
            url = playlist.coverUrl,
            title = playlist.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(11.dp),
        )
        Text(
            text = playlist.name,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        Text(
            text = buildString {
                if (playlist.creator.isNotBlank()) append(playlist.creator)
                if (playlist.songCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("${playlist.songCount} 首")
                }
            }.ifBlank { "歌单" },
            color = palette.textSecondary,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ExploreRanksTab(
    ui: ExploreUiState,
    explore: ExploreManager,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    onOpenPlayer: () -> Unit,
    onMore: (Track) -> Unit,
) {
    val palette = YanTheme.palette
    val selectedRank = ui.ranks.items.firstOrNull { it.id == ui.selectedRankId }
    val rankSongs = ui.rankSongs
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        ui.ranks.error?.let { error ->
            item(key = "ranksError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = { explore.loadRanks(true) })
            }
        }
        if (ui.ranks.loading && ui.ranks.items.isEmpty()) {
            item(key = "ranksLoading") { YanLoadingRows(rows = 3) }
        }
        if (ui.ranks.loaded && ui.ranks.items.isEmpty() && ui.ranks.error == null) {
            item(key = "ranksEmpty") {
                ExploreEmptyState(
                    title = "暂时没有排行榜",
                    subtitle = "稍后刷新再试试。",
                    icon = Icons.Rounded.Leaderboard,
                )
            }
        }
        if (ui.ranks.items.isNotEmpty()) {
            item(key = "rankChips") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ui.ranks.items.forEach { rank ->
                        YanChip(
                            text = rank.name,
                            selected = rank.id == ui.selectedRankId,
                            onClick = { explore.selectRank(rank.id) },
                        )
                    }
                }
            }
        }
        item(key = "rankTitle") {
            YanSectionTitle(
                title = selectedRank?.name ?: "排行榜",
                subtitle = listOfNotNull(
                    selectedRank?.updateFrequency?.takeIf { it.isNotBlank() },
                    "榜单歌曲",
                ).joinToString(" · "),
                actionLabel = if (rankSongs.items.isNotEmpty()) "播放全部" else null,
                onAction = if (rankSongs.items.isNotEmpty()) {
                    {
                        manager.playQueue(rankSongs.items, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        rankSongs.error?.let { error ->
            item(key = "rankSongsError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = { explore.selectRank(ui.selectedRankId) },
                )
            }
        }
        when {
            rankSongs.loading && rankSongs.items.isEmpty() -> item(key = "rankSongsLoading") {
                YanLoadingRows(rows = 6)
            }
            !rankSongs.loading && rankSongs.error == null && rankSongs.loaded &&
                rankSongs.items.isEmpty() -> item(key = "rankSongsEmpty") {
                ExploreEmptyState(
                    title = "暂无榜单歌曲",
                    subtitle = "换个榜单试试。",
                    icon = Icons.Rounded.MusicNote,
                )
            }
        }
        itemsIndexed(
            items = rankSongs.items,
            key = { _, track -> "rankSong:${track.id}" },
        ) { index, track ->
            YanSongRow(
                track = track,
                current = state.current?.id == track.id,
                showAlbum = true,
                onMore = { onMore(track) },
                onClick = {
                    manager.playQueue(rankSongs.items, index)
                    onOpenPlayer()
                },
            )
        }
        if (rankSongs.items.isNotEmpty()) {
            item(key = "rankFooter") {
                ExploreFooter(
                    loadingMore = rankSongs.loadingMore,
                    hasMore = rankSongs.hasMore,
                    hasError = rankSongs.error != null,
                    onLoadMore = { explore.loadMoreRankSongs() },
                )
            }
        }
        if (ui.ranks.loading && ui.ranks.items.isNotEmpty()) {
            item(key = "ranksRefreshing") {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExploreAlbumsTab(
    ui: ExploreUiState,
    explore: ExploreManager,
    columns: Int,
    onOpenAlbum: (ExploreAlbum) -> Unit,
) {
    val palette = YanTheme.palette
    val state = ui.albums
    val types = listOf("all" to "全部", "chn" to "华语", "eur" to "欧美", "jpn" to "日本", "kor" to "韩国")
    val cols = columns.coerceIn(2, 4)
    val rows = remember(state.items, cols) { state.items.chunked(cols) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item(key = "albumTypeChips") {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                types.forEach { (id, label) ->
                    YanChip(
                        text = label,
                        selected = ui.albumType == id,
                        onClick = { explore.selectAlbumType(id) },
                    )
                }
            }
        }
        item(key = "albumTitle") {
            YanSectionTitle(
                title = "新碟上架",
                subtitle = if (state.items.isNotEmpty()) "共 ${state.items.size} 张专辑" else "发现新鲜声音",
            )
        }
        state.error?.let { error ->
            item(key = "albumError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = { explore.selectAlbumType(ui.albumType) })
            }
        }
        when {
            state.loading && state.items.isEmpty() -> item(key = "albumLoading") {
                YanLoadingRows(rows = 5)
            }
            !state.loading && state.error == null && state.loaded && state.items.isEmpty() ->
                item(key = "albumEmpty") {
                    ExploreEmptyState(
                        title = "暂无新碟",
                        subtitle = "换个分类试试。",
                        icon = Icons.Rounded.Album,
                    )
                }
        }
        itemsIndexed(items = rows, key = { index, _ -> "exploreAlbumRow:$index" }) { _, row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { album ->
                    ExploreAlbumCard(
                        album = album,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenAlbum(album) },
                    )
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (state.loading && state.items.isNotEmpty()) {
            item(key = "albumRefreshing") {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExploreAlbumCard(
    album: ExploreAlbum,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val palette = YanTheme.palette
    Column(modifier = modifier.clickable(onClick = onClick)) {
        CoverArt(
            url = album.coverUrl,
            title = album.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(14.dp),
        )
        Text(
            text = album.name,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        Text(
            text = album.artist,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (album.publishTime.isNotBlank()) {
            Text(
                text = album.publishTime.take(10),
                color = palette.textTertiary,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun ExploreNewSongsTab(
    state: ExploreListState<Track>,
    state2: PlayerSnapshot,
    manager: PlaybackManager,
    onOpenPlayer: () -> Unit,
    onMore: (Track) -> Unit,
    onRetry: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item(key = "newSongsTitle") {
            YanSectionTitle(
                title = "新歌速递",
                subtitle = if (state.items.isNotEmpty()) "共 ${state.items.size} 首" else "发现新鲜声音",
                actionLabel = if (state.items.isNotEmpty()) "播放全部" else null,
                onAction = if (state.items.isNotEmpty()) {
                    {
                        manager.playQueue(state.items, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        state.error?.let { error ->
            item(key = "newSongsError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = onRetry)
            }
        }
        when {
            state.loading && state.items.isEmpty() -> item(key = "newSongsLoading") {
                YanLoadingRows(rows = 6)
            }
            !state.loading && state.error == null && state.loaded && state.items.isEmpty() ->
                item(key = "newSongsEmpty") {
                    ExploreEmptyState(
                        title = "暂无新歌",
                        subtitle = "稍后刷新再试试。",
                        icon = Icons.Rounded.NewReleases,
                    )
                }
        }
        itemsIndexed(
            items = state.items,
            key = { _, track -> "newSong:${track.id}" },
        ) { index, track ->
            YanSongRow(
                track = track,
                current = state2.current?.id == track.id,
                showAlbum = true,
                onMore = { onMore(track) },
                onClick = {
                    manager.playQueue(state.items, index)
                    onOpenPlayer()
                },
            )
        }
    }
}

@Composable
private fun ExploreArtistsTab(
    ui: ExploreUiState,
    columns: Int,
    onRetry: () -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val palette = YanTheme.palette
    val state = ui.artists
    val cols = columns.coerceIn(2, 4)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item(key = "artistsTitle") {
            YanSectionTitle(
                title = "歌手",
                subtitle = if (state.items.isNotEmpty()) "共 ${state.items.size} 位歌手" else "按热门与字母分组",
            )
        }
        state.error?.let { error ->
            item(key = "artistsError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = onRetry)
            }
        }
        when {
            state.loading && state.items.isEmpty() -> item(key = "artistsLoading") {
                YanLoadingRows(rows = 6)
            }
            !state.loading && state.error == null && state.loaded && state.items.isEmpty() ->
                item(key = "artistsEmpty") {
                    ExploreEmptyState(
                        title = "暂无歌手",
                        subtitle = "稍后刷新再试试。",
                        icon = Icons.Rounded.Mic,
                    )
                }
        }
        ui.artistGroups.forEach { group ->
            item(key = "artistGroup:${group.title}") {
                Text(
                    text = group.title,
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp),
                )
            }
            val rows = group.artists.chunked(cols)
            itemsIndexed(
                items = rows,
                key = { index, _ -> "artistRow:${group.title}:$index" },
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { artist ->
                        ExploreArtistCard(
                            artist = artist,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenArtist(artist.id) },
                        )
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ExploreArtistCard(
    artist: ExploreArtist,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val palette = YanTheme.palette
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CoverArt(
            url = artist.coverUrl,
            title = artist.name,
            modifier = Modifier.size(78.dp),
            shape = CircleShape,
        )
        Text(
            text = artist.name,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (artist.songCount > 0) {
            Text(
                text = "${artist.songCount} 首歌曲",
                color = palette.textTertiary,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun ExploreFooter(
    loadingMore: Boolean,
    hasMore: Boolean,
    hasError: Boolean,
    onLoadMore: () -> Unit,
) {
    val palette = YanTheme.palette
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        when {
            loadingMore -> CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
            hasMore && !hasError -> YanPillButton(text = "加载更多", filled = false, onClick = onLoadMore)
            hasMore && hasError -> YanPillButton(text = "重新加载更多", filled = false, onClick = onLoadMore)
            else -> Text(text = "没有更多了", color = palette.textTertiary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ExploreEmptyState(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(34.dp),
        )
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
