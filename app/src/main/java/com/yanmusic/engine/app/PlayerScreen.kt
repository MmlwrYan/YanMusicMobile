package com.yanmusic.engine.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val PlayerWhite = Color.White
private val PlayerSecondary = Color(0xCCFFFFFF)
private val PlayerTertiary = Color(0x8AFFFFFF)

@Composable
fun PlayerScreen(
    state: PlayerSnapshot,
    library: LibrarySnapshot,
    manager: PlaybackManager,
    accent: Color,
    onBack: () -> Unit,
) {
    val current = state.current ?: return
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val favorite = library.favorites.any { it.id == current.id }
    BackHandler(enabled = queueOpen) { queueOpen = false }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        ImmersiveBackdrop(
            coverUrl = current.coverUrl,
            accent = accent,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            PlayerTopBar(
                current = current,
                favorite = favorite,
                onBack = onBack,
                onToggleFavorite = { manager.toggleFavorite(current) },
            )
            if (wide) {
                WidePlayerBody(
                    state = state,
                    current = current,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                )
            } else {
                CompactPlayerBody(
                    state = state,
                    current = current,
                    accent = accent,
                    modifier = Modifier.weight(1f),
                )
            }
            PlayerControls(
                state = state,
                manager = manager,
                accent = accent,
                wide = wide,
                onOpenQueue = { queueOpen = true },
            )
        }
        AnimatedVisibility(
            visible = queueOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            QueueOverlay(
                wide = wide,
                state = state,
                manager = manager,
                accent = accent,
                onClose = { queueOpen = false },
            )
        }
    }
}

@Composable
private fun PlayerTopBar(
    current: Track,
    favorite: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(
            icon = Icons.Rounded.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
            size = 40.dp,
            iconSize = 21.dp,
        )
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                text = "正在播放",
                color = PlayerWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            )
            Text(
                text = current.title,
                color = PlayerTertiary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlassIconButton(
            icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (favorite) "取消收藏" else "收藏",
            onClick = onToggleFavorite,
            tint = if (favorite) Color(0xFFFF5A6F) else PlayerSecondary,
            size = 40.dp,
            iconSize = 20.dp,
        )
    }
}

@Composable
private fun WidePlayerBody(
    state: PlayerSnapshot,
    current: Track,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(0.40f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, 320.dp)
                CoverArt(
                    url = current.coverUrl,
                    title = current.title,
                    modifier = Modifier
                        .size(side)
                        .shadow(26.dp, RoundedCornerShape(24.dp), clip = false),
                    shape = RoundedCornerShape(24.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = current.title,
                color = PlayerWhite,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(current.artist)
                    if (current.album.isNotBlank()) append("  ·  ${current.album}")
                },
                color = PlayerSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            PlayerQualityBadges(state = state, current = current, accent = accent)
        }
        Spacer(Modifier.width(36.dp))
        LyricPanel(
            state = state,
            current = current,
            maxLines = 9,
            modifier = Modifier.weight(0.60f).fillMaxHeight(),
        )
    }
}

@Composable
private fun CompactPlayerBody(
    state: PlayerSnapshot,
    current: Track,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val side = minOf(maxWidth * 0.82f, 282.dp)
            CoverArt(
                url = current.coverUrl,
                title = current.title,
                modifier = Modifier
                    .size(side)
                    .shadow(22.dp, RoundedCornerShape(22.dp), clip = false),
                shape = RoundedCornerShape(22.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = current.title,
            color = PlayerWhite,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append(current.artist)
                if (current.album.isNotBlank()) append("  ·  ${current.album}")
            },
            color = PlayerSecondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp),
        )
        PlayerQualityBadges(state = state, current = current, accent = accent)
        Spacer(Modifier.height(18.dp))
        LyricPanel(
            state = state,
            current = current,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PlayerQualityBadges(state: PlayerSnapshot, current: Track, accent: Color) {
    val labels = buildList {
        if (state.streamLabel.isNotBlank()) add(state.streamLabel)
        if (state.audioParamsLabel.isNotBlank()) add(state.audioParamsLabel)
        if (current.freeHint) add("匿名可播")
        if (current.isLocal && !current.localAvailable) add("本地不可用")
    }
    if (labels.isNotEmpty()) {
        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val highlighted = index == 0 && state.streamLabel.isNotBlank()
                Text(
                    text = label,
                    color = if (highlighted) accent else PlayerSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (highlighted) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.09f),
                        )
                        .border(
                            1.dp,
                            if (highlighted) accent.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.12f),
                            CircleShape,
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
    state.lastError?.let { error ->
        Text(
            text = error,
            color = Color(0xFFFF8A95),
            fontSize = 11.5.sp,
            textAlign = TextAlign.Center,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun LyricPanel(
    state: PlayerSnapshot,
    current: Track,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state.lyrics.isEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.07f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = PlayerTertiary,
                        modifier = Modifier.size(25.dp),
                    )
                }
                Text(
                    text = if (current.isLocal) "本地歌曲暂未匹配歌词" else "歌词加载中，或这首歌暂时没有歌词",
                    color = PlayerTertiary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    text = "纯音乐也可以好好听",
                    color = PlayerTertiary.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        } else {
            val active = state.lyricIndex
            val center = if (active >= 0) active else 0
            AnimatedContent(
                targetState = center,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(220)) },
                label = "lyricWindow",
            ) { lyricCenter ->
                val half = maxLines / 2
                val from = max(0, lyricCenter - half)
                val to = min(state.lyrics.lastIndex, from + maxLines - 1)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (maxLines > 5) 13.dp else 9.dp),
                ) {
                    for (index in from..to) {
                        val line = state.lyrics[index]
                        val distance = abs(index - lyricCenter)
                        val isActive = distance == 0
                        val alpha = when (distance) {
                            0 -> 1f
                            1 -> 0.70f
                            2 -> 0.44f
                            3 -> 0.26f
                            4 -> 0.15f
                            else -> 0.09f
                        }
                        Text(
                            text = line.text,
                            color = PlayerWhite.copy(alpha = alpha),
                            fontSize = if (isActive) (if (maxLines > 5) 23.sp else 18.sp) else (if (maxLines > 5) 16.sp else 13.5.sp),
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            lineHeight = if (isActive) 31.sp else 23.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControls(
    state: PlayerSnapshot,
    manager: PlaybackManager,
    accent: Color,
    wide: Boolean,
    onOpenQueue: () -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    val dragFraction = remember { mutableFloatStateOf(0f) }
    val actualFraction = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val sliderValue = if (dragging) dragFraction.floatValue else actualFraction
    val shownPosition = if (dragging) (state.durationMs * dragFraction.floatValue).toLong() else state.positionMs
    val modeIcon: ImageVector = when (state.mode) {
        PlayMode.LIST_LOOP -> Icons.Rounded.Repeat
        PlayMode.SINGLE_LOOP -> Icons.Rounded.RepeatOne
        PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.36f)),
                ),
            )
            .padding(
                start = if (wide) 56.dp else 22.dp,
                end = if (wide) 56.dp else 22.dp,
                top = 2.dp,
                bottom = if (wide) 14.dp else 10.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDuration(shownPosition),
                color = PlayerTertiary,
                fontSize = 11.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.width(46.dp),
            )
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    dragFraction.floatValue = it
                },
                onValueChangeFinished = {
                    if (dragging) {
                        manager.seekToFraction(dragFraction.floatValue)
                        dragging = false
                    }
                },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).height(34.dp),
            )
            Text(
                text = formatDuration(state.durationMs),
                color = PlayerTertiary,
                fontSize = 11.sp,
                modifier = Modifier.width(46.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerIconControl(
                icon = modeIcon,
                contentDescription = "播放模式：${state.mode.label}",
                onClick = { manager.cycleMode() },
                tint = PlayerSecondary,
            )
            PlayerIconControl(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                onClick = { manager.previous() },
                tint = PlayerWhite,
                size = 48.dp,
                iconSize = 32.dp,
            )
            Box(
                modifier = Modifier
                    .size(if (wide) 62.dp else 58.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                    .clickable { manager.togglePlayback() },
                contentAlignment = Alignment.Center,
            ) {
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(25.dp),
                        strokeWidth = 2.dp,
                        color = accent,
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "暂停" else "播放",
                        tint = PlayerWhite,
                        modifier = Modifier.size(if (wide) 34.dp else 31.dp),
                    )
                }
            }
            PlayerIconControl(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                onClick = { manager.next() },
                tint = PlayerWhite,
                size = 48.dp,
                iconSize = 32.dp,
            )
            PlayerIconControl(
                icon = Icons.Rounded.QueueMusic,
                contentDescription = "播放队列",
                onClick = onOpenQueue,
                tint = PlayerSecondary,
            )
        }
    }
}

@Composable
private fun PlayerIconControl(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color,
    size: androidx.compose.ui.unit.Dp = 42.dp,
    iconSize: androidx.compose.ui.unit.Dp = 23.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun QueueOverlay(
    wide: Boolean,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    accent: Color,
    onClose: () -> Unit,
) {
    val shape = if (wide) {
        RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    } else {
        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.50f))
                .pointerInput(Unit) { detectTapGestures { onClose() } },
        )
        Column(
            modifier = Modifier
                .then(
                    if (wide) {
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(372.dp)
                    } else {
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.72f)
                    },
                )
                .clip(shape)
                .background(Color(0xF21C1D23))
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(start = 14.dp, end = 14.dp, top = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "播放队列",
                        color = PlayerWhite,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${state.queue.size} 首 · ${state.mode.label}",
                        color = PlayerTertiary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            manager.clearQueue()
                            onClose()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "清空",
                        color = Color(0xFFFF8A95),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.width(4.dp))
                GlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "收起播放队列",
                    onClick = onClose,
                    size = 36.dp,
                    iconSize = 18.dp,
                )
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(
                    items = state.queue,
                    key = { index, track -> "queue:$index:${track.id}" },
                ) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (index == state.currentIndex) accent.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                manager.playQueue(state.queue, index)
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverArt(
                            url = track.coverUrl,
                            title = track.title,
                            modifier = Modifier.size(42.dp),
                            shape = RoundedCornerShape(10.dp),
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                text = track.title,
                                color = if (index == state.currentIndex) accent else PlayerWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = PlayerTertiary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        IconButton(
                            onClick = { manager.removeFromQueue(index) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "从队列移除《${track.title}》",
                                tint = PlayerTertiary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
