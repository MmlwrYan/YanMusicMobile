package com.yanmusic.engine.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yanmusic.engine.ui.theme.YanTheme
import kotlinx.coroutines.CancellationException

/**
 * MV 详情与播放页：对照桌面 `MvDetail.vue`。
 *
 * - 元数据与版本：`/kmr/v1/audio/mv`（按 `album_audio_id`）返回同一歌曲的多个 MV 版本，
 *   展示封面、推荐版本徽标、作者、发布日期、播放量/时长/收藏/下载四格统计、版本说明与标签、简介；
 * - 片源：每个版本自带默认片源（h265→h264→mkv 最高清晰度），再用 `/v1/get_video_privilege`
 *   补充清晰度等级/码率/大小；点击“视频片源”卡片切换 hash 并重新取链（`/v2/interface/index`）；
 * - 播放：系统 `VideoView`，开始播放时暂停正在播放的音乐；支持全屏（横屏 + 隐藏系统栏）与退出。
 */
@Composable
fun MvPlayerScreen(
    mv: SearchMv,
    auth: AuthManager,
    manager: PlaybackManager,
    horizontalPadding: Dp,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val client = remember { KugouClient() }

    var versions by remember(mv.hash) { mutableStateOf<List<MvMeta>>(emptyList()) }
    var meta by remember(mv.hash) { mutableStateOf<MvMeta?>(null) }
    var sources by remember(mv.hash) { mutableStateOf<List<MvSource>>(emptyList()) }
    var currentHash by remember(mv.hash) { mutableStateOf("") }
    var currentIndex by remember(mv.hash) { mutableStateOf(0) }
    var loadingMeta by remember(mv.hash) { mutableStateOf(true) }
    var metaError by remember(mv.hash) { mutableStateOf<String?>(null) }
    var url by remember(mv.hash) { mutableStateOf<String?>(null) }
    var urlLoading by remember(mv.hash) { mutableStateOf(false) }
    var urlError by remember(mv.hash) { mutableStateOf<String?>(null) }
    var loadedOnce by remember(mv.hash) { mutableStateOf(false) }
    var urlAttempt by remember(mv.hash) { mutableStateOf(0) }
    var fullscreen by remember(mv.hash) { mutableStateOf(false) }
    var resumePosition by remember(mv.hash) { mutableStateOf(0) }
    val videoHolder = remember(mv.hash) { arrayOfNulls<VideoView>(1) }

    val initialMeta = remember(mv.hash) {
        MvMeta(
            id = mv.id,
            hash = mv.hash,
            title = mv.name.ifBlank { "MV播放" },
            coverUrl = mv.coverUrl,
            durationMs = mv.durationMs,
            publishDate = mv.publishDate,
            authors = mv.artist
                .split('/', ',', '，')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            artistName = mv.artist,
            albumAudioId = mv.albumAudioId,
            sources = if (mv.hash.isNotBlank()) listOf(MvSource(hash = mv.hash, label = "默认")) else emptyList(),
        )
    }

    // 版本与元数据：只拉一次（与桌面 fetchMvMeta 一致）。
    LaunchedEffect(mv.hash) {
        meta = initialMeta
        versions = emptyList()
        currentIndex = 0
        sources = initialMeta.sources
        currentHash = initialMeta.sources.firstOrNull()?.hash ?: mv.hash
        loadingMeta = true
        metaError = null
        try {
            if (mv.albumAudioId.isNotBlank()) {
                val device = auth.ensureDeviceRegistered()
                val list = client.mvVersions(device, auth.sessionSnapshot(), mv.albumAudioId)
                if (list.isNotEmpty()) {
                    versions = list
                    currentIndex = 0
                    val first = list[0]
                    meta = first
                    sources = first.sources
                    currentHash = first.sources.firstOrNull()?.hash ?: first.hash
                }
                // 桌面 fetchMvMeta 用路由 hash（搜索结果的 MvHash）再查一次片源特权并合并：
                // 搜索结果 hash 常是较低清晰度（如 432P），与版本默认片源（如 720P）不同，
                // 合并后“视频片源”才会同时列出两者。
                if (mv.hash.isNotBlank()) {
                    val extra = try {
                        client.mvPrivilegeSources(device, auth.sessionSnapshot(), mv.hash)
                    } catch (privilegeCancelled: CancellationException) {
                        throw privilegeCancelled
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    if (extra.isNotEmpty()) sources = MvProtocol.mergeSources(sources, extra)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            metaError = error.message?.takeIf { it.isNotBlank() } ?: "MV 详情加载失败，请稍后重试"
        } finally {
            loadingMeta = false
        }
    }

    // 当前片源的清晰度特权（等级/码率/大小）：合并进片源列表，不改变当前播放片源。
    LaunchedEffect(currentHash) {
        val hash = currentHash
        if (hash.isBlank()) return@LaunchedEffect
        val extra = try {
            val device = auth.ensureDeviceRegistered()
            client.mvPrivilegeSources(device, auth.sessionSnapshot(), hash)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            emptyList()
        }
        if (extra.isNotEmpty() && currentHash == hash) {
            sources = MvProtocol.mergeSources(sources, extra)
        }
    }

    // 取播放地址：切换片源 / 重试时重新执行。
    LaunchedEffect(currentHash, urlAttempt) {
        val hash = currentHash
        if (hash.isBlank()) {
            url = null
            urlLoading = false
            urlError = "暂无可播放的视频"
            loadedOnce = true
            return@LaunchedEffect
        }
        urlLoading = true
        urlError = null
        url = null
        resumePosition = 0
        try {
            val device = auth.ensureDeviceRegistered()
            url = client.mvUrl(device, auth.sessionSnapshot(), hash)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            urlError = error.message?.takeIf { it.isNotBlank() } ?: "当前视频暂时无法播放"
        } finally {
            urlLoading = false
            loadedOnce = true
        }
    }

    // 全屏：切到横屏并隐藏系统栏，退出/离开页面时恢复。
    DisposableEffect(fullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (fullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (fullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val toggleFullscreen: () -> Unit = {
        resumePosition = videoHolder[0]?.currentPosition ?: resumePosition
        fullscreen = !fullscreen
    }

    val switchVersion: (Int) -> Unit = { target ->
        if (target in versions.indices && target != currentIndex) {
            val next = versions[target]
            currentIndex = target
            meta = next
            sources = next.sources
            currentHash = next.sources.firstOrNull()?.hash ?: next.hash
            url = null
            urlError = null
        }
    }

    val videoContent: @Composable (Modifier) -> Unit = { modifier ->
        val playable = url
        if (playable != null) {
            AndroidView(
                modifier = modifier,
                factory = { ctx ->
                    VideoView(ctx).apply {
                        videoHolder[0] = this
                        tag = playable
                        setVideoPath(playable)
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { media ->
                            media.isLooping = false
                            if (resumePosition > 0) seekTo(resumePosition)
                            start()
                            controller.show(0)
                            if (manager.state.value.isPlaying) manager.togglePlayback()
                        }
                        setOnErrorListener { _, _, _ ->
                            urlError = "当前视频暂时无法播放"
                            true
                        }
                    }
                },
                update = { view ->
                    // 取链重试/切换片源成功时重新挂载视频源。
                    if (view.tag != playable) {
                        view.tag = playable
                        resumePosition = 0
                        view.setVideoPath(playable)
                        view.start()
                    }
                },
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = horizontalPadding, end = horizontalPadding, top = 4.dp, bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (fullscreen) toggleFullscreen() else onBack() }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = palette.textPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "MV",
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            val videoShape = RoundedCornerShape(18.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(videoShape)
                    .background(Color.Black)
                    .border(1.dp, palette.border.copy(alpha = 0.7f), videoShape),
                contentAlignment = Alignment.Center,
            ) {
                if (!fullscreen) {
                    when {
                        url != null -> {
                            videoContent(Modifier.fillMaxSize())
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable(onClick = toggleFullscreen),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = "全屏播放",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        urlError != null -> {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = urlError.orEmpty(),
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                )
                                Spacer(Modifier.height(10.dp))
                                YanPillButton(text = "重试", onClick = { urlAttempt += 1 })
                            }
                        }
                        else -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                                Text(
                                    text = if (loadedOnce) "正在切换片源..." else "正在加载 MV ...",
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            MvHeroCard(
                meta = meta ?: initialMeta,
                versionsCount = versions.size,
                currentIndex = currentIndex,
                onPrevVersion = { switchVersion(currentIndex - 1) },
                onNextVersion = { switchVersion(currentIndex + 1) },
            )
            if (metaError != null) {
                Text(
                    text = "MV 详情加载失败：${metaError.orEmpty()}",
                    color = palette.textTertiary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 8.dp, start = 2.dp),
                )
            }
            YanSectionTitle(title = "视频片源", subtitle = "点击切换清晰度/编码，播放地址实时获取")
            MvSourceList(
                sources = sources,
                currentHash = currentHash,
                loading = loadingMeta && sources.isEmpty(),
                onSelect = { source ->
                    if (source.hash.isNotBlank() && source.hash != currentHash) {
                        currentHash = source.hash
                        urlError = null
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "MV 播放地址由酷狗实时下发，部分 MV 可能受版权或地区限制而无法播放；应用不会绕过限制。",
                color = palette.textTertiary,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }

        if (fullscreen) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                videoContent(Modifier.fillMaxSize())
                if (url == null && urlError == null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Text(
                            text = if (loadedOnce) "正在切换片源..." else "正在加载 MV ...",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                } else if (urlError != null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = urlError.orEmpty(),
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        YanPillButton(text = "重试", onClick = { urlAttempt += 1 })
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable(onClick = toggleFullscreen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = "退出全屏",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = (meta ?: initialMeta).title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MvHeroCard(
    meta: MvMeta,
    versionsCount: Int,
    currentIndex: Int,
    onPrevVersion: () -> Unit,
    onNextVersion: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.92f))
            .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                url = meta.coverUrl,
                title = meta.title,
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (meta.recommend) {
                    Text(
                        text = "推荐版本",
                        color = palette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
                Text(
                    text = meta.title.ifBlank { "MV播放" },
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = meta.artistLine.ifBlank { "未知歌手" },
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = " · 发布于 ${meta.publishDate.ifBlank { "未知" }}",
                        color = palette.textTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (versionsCount > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                YanPillButton(
                    text = "上一版",
                    onClick = onPrevVersion,
                    enabled = currentIndex > 0,
                    filled = false,
                )
                Text(
                    text = "${currentIndex + 1} / $versionsCount",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                YanPillButton(
                    text = "下一版",
                    onClick = onNextVersion,
                    enabled = currentIndex < versionsCount - 1,
                    filled = false,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MvStatItem("播放量", formatPlayCount(meta.playCount), Modifier.weight(1f))
            MvStatItem(
                "时长",
                if (meta.durationMs > 0L) formatDuration(meta.durationMs) else "00:00",
                Modifier.weight(1f),
            )
            MvStatItem("收藏", formatPlayCount(meta.collectionCount), Modifier.weight(1f))
            MvStatItem("下载", formatPlayCount(meta.downloadCount), Modifier.weight(1f))
        }
        val editions = meta.editionTags
        if (editions.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                editions.forEach { tag -> MvTagChip(tag, highlight = true) }
            }
        }
        if (meta.tags.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                meta.tags.forEach { tag -> MvTagChip(tag, highlight = false) }
            }
        }
        if (meta.description.isNotBlank()) {
            Text(
                text = meta.description,
                color = palette.textSecondary,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun MvStatItem(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.background.copy(alpha = 0.55f))
            .border(1.dp, palette.border.copy(alpha = 0.45f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, color = palette.textSecondary, fontSize = 11.sp)
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun MvTagChip(text: String, highlight: Boolean) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(8.dp)
    Text(
        text = text,
        color = if (highlight) palette.accent else palette.textSecondary,
        fontSize = 11.sp,
        fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(shape)
            .background(if (highlight) palette.accentSoft else palette.card.copy(alpha = 0.7f))
            .border(1.dp, palette.border.copy(alpha = 0.55f), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun MvSourceList(
    sources: List<MvSource>,
    currentHash: String,
    loading: Boolean,
    onSelect: (MvSource) -> Unit,
) {
    val palette = YanTheme.palette
    if (sources.isEmpty()) {
        Text(
            text = if (loading) "正在加载片源…" else "暂无更多片源",
            color = palette.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sources.forEach { source ->
            val active = source.hash.equals(currentHash, ignoreCase = true)
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (active) palette.accentSoft else palette.card.copy(alpha = 0.9f))
                    .border(
                        1.dp,
                        if (active) palette.accent.copy(alpha = 0.8f) else palette.border.copy(alpha = 0.65f),
                        shape,
                    )
                    .clickable { onSelect(source) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.label.ifBlank { "默认" },
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (source.badges.isNotEmpty()) {
                        Row(
                            modifier = Modifier.padding(top = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            source.badges.forEach { badge ->
                                val badgeShape = RoundedCornerShape(6.dp)
                                Text(
                                    text = badge,
                                    color = palette.textSecondary,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier
                                        .clip(badgeShape)
                                        .background(palette.background.copy(alpha = 0.6f))
                                        .border(1.dp, palette.border.copy(alpha = 0.5f), badgeShape)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (active) "当前播放" else "切换",
                    color = if (active) palette.accent else palette.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
