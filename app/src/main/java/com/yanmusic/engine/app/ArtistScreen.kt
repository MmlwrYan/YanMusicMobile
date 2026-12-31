package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 歌手详情（移动端按桌面 ArtistDetail 的核心信息重排）：圆形头像、名称/数量/粉丝数、
 * 关注/取消关注（需登录，失败不假成功）、歌手介绍、最新/最热排序、歌曲列表（播放全部、
 * 单曲菜单、当前高亮、从该曲目播放、加载更多）。专辑/MV 页签尚未移植。
 */
@Composable
fun ArtistScreen(
    artist: ArtistManager,
    authState: AuthUiState,
    playerState: PlayerSnapshot,
    playback: PlaybackManager,
    horizontalPadding: Dp,
    onOpenPlayer: () -> Unit,
    onLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val state by artist.state.collectAsState()
    val session = authState.session
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    TrackActionDialog(track = actionTrack, manager = playback, onDismiss = { actionTrack = null })

    var observedSession by remember { mutableStateOf(session?.userId) }
    LaunchedEffect(session?.userId) {
        if (session?.userId != observedSession) {
            observedSession = session?.userId
            artist.refreshDetail()
        }
    }

    if (state.artistId.isBlank()) return
    val detail = state.detail
    val songs = state.songs

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "artistHeader") {
            LibrarySubpageHeader(
                title = detail?.name ?: "歌手",
                subtitle = "歌手详情",
                onBack = onBack,
            )
        }
        item(key = "artistHero") {
            Column {
                if (state.detailLoading && detail == null) {
                    YanLoadingRows(rows = 2)
                }
                if (detail == null && state.detailError != null) {
                    YanInlineMessage(
                        text = state.detailError.orEmpty(),
                        actionLabel = "重试",
                        onAction = { artist.refreshDetail() },
                    )
                }
                if (detail != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(
                            url = detail.coverUrl,
                            title = detail.name,
                            modifier = Modifier.size(112.dp),
                            shape = CircleShape,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = detail.name,
                                color = palette.textPrimary,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${detail.songCount} 首歌曲 · ${detail.albumCount} 张专辑 · ${detail.mvCount} 个 MV",
                                color = palette.textSecondary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                text = "${detail.fansCount} 粉丝",
                                color = palette.textTertiary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            if (session == null) {
                                YanPillButton(
                                    text = "登录后关注",
                                    filled = false,
                                    onClick = onLogin,
                                )
                            } else {
                                YanPillButton(
                                    text = if (detail.isFollowed) "已关注" else "关注",
                                    filled = !detail.isFollowed,
                                    onClick = { artist.toggleFollow() },
                                )
                            }
                        }
                    }
                    if (state.followUpdating) {
                        Text(
                            text = "正在处理关注状态…",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    state.followError?.let { error ->
                        Text(
                            text = error,
                            color = palette.danger,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    state.message?.let { message ->
                        Text(
                            text = message,
                            color = palette.success,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (detail != null && state.detailError != null) {
                    YanInlineMessage(
                        text = state.detailError.orEmpty(),
                        actionLabel = "重试",
                        onAction = { artist.refreshDetail() },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        if (detail != null && detail.intro.isNotBlank()) {
            item(key = "artistIntro") {
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .clip(shape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                        .padding(14.dp),
                ) {
                    Text(
                        text = "歌手介绍",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = detail.intro,
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        item(key = "artistSort") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YanChip(
                    text = "最新",
                    selected = state.sort == "new",
                    onClick = { artist.setSort("new") },
                )
                YanChip(
                    text = "最热",
                    selected = state.sort == "hot",
                    onClick = { artist.setSort("hot") },
                )
            }
        }
        item(key = "artistSongsTitle") {
            YanSectionTitle(
                title = "歌曲",
                subtitle = if (songs.items.isNotEmpty()) "已加载 ${songs.items.size} 首" else null,
                actionLabel = if (songs.items.isNotEmpty()) "播放全部" else null,
                onAction = if (songs.items.isNotEmpty()) {
                    {
                        playback.playQueue(songs.items, 0)
                        onOpenPlayer()
                    }
                } else null,
            )
        }
        songs.error?.let { error ->
            item(key = "artistSongsError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = {
                        if (songs.items.isEmpty()) artist.retrySongs() else artist.loadMoreSongs()
                    },
                )
            }
        }
        when {
            songs.loading && songs.items.isEmpty() -> item(key = "artistSongsLoading") {
                YanLoadingRows(rows = 6)
            }
            !songs.loading && songs.error == null && songs.loaded && songs.items.isEmpty() ->
                item(key = "artistSongsEmpty") {
                    Text(
                        text = "暂无歌曲",
                        color = palette.textTertiary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                }
        }
        itemsIndexed(
            items = songs.items,
            key = { _, track -> "artistSong:${track.id}" },
        ) { index, track ->
            YanSongRow(
                track = track,
                current = playerState.current?.id == track.id,
                showAlbum = true,
                onMore = { actionTrack = track },
                onClick = {
                    playback.playQueue(songs.items, index)
                    onOpenPlayer()
                },
            )
        }
        if (songs.items.isNotEmpty()) {
            item(key = "artistFooter") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        songs.loadingMore -> androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        songs.hasMore -> YanPillButton(
                            text = "加载更多",
                            filled = false,
                            onClick = { artist.loadMoreSongs() },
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
