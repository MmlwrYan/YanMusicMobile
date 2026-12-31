package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme
import kotlin.math.max

/**
 * 我的云盘：登录门槛、容量卡、真实歌曲列表、本地搜索、本地排序、分页加载、二次确认删除、
 * 云盘播放与 SAF 单文件上传。上传进度/失败按真实阶段显示，缺 hash 的条目明确提示不可播，
 * 没有 kv_id 的条目没有删除按钮。
 */
@Composable
fun CloudScreen(
    cloud: CloudManager,
    authState: AuthUiState,
    playerState: PlayerSnapshot,
    playback: PlaybackManager,
    horizontalPadding: Dp,
    onLogin: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPickUpload: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val state by cloud.state.collectAsState()
    val session = authState.session
    var query by rememberSaveable { mutableStateOf("") }
    var sortIndex by rememberSaveable { mutableStateOf(0) }
    var pendingDelete by remember { mutableStateOf<CloudSong?>(null) }
    var clickHint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session?.userId) {
        cloud.onSession(session?.userId)
        if (session != null) cloud.load()
    }

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
        ) {
            LibrarySubpageHeader(
                title = "我的云盘",
                subtitle = "登录后查看云盘容量与云端歌曲",
                onBack = onBack,
            )
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(46.dp),
                    )
                    Text(
                        text = "登录后查看云盘",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        text = "云盘容量与云端歌曲属于你的酷狗账号。",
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

    val displaySongs = remember(state.songs, query, sortIndex) {
        val q = query.trim()
        val filtered = if (q.isBlank()) {
            state.songs
        } else {
            state.songs.filter { item ->
                item.track.title.contains(q, ignoreCase = true) ||
                    item.track.artist.contains(q, ignoreCase = true) ||
                    item.track.album.contains(q, ignoreCase = true)
            }
        }
        when (sortIndex) {
            1 -> filtered.sortedBy { it.track.title.lowercase() }
            2 -> filtered.sortedBy { it.track.artist.lowercase() }
            3 -> filtered.sortedBy { it.track.album.lowercase() }
            else -> filtered
        }
    }
    val displayTotal = if (state.total > 0) state.total else state.songs.size
    val usedBytes = max(0L, state.capacityBytes - state.availableBytes)
    val ratio = if (state.capacityBytes > 0L) {
        (usedBytes.toFloat() / state.capacityBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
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
        item(key = "cloudHeader") {
            LibrarySubpageHeader(
                title = "我的云盘",
                subtitle = "云盘容量与云端歌曲",
                onBack = onBack,
            )
        }
        item(key = "cloudCapacity") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.9f))
                    .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "云盘容量",
                            color = palette.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (state.capacityBytes > 0L) {
                                "${CloudFormat.formatBytes(usedBytes)} / ${CloudFormat.formatBytes(state.capacityBytes)}"
                            } else {
                                "容量信息暂不可用"
                            },
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text(
                        text = "共 $displayTotal 首",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                if (state.capacityBytes > 0L) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.track),
                    ) {
                        if (ratio > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(palette.accent),
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(
                            text = "可用 ${CloudFormat.formatBytes(state.availableBytes)}",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        if (state.deleting) {
                            Text("正在删除…", color = palette.textSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item(key = "cloudNotice") {
            Text(
                text = "支持查看容量、搜索、排序、加载、删除、云盘播放与上传；上传从系统文件选择器选择单个音频分片上传。",
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
        item(key = "cloudUpload") {
            val uploadShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(uploadShape)
                    .background(palette.card.copy(alpha = 0.9f))
                    .border(1.dp, palette.border.copy(alpha = 0.7f), uploadShape)
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.uploading) "正在上传" else "上传音频",
                            color = palette.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (state.uploading) {
                                state.uploadName ?: "正在读取并校验所选文件…"
                            } else {
                                "选择单个音频文件，分片上传到你自己的云盘（支持秒传）"
                            },
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (!state.uploading) {
                        Spacer(Modifier.width(8.dp))
                        YanPillButton(text = "选择音频", onClick = onPickUpload)
                    }
                }
                if (state.uploading) {
                    val progress = state.uploadProgress
                    Text(
                        text = progress?.stage?.label ?: "读取文件并计算校验值",
                        color = palette.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    val fraction = (progress?.fraction ?: 0f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.track),
                    ) {
                        if (fraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(palette.accent),
                            )
                        }
                    }
                    Text(
                        text = if (progress != null && progress.totalParts > 0) {
                            "分片 ${progress.uploadedParts}/${progress.totalParts} · " +
                                "${CloudFormat.formatBytes(progress.uploadedBytes)} / " +
                                CloudFormat.formatBytes(progress.totalBytes)
                        } else {
                            "正在准备文件…"
                        },
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                state.uploadError?.let { error ->
                    YanInlineMessage(
                        text = error,
                        actionLabel = if (state.uploading) null else "重新选择",
                        onAction = if (state.uploading) null else onPickUpload,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                state.uploadMessage?.let { message ->
                    Text(
                        text = message,
                        color = palette.success,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
        item(key = "cloudSearch") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "搜索",
                        color = palette.textTertiary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isBlank()) {
                            Text(text = "搜索歌曲...", color = palette.textTertiary, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotBlank()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(26.dp)) {
                            Text("×", color = palette.textTertiary, fontSize = 16.sp)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (state.uploading) {
                    Text("上传中", color = palette.textSecondary, fontSize = 12.sp)
                } else {
                    YanPillButton(
                        text = "刷新",
                        filled = false,
                        onClick = { cloud.load(force = true) },
                    )
                }
            }
        }
        item(key = "cloudSort") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("默认", "歌名", "歌手", "专辑").forEachIndexed { index, label ->
                    YanChip(
                        text = label,
                        selected = sortIndex == index,
                        onClick = { sortIndex = index },
                    )
                }
            }
        }
        state.error?.let { error ->
            item(key = "cloudError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = "刷新",
                    onAction = { cloud.load(force = true) },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        state.message?.let { message ->
            item(key = "cloudMessage") {
                Text(
                    text = message,
                    color = palette.success,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        clickHint?.let { hint ->
            item(key = "cloudHint") {
                Text(
                    text = hint,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "cloudSongsTitle") {
            YanSectionTitle(
                title = "云盘歌曲",
                subtitle = if (state.loaded) {
                    if (query.isBlank()) "已加载 ${state.songs.size} 首 / 服务器总数 $displayTotal" else "筛选结果 ${displaySongs.size} 首"
                } else null,
            )
        }
        when {
            state.loading && state.songs.isEmpty() -> item(key = "cloudLoading") {
                YanLoadingRows(rows = 5)
            }
            !state.loading && state.error == null && state.loaded && state.songs.isEmpty() ->
                item(key = "cloudEmpty") {
                    CloudEmptyMessage(
                        title = "云盘暂无歌曲",
                        subtitle = "当前账号的云盘中没有歌曲。可点击上方“选择音频”上传。",
                    )
                }
            state.songs.isNotEmpty() && displaySongs.isEmpty() -> item(key = "cloudNoMatch") {
                Text(
                    text = "未找到相关歌曲，换个关键词试试。",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
        itemsIndexed(
            items = displaySongs,
            key = { _, item -> "cloudSong:${item.track.id}" },
        ) { index, item ->
            YanSongRow(
                track = item.track,
                current = playerState.current?.id == item.track.id,
                showAlbum = true,
                onClick = {
                    if (item.track.hash.isBlank()) {
                        clickHint = "《${item.track.title}》缺少播放 hash，当前无法播放"
                    } else {
                        clickHint = null
                        val queue = displaySongs.map { it.track }
                        playback.playQueue(queue, index)
                        onOpenPlayer()
                    }
                },
                trailing = if (item.fileId.isNotBlank() && !state.uploading) {
                    {
                        IconButton(
                            onClick = { pendingDelete = item },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "从云盘删除《${item.track.title}》",
                                tint = palette.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                } else null,
            )
        }
        if (state.songs.isNotEmpty()) {
            item(key = "cloudFooter") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.loadingMore -> CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        state.hasMore -> YanPillButton(
                            text = if (state.uploading) "上传完成后加载更多" else "加载更多",
                            filled = false,
                            onClick = { if (!state.uploading) cloud.loadMore() },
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

    val deleteTarget = pendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!state.deleting) pendingDelete = null },
            title = { Text("删除云盘歌曲") },
            text = {
                Text("确认从云盘删除「${deleteTarget.track.title}」？此操作无法撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = pendingDelete
                        pendingDelete = null
                        if (target != null) cloud.delete(target)
                    },
                ) {
                    Text("确认删除", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = palette.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun CloudEmptyMessage(title: String, subtitle: String) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudQueue,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(34.dp),
        )
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp),
        )
    }
}
