package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 新建歌单对话框：对照桌面 `Sidebar.vue` 的“新建歌单”弹窗
 * （标题 + 说明 + 名称输入框 + “设为隐私歌单 / 仅自己可见”开关 + 取消/创建）。
 */
@Composable
internal fun CreatePlaylistDialog(
    userPlaylists: UserPlaylistManager,
    onDismiss: () -> Unit,
) {
    val palette = YanTheme.palette
    var name by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.elevated)
                    .border(1.dp, palette.border, RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "新建歌单",
                            color = palette.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "输入歌单名称，可选设为隐私歌单。",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    IconButton(
                        onClick = { if (!submitting) onDismiss() },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                val fieldShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(fieldShape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border, fieldShape)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isBlank()) {
                        Text(text = "请输入歌单名称", color = palette.textTertiary, fontSize = 14.sp)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = { if (!submitting) name = it.take(60) },
                        singleLine = true,
                        enabled = !submitting,
                        textStyle = TextStyle(
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card.copy(alpha = 0.85f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "设为隐私歌单",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "仅自己可见",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(
                        checked = isPrivate,
                        onCheckedChange = { if (!submitting) isPrivate = it },
                        enabled = !submitting,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = palette.accent,
                            uncheckedThumbColor = palette.textTertiary,
                            uncheckedTrackColor = palette.card,
                            uncheckedBorderColor = palette.border,
                        ),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanPillButton(
                        text = "取消",
                        filled = false,
                        enabled = !submitting,
                        onClick = onDismiss,
                    )
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = if (submitting) "创建中…" else "创建",
                        enabled = !submitting && name.isNotBlank(),
                        onClick = {
                            if (!submitting && name.isNotBlank()) {
                                submitting = true
                                userPlaylists.createPlaylist(name, isPrivate) { ok ->
                                    submitting = false
                                    if (ok) onDismiss()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 删除歌单 / 取消收藏确认框：标题与描述对照桌面 `Sidebar.vue`
 * （自建“删除歌单 / 确定要删除「name」吗？”，收藏“取消收藏 / 确定要取消收藏「name」吗？”）。
 */
@Composable
internal fun RemovePlaylistDialog(
    entry: UserPlaylistEntry,
    userPlaylists: UserPlaylistManager,
    onDismiss: () -> Unit,
    onRemoved: (() -> Unit)? = null,
) {
    val palette = YanTheme.palette
    var submitting by remember { mutableStateOf(false) }
    val owned = entry.isOwner
    val action = if (owned) "删除" else "取消收藏"
    Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.elevated)
                    .border(1.dp, palette.border, RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (owned) "删除歌单" else "取消收藏",
                            color = palette.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "确定要${action}「${entry.name.ifBlank { "歌单" }}」吗？",
                            color = palette.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    IconButton(
                        onClick = { if (!submitting) onDismiss() },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanPillButton(
                        text = "取消",
                        filled = false,
                        enabled = !submitting,
                        onClick = onDismiss,
                    )
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = if (submitting) "处理中…" else action,
                        enabled = !submitting,
                        danger = true,
                        onClick = {
                            if (!submitting) {
                                submitting = true
                                userPlaylists.deletePlaylist(entry) { ok ->
                                    submitting = false
                                    if (ok) {
                                        onRemoved?.invoke()
                                        onDismiss()
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * “添加到歌单”选择区（作为歌曲操作弹窗的内容切换）：
 * 只列出自建歌单（桌面 `selectablePlaylists = getCreatedPlaylists`），点击即添加。
 */
@Composable
internal fun AddToPlaylistPicker(
    track: Track,
    userPlaylists: UserPlaylistManager,
    session: KugouSession,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val state by userPlaylists.state.collectAsState()
    LaunchedEffect(session.userId) { userPlaylists.load(session.userId) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = "返回歌曲操作",
                tint = palette.textPrimary,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
            Text(
                text = "添加到歌单",
                color = palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "《${track.title}》",
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    when {
        state.loading && state.entries.isEmpty() -> Box(
            modifier = Modifier.fillMaxWidth().height(96.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
        }
        state.created.isEmpty() && state.error != null -> Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = state.error.orEmpty(),
                color = palette.danger,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Text(
                text = "重试",
                color = palette.accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { userPlaylists.load(session.userId, force = true) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        state.created.isEmpty() -> Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "暂无可用歌单", color = palette.textSecondary, fontSize = 12.5.sp)
        }
        else -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            state.created.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPick(entry.listId) }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(
                        url = entry.coverUrl,
                        title = entry.name,
                        modifier = Modifier.size(38.dp),
                        shape = RoundedCornerShape(10.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.name,
                            color = palette.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${entry.songCount} 首",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
