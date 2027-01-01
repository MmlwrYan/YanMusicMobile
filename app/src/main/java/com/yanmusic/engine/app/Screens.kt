package com.yanmusic.engine.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.demo.BuildConfig
import com.yanmusic.engine.ui.theme.YanTheme
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.ceil

@Composable
fun HomeScreen(
    catalog: CatalogViewModel,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    columns: Int,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onOpenPlayer: () -> Unit,
    onOpenSearch: () -> Unit,
    nickname: String = "",
) {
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
    val palette = YanTheme.palette
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    val browse = catalog.browse
    val chart = catalog.charts[browse.selectedChart.coerceIn(0, catalog.charts.lastIndex)]
    val freeTracks = remember(catalog.freePicks) { catalog.freePicks.take(8) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val greeting = remember(nickname) {
        val hello = greetingForNow()
        if (nickname.isBlank()) hello else "Hi, $nickname $hello"
    }
    val hasFreeStatus = catalog.freePicksLoading || catalog.freePicksError != null
    val chartHeaderIndex = 4 + if (hasFreeStatus) 1 else 0
    val playlistCardWidth = when {
        columns >= 4 -> 190.dp
        columns == 3 -> 172.dp
        else -> 150.dp
    }

    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 10.dp,
            bottom = 20.dp,
        ),
    ) {
        item(key = "hero") {
            Column(modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)) {
                Text(
                    text = greeting,
                    color = palette.textPrimary,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                )
                Text(
                    text = "由此开启好心情 ~",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        item(key = "features") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                YanFeatureCard(
                    title = "每日推荐",
                    subtitle = "为你筛选可播好歌",
                    badge = Calendar.getInstance().get(Calendar.DAY_OF_MONTH).toString(),
                    primary = true,
                    actionIcon = Icons.Rounded.PlayArrow,
                    onClick = {
                        if (catalog.freePicks.isNotEmpty()) {
                            manager.playQueue(catalog.freePicks, 0)
                            onOpenPlayer()
                        } else if (!catalog.freePicksLoading) {
                            catalog.loadFreePicks()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                YanFeatureCard(
                    title = "排行榜",
                    subtitle = "实时热门趋势",
                    badge = "TOP",
                    primary = false,
                    actionIcon = Icons.Rounded.AutoAwesome,
                    onClick = {
                        scope.launch { listState.animateScrollToItem(chartHeaderIndex) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item(key = "freeTitle") {
            YanSectionTitle(
                title = "免费可播",
                subtitle = "来自酷狗实时搜索的匿名可播曲目",
                actionLabel = if (freeTracks.isNotEmpty()) "播放全部" else null,
                onAction = if (freeTracks.isNotEmpty()) {
                    {
                        manager.playQueue(freeTracks, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        if (catalog.freePicksLoading) {
            item(key = "freeLoading") { YanLoadingGrid(columns = columns, rows = 1) }
        }
        catalog.freePicksError?.let { error ->
            item(key = "freeError") {
                YanInlineMessage(text = error, actionLabel = "重试", onAction = { catalog.loadFreePicks() })
            }
        }
        if (freeTracks.isNotEmpty()) {
            item(key = "freeGrid") {
                YanSongGrid(
                    tracks = freeTracks,
                    columns = columns,
                    currentId = state.current?.id,
                    isPlaying = state.isPlaying,
                    onMore = { actionTrack = it },
                    onPlay = { index ->
                        manager.playQueue(freeTracks, index)
                        onOpenPlayer()
                    },
                )
            }
        } else if (!catalog.freePicksLoading && catalog.freePicksError == null) {
            item(key = "freeEmpty") {
                YanInlineMessage(
                    text = "暂时没有筛到免费可播曲目，可以直接去搜索页找歌。",
                    actionLabel = "去搜索",
                    onAction = onOpenSearch,
                )
            }
        }
        item(key = "chartTitle") {
            YanSectionTitle(
                title = "实时榜单",
                subtitle = "和酷狗同步更新的热门歌曲",
            )
        }
        item(key = "chartChips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                catalog.charts.forEachIndexed { index, spec ->
                    YanChip(
                        text = spec.name,
                        selected = browse.selectedChart == index,
                        onClick = { catalog.selectChart(index) },
                    )
                }
            }
        }
        if (browse.loading) {
            item(key = "chartLoading") { YanLoadingGrid(columns = columns, rows = 2) }
        }
        browse.error?.let { error ->
            item(key = "chartError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = { catalog.selectChart(browse.selectedChart, force = true) },
                )
            }
        }
        if (!browse.loading && browse.error == null && browse.tracks.isNotEmpty()) {
            item(key = "chartSummary") {
                YanSectionTitle(
                    title = chart.name,
                    subtitle = "${chart.subtitle}  ·  ${browse.tracks.size} 首",
                    actionLabel = "播放全部",
                    onAction = {
                        manager.playQueue(browse.tracks, 0)
                        onOpenPlayer()
                    },
                )
            }
            item(key = "chartGrid") {
                YanSongGrid(
                    tracks = browse.tracks,
                    columns = columns,
                    currentId = state.current?.id,
                    isPlaying = state.isPlaying,
                    onMore = { actionTrack = it },
                    onPlay = { index ->
                        manager.playQueue(browse.tracks, index)
                        onOpenPlayer()
                    },
                )
            }
        }
        item(key = "playlistsTitle") {
            YanSectionTitle(
                title = "推荐歌单",
                subtitle = "来自酷狗精选歌单，点开查看完整曲目",
            )
        }
        if (catalog.playlistsLoading) {
            item(key = "playlistsLoading") { PlaylistShelfSkeleton(columns) }
        }
        catalog.playlistsError?.let { error ->
            item(key = "playlistsError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = { catalog.loadPlaylists() },
                )
            }
        }
        if (catalog.playlists.isNotEmpty()) {
            item(key = "playlistShelf") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 4.dp),
                ) {
                    itemsIndexed(
                        items = catalog.playlists,
                        key = { _, playlist -> "playlist:${playlist.specialId}" },
                    ) { _, playlist ->
                        YanPlaylistCard(
                            playlist = playlist,
                            width = playlistCardWidth,
                            onClick = { catalog.openPlaylist(playlist) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistShelfSkeleton(columns: Int) {
    val count = minOf(columns, 4).coerceAtLeast(2)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(count) {
            Column(modifier = Modifier.weight(1f)) {
                ShimmerBox(
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.height(8.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.82f).height(13.dp), shape = CircleShape)
                Spacer(Modifier.height(6.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.52f).height(10.dp), shape = CircleShape)
            }
        }
    }
}

@Composable
private fun YanPlaylistCard(
    playlist: PublicPlaylist,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .width(width)
            .shadow(if (palette.isDark) 10.dp else 6.dp, shape, clip = false)
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.64f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_CARD, onClick = onClick)
            .padding(10.dp),
    ) {
        Box {
            CoverArt(
                url = playlist.coverUrl,
                title = playlist.name,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                shape = RoundedCornerShape(12.dp),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = formatPlayCount(playlist.playCount),
                    color = Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "打开歌单《${playlist.name}》",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            color = palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = playlist.creator,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
internal fun PlaylistDetailScreen(
    playlist: PublicPlaylist,
    catalog: CatalogViewModel,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onOpenPlayer: () -> Unit,
) {
    val palette = YanTheme.palette
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    val tracks = catalog.playlistTracks
    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 4.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "playlistDetailHeader") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { catalog.closePlaylist() }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回推荐页", tint = palette.textPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "歌单",
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        item(key = "playlistDetailHero") {
            PlaylistHeroCard(playlist)
        }
        item(key = "playlistDetailSection") {
            YanSectionTitle(
                title = "歌单歌曲",
                subtitle = buildString {
                    append("${tracks.size} 首")
                    if (catalog.playlistLoading) append(" · 正在加载…")
                },
                actionLabel = if (tracks.isNotEmpty()) "播放全部" else null,
                onAction = if (tracks.isNotEmpty()) {
                    {
                        manager.playQueue(tracks, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        if (catalog.playlistLoading && tracks.isEmpty()) {
            item(key = "playlistDetailLoading") { YanLoadingRows(rows = 5) }
        }
        catalog.playlistError?.let { error ->
            item(key = "playlistDetailError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = { catalog.retryPlaylist() },
                )
            }
        }
        if (!catalog.playlistLoading && catalog.playlistError == null && tracks.isEmpty()) {
            item(key = "playlistDetailEmpty") {
                YanInlineMessage("这个歌单暂时没有可显示的歌曲。")
            }
        }
        itemsIndexed(
            items = tracks,
            key = { _, track -> "playlistSong:${track.id}" },
        ) { index, track ->
            YanSongRow(
                track = track,
                current = state.current?.id == track.id,
                showAlbum = true,
                onMore = { actionTrack = track },
                onClick = {
                    manager.playQueue(tracks, index)
                    onOpenPlayer()
                },
            )
        }
        if (tracks.isNotEmpty()) {
            item(key = "playlistDetailFooter") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        catalog.playlistLoading -> CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        catalog.playlistHasMore -> YanPillButton(
                            text = "加载更多",
                            filled = false,
                            onClick = { catalog.loadMorePlaylist() },
                        )
                        else -> Text("已显示全部歌曲", color = palette.textTertiary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistHeroCard(playlist: PublicPlaylist) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (palette.isDark) 12.dp else 6.dp, shape, clip = false)
            .clip(shape)
            .background(yanTintedCardBrush(palette))
            .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            CoverArt(
                url = playlist.coverUrl,
                title = playlist.name,
                modifier = Modifier.size(132.dp),
                shape = RoundedCornerShape(16.dp),
            )
            Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    text = playlist.name,
                    color = palette.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 25.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = playlist.creator,
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    YanBadge("${playlist.songCount} 首", palette.accent)
                    YanBadge("${formatPlayCount(playlist.playCount)} 播放", palette.secondary)
                }
                if (playlist.intro.isNotBlank()) {
                    Text(
                        text = playlist.intro,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 9.dp),
                    )
                }
            }
        }
    }
}

private fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000L -> "%.1f亿".format(count / 100_000_000.0)
    count >= 10_000L -> "%.1f万".format(count / 10_000.0)
    else -> count.toString()
}

private fun greetingForNow(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 6 -> "凌晨好"
        hour < 9 -> "早上好"
        hour < 12 -> "上午好"
        hour < 14 -> "中午好"
        hour < 18 -> "下午好"
        else -> "晚上好"
    }
}

@Composable
private fun YanFeatureCard(
    title: String,
    subtitle: String,
    badge: String,
    primary: Boolean,
    actionIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    val gradient = if (primary) {
        listOf(palette.accent, palette.secondary)
    } else {
        listOf(palette.secondary, palette.accent)
    }
    Row(
        modifier = modifier
            .shadow(if (palette.isDark) 10.dp else 5.dp, shape, clip = false)
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.68f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_CARD, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge,
                color = Color.White,
                fontSize = if (badge.length > 2) 12.sp else 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = actionIcon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun SearchScreen(
    catalog: CatalogViewModel,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    columns: Int,
    onOpenPlayer: () -> Unit,
) {
    val palette = YanTheme.palette
    val focusManager = LocalFocusManager.current
    val result = catalog.search
    var query by rememberSaveable { mutableStateOf(result.query) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    val runSearch: () -> Unit = {
        focusManager.clearFocus()
        catalog.search(query)
    }

    TrackActionDialog(track = actionTrack, manager = manager, onDismiss = { actionTrack = null })
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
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
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
        )
        SearchBar(
            query = query,
            onQueryChange = { query = it },
            onSearch = runSearch,
            onClear = { query = "" },
        )
        if (result.query.isBlank()) {
            Spacer(Modifier.height(22.dp))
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("纯音乐", "周杰伦", "轻音乐", "电音", "经典老歌").forEach { keyword ->
                    YanChip(
                        text = keyword,
                        selected = false,
                        onClick = {
                            query = keyword
                            focusManager.clearFocus()
                            catalog.search(keyword)
                        },
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            SearchHintCard()
        } else {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(palette.accent, palette.secondary),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StarBorder,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                ) {
                    Text(
                        text = "“${result.query}”的搜索结果",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            result.loading && result.results.isEmpty() -> "正在搜索…"
                            result.error != null -> "加载失败"
                            else -> "已加载 ${result.results.size} 首"
                        },
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (result.results.isNotEmpty()) {
                    YanPillButton(
                        text = "播放全部",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = {
                            manager.playQueue(result.results, 0)
                            onOpenPlayer()
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (result.loading && result.results.isEmpty()) {
                    item(key = "searchLoading") { YanLoadingRows(rows = 4) }
                }
                result.error?.let { error ->
                    item(key = "searchError") {
                        YanInlineMessage(text = error, actionLabel = "重试", onAction = { runSearch() })
                    }
                }
                if (!result.loading && result.error == null && result.results.isEmpty()) {
                    item(key = "searchEmpty") {
                        YanInlineMessage("没有找到“${result.query}”的相关歌曲，换个关键词试试。")
                    }
                }
                itemsIndexed(
                    items = result.results,
                    key = { _, track -> "search:${track.id}" },
                ) { index, track ->
                    YanSongRow(
                        track = track,
                        current = state.current?.id == track.id,
                        showAlbum = true,
                        onMore = { actionTrack = track },
                        onClick = {
                            manager.playQueue(result.results, index)
                            onOpenPlayer()
                        },
                    )
                }
                if (result.results.isNotEmpty() && result.error == null) {
                    item(key = "searchFooter") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                result.loading -> CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                )
                                result.hasMore -> YanPillButton(
                                    text = "加载更多",
                                    filled = false,
                                    onClick = { catalog.loadMoreSearch() },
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
                    text = "搜索歌曲、歌手",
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
                .background(
                    Brush.linearGradient(listOf(palette.accent, palette.secondary)),
                ),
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
                text = "匿名不可播或需要会员的歌曲会如实提示原因，不会自动切换到其他音源。",
                color = palette.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
internal fun YanEmptyState(
    title: String,
    subtitle: String,
    icon: ImageVector,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    Column(
        modifier = modifier.padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(palette.accentSoft, palette.secondary.copy(alpha = 0.16f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(34.dp),
            )
        }
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 16.dp),
        )
        YanPillButton(text = actionLabel, onClick = onAction)
    }
}

@Composable
fun MeScreen(
    manager: PlaybackManager,
    state: PlayerSnapshot,
    library: LibrarySnapshot,
    darkTheme: Boolean,
    themeMode: ThemeMode,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onImportLocal: () -> Unit,
    notificationsEnabled: Boolean,
    onOpenNotificationSettings: () -> Unit,
    authState: AuthUiState,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onSwitchAccount: () -> Unit,
    onRefreshProfile: () -> Unit,
    onClaimVip: () -> Unit,
    onUpgradeVip: () -> Unit,
    onSetAutoReceiveVip: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenPurchased: () -> Unit,
) {
    val palette = YanTheme.palette
    val current = state.current
    val session = authState.session
    val accentMode by manager.accentMode.collectAsState()
    val accentPresetId by manager.accentPresetId.collectAsState()
    val accentCustomColor by manager.accentCustomColor.collectAsState()
    val globalAccent by manager.globalAccent.collectAsState()
    var showAccentDialog by rememberSaveable { mutableStateOf(false) }
    val globalFont by manager.globalFont.collectAsState()
    val lyricFont by manager.lyricFont.collectAsState()
    var showFontDialog by rememberSaveable { mutableStateOf(false) }
    val showLyricTranslation by manager.showLyricTranslation.collectAsState()
    val lyricFontScale by manager.lyricFontScale.collectAsState()
    val lyricFontWeightIndex by manager.lyricFontWeightIndex.collectAsState()
    val lyricPageBackgroundBlur by manager.lyricPageBackgroundBlur.collectAsState()
    var showLyricDisplayDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(session?.userId) {
        if (session != null) onRefreshProfile()
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 10.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "meHeader") {
            Text(
                text = "我的",
                color = palette.textPrimary,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = "YanMusic Mobile ${BuildConfig.VERSION_NAME}",
                color = palette.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
        }
        item(key = "meHero") {
            ProfileHeroCard(
                state = state,
                authState = authState,
                onLogin = onLogin,
                onLogout = onLogout,
                onSwitchAccount = onSwitchAccount,
                onRefreshProfile = onRefreshProfile,
            )
        }
        if (session != null) {
            item(key = "vipBenefits") {
                VipBenefitsSection(
                    vip = authState.vip,
                    onClaim = onClaimVip,
                    onUpgrade = onUpgradeVip,
                    onRetry = onRefreshProfile,
                )
            }
            item(key = "profileArchive") {
                val profile = authState.profile
                val archiveShape = RoundedCornerShape(18.dp)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "账号档案",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(archiveShape)
                            .background(palette.elevated)
                            .border(1.dp, palette.border.copy(alpha = 0.72f), archiveShape)
                            .padding(vertical = 2.dp),
                    ) {
                        ArchiveRow("用户 ID", (profile?.userId ?: session.userId).toString())
                        ArchiveRow(
                            "性别",
                            when (profile?.gender) {
                                1 -> "男"
                                0 -> "女"
                                else -> "保密"
                            },
                        )
                        ArchiveRow("乐龄", formatListenAge(profile?.rtime ?: 0L))
                        ArchiveRow("累计听歌", formatListenMinutes(profile?.listenMinutes ?: 0L))
                        ArchiveRow(
                            "所在地区",
                            listOf(profile?.province.orEmpty(), profile?.city.orEmpty())
                                .filter { it.isNotBlank() }
                                .joinToString(" - ")
                                .ifBlank { "-" },
                        )
                    }
                }
            }
        }
        item(key = "libraryTitle") {
            YanSectionTitle(title = "我的乐库")
        }
        item(key = "libraryCard") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.92f))
                    .border(1.dp, palette.border.copy(alpha = 0.72f), shape),
            ) {
                MeActionRow(
                    icon = Icons.Rounded.ShoppingBag,
                    title = "已购音乐",
                    subtitle = if (session != null) "已购单曲与专辑" else "登录后查看已购单曲与专辑",
                    onClick = onOpenPurchased,
                )
            }
        }
        item(key = "settingsTitle") {
            YanSectionTitle(title = "播放与外观", subtitle = "主题、主题色来源与全局主题色均与桌面端同语义")
        }
        item(key = "settings") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.92f))
                    .border(1.dp, palette.border.copy(alpha = 0.72f), shape),
            ) {
                MeActionRow(
                    icon = Icons.Rounded.HighQuality,
                    title = "音质偏好",
                    subtitle = "当前：${state.quality.label}，实际档位以酷狗返回为准",
                    onClick = { manager.cycleQuality() },
                )
                MeDivider()
                MeActionRow(
                    icon = when (themeMode) {
                        ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                        ThemeMode.LIGHT -> Icons.Rounded.LightMode
                        ThemeMode.DARK -> Icons.Rounded.DarkMode
                    },
                    title = "主题",
                    subtitle = "${themeMode.label} · 点击切换",
                    onClick = { manager.cycleThemeMode() },
                )
                MeDivider()
                MeActionRow(
                    icon = Icons.Rounded.Palette,
                    title = "主题色",
                    subtitle = AccentSettings.modeDescription(
                        accentMode,
                        accentPresetId,
                        accentCustomColor,
                        globalAccent,
                    ),
                    onClick = { showAccentDialog = true },
                    trailing = {
                        val swatch = when (accentMode) {
                            AccentMode.PRESET -> AccentSettings.colorFromHex(
                                AccentSettings.preset(accentPresetId).hex,
                            ) ?: palette.accent
                            AccentMode.CUSTOM -> AccentSettings.colorFromHex(accentCustomColor)
                                ?: palette.accent
                            AccentMode.COVER -> palette.accent
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(swatch),
                        )
                    },
                )
                MeDivider()
                MeActionRow(
                    icon = Icons.Rounded.TextFields,
                    title = "字体",
                    subtitle = "全局：${AppFont.globalLabel(globalFont)} · 歌词：${AppFont.lyricLabel(lyricFont, globalFont)}",
                    onClick = { showFontDialog = true },
                )
                MeDivider()
                MeActionRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "导入本地音乐",
                    subtitle = "保留的本地播放能力，不计入在线音源",
                    onClick = onImportLocal,
                )
                MeDivider()
                MeActionRow(
                    icon = Icons.Rounded.Lyrics,
                    title = "歌词显示",
                    subtitle = "翻译：${if (showLyricTranslation) "显示" else "隐藏"} · 字号 " +
                        "${LyricDisplaySettings.scaleLabel(lyricFontScale)} · 字重 " +
                        "${LyricDisplaySettings.weightLabel(lyricFontWeightIndex)} · 封面模糊：" +
                        if (lyricPageBackgroundBlur) "开" else "关",
                    onClick = { showLyricDisplayDialog = true },
                )
                MeDivider()
                MeActionRow(
                    icon = Icons.Rounded.Info,
                    title = "诊断与导出",
                    subtitle = "查看脱敏事件、错误分类与重试次数，手动导出",
                    onClick = onOpenDiagnostics,
                )
                if (!notificationsEnabled) {
                    MeDivider()
                    MeActionRow(
                        icon = Icons.Rounded.NotificationsOff,
                        title = "通知栏控制未开启",
                        subtitle = "通知栏播放/停止按钮不可用，播放仍会继续。点击前往系统设置开启。",
                        onClick = onOpenNotificationSettings,
                    )
                }
            }
        }
        item(key = "experimentalTitle") {
            YanSectionTitle(title = "实验性功能")
        }
        item(key = "experimental") {
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.92f))
                    .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
                    .clickable { onSetAutoReceiveVip(!authState.autoReceiveVip) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Science,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "自动领取 VIP",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "每次启动自动领取每日 VIP",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Switch(
                    checked = authState.autoReceiveVip,
                    onCheckedChange = onSetAutoReceiveVip,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = palette.accent,
                        uncheckedThumbColor = palette.textSecondary,
                        uncheckedTrackColor = palette.track,
                        uncheckedBorderColor = palette.border,
                    ),
                )
            }
        }
        item(key = "diagTitle") {
            YanSectionTitle(title = "播放与引擎", subtitle = "本机实时状态")
        }
        item(key = "diag") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.92f))
                    .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                InfoLine("当前曲目", current?.let { "${it.title} — ${it.artist}" } ?: "无")
                InfoLine(
                    label = "播放状态",
                    value = when {
                        state.isBuffering -> "正在缓冲"
                        state.isPlaying -> "正在播放"
                        state.isPaused -> "已暂停"
                        current != null -> "等待播放"
                        else -> "空闲"
                    },
                )
                InfoLine("流信息", state.streamLabel.ifBlank { "尚未取链" })
                InfoLine("解码引擎", state.audioParamsLabel.ifBlank { "等待播放器返回" })
                InfoLine("队列", "${state.queue.size} 首，模式：${state.mode.label}")
                InfoLine("收藏 / 最近", "${library.favorites.size} 首 / ${library.recent.size} 首")
                if (current != null) {
                    Spacer(Modifier.height(10.dp))
                    YanPillButton(
                        text = "停止播放并释放引擎",
                        icon = Icons.Rounded.StopCircle,
                        filled = false,
                        onClick = { manager.stopPlayback() },
                    )
                }
            }
        }
        item(key = "aboutTitle") {
            YanSectionTitle(title = "关于", subtitle = "第三方客户端与数据来源")
        }
        item(key = "about") {
            val shape = RoundedCornerShape(16.dp)
            Text(
                text = "YanMusicMobile 是第三方客户端，不是酷狗官方产品。在线曲库、搜索与播放地址来自酷狗公开接口；" +
                    "版权、会员与地区限制由上游决定，应用不会绕过付费权益，也不会自动切换到其他音源。\n\n" +
                    "本机播放内核：Android MediaPlayer（系统媒体框架） · 当前版本：${BuildConfig.VERSION_NAME}",
                color = palette.textSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.72f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
            )
        }
    }
    if (showAccentDialog) {
        AccentSettingsDialog(manager = manager, onDismiss = { showAccentDialog = false })
    }
    if (showFontDialog) {
        FontSettingsDialog(manager = manager, onDismiss = { showFontDialog = false })
    }
    if (showLyricDisplayDialog) {
        LyricDisplayDialog(manager = manager, onDismiss = { showLyricDisplayDialog = false })
    }
}

@Composable
private fun VipBenefitsSection(
    vip: VipUiState,
    onClaim: () -> Unit,
    onUpgrade: () -> Unit,
    onRetry: () -> Unit,
) {
    val palette = YanTheme.palette
    val tvipAccent = Color(0xFF22C55E)
    val svipAccent = Color(0xFFF97316)
    val busy = vip.loading || vip.claimLoading || vip.upgradeLoading
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CardGiftcard,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "每日权益",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VipBenefitCard(
                title = "领取畅听会员",
                subtitle = vip.tvip?.let { VipProtocol.expireText(it.endTime) },
                active = vip.todayClaimed,
                enabled = !busy && !vip.todayClaimed,
                accent = tvipAccent,
                icon = Icons.Rounded.Home,
                onClick = onClaim,
            )
            VipBenefitCard(
                title = "升级概念会员",
                subtitle = vip.svip?.let { VipProtocol.expireText(it.endTime) },
                active = vip.svip?.active == true,
                enabled = !busy && vip.svip?.active != true && vip.todayClaimed,
                accent = svipAccent,
                icon = Icons.Rounded.AutoAwesome,
                onClick = onUpgrade,
                dimmed = vip.svip?.active != true && !vip.todayClaimed,
            )
        }
        if (busy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = palette.accent,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        vip.claimLoading -> "正在领取畅听会员…"
                        vip.upgradeLoading -> "正在升级概念会员…"
                        else -> "正在加载每日权益…"
                    },
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                )
            }
        }
        val error = vip.error
        val message = vip.message
        if (error != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
            ) {
                Text(
                    text = error,
                    color = palette.danger,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "重试",
                    color = palette.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        } else if (message != null) {
            Text(
                text = message,
                color = palette.success,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
            )
        }
    }
}

@Composable
private fun VipBenefitCard(
    title: String,
    subtitle: String?,
    active: Boolean,
    enabled: Boolean,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    dimmed: Boolean = false,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (dimmed) 0.60f else 1f)
            .clip(shape)
            .background(if (active) accent.copy(alpha = 0.10f) else palette.track)
            .border(1.dp, if (active) accent.copy(alpha = 0.20f) else Color.Transparent, shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_CARD, enabled = enabled, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    if (active) accent.copy(alpha = 0.20f) else palette.card.copy(alpha = 0.55f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accent else palette.textSecondary.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (active) accent else palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = palette.textSecondary.copy(alpha = 0.70f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Icon(
            imageVector = if (active) Icons.Rounded.Check else Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = if (active) accent else palette.textPrimary.copy(alpha = 0.40f),
            modifier = Modifier.size(if (active) 16.dp else 14.dp),
        )
    }
}

@Composable
private fun ProfileHeroCard(
    state: PlayerSnapshot,
    authState: AuthUiState,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onSwitchAccount: () -> Unit,
    onRefreshProfile: () -> Unit,
) {
    val palette = YanTheme.palette
    val current = state.current
    val session = authState.session
    // 会员身份以 /user/vip/detail（busi_vip 的 tvip/svip active）为准，与桌面 Profile.vue 一致；
    // 登录响应里的旧 vip_type 对概念版账号可能为 0，不能单独用来判断“未开通会员”。
    val vip = authState.vip
    val tvipActive = vip.tvip?.active == true
    val svipActive = vip.svip?.active == true
    val vipLoaded = vip.tvip != null || vip.svip != null || vip.today.isNotBlank()
    val membershipLabel = when {
        tvipActive && svipActive -> "畅听会员 · 概念会员"
        svipActive -> "概念会员"
        tvipActive -> "畅听会员"
        !vipLoaded && vip.error != null -> "会员状态暂不可用"
        !vipLoaded -> "会员状态同步中"
        else -> "未开通会员"
    }
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (palette.isDark) 12.dp else 6.dp, shape, clip = false)
            .clip(shape)
            .background(yanTintedCardBrush(palette))
            .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
            .padding(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!session?.avatarUrl.isNullOrBlank()) {
                    CoverArt(
                        url = session.avatarUrl,
                        title = session.nickname.ifBlank { "酷狗账号" },
                        modifier = Modifier.size(62.dp),
                        shape = CircleShape,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(palette.accent, palette.secondary))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (session == null) Icons.Rounded.Headphones else Icons.Rounded.Person,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = session?.nickname?.ifBlank { "酷狗账号" } ?: "YanMusic Mobile",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (session == null) {
                            Spacer(Modifier.width(8.dp))
                            YanBadge("未登录", palette.secondary)
                        } else if (tvipActive || svipActive) {
                            // 桌面 Profile.vue：昵称旁分别显示绿色“畅听”和橙色“概念”徽标。
                            if (tvipActive) {
                                Spacer(Modifier.width(8.dp))
                                YanBadge("畅听", Color(0xFF07C160), filled = true)
                            }
                            if (svipActive) {
                                Spacer(Modifier.width(6.dp))
                                YanBadge("概念", Color(0xFFF97316), filled = true)
                            }
                        } else {
                            Spacer(Modifier.width(8.dp))
                            YanBadge("已登录", palette.secondary)
                        }
                    }
                    Text(
                        text = if (session == null) {
                            "登录可选 · 匿名可播免费曲目"
                        } else {
                            "酷狗账号 · $membershipLabel · 权益以酷狗返回为准"
                        },
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                    Text(
                        text = if (current == null) "还没有在播放的歌" else "正在听：${current.title}",
                        color = palette.textTertiary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (session != null) {
                // 桌面 Profile.vue 的统计行：Lv.等级 / 关注 / 粉丝 / 访客，数据来自 /v3/get_my_info。
                val profile = authState.profile
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileStat(value = "Lv.${profile?.level ?: 0}", label = "等级", modifier = Modifier.weight(1f))
                    ProfileStatDivider()
                    ProfileStat(value = "${profile?.follows ?: 0}", label = "关注", modifier = Modifier.weight(1f))
                    ProfileStatDivider()
                    ProfileStat(value = "${profile?.fans ?: 0}", label = "粉丝", modifier = Modifier.weight(1f))
                    ProfileStatDivider()
                    ProfileStat(value = "${profile?.visitors ?: 0}", label = "访客", modifier = Modifier.weight(1f))
                }
            }
            if (authState.profileError != null || authState.profileLoading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (authState.profileLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        Text(
                            text = "正在获取账号资料…",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    } else {
                        Text(
                            text = authState.profileError.orEmpty(),
                            color = palette.danger,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (session != null) {
                            Text(
                                text = "重试",
                                color = palette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable(onClick = onRefreshProfile)
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (session == null) {
                    YanPillButton(
                    text = "立即登录",
                        icon = Icons.Rounded.Login,
                        onClick = onLogin,
                    )
                } else {
                    YanPillButton(
                        text = "切换账号",
                        icon = Icons.Rounded.SwapHoriz,
                        filled = false,
                        onClick = onSwitchAccount,
                    )
                    YanPillButton(
                        text = "退出登录",
                        icon = Icons.Rounded.Logout,
                        filled = false,
                        onClick = onLogout,
                    )
                }
            }
        }
    }
}

@Composable
private fun MeActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(0.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.yanClickable(pressedScale = 0.985f, onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = 11.dp)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.textTertiary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}


@Composable
private fun ProfileStat(value: String, label: String, modifier: Modifier = Modifier) {
    val palette = YanTheme.palette
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ProfileStatDivider() {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(16.dp)
            .background(palette.border.copy(alpha = 0.72f)),
    )
}

@Composable
private fun ArchiveRow(label: String, value: String) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, color = palette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(text = value, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** 桌面 `formatLeLing`：按注册秒数换算 年 / 月 / 天。 */
internal fun formatListenAge(rtimeSeconds: Long): String {
    if (rtimeSeconds <= 0L) return "未知"
    val days = (System.currentTimeMillis() / 1000L - rtimeSeconds).coerceAtLeast(0L) / 86400L
    return when {
        days > 365 -> "${days / 365} 年"
        days > 30 -> "${days / 30} 个月"
        else -> "$days 天"
    }
}

/** 桌面 `formatDuration`：累计听歌分钟 → 小时/分钟。 */
internal fun formatListenMinutes(minutes: Long): String {
    if (minutes <= 0L) return "0 小时"
    return if (minutes > 60L) "${minutes / 60} 小时 ${minutes % 60} 分钟" else "$minutes 分钟"
}

@Composable
private fun MeDivider() {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(palette.border.copy(alpha = 0.55f)),
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    val palette = YanTheme.palette
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            color = palette.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun YanInlineMessage(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                color = palette.textSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(10.dp))
            YanPillButton(text = actionLabel, onClick = onAction)
        }
    }
}

@Composable
internal fun YanLoadingRows(rows: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(rows) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShimmerBox(modifier = Modifier.size(48.dp), shape = RoundedCornerShape(11.dp))
                Column(modifier = Modifier.weight(1f).padding(start = 11.dp)) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.72f).height(13.dp), shape = CircleShape)
                    Spacer(Modifier.height(7.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.46f).height(10.dp), shape = CircleShape)
                }
            }
        }
    }
}
