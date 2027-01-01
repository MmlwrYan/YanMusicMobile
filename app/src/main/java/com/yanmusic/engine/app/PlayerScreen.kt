package com.yanmusic.engine.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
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
    coverAccent: Color,
    onBack: () -> Unit,
) {
    val reducedMotion = LocalReduceMotion.current
    val current = state.current ?: return
    val globalFont by manager.globalFont.collectAsState()
    val lyricFont by manager.lyricFont.collectAsState()
    val lyricFontFamily = AppFont.resolveLyricFont(globalFont, lyricFont)
    val showLyricTranslation by manager.showLyricTranslation.collectAsState()
    val showLyricRomanization by manager.showLyricRomanization.collectAsState()
    val lyricFontScale by manager.lyricFontScale.collectAsState()
    val lyricFontWeightIndex by manager.lyricFontWeightIndex.collectAsState()
    val lyricPageBackgroundBlur by manager.lyricPageBackgroundBlur.collectAsState()
    val lyricPageBackgroundRhythm by manager.lyricPageBackgroundRhythm.collectAsState()
    val lyricPlayedColor by manager.lyricPlayedColor.collectAsState()
    val lyricUnplayedColor by manager.lyricUnplayedColor.collectAsState()
    val lyricFilterEnabled by manager.lyricFilterEnabled.collectAsState()
    val lyricFilterPattern by manager.lyricFilterPattern.collectAsState()
    val playedColor = LyricDisplaySettings.resolveColor(
        lyricPlayedColor,
        coverAccent,
        LyricDisplaySettings.DEFAULT_PLAYED_COLOR,
    )
    val unplayedColor = LyricDisplaySettings.resolveColor(
        lyricUnplayedColor,
        coverAccent,
        LyricDisplaySettings.DEFAULT_UNPLAYED_COLOR,
    )
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val favorite = library.favorites.any { it.id == current.id }
    BackHandler(enabled = queueOpen) { queueOpen = false }
    LaunchedEffect(current.id, current.hash, current.durationMs) {
        manager.ensureLyricsForCurrent()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 宽屏但很矮的窗口（横屏小设备）继续用可滚动单列，避免封面/标题挤出歌词或控制区。
        val wide = maxWidth >= 840.dp && maxHeight >= 560.dp
        val compactCoverMax = if (maxHeight < 600.dp) 176.dp else 282.dp
        ImmersiveBackdrop(
            coverUrl = current.coverUrl,
            accent = accent,
            modifier = Modifier.matchParentSize(),
            coverBlur = lyricPageBackgroundBlur,
            backgroundRhythm = lyricPageBackgroundRhythm,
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
                onRetryLyrics = { manager.retryLyrics() },
                onClearLyricCache = { manager.clearLyricCache() },
            )
            if (wide) {
                WidePlayerBody(
                    state = state,
                    current = current,
                    accent = accent,
                    lyricFontFamily = lyricFontFamily,
                    showLyricTranslation = showLyricTranslation,
                    showLyricRomanization = showLyricRomanization,
                    lyricFontScale = lyricFontScale,
                    lyricFontWeightIndex = lyricFontWeightIndex,
                    playedColor = playedColor,
                    unplayedColor = unplayedColor,
                    lyricFilterEnabled = lyricFilterEnabled,
                    lyricFilterPattern = lyricFilterPattern,
                    onRetryLyrics = { manager.retryLyrics() },
                    onRetryPlayback = { manager.retryCurrent() },
                    modifier = Modifier.weight(1f),
                )
            } else {
                CompactPlayerBody(
                    state = state,
                    current = current,
                    accent = accent,
                    lyricFontFamily = lyricFontFamily,
                    showLyricTranslation = showLyricTranslation,
                    showLyricRomanization = showLyricRomanization,
                    lyricFontScale = lyricFontScale,
                    lyricFontWeightIndex = lyricFontWeightIndex,
                    playedColor = playedColor,
                    unplayedColor = unplayedColor,
                    lyricFilterEnabled = lyricFilterEnabled,
                    lyricFilterPattern = lyricFilterPattern,
                    compactCoverMax = compactCoverMax,
                    onRetryLyrics = { manager.retryLyrics() },
                    onRetryPlayback = { manager.retryCurrent() },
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
            enter = fadeIn(tween(if (reducedMotion) 0 else 180)),
            exit = fadeOut(tween(if (reducedMotion) 0 else 160)),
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
    onRetryLyrics: () -> Unit,
    onClearLyricCache: () -> Unit,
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
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            GlassIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = "更多播放操作",
                onClick = { menuOpen = true },
                size = 40.dp,
                iconSize = 20.dp,
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                DropdownMenuItem(
                    text = { Text("重新加载歌词", fontSize = 14.sp) },
                    onClick = {
                        menuOpen = false
                        onRetryLyrics()
                    },
                )
                DropdownMenuItem(
                    text = { Text("清理歌词缓存", fontSize = 14.sp) },
                    onClick = {
                        menuOpen = false
                        onClearLyricCache()
                    },
                )
            }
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
    lyricFontFamily: FontFamily,
    showLyricTranslation: Boolean,
    showLyricRomanization: Boolean,
    lyricFontScale: Float,
    lyricFontWeightIndex: Int,
    playedColor: Color,
    unplayedColor: Color,
    lyricFilterEnabled: Boolean,
    lyricFilterPattern: String,
    onRetryLyrics: () -> Unit,
    onRetryPlayback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(0.40f)
                // 错误说明和重试按钮出现时左侧内容会变高；允许在列内滚动，保证任何窗口高度下
                // 都不会压到下方进度条/播放控制，也不会把重试按钮藏到控制区后面。
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val hasStatus = state.lastError != null || state.waitingForNetwork
                val side = minOf(maxWidth, if (hasStatus) 248.dp else 320.dp)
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
                lineHeight = 32.sp,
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
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            PlayerQualityBadges(
                state = state,
                current = current,
                accent = accent,
                onRetryPlayback = onRetryPlayback,
            )
        }
        Spacer(Modifier.width(36.dp))
        LyricPanel(
            state = state,
            current = current,
            maxLines = 9,
            fontFamily = lyricFontFamily,
            showTranslation = showLyricTranslation,
            showRomanization = showLyricRomanization,
            fontScale = lyricFontScale,
            fontWeightIndex = lyricFontWeightIndex,
            playedColor = playedColor,
            unplayedColor = unplayedColor,
            filterEnabled = lyricFilterEnabled,
            filterPattern = lyricFilterPattern,
            onRetryLyrics = onRetryLyrics,
            modifier = Modifier.weight(0.60f).fillMaxHeight(),
        )
    }
}

@Composable
private fun CompactPlayerBody(
    state: PlayerSnapshot,
    current: Track,
    accent: Color,
    lyricFontFamily: FontFamily,
    showLyricTranslation: Boolean,
    showLyricRomanization: Boolean,
    lyricFontScale: Float,
    lyricFontWeightIndex: Int,
    playedColor: Color,
    unplayedColor: Color,
    lyricFilterEnabled: Boolean,
    lyricFilterPattern: String,
    compactCoverMax: androidx.compose.ui.unit.Dp,
    onRetryLyrics: () -> Unit,
    onRetryPlayback: () -> Unit,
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
            val side = minOf(maxWidth * 0.82f, compactCoverMax)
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
            lineHeight = 27.sp,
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
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp),
        )
        PlayerQualityBadges(
            state = state,
            current = current,
            accent = accent,
            onRetryPlayback = onRetryPlayback,
        )
        Spacer(Modifier.height(18.dp))
        LyricPanel(
            state = state,
            current = current,
            maxLines = 5,
            fontFamily = lyricFontFamily,
            showTranslation = showLyricTranslation,
            showRomanization = showLyricRomanization,
            fontScale = lyricFontScale,
            fontWeightIndex = lyricFontWeightIndex,
            playedColor = playedColor,
            unplayedColor = unplayedColor,
            filterEnabled = lyricFilterEnabled,
            filterPattern = lyricFilterPattern,
            onRetryLyrics = onRetryLyrics,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PlayerQualityBadges(
    state: PlayerSnapshot,
    current: Track,
    accent: Color,
    onRetryPlayback: () -> Unit,
) {
    val labels = buildList {
        if (state.streamLabel.isNotBlank()) add(state.streamLabel)
        if (state.audioParamsLabel.isNotBlank()) add(state.audioParamsLabel)
        if (current.freeHint) add("匿名可播")
        if (current.isLocal && !current.localAvailable) add("本地不可用")
        if (state.waitingForNetwork) add("等待网络")
        else if (!state.networkAvailable) add("当前离线")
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
    if (state.lastError != null || state.waitingForNetwork) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp),
        ) {
            val title = when {
                state.waitingForNetwork -> "等待网络恢复"
                state.errorKind != null -> state.errorKind.label
                else -> "播放提示"
            }
            Text(
                text = title,
                color = Color(0xFFFFC6CC),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            state.lastError?.let { error ->
                Text(
                    text = error,
                    color = Color(0xFFFF8A95),
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            state.errorHint?.let { hint ->
                Text(
                    text = "下一步：$hint",
                    color = PlayerSecondary,
                    fontSize = 10.5.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (state.retryCount > 0 && !state.waitingForNetwork) {
                Text(
                    text = "本曲已重试 ${state.retryCount}/${PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK} 次",
                    color = PlayerTertiary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (!state.waitingForNetwork && !state.isBuffering && state.errorKind != null) {
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable(onClick = onRetryPlayback)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "重试播放",
                        color = PlayerWhite,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricPanel(
    state: PlayerSnapshot,
    current: Track,
    maxLines: Int,
    fontFamily: FontFamily,
    showTranslation: Boolean,
    showRomanization: Boolean,
    fontScale: Float,
    fontWeightIndex: Int,
    playedColor: Color,
    unplayedColor: Color,
    filterEnabled: Boolean,
    filterPattern: String,
    onRetryLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state.lyrics.isNotEmpty()) {
            LyricWindow(
                state = state,
                maxLines = maxLines,
                fontFamily = fontFamily,
                showTranslation = showTranslation,
                showRomanization = showRomanization,
                fontScale = fontScale,
                fontWeightIndex = fontWeightIndex,
                playedColor = playedColor,
                unplayedColor = unplayedColor,
                filterEnabled = filterEnabled,
                filterPattern = filterPattern,
            )
        } else {
            when (state.lyricState) {
                LyricLoadState.IDLE, LyricLoadState.LOADING -> LyricStatus(
                    title = "歌词加载中",
                    subtitle = "不影响播放，可继续操作",
                    loading = true,
                )
                LyricLoadState.INSTRUMENTAL -> LyricStatus(
                    icon = Icons.Rounded.MusicNote,
                    title = "纯音乐，请欣赏",
                    subtitle = "这首歌没有歌词",
                )
                LyricLoadState.FAILED -> LyricStatus(
                    icon = Icons.Rounded.Lyrics,
                    title = "歌词加载失败",
                    subtitle = "不影响播放，可以稍后重试",
                    actionLabel = "重试歌词",
                    onAction = onRetryLyrics,
                )
                LyricLoadState.EMPTY, LyricLoadState.LOADED -> if (current.isLocal) {
                    LyricStatus(
                        icon = Icons.Rounded.Lyrics,
                        title = "本地歌曲暂未匹配歌词",
                        subtitle = "本地文件不请求在线歌词",
                    )
                } else {
                    LyricStatus(
                        icon = Icons.Rounded.Lyrics,
                        title = "暂未找到匹配的歌词",
                        subtitle = "可以继续听歌，或重新加载歌词",
                        actionLabel = "重新加载歌词",
                        onAction = onRetryLyrics,
                    )
                }
            }
        }
    }
}

/**
 * 只展示当前高亮行附近的若干行；有翻译时减少可见行数，避免翻译把小屏控制区挤掉。
 * 高亮索引只读 [PlayerSnapshot.lyricIndex]（由 tick/seek 基于播放位置计算），这里不请求网络。
 */
@Composable
private fun LyricWindow(
    state: PlayerSnapshot,
    maxLines: Int,
    fontFamily: FontFamily,
    showTranslation: Boolean,
    showRomanization: Boolean,
    fontScale: Float,
    fontWeightIndex: Int,
    playedColor: Color,
    unplayedColor: Color,
    filterEnabled: Boolean,
    filterPattern: String,
) {
    val lines = state.lyrics
    val roomy = maxLines > 5
    val scale = LyricDisplaySettings.normalizeScale(fontScale)
    val lyricWeight = LyricDisplaySettings.fontWeight(fontWeightIndex)
    val visibleIndices = remember(lines, filterEnabled, filterPattern) {
        LyricFilter.visibleIndices(lines, filterEnabled, filterPattern)
    }
    val displayLines = visibleIndices.map { lines[it] }
    val hasSecondary = (showTranslation && displayLines.any { it.translation.isNotBlank() }) ||
        (showRomanization && displayLines.any { it.romanized.isNotBlank() })
    val actualActive = state.lyricIndex.takeIf { it in lines.indices }
    val resolvedActiveLine = if (actualActive != null) {
        LyricFilter.resolveActiveLineIndex(visibleIndices, actualActive)
    } else {
        -1
    }
    val active = if (resolvedActiveLine >= 0) visibleIndices.indexOf(resolvedActiveLine) else -1
    val visibleCount = if (hasSecondary) {
        if (roomy) 5 else 3
    } else {
        maxLines
    }.coerceAtMost(maxLines)
    if (displayLines.isEmpty()) {
        Text(
            text = "现有歌词均被过滤表达式隐藏",
            color = unplayedColor.copy(alpha = 0.6f),
            fontFamily = fontFamily,
            fontSize = (if (roomy) 15f else 13f).times(scale).sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        return
    }
    val center = if (active >= 0) active else 0
    val halfBefore = (visibleCount - 1) / 2
    val maxFrom = (displayLines.size - visibleCount).coerceAtLeast(0)
    val from = (center - halfBefore).coerceIn(0, maxFrom)
    val to = min(displayLines.lastIndex, from + visibleCount - 1)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (roomy) 10.dp else 7.dp),
    ) {
        for (index in from..to) {
            val line = displayLines[index]
            val isActive = active >= 0 && index == active
            val distance = if (active >= 0) abs(index - active) else index + 1
            val alpha = when {
                isActive -> 1f
                distance == 1 -> 0.70f
                distance == 2 -> 0.44f
                distance == 3 -> 0.26f
                else -> 0.13f
            }
            val showRoman = showRomanization && line.romanized.isNotBlank()
            val showTrans = showTranslation && line.translation.isNotBlank()
            val secondaryBase = if (isActive) playedColor else unplayedColor
            val secondaryWeight = if (isActive) {
                FontWeight(maxOf(500, lyricWeight.weight - 200))
            } else {
                FontWeight.Normal
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            ) {
                if (line.text.isNotBlank()) {
                    val useCharacters = isActive && line.characters.isNotEmpty() &&
                        line.characters.joinToString("") { it.text } == line.text
                    val mainText = if (useCharacters) {
                        buildAnnotatedString {
                            line.characters.forEach { character ->
                                val characterColor = if (state.positionMs >= character.startMs) {
                                    playedColor
                                } else {
                                    unplayedColor.copy(alpha = alpha)
                                }
                                withStyle(SpanStyle(color = characterColor)) {
                                    append(character.text)
                                }
                            }
                        }
                    } else {
                        AnnotatedString(line.text)
                    }
                    Text(
                        text = mainText,
                        color = (if (isActive && !useCharacters) playedColor else unplayedColor)
                            .copy(alpha = alpha),
                        fontFamily = fontFamily,
                        fontSize = if (isActive) {
                            (if (roomy) 23f else 18f).times(scale).sp
                        } else {
                            (if (roomy) 16f else 13.5f).times(scale).sp
                        },
                        fontWeight = lyricWeight,
                        textAlign = TextAlign.Center,
                        lineHeight = (if (isActive) {
                            if (roomy) 31f else 23f
                        } else {
                            if (roomy) 23f else 19f
                        }).times(scale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showRoman) {
                    Text(
                        text = line.romanized,
                        color = secondaryBase.copy(
                            alpha = if (isActive) 0.70f else (alpha * 0.70f).coerceIn(0f, 1f),
                        ),
                        fontFamily = fontFamily,
                        fontSize = (if (isActive) {
                            if (roomy) 14f else 12.5f
                        } else {
                            if (roomy) 12f else 11f
                        }).times(scale).sp,
                        fontWeight = secondaryWeight,
                        textAlign = TextAlign.Center,
                        lineHeight = (if (roomy) 20f else 17f).times(scale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                if (showTrans) {
                    val translationOpacity = if (showRoman) 0.55f else 0.70f
                    Text(
                        text = line.translation,
                        color = secondaryBase.copy(
                            alpha = if (isActive) {
                                translationOpacity
                            } else {
                                (alpha * translationOpacity).coerceIn(0f, 1f)
                            },
                        ),
                        fontFamily = fontFamily,
                        fontSize = (if (isActive) {
                            if (roomy) 14f else 12.5f
                        } else {
                            if (roomy) 12f else 11f
                        }).times(scale).sp,
                        fontWeight = secondaryWeight,
                        textAlign = TextAlign.Center,
                        lineHeight = (if (roomy) 20f else 17f).times(scale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricStatus(
    title: String,
    subtitle: String,
    icon: ImageVector = Icons.Rounded.Lyrics,
    loading: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = PlayerSecondary,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PlayerTertiary,
                    modifier = Modifier.size(25.dp),
                )
            }
        }
        Text(
            text = title,
            color = PlayerTertiary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            text = subtitle,
            color = PlayerTertiary.copy(alpha = 0.68f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 5.dp),
        )
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    color = PlayerWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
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
                        manager.userSeekToFraction(dragFraction.floatValue)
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
                onClick = { manager.userPrevious() },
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
                    .clickable { manager.userTogglePlayback() },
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
                onClick = { manager.userNext() },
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
    val listState = rememberLazyListState()
    LaunchedEffect(state.currentIndex, state.queue.size) {
        if (state.queue.isNotEmpty()) {
            listState.scrollToItem((state.currentIndex - 1).coerceIn(0, state.queue.lastIndex))
        }
    }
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
                state = listState,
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
                                manager.userPlayAt(index)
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
