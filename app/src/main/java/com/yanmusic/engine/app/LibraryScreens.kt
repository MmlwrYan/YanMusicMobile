package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
                    subtitle = "${library.recent.size} 条最近播放",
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
    val tracks = library.recent
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
    ) {
        LibrarySubpageHeader(
            title = "播放历史",
            subtitle = "${tracks.size} 条最近播放 · 本机最多保留 100 首",
            onBack = onBack,
        )
        YanSectionTitle(
            title = "最近播放",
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
                title = "还没有播放记录",
                subtitle = "在首页或搜索页播放一首歌，它会自动出现在最近播放里。",
                icon = Icons.Rounded.History,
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
                    key = { _, track -> "history:${track.id}" },
                ) { index, track ->
                    YanSongRow(
                        track = track,
                        current = state.current?.id == track.id,
                        showAlbum = true,
                        onClick = {
                            manager.playQueue(tracks, index)
                            onOpenPlayer()
                        },
                    )
                }
            }
        }
    }
}
