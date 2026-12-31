package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 歌词显示设置：翻译开关、字号、字重与封面模糊背景，数值语义对齐桌面 lyric store。
 * 仅提供在 Android 播放页中真实生效的项目；桌面端的歌词颜色、背景律动、歌词过滤、
 * 音译与写真透明度尚未实现，因此不在这里做假开关。
 */
@Composable
internal fun LyricDisplayDialog(manager: PlaybackManager, onDismiss: () -> Unit) {
    val palette = YanTheme.palette
    val showTranslation by manager.showLyricTranslation.collectAsState()
    val fontScale by manager.lyricFontScale.collectAsState()
    val fontWeightIndex by manager.lyricFontWeightIndex.collectAsState()
    val backgroundBlur by manager.lyricPageBackgroundBlur.collectAsState()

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
                            text = "歌词显示",
                            color = palette.textPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "页面歌词的翻译、字号、字重与封面背景（与桌面端同语义）",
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

                // 预览：与播放页共用同一套字号/字重设置。
                Text(
                    text = "预览",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
                val previewShape = RoundedCornerShape(12.dp)
                val previewScale = LyricDisplaySettings.normalizeScale(fontScale)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(previewShape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.7f), previewShape)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "♪ 当前播放的歌词",
                        color = palette.textPrimary,
                        fontSize = (18f * previewScale).sp,
                        fontWeight = LyricDisplaySettings.fontWeight(fontWeightIndex),
                        lineHeight = (26f * previewScale).sp,
                    )
                    if (showTranslation) {
                        Text(
                            text = "翻译行示例",
                            color = palette.textSecondary,
                            fontSize = (12.5f * previewScale).sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = (18f * previewScale).sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                SwitchRow(
                    title = "显示翻译",
                    subtitle = "有翻译时在歌词页面中显示翻译行（默认关闭，与桌面端一致）",
                    checked = showTranslation,
                    onCheckedChange = { manager.setShowLyricTranslation(it) },
                )
                DividerLine()
                StepperRow(
                    title = "字体大小",
                    subtitle = "范围 70%–140%，步进 10%（默认 100%）",
                    value = LyricDisplaySettings.scaleLabel(fontScale),
                    onDecrease = {
                        manager.setLyricFontScale(LyricDisplaySettings.stepScale(fontScale, -0.1f))
                    },
                    onIncrease = {
                        manager.setLyricFontScale(LyricDisplaySettings.stepScale(fontScale, 0.1f))
                    },
                    canDecrease = LyricDisplaySettings.normalizeScale(fontScale) > LyricDisplaySettings.MIN_SCALE,
                    canIncrease = LyricDisplaySettings.normalizeScale(fontScale) < LyricDisplaySettings.MAX_SCALE,
                )
                DividerLine()
                StepperRow(
                    title = "字体字重",
                    subtitle = "W100–W900（默认 W900，与桌面端一致）",
                    value = LyricDisplaySettings.weightLabel(fontWeightIndex),
                    onDecrease = {
                        manager.setLyricFontWeightIndex(
                            LyricDisplaySettings.stepWeight(fontWeightIndex, -1),
                        )
                    },
                    onIncrease = {
                        manager.setLyricFontWeightIndex(
                            LyricDisplaySettings.stepWeight(fontWeightIndex, 1),
                        )
                    },
                    canDecrease = LyricDisplaySettings.normalizeWeightIndex(fontWeightIndex) > 0,
                    canIncrease = LyricDisplaySettings.normalizeWeightIndex(fontWeightIndex) <
                        LyricDisplaySettings.WEIGHTS.lastIndex,
                )
                DividerLine()
                SwitchRow(
                    title = "封面模糊背景",
                    subtitle = "将封面图片模糊化作为歌词页背景；关闭时使用主题色背景（默认关闭）",
                    checked = backgroundBlur,
                    onCheckedChange = { manager.setLyricPageBackgroundBlur(it) },
                )
                Text(
                    text = "歌词颜色、背景律动、歌词过滤、音译与写真透明度等桌面项尚未在 Android 实现，" +
                        "因此这里不提供对应开关；桌面歌词窗口也不适用于移动端。",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 14.dp),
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
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.track,
                uncheckedBorderColor = palette.border,
            ),
        )
    }
}

@Composable
private fun StepperRow(
    title: String,
    subtitle: String,
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    canDecrease: Boolean,
    canIncrease: Boolean,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canDecrease) {
                YanPillButton(text = "−", onClick = onDecrease, filled = false)
            } else {
                Text(
                    text = "−",
                    color = palette.textSecondary.copy(alpha = 0.35f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Text(
                text = value,
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            if (canIncrease) {
                YanPillButton(text = "+", onClick = onIncrease, filled = false)
            } else {
                Text(
                    text = "+",
                    color = palette.textSecondary.copy(alpha = 0.35f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DividerLine() {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .height(1.dp)
            .background(palette.border.copy(alpha = 0.5f)),
    )
}
