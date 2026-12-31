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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 私人 FM：对照桌面 `PersonalFm.vue` 的核心流程——登录门槛、模式（红心/小众/速览）、
 * 歌池（口味/风格/探索）、当前推荐唱片、播放/暂停、不喜欢反馈与跳过。
 * 当前推荐来自真实上游；失败/空态可重试。桌面侧的多张唱片/大封面布局按竖屏简化为
 * 单张当前唱片与“接下来/推荐预览”列表。
 */
@Composable
fun PersonalFmScreen(
    fm: PersonalFmController,
    authState: AuthUiState,
    playerState: PlayerSnapshot,
    playback: PlaybackManager,
    horizontalPadding: Dp,
    onOpenPlayer: () -> Unit,
    onLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val fmState by fm.state.collectAsState()
    val session = authState.session
    LaunchedEffect(session?.userId) {
        fm.onSessionChanged()
        if (session != null) fm.loadPreview()
    }

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
        ) {
            LibrarySubpageHeader(
                title = "私人 FM",
                subtitle = "猜你喜欢和实时推荐需要登录状态",
                onBack = onBack,
            )
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(46.dp),
                    )
                    Text(
                        text = "登录后查看私人 FM",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        text = "猜你喜欢和实时推荐需要登录状态",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
                    )
                    YanPillButton(text = "去登录", onClick = onLogin)
                }
            }
        }
        return
    }

    val fmActive = playback.isFmActive()
    val current = if (fmActive) playerState.current else fmState.preview.firstOrNull()
    val isPlaying = fmActive && playerState.isPlaying
    val upcoming = if (fmActive) {
        playerState.queue.withIndex()
            .drop(playerState.currentIndex + 1)
            .take(6)
            .map { it.index to it.value }
    } else {
        fmState.preview.drop(1).take(6).map { fmState.preview.indexOf(it) to it }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "fmHeader") {
            LibrarySubpageHeader(
                title = "私人 FM",
                subtitle = "实时推送契合口味的音乐，随反馈动态更新专属歌单。",
                onBack = onBack,
            )
        }
        item(key = "fmMode") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("normal" to "红心", "small" to "小众", "peak" to "速览").forEach { (mode, label) ->
                    YanChip(
                        text = label,
                        selected = fmState.mode == mode,
                        onClick = { fm.setMode(mode) },
                    )
                }
            }
        }
        item(key = "fmPool") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0 to "口味", 1 to "风格", 2 to "探索").forEach { (pool, label) ->
                    YanChip(
                        text = label,
                        selected = fmState.songPoolId == pool,
                        onClick = { fm.setSongPool(pool) },
                    )
                }
            }
        }
        item(key = "fmHero") {
            val shape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                palette.accentSoft,
                                palette.card.copy(alpha = 0.96f),
                                palette.secondary.copy(alpha = 0.14f),
                            ),
                        ),
                    )
                    .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = PersonalFmController.modeTitle(fmState.mode),
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        current != null -> "${current.title} · ${current.artist}"
                        fmState.loading -> "正在获取推荐内容…"
                        else -> "暂时没有可展示的推荐内容。"
                    },
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(16.dp))
                Box(modifier = Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                    when {
                        current != null -> CoverArt(
                            url = current.coverUrl,
                            title = current.title,
                            modifier = Modifier.size(190.dp),
                            shape = CircleShape,
                        )
                        fmState.loading -> CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            strokeWidth = 3.dp,
                            color = palette.accent,
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = null,
                            tint = palette.textTertiary,
                            modifier = Modifier.size(84.dp),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(palette.card.copy(alpha = 0.85f))
                            .border(1.dp, palette.border.copy(alpha = 0.75f), CircleShape)
                            .clickable(enabled = current != null) { fm.dislike() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HeartBroken,
                            contentDescription = "不喜欢并跳到下一首",
                            tint = if (current != null) palette.textSecondary else palette.textTertiary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable(enabled = current != null) { fm.playOrPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (fmState.loading && !fmActive) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                Text(
                    text = PersonalFmController.poolLabel(fmState.songPoolId),
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "fmError") {
            val error = fmState.error
            if (error != null) {
                YanInlineMessage(
                    text = error,
                    actionLabel = "重试",
                    onAction = { fm.loadPreview(force = true) },
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        if (upcoming.isNotEmpty()) {
            item(key = "fmUpcomingTitle") {
                YanSectionTitle(
                    title = if (fmActive) "接下来" else "推荐预览",
                    subtitle = if (fmActive) "队列末尾会自动获取下一批推荐" else "点击任意一首开始私人 FM",
                )
            }
            itemsIndexed(
                items = upcoming,
                key = { _, pair -> "fmUpcoming:${pair.first}:${pair.second.id}" },
            ) { _, pair ->
                val (index, track) = pair
                YanSongRow(
                    track = track,
                    current = if (fmActive) playerState.current?.id == track.id else false,
                    showAlbum = true,
                    onClick = {
                        if (fmActive) {
                            playback.playAt(index)
                        } else {
                            fm.playFrom(track)
                        }
                        onOpenPlayer()
                    },
                )
            }
        }
    }
}
