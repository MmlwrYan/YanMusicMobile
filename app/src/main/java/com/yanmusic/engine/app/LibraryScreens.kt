package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 移动端竖屏的“我的乐库”枢纽：按桌面侧边栏“我的乐库”分区的顺序列出已实现的入口
 * （我最喜爱 → 已购音乐 → 播放历史）。尚未实现的分区不显示，避免出现无响应入口；
 * 每个已显示入口都打开真实页面。
 */
@Composable
fun LibraryHubScreen(
    library: LibrarySnapshot,
    horizontalPadding: Dp,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPurchased: () -> Unit,
    onOpenFm: () -> Unit,
) {
    val palette = YanTheme.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 10.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "libraryHeader") {
            Text(
                text = "我的乐库",
                color = palette.textPrimary,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = "收藏、已购与播放历史",
                color = palette.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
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
                LibraryHubRow(
                    icon = Icons.Rounded.Favorite,
                    title = "我最喜爱",
                    subtitle = "${library.favorites.size} 首歌曲",
                    onClick = onOpenFavorites,
                )
                LibraryHubDivider()
                LibraryHubRow(
                    icon = Icons.Rounded.Radio,
                    title = "私人 FM",
                    subtitle = "猜你喜欢与实时推荐（需登录）",
                    onClick = onOpenFm,
                )
                LibraryHubDivider()
                LibraryHubRow(
                    icon = Icons.Rounded.ShoppingBag,
                    title = "已购音乐",
                    subtitle = "已购单曲与专辑（需登录）",
                    onClick = onOpenPurchased,
                )
                LibraryHubDivider()
                LibraryHubRow(
                    icon = Icons.Rounded.History,
                    title = "播放历史",
                    subtitle = "${library.history.size} 条最近播放",
                    onClick = onOpenHistory,
                )
            }
        }
    }
}

@Composable
private fun LibraryHubDivider() {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 62.dp, end = 14.dp)
            .height(1.dp)
            .background(palette.border.copy(alpha = 0.55f)),
    )
}

@Composable
private fun LibraryHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 乐库子页面共用的返回标题栏（与已购音乐页面的标题栏同构）。 */
@Composable
internal fun LibrarySubpageHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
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
                text = title,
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

/** 桌面“我最喜爱”的歌曲分类：本机收藏列表，支持播放全部与取消收藏。 */
@Composable
fun FavoritesScreen(
    library: LibrarySnapshot,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    onOpenPlayer: () -> Unit,
    onBrowse: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val tracks = library.favorites
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
    ) {
        LibrarySubpageHeader(
            title = "我最喜爱",
            subtitle = "${tracks.size} 首歌曲 · 点击心形可取消收藏",
            onBack = onBack,
        )
        YanSectionTitle(
            title = "歌曲",
            subtitle = "${tracks.size} 首 · 保存在本机",
            actionLabel = if (tracks.isNotEmpty()) "播放全部" else null,
            onAction = if (tracks.isNotEmpty()) {
                {
                    manager.playQueue(tracks, 0)
                    onOpenPlayer()
                }
            } else null,
        )
        if (tracks.isEmpty()) {
            YanEmptyState(
                title = "还没有收藏歌曲",
                subtitle = "遇到喜欢的歌，点一下播放页里的心形就能收进这里。",
                icon = Icons.Rounded.FavoriteBorder,
                actionLabel = "去首页听听",
                onAction = onBrowse,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> "fav:${track.id}" },
                ) { index, track ->
                    YanSongRow(
                        track = track,
                        current = state.current?.id == track.id,
                        showAlbum = true,
                        onClick = {
                            manager.playQueue(tracks, index)
                            onOpenPlayer()
                        },
                        trailing = {
                            IconButton(onClick = { manager.toggleFavorite(track) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = "取消收藏《${track.title}》",
                                    tint = palette.accent,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 桌面“播放历史”的当前移动端数据：本机最近播放列表（后续补齐搜索/日期/移除/清空）。 */
@Composable
fun HistoryScreen(
    library: LibrarySnapshot,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    onOpenPlayer: () -> Unit,
    onBrowse: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    var query by rememberSaveable { mutableStateOf("") }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val entries = library.history
    val nowMs = remember(entries.size) { System.currentTimeMillis() }
    val filtered = remember(entries, query) {
        val q = query.trim()
        if (q.isBlank()) entries
        else entries.filter { entry ->
            entry.track.title.contains(q, ignoreCase = true) ||
                entry.track.artist.contains(q, ignoreCase = true) ||
                entry.track.album.contains(q, ignoreCase = true)
        }
    }
    val tracks = remember(filtered) { filtered.map { it.track } }
    var tab by rememberSaveable { mutableStateOf(0) }
    val stats = remember(entries, nowMs) { HistoryStatsCalculator.compute(entries, nowMs) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
    ) {
        LibrarySubpageHeader(
            title = "播放历史",
            subtitle = "${entries.size} 条 · 本机最多保留 100 首",
            onBack = onBack,
        )
        HistorySectionTabs(tab = tab, onSelect = { tab = it })
        if (tab == 1) {
            HistoryStatsContent(
                stats = stats,
                onBrowse = onBrowse,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            if (entries.isNotEmpty()) {
                HistorySearchField(value = query, onValueChange = { query = it })
            }
            YanSectionTitle(
            title = "最近播放",
            subtitle = when {
                entries.isEmpty() -> null
                query.isNotBlank() -> "筛选结果 ${filtered.size} 首 / 共 ${entries.size} 首"
                else -> "${entries.size} 首 · 按最后播放日期分组"
            },
            actionLabel = if (entries.isNotEmpty()) "清空" else null,
            actionIcon = Icons.Rounded.DeleteSweep,
            onAction = if (entries.isNotEmpty()) {
                { confirmClear = true }
            } else null,
        )
            when {
            entries.isEmpty() -> YanEmptyState(
                title = "还没有播放记录",
                subtitle = "在首页或搜索页播放一首歌，它会自动出现在最近播放里。",
                icon = Icons.Rounded.History,
                actionLabel = "去首页听听",
                onAction = onBrowse,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            filtered.isEmpty() -> YanEmptyState(
                title = "未找到相关歌曲",
                subtitle = "换个关键词试试。",
                icon = Icons.Rounded.Search,
                actionLabel = "清空搜索",
                onAction = { query = "" },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            else -> {
                val groups = filtered.groupBy { HistoryDates.label(it.playedAtMs, nowMs) }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    groups.forEach { (label, dayEntries) ->
                        item(key = "historyDay:$label") {
                            HistoryDayHeader(label = label, count = dayEntries.size)
                        }
                        itemsIndexed(
                            items = dayEntries,
                            key = { _, entry -> "history:${entry.track.id}" },
                        ) { _, entry ->
                            YanSongRow(
                                track = entry.track,
                                current = state.current?.id == entry.track.id,
                                showAlbum = true,
                                onClick = {
                                    val index = tracks.indexOfFirst { it.id == entry.track.id }
                                    if (index >= 0) {
                                        manager.playQueue(tracks, index)
                                        onOpenPlayer()
                                    }
                                },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "${entry.playCount} 次",
                                            color = palette.textTertiary,
                                            fontSize = 11.sp,
                                        )
                                        IconButton(
                                            onClick = { manager.removeFromHistory(entry.track.id) },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "从播放历史中移除《${entry.track.title}》",
                                                tint = palette.textTertiary,
                                                modifier = Modifier.size(17.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空播放历史") },
            text = { Text("确认清空全部本地播放历史？此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        manager.clearHistory()
                    },
                ) {
                    Text("确认清空", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("取消", color = palette.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun HistorySearchField(value: String, onValueChange: (String) -> Unit) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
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
                Text(text = "搜索歌曲...", color = palette.textTertiary, fontSize = 13.sp)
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
private fun HistoryDayHeader(label: String, count: Int) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "$count 首",
            color = palette.textTertiary,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun HistorySectionTabs(tab: Int, onSelect: (Int) -> Unit) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp)
            .clip(shape)
            .background(palette.card.copy(alpha = 0.78f))
            .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
            .padding(4.dp),
    ) {
        listOf(
            Triple(0, "歌曲", Icons.Rounded.MusicNote),
            Triple(1, "统计", Icons.Rounded.BarChart),
        ).forEach { (index, label, icon) ->
            val active = tab == index
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) palette.accentSoft else Color.Transparent)
                    .clickable { onSelect(index) }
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
                    text = label,
                    color = if (active) palette.accent else palette.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun HistoryStatsContent(
    stats: HistoryStats,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (stats.totalSongs == 0) {
        Column(modifier = modifier) {
            YanEmptyState(
                title = "还没有播放记录",
                subtitle = "在首页或搜索页播放一首歌，它会自动出现在这里。",
                icon = Icons.Rounded.BarChart,
                actionLabel = "去首页听听",
                onAction = onBrowse,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
        return
    }
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 20.dp)) {
        item(key = "historyStatCards") { HistoryStatCards(stats.cards) }
        item(key = "historyWeek") { HistoryWeekPanel(stats.recentDays) }
        item(key = "historyTime") { HistoryTimePanel(stats.timeBuckets) }
        item(key = "historyArtists") { HistoryArtistPanel(stats.topArtists) }
        item(key = "historySongs") { HistoryTopSongsPanel(stats.topSongs) }
        stats.topAlbum?.let { album ->
            item(key = "historyAlbum") { HistoryAlbumHighlight(album) }
        }
    }
}

@Composable
private fun HistoryStatCards(cards: List<HistoryStatCard>) {
    val palette = YanTheme.palette
    Column(
        modifier = Modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        cards.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { card ->
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(palette.card.copy(alpha = 0.9f))
                            .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = card.label,
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                        )
                        Text(
                            text = card.value,
                            color = palette.textPrimary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            text = card.caption,
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HistoryPanel(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(palette.card.copy(alpha = 0.85f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(14.dp),
    ) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun HistoryWeekPanel(days: List<HistoryDayStat>) {
    val palette = YanTheme.palette
    HistoryPanel(title = "最近 7 天", subtitle = "按最后播放日期统计歌曲回访") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            days.forEach { day ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = day.value.toString(),
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier.height(64.dp).fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val barHeight = if (day.value > 0) {
                            64.dp * maxOf(0.12f, day.ratio)
                        } else {
                            3.dp
                        }
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height(barHeight)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (day.label == "今天") palette.accent
                                    else palette.accent.copy(alpha = 0.55f),
                                ),
                        )
                    }
                    Text(
                        text = day.label,
                        color = palette.textSecondary,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = day.dateLabel,
                        color = palette.textTertiary,
                        fontSize = 9.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryTimePanel(buckets: List<HistoryTimeBucketStat>) {
    val palette = YanTheme.palette
    HistoryPanel(title = "时段偏好", subtitle = "按最后播放时间归类") {
        buckets.forEach { bucket ->
            Column(modifier = Modifier.padding(vertical = 5.dp)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = bucket.label,
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${bucket.value} 首",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.track),
                ) {
                    if (bucket.value > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(maxOf(0.08f, bucket.ratio).coerceAtMost(1f))
                                .fillMaxHeight()
                                .background(palette.accent),
                        )
                    }
                }
                Text(
                    text = bucket.hint,
                    color = palette.textTertiary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun HistoryArtistPanel(artists: List<HistoryArtistStat>) {
    val palette = YanTheme.palette
    HistoryPanel(title = "常听歌手", subtitle = "按本地累计播放次数排序") {
        if (artists.isEmpty()) {
            Text("暂无歌手统计", color = palette.textTertiary, fontSize = 12.sp)
        }
        val topPlays = maxOf(1, artists.firstOrNull()?.plays ?: 1)
        artists.forEachIndexed { index, artist ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${index + 1}",
                        color = palette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artist.name,
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "${artist.songs} 首歌曲",
                        color = palette.textSecondary,
                        fontSize = 10.5.sp,
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(palette.track),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((artist.plays.toFloat() / topPlays).coerceAtLeast(0.10f).coerceAtMost(1f))
                                .fillMaxHeight()
                                .background(palette.accent),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${artist.plays} 次",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                )
            }
        }
    }
}

@Composable
private fun HistoryTopSongsPanel(songs: List<HistorySongStat>) {
    val palette = YanTheme.palette
    HistoryPanel(title = "高频歌曲", subtitle = "越常复听越靠前") {
        if (songs.isEmpty()) {
            Text("暂无歌曲统计", color = palette.textTertiary, fontSize = 12.sp)
        }
        songs.forEachIndexed { index, song ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    color = palette.textTertiary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(20.dp),
                )
                CoverArt(
                    url = song.track.coverUrl,
                    title = song.track.title,
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(9.dp),
                )
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.track.title,
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${song.track.artist} · ${song.lastPlayedLabel}",
                        color = palette.textSecondary,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${song.plays} 次",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                )
            }
        }
    }
}

@Composable
private fun HistoryAlbumHighlight(album: HistoryAlbumStat) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(palette.accentSoft)
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "最常回访专辑",
                color = palette.textSecondary,
                fontSize = 11.sp,
            )
            Text(
                text = album.name,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${album.plays} 次 · ${album.songs} 首",
            color = palette.textSecondary,
            fontSize = 11.sp,
        )
    }
}
