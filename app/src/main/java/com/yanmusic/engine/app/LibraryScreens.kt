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
