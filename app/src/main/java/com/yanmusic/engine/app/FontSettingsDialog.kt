package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 字体设置：全局字体（system-ui → 系统字体族）与页面歌词字体（follow 或单独字体族），
 * 语义对齐桌面 FontSettingsSection；Android 仅列出系统可用字体族，不冒充桌面已安装的其他
 * 字体。设置即时生效并持久化。
 */
@Composable
internal fun FontSettingsDialog(manager: PlaybackManager, onDismiss: () -> Unit) {
    val palette = YanTheme.palette
    val globalFont by manager.globalFont.collectAsState()
    val lyricFont by manager.lyricFont.collectAsState()
    val globalFamily = AppFont.fromKey(globalFont).family()
    val lyricFamily = AppFont.resolveLyricFont(globalFont, lyricFont)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(20.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.background)
                    .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "字体",
                            color = palette.textPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "全局字体与页面歌词字体（与桌面端同语义）",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.textSecondary,
                        )
                    }
                }
                Text(
                    text = "预览",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
                val previewShape = RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(previewShape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.7f), previewShape)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "全局预览：YanMusic 听歌",
                        color = palette.textPrimary,
                        fontFamily = globalFamily,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "歌词预览：♪ 当前播放的歌词",
                        color = palette.textSecondary,
                        fontFamily = lyricFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                Text(
                    text = "全局字体",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    text = "应用到软件内所有区域的默认字体",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                )
                AppFont.entries.forEach { font ->
                    FontOptionRow(
                        label = font.label,
                        selected = globalFont == font.key,
                        onClick = { manager.setGlobalFont(font.key) },
                    )
                }

                Text(
                    text = "页面歌词字体",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    text = "歌词页面使用的字体，跟随全局或单独指定",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                )
                FontOptionRow(
                    label = "跟随全局（${AppFont.globalLabel(globalFont)}）",
                    selected = lyricFont == AppFont.FOLLOW,
                    onClick = { manager.setLyricFont(AppFont.FOLLOW) },
                )
                AppFont.entries.forEach { font ->
                    FontOptionRow(
                        label = font.label,
                        selected = lyricFont == font.key,
                        onClick = { manager.setLyricFont(font.key) },
                    )
                }
                Text(
                    text = "Android 仅提供系统可用的字体族（系统默认/无衬线/衬线/等宽/手写）；" +
                        "桌面端其他已安装字体会明确标注为不可用，不会偷偷替换为其他字体。",
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    YanPillButton(text = "完成", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun FontOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.card.copy(alpha = 0.75f))
            .border(
                1.dp,
                if (selected) palette.accent else palette.border.copy(alpha = 0.65f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) palette.accent else palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
