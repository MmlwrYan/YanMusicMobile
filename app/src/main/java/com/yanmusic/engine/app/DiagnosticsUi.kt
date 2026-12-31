package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

@Composable
fun DiagnosticsDialog(
    manager: PlaybackManager,
    state: PlayerSnapshot,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
) {
    val palette = YanTheme.palette
    val events by manager.diagnosticEvents.collectAsState()
    val snapshot = remember(state, events) { manager.diagnosticsSnapshot() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .heightIn(max = 690.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.elevated)
                    .border(1.dp, palette.border, RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "诊断与导出",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "仅保存在本机 · 不自动上传 · 导出前已脱敏",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭诊断",
                        onClick = onDismiss,
                        size = 36.dp,
                        iconSize = 18.dp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    DiagSectionTitle("当前状态", palette.textPrimary)
                    DiagRow("播放引擎", snapshot.engineLabel)
                    DiagRow("音频输出", snapshot.audioOutputs)
                    DiagRow("音质 / 参数", "${snapshot.streamLabel.ifBlank { "尚未取链" }} · ${snapshot.audioParamsLabel.ifBlank { "等待播放器" }}")
                    DiagRow(
                        "当前曲目",
                        snapshot.track?.let { "${it.title} — ${it.artist}" } ?: "无",
                    )
                    snapshot.track?.let { track ->
                        DiagRow(
                            "曲目身份",
                            if (track.isLocal) "本地文件（诊断不记录 URI）" else "kugou:${track.hash.take(16)}… · ${track.durationMs}ms",
                        )
                    }
                    DiagRow(
                        "播放 / 网络",
                        "${statusText(snapshot.playbackStatus)} · 网络${if (snapshot.networkAvailable) "可用" else "不可用"}",
                    )
                    DiagRow(
                        "最近错误",
                        buildString {
                            append(snapshot.lastErrorKind ?: "无")
                            if (snapshot.retryCount > 0) append(" · 重试 ${snapshot.retryCount}/${PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK}")
                            snapshot.lastErrorMessage?.let { append(" · $it") }
                        },
                    )
                    snapshot.lastErrorHint?.let { DiagRow("下一步", it) }
                    DiagRow(
                        "队列 / 版本",
                        "${snapshot.queueSize} 首 · 当前索引 ${snapshot.currentIndex} · ${snapshot.mode} · v${snapshot.appVersionName}(${snapshot.buildType})",
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DiagSectionTitle("最近脱敏事件", palette.textPrimary, Modifier.weight(1f))
                        Text(
                            text = "${events.size} 条",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                        )
                    }
                    if (events.isEmpty()) {
                        Text(
                            text = "暂无事件",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        events.asReversed().take(40).forEach { event ->
                            val trackSuffix = event.trackTitle.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            Text(
                                text = "${formatDiagnosticTime(event.timeMs)}  [${event.category}] ${event.code}$trackSuffix",
                                color = palette.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                            if (event.detail.isNotBlank()) {
                                Text(
                                    text = event.detail,
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 1.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanPillButton(
                        text = "清空事件",
                        filled = false,
                        onClick = { manager.clearDiagnosticEvents() },
                    )
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = "导出脱敏诊断",
                        onClick = onExport,
                    )
                }
                Text(
                    text = "导出通过系统文件选择器保存到你选择的位置；是否发给他人由你决定。",
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DiagSectionTitle(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(bottom = 4.dp),
    )
}

@Composable
private fun DiagRow(label: String, value: String) {
    val palette = YanTheme.palette
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 11.5.sp,
            modifier = Modifier.width(92.dp),
        )
        Text(
            text = value,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun statusText(status: String): String = when (status) {
    "playing" -> "正在播放"
    "paused" -> "已暂停"
    "buffering" -> "正在缓冲"
    "waiting_for_network" -> "等待网络"
    "idle_with_track" -> "已恢复，等待播放"
    else -> "空闲"
}
