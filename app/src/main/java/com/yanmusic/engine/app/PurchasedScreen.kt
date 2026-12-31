package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 已购音乐：对照桌面 `Purchased.vue` 的结构（返回、标题计数、单曲/专辑页签、本地搜索、
 * 列表/封面网格、加载更多）。只展示真实上游返回的数据；专辑详情尚未移植，因此专辑卡
 * 不提供点击跳转，避免死按钮。未登录时显示桌面同义提示与登录入口。
 */
@Composable
fun PurchasedScreen(
    authState: AuthUiState,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    columns: Int,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onLogin: () -> Unit,
    onRefreshProfile: () -> Unit,
    onLoadSongs: (Boolean) -> Unit,
    onLoadMoreSongs: () -> Unit,
    onLoadAlbums: (Boolean) -> Unit,
    onLoadMoreAlbums: () -> Unit,
    onOpenAlbum: (PurchasedAlbum) -> Unit,
    onCloseAlbum: () -> Unit,
    onLoadMoreAlbumSongs: () -> Unit,
) {
    val palette = YanTheme.palette
    val session = authState.session
    var tab by rememberSaveable { mutableStateOf(0) }
    var songQuery by rememberSaveable { mutableStateOf("") }
    var albumQuery by rememberSaveable { mutableStateOf("") }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })

    LaunchedEffect(session?.userId) {
        if (session != null) onLoadSongs(false)
    }
    LaunchedEffect(tab, session?.userId) {
        if (session != null && tab == 1) onLoadAlbums(false)
    }

    val albumDetail = authState.albumDetail
    val openedAlbum = albumDetail.album
    if (openedAlbum != null) {
        PurchasedAlbumDetail(
            album = openedAlbum,
            detail = albumDetail,
            state = state,
            manager = manager,
            horizontalPadding = horizontalPadding,
            onBack = onCloseAlbum,
            onOpenPlayer = onOpenPlayer,
            onRetryAlbum = { onOpenAlbum(it) },
            onLoadMore = onLoadMoreAlbumSongs,
            onMore = { actionTrack = it },
        )
        return
    }

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
        ) {
            PurchasedHeader(onBack = onBack, subtitle = "登录后同步你的已购内容")
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.ShoppingBag,
                        contentDescription = null,
                        tint = palette.textTertiary,
                        modifier = Modifier.size(46.dp),
                    )
                    Text(
                        text = "登录后查看已购音乐",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        text = "已购单曲和专辑来自你的酷狗账号，登录后才能读取。",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
                    )
                    YanPillButton(text = "去登录", onClick = onLogin)
                }
            }
        }
        return
    }

    val songsState = authState.purchased.songs
    val albumsState = authState.purchased.albums
    val filteredSongs = remember(songsState.items, songQuery) {
        val q = songQuery.trim()
        if (q.isBlank()) songsState.items
        else songsState.items.filter { track ->
            track.title.contains(q, ignoreCase = true) ||
                track.artist.contains(q, ignoreCase = true) ||
                track.album.contains(q, ignoreCase = true)
        }
    }
    val filteredAlbums = remember(albumsState.items, albumQuery) {
        val q = albumQuery.trim()
        if (q.isBlank()) albumsState.items
        else albumsState.items.filter { album ->
            album.name.contains(q, ignoreCase = true) || album.artist.contains(q, ignoreCase = true)
        }
    }
    val totalSongs = if (songsState.total > 0) songsState.total else songsState.items.size
    val gridColumns = columns.coerceIn(2, 3)
    val albumChunks = remember(filteredAlbums, gridColumns) { filteredAlbums.chunked(gridColumns) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "purchasedHeader") {
            PurchasedHeader(
                onBack = onBack,
                subtitle = "$totalSongs 首歌曲" + if (albumsState.total > 0) " · ${albumsState.total} 张专辑" else "",
            )
        }
        item(key = "purchasedTabs") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card.copy(alpha = 0.78f))
                    .border(1.dp, palette.border.copy(alpha = 0.72f), RoundedCornerShape(16.dp))
                    .padding(4.dp),
            ) {
                listOf(
                    Triple(0, "单曲", Icons.Rounded.MusicNote),
                    Triple(1, "专辑", Icons.Rounded.Album),
                ).forEach { (index, label, icon) ->
                    val active = tab == index
                    val count = if (index == 0) songsState.total else albumsState.total
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { tab = index }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (active) palette.accent else palette.textTertiary,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "$label  $count",
                            color = if (active) palette.accent else palette.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        if (tab == 0) {
            item(key = "songSearch") {
                PurchasedSearchField(
                    value = songQuery,
                    onValueChange = { songQuery = it },
                    placeholder = "搜索歌曲...",
                )
            }
            item(key = "songTitle") {
                YanSectionTitle(
                    title = "单曲",
                    subtitle = when {
                        songQuery.isNotBlank() -> "筛选结果 ${filteredSongs.size} 首 / 共 $totalSongs 首"
                        songsState.items.isNotEmpty() -> "共 $totalSongs 首"
                        else -> null
                    },
                    actionLabel = if (filteredSongs.isNotEmpty()) "播放全部" else null,
                    onAction = if (filteredSongs.isNotEmpty()) {
                        {
                            manager.playQueue(filteredSongs, 0)
                            onOpenPlayer()
                        }
                    } else null,
                )
            }
            songsState.error?.let { error ->
                item(key = "songError") {
                    YanInlineMessage(
                        text = error,
                        actionLabel = "重试",
                        onAction = {
                            if (songsState.items.isEmpty()) onLoadSongs(true) else onLoadMoreSongs()
                        },
                    )
                }
            }
            when {
                songsState.loading && songsState.items.isEmpty() -> item(key = "songLoading") {
                    YanLoadingRows(rows = 5)
                }
                !songsState.loading && songsState.error == null &&
                    songsState.items.isEmpty() && songsState.loaded -> item(key = "songEmpty") {
                    PurchasedEmptyState(
                        title = "暂无已购单曲",
                        subtitle = "当前酷狗账号还没有已购单曲记录。",
                        icon = Icons.Rounded.MusicNote,
                    )
                }
                songsState.items.isNotEmpty() && filteredSongs.isEmpty() -> item(key = "songNoMatch") {
                    PurchasedEmptyState(
                        title = "没有匹配的已购单曲",
                        subtitle = "换个关键词试试。",
                        icon = Icons.Rounded.Search,
                    )
                }
            }
            itemsIndexed(
                items = filteredSongs,
                key = { _, track -> "purchasedSong:${track.id}" },
            ) { index, track ->
                YanSongRow(
                    track = track,
                    current = state.current?.id == track.id,
                    showAlbum = true,
                    onMore = { actionTrack = track },
                    onClick = {
                        manager.playQueue(filteredSongs, index)
                        onOpenPlayer()
                    },
                )
            }
            if (songsState.items.isNotEmpty()) {
                item(key = "songFooter") {
                    PurchasedListFooter(
                        loadingMore = songsState.loadingMore,
                        hasMore = songsState.hasMore,
                        hasError = songsState.error != null,
                        onLoadMore = onLoadMoreSongs,
                    )
                }
            }
        } else {
            item(key = "albumSearch") {
                PurchasedSearchField(
                    value = albumQuery,
                    onValueChange = { albumQuery = it },
                    placeholder = "搜索专辑...",
                )
            }
            item(key = "albumTitle") {
                YanSectionTitle(
                    title = "专辑",
                    subtitle = when {
                        albumQuery.isNotBlank() -> "筛选结果 ${filteredAlbums.size} 张 / 共 ${albumsState.total} 张"
                        albumsState.items.isNotEmpty() -> "共 ${albumsState.total} 张"
                        else -> null
                    },
                )
            }
            albumsState.error?.let { error ->
                item(key = "albumError") {
                    YanInlineMessage(
                        text = error,
                        actionLabel = "重试",
                        onAction = {
                            if (albumsState.items.isEmpty()) onLoadAlbums(true) else onLoadMoreAlbums()
                        },
                    )
                }
            }
            when {
                albumsState.loading && albumsState.items.isEmpty() -> item(key = "albumLoading") {
                    YanLoadingRows(rows = 4)
                }
                !albumsState.loading && albumsState.error == null &&
                    albumsState.items.isEmpty() && albumsState.loaded -> item(key = "albumEmpty") {
                    PurchasedEmptyState(
                        title = "暂无已购专辑",
                        subtitle = "当前酷狗账号还没有已购专辑记录。",
                        icon = Icons.Rounded.Album,
                    )
                }
                albumsState.items.isNotEmpty() && filteredAlbums.isEmpty() -> item(key = "albumNoMatch") {
                    PurchasedEmptyState(
                        title = "没有匹配的已购专辑",
                        subtitle = "换个关键词试试。",
                        icon = Icons.Rounded.Search,
                    )
                }
            }
            itemsIndexed(
                items = albumChunks,
                key = { index, _ -> "purchasedAlbumRow:$index" },
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { album ->
                        PurchasedAlbumCard(
                            album = album,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenAlbum(album) },
                        )
                    }
                    repeat(gridColumns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (albumsState.items.isNotEmpty()) {
                item(key = "albumFooter") {
                    PurchasedListFooter(
                        loadingMore = albumsState.loadingMore,
                        hasMore = albumsState.hasMore,
                        hasError = albumsState.error != null,
                        onLoadMore = onLoadMoreAlbums,
                    )
                }
            }
        }
        item(key = "purchasedRefresh") {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                YanPillButton(
                    text = "刷新账号与已购内容",
                    filled = false,
                    onClick = {
                        onRefreshProfile()
                        onLoadSongs(true)
                        if (tab == 1) onLoadAlbums(true)
                    },
                )
            }
        }
    }
}

@Composable
private fun PurchasedHeader(onBack: () -> Unit, subtitle: String) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = palette.textPrimary,
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = "已购音乐",
                color = palette.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun PurchasedSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(shape)
            .background(palette.card.copy(alpha = 0.85f))
            .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isBlank()) {
                Text(text = placeholder, color = palette.textTertiary, fontSize = 13.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotBlank()) {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清空搜索内容",
                    tint = palette.textTertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun PurchasedAlbumCard(
    album: PurchasedAlbum,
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
            maxLines = 1,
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
    }
}

@Composable
private fun PurchasedListFooter(
    loadingMore: Boolean,
    hasMore: Boolean,
    hasError: Boolean,
    onLoadMore: () -> Unit,
) {
    val palette = YanTheme.palette
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        when {
            loadingMore -> androidx.compose.material3.CircularProgressIndicator(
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
private fun PurchasedEmptyState(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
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

@Composable
internal fun PurchasedAlbumDetail(
    album: PurchasedAlbum,
    detail: AlbumDetailUiState,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onRetryAlbum: (PurchasedAlbum) -> Unit,
    onLoadMore: () -> Unit,
    onMore: (Track) -> Unit,
) {
    val palette = YanTheme.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "albumHeader") {
            LibrarySubpageHeader(title = "专辑", subtitle = album.artist, onBack = onBack)
        }
        item(key = "albumHero") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    url = album.coverUrl,
                    title = album.name,
                    modifier = Modifier.size(112.dp),
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = album.name,
                        color = palette.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = album.artist,
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = when {
                            detail.tracks.isNotEmpty() -> "${detail.tracks.size} 首歌曲"
                            detail.loading -> "正在加载歌曲…"
                            else -> "已购专辑"
                        },
                        color = palette.textTertiary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        item(key = "albumSongsTitle") {
            YanSectionTitle(
                title = "歌曲",
                subtitle = if (detail.tracks.isNotEmpty()) "共 ${detail.tracks.size} 首" else null,
                actionLabel = if (detail.tracks.isNotEmpty()) "播放全部" else null,
                onAction = if (detail.tracks.isNotEmpty()) {
                    {
                        manager.playQueue(detail.tracks, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        detail.error?.let { error ->
            item(key = "albumError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = {
                        if (detail.tracks.isEmpty()) onRetryAlbum(album) else onLoadMore()
                    },
                )
            }
        }
        when {
            detail.loading && detail.tracks.isEmpty() -> item(key = "albumLoading") {
                YanLoadingRows(rows = 5)
            }
            !detail.loading && detail.error == null &&
                detail.tracks.isEmpty() && detail.page > 0 -> item(key = "albumEmpty") {
                PurchasedEmptyState(
                    title = "暂无歌曲",
                    subtitle = "这张专辑暂时没有可显示的歌曲。",
                    icon = Icons.Rounded.Album,
                )
            }
        }
        itemsIndexed(
            items = detail.tracks,
            key = { _, track -> "albumSong:${track.id}" },
        ) { index, track ->
            YanSongRow(
                track = track,
                current = state.current?.id == track.id,
                showAlbum = false,
                onMore = { onMore(track) },
                onClick = {
                    manager.playQueue(detail.tracks, index)
                    onOpenPlayer()
                },
            )
        }
        if (detail.tracks.isNotEmpty()) {
            item(key = "albumFooter") {
                PurchasedListFooter(
                    loadingMore = detail.loadingMore,
                    hasMore = detail.hasMore,
                    hasError = detail.error != null,
                    onLoadMore = onLoadMore,
                )
            }
        }
    }
}
