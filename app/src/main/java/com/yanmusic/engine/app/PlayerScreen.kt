package com.yanmusic.engine.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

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
    var popover by remember { mutableStateOf<PlayerPopover?>(null) }
    var lastPopover by remember { mutableStateOf(PlayerPopover.SPEED) }
    var controlsHeightPx by remember { mutableIntStateOf(0) }
    val controlsHeightDp = with(LocalDensity.current) { controlsHeightPx.toDp() }
    val favorite = library.favorites.any { it.id == current.id }
    BackHandler(enabled = popover != null) { popover = null }
    BackHandler(enabled = queueOpen) { queueOpen = false }
    LaunchedEffect(current.id, current.hash, current.durationMs) {
        manager.ensureLyricsForCurrent()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 宽屏但很矮的窗口（横屏小设备）继续用可滚动单列，避免封面/标题挤出歌词或控制区。
        val wide = maxWidth >= 840.dp && maxHeight >= 560.dp
        val compactCoverMax = if (maxHeight < 600.dp) 176.dp else 282.dp
        val compactLyricHeight = if (maxHeight < 600.dp) 240.dp else 320.dp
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
                    onSeekLyric = { manager.seekToMs(it) },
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
                    lyricHeight = compactLyricHeight,
                    onRetryLyrics = { manager.retryLyrics() },
                    onRetryPlayback = { manager.retryCurrent() },
                    onSeekLyric = { manager.seekToMs(it) },
                    modifier = Modifier.weight(1f),
                )
            }
            PlayerControls(
                state = state,
                manager = manager,
                accent = accent,
                wide = wide,
                onOpenPopover = { target ->
                    lastPopover = target
                    popover = target
                },
                onOpenQueue = { queueOpen = true },
                modifier = Modifier.onSizeChanged { controlsHeightPx = it.height },
            )
        }
        AnimatedVisibility(
            visible = popover != null,
            enter = fadeIn(tween(if (reducedMotion) 0 else 160)),
            exit = fadeOut(tween(if (reducedMotion) 0 else 140)),
            modifier = Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            PlayerPopoverOverlay(
                popover = lastPopover,
                state = state,
                manager = manager,
                accent = accent,
                bottomPadding = controlsHeightDp + 6.dp,
                onDismiss = { popover = null },
                panelModifier = Modifier.animateEnterExit(
                    enter = fadeIn(tween(140)) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(180, easing = YanMotion.Easing),
                    ),
                    exit = fadeOut(tween(120)) + scaleOut(
                        targetScale = 0.96f,
                        animationSpec = tween(140, easing = YanMotion.Easing),
                    ),
                ),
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
            icon = TablerIcons.ChevronDown,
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
                icon = TablerIcons.DotsVertical,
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
            icon = if (favorite) TablerIcons.HeartFilled else TablerIcons.Heart,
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
    onSeekLyric: (Long) -> Unit,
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
            roomy = true,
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
            onSeekLyric = onSeekLyric,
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
    lyricHeight: Dp,
    onRetryLyrics: () -> Unit,
    onRetryPlayback: () -> Unit,
    onSeekLyric: (Long) -> Unit,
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
            roomy = false,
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
            onSeekLyric = onSeekLyric,
            modifier = Modifier.fillMaxWidth().height(lyricHeight),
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
    roomy: Boolean,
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
    onSeekLyric: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state.lyrics.isNotEmpty()) {
            LyricWindow(
                state = state,
                roomy = roomy,
                fontFamily = fontFamily,
                showTranslation = showTranslation,
                showRomanization = showRomanization,
                fontScale = fontScale,
                fontWeightIndex = fontWeightIndex,
                playedColor = playedColor,
                unplayedColor = unplayedColor,
                filterEnabled = filterEnabled,
                filterPattern = filterPattern,
                onSeekLyric = onSeekLyric,
            )
        } else {
            when (state.lyricState) {
                LyricLoadState.IDLE, LyricLoadState.LOADING -> LyricStatus(
                    title = "歌词加载中",
                    subtitle = "不影响播放，可继续操作",
                    loading = true,
                )
                LyricLoadState.INSTRUMENTAL -> LyricStatus(
                    icon = TablerIcons.Music,
                    title = "纯音乐，请欣赏",
                    subtitle = "这首歌没有歌词",
                )
                LyricLoadState.FAILED -> LyricStatus(
                    icon = TablerIcons.AlertTriangle,
                    title = "歌词加载失败",
                    subtitle = "不影响播放，可以稍后重试",
                    actionLabel = "重试歌词",
                    onAction = onRetryLyrics,
                )
                LyricLoadState.EMPTY, LyricLoadState.LOADED -> if (current.isLocal) {
                    LyricStatus(
                        icon = TablerIcons.Music,
                        title = "本地歌曲暂未匹配歌词",
                        subtitle = "本地文件不请求在线歌词",
                    )
                } else {
                    LyricStatus(
                        icon = TablerIcons.MusicOff,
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
 * 歌词滚动区：当前行居中、上下渐隐、字号与行距对齐桌面端 `LyricScroller.vue`（默认 1.5rem 主歌词、
 * 1.2rem 副歌词、行间 16px×2、非当前行 0.6 透明度 + 0.97 缩放、0.26s 过渡）。
 * 当前行逐字进度由帧时钟推进，每个字按自身起止时间做从左到右的 Color Wiping，
 * 不再跟随 250ms 的进度刷新点逐字跳色；点击任意一行可跳转到该行。
 */
@Composable
private fun LyricWindow(
    state: PlayerSnapshot,
    roomy: Boolean,
    fontFamily: FontFamily,
    showTranslation: Boolean,
    showRomanization: Boolean,
    fontScale: Float,
    fontWeightIndex: Int,
    playedColor: Color,
    unplayedColor: Color,
    filterEnabled: Boolean,
    filterPattern: String,
    onSeekLyric: (Long) -> Unit,
) {
    val lines = state.lyrics
    val scale = LyricDisplaySettings.normalizeScale(fontScale)
    val lyricWeight = LyricDisplaySettings.fontWeight(fontWeightIndex)
    val visibleIndices = remember(lines, filterEnabled, filterPattern) {
        LyricFilter.visibleIndices(lines, filterEnabled, filterPattern)
    }
    val displayLines = remember(lines, visibleIndices) { visibleIndices.map { lines[it] } }
    val activeOriginalIndex = state.lyricIndex.takeIf { it in lines.indices }
    val resolvedActiveLine = if (activeOriginalIndex != null) {
        LyricFilter.resolveActiveLineIndex(visibleIndices, activeOriginalIndex)
    } else {
        -1
    }
    val active = if (resolvedActiveLine >= 0) visibleIndices.indexOf(resolvedActiveLine) else -1
    val positionState = rememberLyricPositionState(state, state.current?.id.orEmpty())

    if (displayLines.isEmpty()) {
        Text(
            text = "现有歌词均被过滤表达式隐藏",
            color = unplayedColor.copy(alpha = 0.6f),
            fontFamily = fontFamily,
            fontSize = (if (roomy) 17f else 14f).times(scale).sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        return
    }

    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val activeSize = (if (roomy) 30f else 24f).times(scale).sp
    val idleSize = (if (roomy) 22f else 18f).times(scale).sp
    val activeLineHeight = (if (roomy) 39f else 32f).times(scale).sp
    val idleLineHeight = (if (roomy) 29f else 24f).times(scale).sp
    val secondaryActiveSize = (if (roomy) 17f else 14.5f).times(scale).sp
    val secondaryIdleSize = (if (roomy) 15f else 12.5f).times(scale).sp
    val secondaryActiveLineHeight = (if (roomy) 24f else 20f).times(scale).sp
    val secondaryIdleLineHeight = (if (roomy) 21f else 18f).times(scale).sp
    val rowVertical = if (roomy) 15.dp else 11.dp
    val fallbackRowHeight = if (roomy) 96.dp else 76.dp

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportHeightPx = with(density) { maxHeight.roundToPx() }
        val maxTextWidthPx = with(density) { (maxWidth - 40.dp).coerceAtLeast(80.dp).roundToPx() }
        val listState = rememberLazyListState()
        val itemHeights = remember(lines) { mutableStateMapOf<Int, Int>() }
        val activeHeight = itemHeights[active] ?: 0
        LaunchedEffect(active, viewportHeightPx, activeHeight, displayLines.size) {
            if (viewportHeightPx <= 0) return@LaunchedEffect
            if (active >= 0) {
                val rowHeight = if (activeHeight > 0) activeHeight else with(density) { fallbackRowHeight.roundToPx() }
                // contentPadding 为半屏高，滚动 offset 取行高的一半即可让当前行垂直居中。
                listState.animateScrollToItem(active, scrollOffset = rowHeight / 2)
            } else {
                listState.scrollToItem(0)
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.14f to Color.Black,
                            0.86f to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
            contentPadding = PaddingValues(
                vertical = with(density) { (viewportHeightPx / 2).toDp() },
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(displayLines) { index, line ->
                val isActive = active >= 0 && index == active
                val lineAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.62f,
                    animationSpec = tween(if (reduceMotion) 0 else 260, easing = YanMotion.Easing),
                    label = "lyricAlpha",
                )
                val lineScale by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.97f,
                    animationSpec = tween(if (reduceMotion) 0 else 260, easing = YanMotion.Easing),
                    label = "lyricScale",
                )
                val lineColor by animateColorAsState(
                    targetValue = if (isActive) playedColor else unplayedColor,
                    animationSpec = tween(if (reduceMotion) 0 else 260, easing = YanMotion.Easing),
                    label = "lyricColor",
                )
                val nextLineStartMs = displayLines.getOrNull(index + 1)?.timeMs ?: Long.MAX_VALUE
                LyricRow(
                    line = line,
                    isActive = isActive,
                    positionState = positionState,
                    nextLineStartMs = nextLineStartMs,
                    fontFamily = fontFamily,
                    lyricWeight = lyricWeight,
                    activeSize = activeSize,
                    idleSize = idleSize,
                    activeLineHeight = activeLineHeight,
                    idleLineHeight = idleLineHeight,
                    secondaryActiveSize = secondaryActiveSize,
                    secondaryIdleSize = secondaryIdleSize,
                    secondaryActiveLineHeight = secondaryActiveLineHeight,
                    secondaryIdleLineHeight = secondaryIdleLineHeight,
                    rowVertical = rowVertical,
                    maxTextWidthPx = maxTextWidthPx,
                    playedColor = playedColor,
                    unplayedColor = unplayedColor,
                    lineColor = lineColor,
                    lineAlpha = lineAlpha,
                    lineScale = lineScale,
                    showTranslation = showTranslation,
                    showRomanization = showRomanization,
                    onSeek = { onSeekLyric(line.timeMs) },
                    onHeightChanged = { height ->
                        if (itemHeights[index] != height) itemHeights[index] = height
                    },
                )
            }
        }
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    isActive: Boolean,
    positionState: State<Long>,
    nextLineStartMs: Long,
    fontFamily: FontFamily,
    lyricWeight: FontWeight,
    activeSize: TextUnit,
    idleSize: TextUnit,
    activeLineHeight: TextUnit,
    idleLineHeight: TextUnit,
    secondaryActiveSize: TextUnit,
    secondaryIdleSize: TextUnit,
    secondaryActiveLineHeight: TextUnit,
    secondaryIdleLineHeight: TextUnit,
    rowVertical: Dp,
    maxTextWidthPx: Int,
    playedColor: Color,
    unplayedColor: Color,
    lineColor: Color,
    lineAlpha: Float,
    lineScale: Float,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onSeek: () -> Unit,
    onHeightChanged: (Int) -> Unit,
) {
    val showRoman = showRomanization && line.romanized.isNotBlank()
    val showTrans = showTranslation && line.translation.isNotBlank()
    val isYrc = line.characters.size > 1 &&
        line.characters.joinToString("") { it.text } == line.text
    val mainSize = if (isActive) activeSize else idleSize
    val mainLineHeight = if (isActive) activeLineHeight else idleLineHeight
    val secondarySize = if (isActive) secondaryActiveSize else secondaryIdleSize
    val secondaryLineHeight = if (isActive) secondaryActiveLineHeight else secondaryIdleLineHeight
    val secondaryWeight = if (isActive) {
        FontWeight(maxOf(500, lyricWeight.weight - 200))
    } else {
        FontWeight.Normal
    }
    val karaokeStyle = remember(fontFamily, lyricWeight, mainSize, mainLineHeight) {
        TextStyle(
            color = Color.Unspecified,
            fontFamily = fontFamily,
            fontWeight = lyricWeight,
            fontSize = mainSize,
            lineHeight = mainLineHeight,
            textAlign = TextAlign.Center,
        )
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { onHeightChanged(it.height) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSeek,
            )
            .padding(horizontal = 20.dp, vertical = rowVertical)
            .graphicsLayer {
                alpha = lineAlpha
                scaleX = lineScale
                scaleY = lineScale
            },
    ) {
        if (line.text.isNotBlank()) {
            if (isActive && isYrc) {
                KaraokeLyricLine(
                    line = line,
                    positionState = positionState,
                    nextLineStartMs = nextLineStartMs,
                    style = karaokeStyle,
                    maxWidthPx = maxTextWidthPx,
                    playedColor = playedColor,
                    unplayedColor = unplayedColor,
                )
            } else {
                Text(
                    text = line.text,
                    color = lineColor,
                    fontFamily = fontFamily,
                    fontWeight = lyricWeight,
                    fontSize = mainSize,
                    lineHeight = mainLineHeight,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (showRoman) {
            Text(
                text = line.romanized,
                color = (if (isActive && !isYrc) lineColor else unplayedColor).copy(alpha = 0.70f),
                fontFamily = fontFamily,
                fontWeight = secondaryWeight,
                fontSize = secondarySize,
                lineHeight = secondaryLineHeight,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        if (showTrans) {
            val translationAlpha = if (showRoman) 0.55f else 0.70f
            Text(
                text = line.translation,
                color = (if (isActive && !isYrc) lineColor else unplayedColor).copy(alpha = translationAlpha),
                fontFamily = fontFamily,
                fontWeight = secondaryWeight,
                fontSize = secondarySize,
                lineHeight = secondaryLineHeight,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

/**
 * 当前行逐字歌词（KRC/YRC）：整行只测量一次，未播文字先按未播色绘制，再按每个字的起止时间
 * 计算进度，用 clipRect 从左到右裁出已播区域并叠绘已播色，形成连续的 Color Wiping。
 * 已完成的字符合并为一次裁剪（0 → 最远已播字符右边界），每帧只多绘制一次整行。
 */
@Composable
private fun KaraokeLyricLine(
    line: LyricLine,
    positionState: State<Long>,
    nextLineStartMs: Long,
    style: TextStyle,
    maxWidthPx: Int,
    playedColor: Color,
    unplayedColor: Color,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layout = remember(line, style, maxWidthPx) {
        measurer.measure(
            text = AnnotatedString(line.text),
            style = style,
            overflow = TextOverflow.Ellipsis,
            softWrap = true,
            maxLines = 3,
            constraints = Constraints(maxWidth = maxWidthPx.coerceAtLeast(1)),
        )
    }
    val windows = remember(layout, line, nextLineStartMs) {
        buildLyricCharWindows(line, layout, nextLineStartMs)
    }
    val positionMs = positionState.value
    val widthDp = with(density) { layout.size.width.toDp() }
    val heightDp = with(density) { layout.size.height.toDp() }
    Canvas(modifier = Modifier.size(widthDp, heightDp)) {
        drawText(layout, color = unplayedColor)
        var furthest = -1
        var furthestProgress = 0f
        for (index in windows.indices) {
            val window = windows[index]
            val progress = when {
                positionMs >= window.endMs -> 1f
                positionMs <= window.startMs -> 0f
                window.endMs <= window.startMs -> 1f
                else -> (positionMs - window.startMs).toFloat() / (window.endMs - window.startMs).toFloat()
            }
            if (progress > 0f) {
                furthest = index
                furthestProgress = progress
            } else if (furthest >= 0) {
                break
            }
        }
        if (furthest >= 0) {
            val window = windows[furthest]
            val right = if (furthestProgress >= 1f) {
                window.right
            } else {
                window.left + (window.right - window.left) * furthestProgress
            }
            if (right > 0f) {
                clipRect(left = 0f, top = 0f, right = right, bottom = window.bottom) {
                    drawText(layout, color = playedColor)
                }
            }
        }
    }
}

private data class LyricCharWindow(
    val startMs: Long,
    val endMs: Long,
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
)

private fun buildLyricCharWindows(
    line: LyricLine,
    layout: TextLayoutResult,
    nextLineStartMs: Long,
): List<LyricCharWindow> {
    val chars = line.characters
    val textLength = line.text.length
    if (chars.isEmpty() || textLength == 0 || layout.lineCount <= 0) return emptyList()
    val result = ArrayList<LyricCharWindow>(chars.size)
    var offset = 0
    for ((index, char) in chars.withIndex()) {
        val startOffset = offset.coerceIn(0, textLength - 1)
        offset += char.text.length
        val endOffset = (offset - 1).coerceIn(0, textLength - 1)
        val firstBox = layout.getBoundingBox(startOffset)
        val lastBox = layout.getBoundingBox(endOffset)
        val firstLine = layout.getLineForOffset(startOffset).coerceIn(0, layout.lineCount - 1)
        val lastLine = layout.getLineForOffset(endOffset).coerceIn(0, layout.lineCount - 1)
        val left: Float
        val right: Float
        if (firstBox.width > 0f || lastBox.width > 0f) {
            if (firstLine == lastLine) {
                left = minOf(firstBox.left, lastBox.left)
                right = maxOf(firstBox.right, lastBox.right)
            } else {
                left = firstBox.left
                right = firstBox.right
            }
        } else {
            val x = layout.getHorizontalPosition(startOffset, usePrimaryDirection = true)
            left = x
            right = x
        }
        val startMs = char.startMs
        val nextStart = chars.getOrNull(index + 1)?.startMs
        val endMs = when {
            char.durationMs > 0L -> startMs + char.durationMs
            nextStart != null && nextStart > startMs -> nextStart
            nextLineStartMs > startMs -> nextLineStartMs
            else -> startMs + 500L
        }
        result += LyricCharWindow(
            startMs = startMs,
            endMs = endMs,
            left = left,
            right = right,
            top = layout.getLineTop(firstLine),
            bottom = layout.getLineBottom(lastLine),
        )
    }
    return result
}

/**
 * 歌词帧时钟：以 250ms 的播放器进度为锚点，播放中用帧回调（withFrameNanos）外推当前时间，
 * 让逐字染色连续推进；与桌面 `useYrcAnimation` 一致，小漂移不重锚，避免逐字倒退抖动。
 */
private class LyricPlaybackClock(initialPositionMs: Long) {
    private var basePositionMs = initialPositionMs
    private var anchorNanos = System.nanoTime()
    private var playing = false
    private var rate = 1f

    fun onPlayerPosition(positionMs: Long, isPlaying: Boolean, playbackRate: Float) {
        val now = System.nanoTime()
        val safeRate = if (playbackRate.isFinite() && playbackRate > 0f) playbackRate else 1f
        if (!isPlaying) {
            basePositionMs = positionMs
            anchorNanos = now
            playing = false
            rate = safeRate
            return
        }
        val predicted = if (playing) {
            basePositionMs + ((now - anchorNanos) / 1_000_000.0 * rate).toLong()
        } else {
            positionMs
        }
        val drift = positionMs - predicted
        if (!playing || abs(drift) > 350L) {
            basePositionMs = positionMs
            anchorNanos = now
        }
        playing = true
        rate = safeRate
    }

    fun project(nowNanos: Long, playbackRate: Float, durationMs: Long): Long {
        if (!playing) return basePositionMs
        val safeRate = if (playbackRate.isFinite() && playbackRate > 0f) playbackRate else 1f
        val projected = basePositionMs + ((nowNanos - anchorNanos) / 1_000_000.0 * safeRate).toLong()
        return if (durationMs > 0L) projected.coerceIn(0L, durationMs) else projected.coerceAtLeast(0L)
    }
}

@Composable
private fun rememberLyricPositionState(state: PlayerSnapshot, trackKey: String): State<Long> {
    val clock = remember(trackKey) { LyricPlaybackClock(state.positionMs) }
    val position = remember(trackKey) { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(trackKey, state.positionMs, state.isPlaying, state.playbackRate) {
        clock.onPlayerPosition(state.positionMs, state.isPlaying, state.playbackRate)
        if (!state.isPlaying) position.longValue = state.positionMs
    }
    LaunchedEffect(trackKey, state.isPlaying, state.playbackRate) {
        clock.onPlayerPosition(state.positionMs, state.isPlaying, state.playbackRate)
        if (!state.isPlaying) {
            position.longValue = state.positionMs
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { frameNanos ->
                position.longValue = clock.project(frameNanos, state.playbackRate, state.durationMs)
            }
        }
    }
    return position
}

@Composable
private fun LyricStatus(
    title: String,
    subtitle: String,
    icon: ImageVector = TablerIcons.Music,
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
    onOpenPopover: (PlayerPopover) -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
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
        PlayMode.LIST_LOOP -> TablerIcons.Repeat
        PlayMode.SINGLE_LOOP -> TablerIcons.RepeatOnce
        PlayMode.SHUFFLE -> TablerIcons.Shuffle
    }

    val effectiveQuality = state.resolvedQuality ?: state.qualityOverride ?: state.quality
    val qualitySelectionDisabled = state.current.let {
        it == null || it.isLocal || it.id.startsWith("cloud:")
    }
    val equalizerActive = !EqualizerSettings.isFlat(state.equalizerGains)
    val effectActive = state.audioEffect != AudioEffect.NONE ||
        state.resolvedEffect != AudioEffect.NONE ||
        equalizerActive
    val effectBadge = when {
        state.resolvedEffect != AudioEffect.NONE -> "FX"
        equalizerActive -> "EQ"
        else -> null
    }
    val reduceMotion = LocalReduceMotion.current
    val showAudioQualityBadge by manager.showAudioQualityBadge.collectAsState()
    val showPlaylistCount by manager.showPlaylistCount.collectAsState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.36f)),
                ),
            )
            .padding(
                start = if (wide) 24.dp else 16.dp,
                end = if (wide) 24.dp else 16.dp,
                top = 4.dp,
                bottom = if (wide) 12.dp else 8.dp,
            ),
    ) {
        // 进度条：对齐桌面 `LyricPlayerControls` 的 `.bar-progress-top`
        // （3px 轨道、10px 白色滑块、10px 等宽时间，拖动时滑块放大到 1.25）。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDuration(shownPosition),
                color = PlayerWhite.copy(alpha = 0.5f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.width(38.dp),
            )
            Spacer(Modifier.width(12.dp))
            YanPlayerProgressSlider(
                value = sliderValue,
                accent = accent,
                dragging = dragging,
                reduceMotion = reduceMotion,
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
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatDuration(state.durationMs),
                color = PlayerWhite.copy(alpha = 0.5f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.width(38.dp),
            )
        }
        val transport: @Composable () -> Unit = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerTransportButton(
                    icon = modeIcon,
                    contentDescription = "播放模式：${state.mode.label}",
                    tint = PlayerWhite.copy(alpha = 0.5f),
                    iconSize = 22.dp,
                    onClick = { manager.cycleMode() },
                )
                PlayerTransportButton(
                    icon = TablerIcons.PlayerSkipBack,
                    contentDescription = "上一首",
                    tint = PlayerWhite.copy(alpha = 0.7f),
                    iconSize = 22.dp,
                    onClick = { manager.userPrevious() },
                )
                Box(
                    modifier = Modifier
                        .size(if (wide) 44.dp else 42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.15f))
                        .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .yanClickable(pressedScale = 0.95f) { manager.userTogglePlayback() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = accent,
                        )
                    } else if (state.isPlaying) {
                        Icon(
                            imageVector = TablerIcons.Pause,
                            contentDescription = "暂停",
                            tint = PlayerWhite,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            imageVector = TablerIcons.Play,
                            contentDescription = "播放",
                            tint = PlayerWhite,
                            modifier = Modifier.size(16.dp).offset(x = 1.dp),
                        )
                    }
                }
                PlayerTransportButton(
                    icon = TablerIcons.PlayerSkipForward,
                    contentDescription = "下一首",
                    tint = PlayerWhite.copy(alpha = 0.7f),
                    iconSize = 22.dp,
                    onClick = { manager.userNext() },
                )
            }
        }
        val utilities: @Composable () -> Unit = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerUtilityButton(
                    icon = TablerIcons.Gauge,
                    contentDescription = "播放倍速",
                    active = !PlaybackRateSettings.isDefault(state.playbackRate),
                    onClick = { onOpenPopover(PlayerPopover.SPEED) },
                    badge = if (PlaybackRateSettings.isDefault(state.playbackRate)) {
                        null
                    } else {
                        PlaybackRateSettings.display(state.playbackRate)
                    },
                )
                PlayerUtilityButton(
                    icon = TablerIcons.AudioWave,
                    contentDescription = "音质选择",
                    active = state.qualityOverride != null,
                    onClick = { onOpenPopover(PlayerPopover.QUALITY) },
                    badge = if (qualitySelectionDisabled || !showAudioQualityBadge) {
                        null
                    } else {
                        effectiveQuality.badge
                    },
                )
                PlayerUtilityButton(
                    icon = TablerIcons.Adjustments,
                    contentDescription = "音效与均衡器",
                    active = effectActive,
                    onClick = { onOpenPopover(PlayerPopover.EFFECT) },
                    badge = if (showAudioQualityBadge) effectBadge else null,
                )
                PlayerUtilityButton(
                    icon = TablerIcons.List,
                    contentDescription = "播放队列",
                    active = false,
                    onClick = onOpenQueue,
                    badge = if (showPlaylistCount) {
                        if (state.queue.size > 99) "99+" else state.queue.size.toString()
                    } else {
                        null
                    },
                )
            }
        }
        if (wide) {
            // 宽屏对齐桌面歌词页控制栏：播放控制居中、功能按钮靠右。
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Box(modifier = Modifier.align(Alignment.Center)) { transport() }
                Box(modifier = Modifier.align(Alignment.CenterEnd)) { utilities() }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                contentAlignment = Alignment.Center,
            ) {
                transport()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                utilities()
            }
        }
    }
}

/**
 * 桌面 `.bar-slider-top` 同款进度条：3dp 半透明轨道 + 主色已播段 + 10dp 白色圆形滑块。
 * 滑块平时 0.9 倍、拖动时放大到 1.25 倍并提亮，轨道两端不裁切。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun YanPlayerProgressSlider(
    value: Float,
    accent: Color,
    dragging: Boolean,
    reduceMotion: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.25f else 0.9f,
        animationSpec = tween(if (reduceMotion) 0 else 200, easing = YanMotion.Easing),
        label = "progressThumbScale",
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (dragging) 1f else 0.85f,
        animationSpec = tween(if (reduceMotion) 0 else 200, easing = YanMotion.Easing),
        label = "progressThumbAlpha",
    )
    val fraction = value.coerceIn(0f, 1f)
    Slider(
        value = fraction,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = 0f..1f,
        thumb = {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                        alpha = thumbAlpha
                    }
                    .shadow(2.dp, CircleShape, clip = false)
                    .background(Color.White, CircleShape)
                    .border(1.dp, Color.Black.copy(alpha = 0.14f), CircleShape),
            )
        },
        track = {
            Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
                val centerY = size.height / 2f
                val trackHeight = 3.dp.toPx()
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.18f),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner,
                )
                val rangeWidth = size.width * fraction
                if (rangeWidth > 0f) {
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(0f, centerY - trackHeight / 2f),
                        size = Size(rangeWidth.coerceAtLeast(trackHeight), trackHeight),
                        cornerRadius = corner,
                    )
                }
            }
        },
        modifier = modifier.height(24.dp),
    )
}

@Composable
private fun PlayerTransportButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
    onClick: () -> Unit,
    size: Dp = 40.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .yanClickable(pressedScale = 0.90f, onClick = onClick),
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
private fun PlayerUtilityButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    badge: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // 外层不裁剪，角标才能完整显示；内层 38dp 圆形只负责按压回弹与图标。
    Box(modifier = Modifier.size(42.dp)) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .align(Alignment.Center)
                .clip(CircleShape)
                .yanClickable(interactionSource = interaction, pressedScale = 0.90f, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) PlayerWhite else PlayerWhite.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp),
            )
        }
        if (badge != null) {
            // 桌面 `.lyric-bar .badge`：白底黑字胶囊，min-w 16px、高 16px、9px 粗体。
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .height(15.dp)
                    .widthIn(min = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.92f))
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badge,
                    color = Color(0xFF111111),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

private enum class PlayerPopover { SPEED, QUALITY, EFFECT }

private enum class EffectTab(val label: String) {
    EFFECT("音效"),
    EQUALIZER("均衡器"),
    SPATIAL("空间音效"),
}

@Composable
private fun PlayerPopoverOverlay(
    popover: PlayerPopover,
    state: PlayerSnapshot,
    manager: PlaybackManager,
    accent: Color,
    bottomPadding: Dp,
    onDismiss: () -> Unit,
    panelModifier: Modifier = Modifier,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.36f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = bottomPadding)
                .then(panelModifier),
            contentAlignment = Alignment.Center,
        ) {
            when (popover) {
                PlayerPopover.SPEED -> SpeedPopoverCard(
                    rate = state.playbackRate,
                    accent = accent,
                    onRateChange = { manager.setPlaybackRate(it) },
                    onReset = { manager.resetPlaybackRate() },
                )
                PlayerPopover.QUALITY -> QualityPopoverCard(
                    state = state,
                    accent = accent,
                    onSelect = { manager.setAudioQuality(it) },
                )
                PlayerPopover.EFFECT -> EffectPopoverCard(
                    state = state,
                    accent = accent,
                    onSelectEffect = { manager.setAudioEffect(it) },
                    onGainChange = { index, gain ->
                        val next = state.equalizerGains.toMutableList()
                        if (index in next.indices) next[index] = gain
                        manager.setEqualizer(next)
                    },
                    onApplyPreset = { manager.setEqualizer(it) },
                    onResetEq = { manager.resetEqualizer() },
                )
            }
        }
    }
}

@Composable
private fun PlayerPopoverCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .shadow(24.dp, shape, clip = false)
            .clip(shape)
            .background(Color(0xFF1E1F25))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        content = content,
    )
}

@Composable
private fun SpeedPopoverCard(
    rate: Float,
    accent: Color,
    onRateChange: (Float) -> Unit,
    onReset: () -> Unit,
) {
    val isDefault = PlaybackRateSettings.isDefault(rate)
    PlayerPopoverCard(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "播放倍速",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isDefault) Color.Transparent else Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onReset)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = PlaybackRateSettings.display(rate),
                        color = if (isDefault) Color.White.copy(alpha = 0.4f) else accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "0.1",
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Slider(
                    value = PlaybackRateSettings.toSlider(rate),
                    onValueChange = { onRateChange(PlaybackRateSettings.fromSlider(it)) },
                    valueRange = 1f..50f,
                    steps = 48,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp).height(32.dp),
                )
                Text(
                    text = "5x",
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PlaybackRateSettings.PRESETS.forEach { preset ->
                    val selected = abs(rate - preset) < 0.01f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { if (!selected) onRateChange(preset) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (preset == floor(preset)) {
                                String.format(java.util.Locale.US, "%.1fx", preset)
                            } else {
                                "${preset}x"
                            },
                            color = if (selected) accent else Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityPopoverCard(
    state: PlayerSnapshot,
    accent: Color,
    onSelect: (AudioQuality) -> Unit,
) {
    val track = state.current
    val selectionDisabled = track == null || track.isLocal || track.id.startsWith("cloud:")
    val effective = state.resolvedQuality ?: state.qualityOverride ?: state.quality
    val available = state.availableQualities
    PlayerPopoverCard(Modifier.width(168.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Text(
                text = "音质选择",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 4.dp),
            )
            AudioQuality.entries.forEach { quality ->
                val isActive = !selectionDisabled && effective == quality
                val isDisabled = selectionDisabled || (!isActive && quality !in available)
                Row(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isActive) accent.copy(alpha = 0.20f) else Color.Transparent)
                        .clickable(enabled = !isDisabled) { onSelect(quality) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = quality.label,
                        color = Color.White.copy(
                            alpha = when {
                                isDisabled -> 0.3f
                                isActive -> 1f
                                else -> 0.7f
                            },
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(quality.tagColorArgb).copy(alpha = if (isDisabled) 0.45f else 1f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = quality.badge,
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(modifier = Modifier.width(14.dp), contentAlignment = Alignment.CenterEnd) {
                        if (isActive) {
                            Icon(
                                imageVector = TablerIcons.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectPopoverCard(
    state: PlayerSnapshot,
    accent: Color,
    onSelectEffect: (AudioEffect) -> Unit,
    onGainChange: (Int, Float) -> Unit,
    onApplyPreset: (List<Float>) -> Unit,
    onResetEq: () -> Unit,
) {
    var tab by remember { mutableStateOf(EffectTab.EFFECT) }
    PlayerPopoverCard(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(320.dp)) {
        Row(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(80.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(horizontal = 6.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EffectTab.entries.forEach { item ->
                    val active = tab == item
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) accent else Color.Transparent)
                            .clickable { tab = item },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.label,
                            color = if (active) Color.White else Color.White.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (tab) {
                    EffectTab.EFFECT -> EffectPresetPanel(state.audioEffect, accent, onSelectEffect)
                    EffectTab.EQUALIZER -> EqualizerPanel(
                        gains = state.equalizerGains,
                        accent = accent,
                        onGainChange = onGainChange,
                        onApplyPreset = onApplyPreset,
                        onReset = onResetEq,
                    )
                    EffectTab.SPATIAL -> SpatialPanel()
                }
            }
        }
    }
}

@Composable
private fun EffectPresetPanel(
    selected: AudioEffect,
    accent: Color,
    onSelect: (AudioEffect) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("音效预设", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AudioEffect.entries.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { option ->
                        val active = selected == option
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) accent else Color.White.copy(alpha = 0.05f))
                                .border(
                                    1.dp,
                                    if (active) accent else Color.White.copy(alpha = 0.14f),
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable { onSelect(option) }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = option.label,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.82f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EqualizerPanel(
    gains: List<Float>,
    accent: Color,
    onGainChange: (Int, Float) -> Unit,
    onApplyPreset: (List<Float>) -> Unit,
    onReset: () -> Unit,
) {
    val normalized = EqualizerSettings.normalizeGains(gains)
    val flat = EqualizerSettings.isFlat(normalized)
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("自定义调节", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "重置",
                color = accent.copy(alpha = if (flat) 0.4f else 0.85f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !flat, onClick = onReset)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(150.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EqualizerSettings.BAND_LABELS.forEachIndexed { index, label ->
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        VerticalEqSlider(
                            value = normalized.getOrElse(index) { 0f },
                            accent = accent,
                            onChange = { onGainChange(index, it) },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = label,
                            color = Color.White.copy(alpha = 0.4f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.06f)),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EqualizerSettings.PRESETS.forEach { preset ->
                    val active = EqualizerSettings.isPresetActive(normalized, preset)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) accent else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.12f), CircleShape)
                            .clickable { onApplyPreset(preset.gains) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = preset.name,
                            color = if (active) Color.White else Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalEqSlider(
    value: Float,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val range = EqualizerSettings.MAX_GAIN - EqualizerSettings.MIN_GAIN
    var heightPx by remember { mutableIntStateOf(0) }
    fun gainAt(y: Float): Float {
        if (heightPx <= 0) return value
        val fraction = (1f - y / heightPx).coerceIn(0f, 1f)
        val raw = EqualizerSettings.MIN_GAIN + fraction * range
        return (Math.round(raw * 10f) / 10f)
            .coerceIn(EqualizerSettings.MIN_GAIN, EqualizerSettings.MAX_GAIN)
    }
    Box(
        modifier = modifier
            .onSizeChanged { heightPx = it.height }
            .pointerInput(Unit) {
                detectTapGestures { offset -> onChange(gainAt(offset.y)) }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> onChange(gainAt(offset.y)) },
                ) { change, _ ->
                    onChange(gainAt(change.position.y))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val trackWidth = 4.dp.toPx()
            val thumbRadius = 6.dp.toPx()
            val centerX = size.width / 2f
            val top = thumbRadius
            val bottom = size.height - thumbRadius
            val usable = (bottom - top).coerceAtLeast(1f)
            val fraction = ((value - EqualizerSettings.MIN_GAIN) / range).coerceIn(0f, 1f)
            val thumbY = bottom - usable * fraction
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f),
                topLeft = Offset(centerX - trackWidth / 2f, top),
                size = Size(trackWidth, usable),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
            )
            drawRoundRect(
                color = accent,
                topLeft = Offset(centerX - trackWidth / 2f, thumbY),
                size = Size(trackWidth, (bottom - thumbY).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = thumbRadius + 1.dp.toPx(),
                center = Offset(centerX, thumbY),
            )
            drawCircle(color = Color.White, radius = thumbRadius, center = Offset(centerX, thumbY))
        }
    }
}

@Composable
private fun SpatialPanel() {
    Column(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("空间音效", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "暂无音效文件",
                color = Color.White.copy(alpha = 0.42f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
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
                    icon = TablerIcons.X,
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
                                imageVector = TablerIcons.Trash,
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
