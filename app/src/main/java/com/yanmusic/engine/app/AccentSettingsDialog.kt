package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 主题色设置：来源跟随封面/预设/自定义，与桌面主题设置同语义；全局主题色开关为真实行为
 * （关闭后主界面使用默认蓝，播放页与迷你播放器仍使用所选主题色）。
 */
@Composable
internal fun AccentSettingsDialog(manager: PlaybackManager, onDismiss: () -> Unit) {
    val palette = YanTheme.palette
    val mode by manager.accentMode.collectAsState()
    val presetId by manager.accentPresetId.collectAsState()
    val customColor by manager.accentCustomColor.collectAsState()
    val global by manager.globalAccent.collectAsState()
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
                            text = "主题色",
                            color = palette.textPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "与桌面端一致：跟随封面 / 预设 / 自定义",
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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccentMode.entries.forEach { option ->
                        YanChip(
                            text = option.label,
                            selected = mode == option,
                            onClick = { manager.setAccentMode(option) },
                        )
                    }
                }
                when (mode) {
                    AccentMode.COVER -> {
                        Text(
                            text = "当前跟随歌曲封面取色；未播放或取色失败时使用默认蓝。切换歌曲后自动更新。",
                            color = palette.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                    AccentMode.PRESET -> {
                        Text(
                            text = "预设颜色",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                        AccentSettings.PRESETS.chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                row.forEach { preset ->
                                    AccentPresetItem(
                                        preset = preset,
                                        selected = presetId == preset.id,
                                        onClick = { manager.selectAccentPreset(preset.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    AccentMode.CUSTOM -> {
                        Text(
                            text = "自定义颜色（#RGB 或 #RRGGBB）",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                        var hexText by rememberSaveable(customColor) { mutableStateOf(customColor) }
                        var error by remember { mutableStateOf<String?>(null) }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val fieldShape = RoundedCornerShape(12.dp)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(fieldShape)
                                    .background(palette.card.copy(alpha = 0.9f))
                                    .border(1.dp, palette.border.copy(alpha = 0.8f), fieldShape)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                BasicTextField(
                                    value = hexText,
                                    onValueChange = {
                                        hexText = it
                                        error = null
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                                    cursorBrush = SolidColor(palette.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        AccentSettings.colorFromHex(hexText) ?: palette.track,
                                    )
                                    .border(1.dp, palette.border.copy(alpha = 0.8f), CircleShape),
                            )
                        }
                        error?.let {
                            Text(
                                text = it,
                                color = palette.danger,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        YanPillButton(
                            text = "应用自定义颜色",
                            onClick = {
                                if (manager.setAccentCustomColor(hexText)) {
                                    error = null
                                } else {
                                    error = "请输入有效的 #RGB 或 #RRGGBB 颜色"
                                }
                            },
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "全局主题色",
                            color = palette.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "开启时影响整个 App；关闭时只用于播放页与迷你播放器",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(
                        checked = global,
                        onCheckedChange = { manager.setGlobalAccent(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = palette.accent,
                            uncheckedThumbColor = palette.textSecondary,
                            uncheckedTrackColor = palette.track,
                            uncheckedBorderColor = palette.border,
                        ),
                    )
                }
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
private fun AccentPresetItem(
    preset: AccentPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.card.copy(alpha = 0.8f))
            .border(
                1.dp,
                if (selected) palette.accent else palette.border.copy(alpha = 0.7f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(AccentSettings.colorFromHex(preset.hex) ?: palette.accent),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = preset.name,
            color = if (selected) palette.accent else palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
