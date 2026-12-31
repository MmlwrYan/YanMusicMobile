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
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 歌词显示设置：翻译/音译开关、字号、字重、已播/未播字色、歌词过滤、封面模糊背景与背景
 * 律动，语义对齐桌面 lyric store。仅提供在 Android 播放页中真实生效的项目；写真透明度、
 * 轮播与自动收起尚未实现，因此不在这里做假开关。
 */
@Composable
internal fun LyricDisplayDialog(manager: PlaybackManager, onDismiss: () -> Unit) {
    val palette = YanTheme.palette
    val showTranslation by manager.showLyricTranslation.collectAsState()
    val showRomanization by manager.showLyricRomanization.collectAsState()
    val fontScale by manager.lyricFontScale.collectAsState()
    val fontWeightIndex by manager.lyricFontWeightIndex.collectAsState()
    val backgroundBlur by manager.lyricPageBackgroundBlur.collectAsState()
    val backgroundRhythm by manager.lyricPageBackgroundRhythm.collectAsState()
    val playedColorValue by manager.lyricPlayedColor.collectAsState()
    val unplayedColorValue by manager.lyricUnplayedColor.collectAsState()
    val filterEnabled by manager.lyricFilterEnabled.collectAsState()
    val filterPattern by manager.lyricFilterPattern.collectAsState()
    val playerState by manager.state.collectAsState()
    var colorTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val coverFallbackColor = AccentSettings.colorFromHex(AccentSettings.DEFAULT_COLOR) ?: Color(0xFF0071E3)
    var coverColor by remember { mutableStateOf(coverFallbackColor) }
    LaunchedEffect(playerState.current?.coverUrl) {
        coverColor = extractAccentFromCover(playerState.current?.coverUrl.orEmpty()) ?: coverFallbackColor
    }
    val playedColor = LyricDisplaySettings.resolveColor(
        playedColorValue,
        coverColor,
        LyricDisplaySettings.DEFAULT_PLAYED_COLOR,
    )
    val unplayedColor = LyricDisplaySettings.resolveColor(
        unplayedColorValue,
        coverColor,
        LyricDisplaySettings.DEFAULT_UNPLAYED_COLOR,
    )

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
                            text = "页面歌词的翻译、音译、字号、字重、颜色、过滤与背景（与桌面端同语义）",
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
                        color = playedColor,
                        fontSize = (18f * previewScale).sp,
                        fontWeight = LyricDisplaySettings.fontWeight(fontWeightIndex),
                        lineHeight = (26f * previewScale).sp,
                    )
                    Text(
                        text = "未播放歌词示例",
                        color = unplayedColor.copy(alpha = 0.72f),
                        fontSize = (14f * previewScale).sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = (20f * previewScale).sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (showRomanization) {
                        Text(
                            text = "Romanization sample",
                            color = playedColor.copy(alpha = 0.70f),
                            fontSize = (12.5f * previewScale).sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = (18f * previewScale).sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (showTranslation) {
                        Text(
                            text = "翻译行示例",
                            color = playedColor.copy(alpha = if (showRomanization) 0.55f else 0.70f),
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
                SwitchRow(
                    title = "显示音译",
                    subtitle = "有音译时在歌词页面中显示音译行（默认关闭，与桌面端一致）",
                    checked = showRomanization,
                    onCheckedChange = { manager.setShowLyricRomanization(it) },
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
                Text(
                    text = "歌词颜色",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    text = "已播字色用于当前高亮行，未播字色用于其余行；支持预设、跟随封面或自定义 #RRGGBB。",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                ColorRow(
                    title = "已播字色",
                    valueLabel = LyricDisplaySettings.colorLabel(
                        playedColorValue,
                        LyricDisplaySettings.DEFAULT_PLAYED_COLOR,
                    ),
                    swatch = playedColor,
                    onClick = { colorTarget = "played" },
                    modifier = Modifier.padding(top = 8.dp),
                )
                ColorRow(
                    title = "未播字色",
                    valueLabel = LyricDisplaySettings.colorLabel(
                        unplayedColorValue,
                        LyricDisplaySettings.DEFAULT_UNPLAYED_COLOR,
                    ),
                    swatch = unplayedColor,
                    onClick = { colorTarget = "unplayed" },
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (playedColorValue.isNotEmpty() || unplayedColorValue.isNotEmpty()) {
                    Text(
                        text = "恢复默认字色",
                        color = palette.accent,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                manager.setLyricPlayedColor("")
                                manager.setLyricUnplayedColor("")
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                DividerLine()
                SwitchRow(
                    title = "歌词过滤",
                    subtitle = "启用后隐藏制作人、版权声明等非歌词行（默认关闭，与桌面端一致）",
                    checked = filterEnabled,
                    onCheckedChange = { manager.setLyricFilterEnabled(it) },
                )
                if (filterEnabled) {
                    Text(
                        text = "过滤表达式",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        text = "正则表达式，留空时使用桌面同一默认表达式；非法表达式不会隐藏任何行。",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val fieldShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(fieldShape)
                            .background(palette.card.copy(alpha = 0.9f))
                            .border(1.dp, palette.border.copy(alpha = 0.8f), fieldShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (filterPattern.isEmpty()) {
                            Text(
                                text = "留空使用默认表达式：${LyricFilter.DEFAULT_PATTERN}",
                                color = palette.textTertiary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                        }
                        BasicTextField(
                            value = filterPattern,
                            onValueChange = { manager.setLyricFilterPattern(it) },
                            textStyle = TextStyle(
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                        )
                    }
                    if (filterPattern.isNotEmpty()) {
                        val valid = LyricFilter.isPatternValid(filterPattern)
                        Text(
                            text = if (valid) {
                                "自定义表达式生效中（正则，包含匹配）"
                            } else {
                                "表达式无效：当前不会过滤任何歌词行"
                            },
                            color = if (valid) palette.textSecondary else palette.danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            text = "恢复默认表达式",
                            color = palette.accent,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { manager.setLyricFilterPattern("") }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    } else {
                        Text(
                            text = "当前使用默认歌词过滤表达式（留空）",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                DividerLine()
                SwitchRow(
                    title = "封面模糊背景",
                    subtitle = "将封面图片模糊化作为歌词页背景；关闭时使用主题色背景（默认关闭）",
                    checked = backgroundBlur,
                    onCheckedChange = { manager.setLyricPageBackgroundBlur(it) },
                )
                SwitchRow(
                    title = "背景律动",
                    subtitle = "开启后，歌词页封面模糊背景会变成流动色块效果，会增加性能消耗（需先开启封面模糊背景）",
                    checked = backgroundRhythm,
                    onCheckedChange = { manager.setLyricPageBackgroundRhythm(it) },
                    enabled = backgroundBlur,
                )
                if (!backgroundBlur) {
                    Text(
                        text = "“背景律动”需要先开启“封面模糊背景”才会生效。",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    text = "写真透明度、自动轮播与歌词自动收起等桌面项尚未在 Android 实现，" +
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

    val target = colorTarget
    if (target != null) {
        LyricColorDialog(
            title = if (target == "played") "选择已播字色" else "选择未播字色",
            currentValue = if (target == "played") playedColorValue else unplayedColorValue,
            coverColor = coverColor,
            defaultHex = if (target == "played") {
                LyricDisplaySettings.DEFAULT_PLAYED_COLOR
            } else {
                LyricDisplaySettings.DEFAULT_UNPLAYED_COLOR
            },
            onApply = { value ->
                if (target == "played") {
                    manager.setLyricPlayedColor(value)
                } else {
                    manager.setLyricUnplayedColor(value)
                }
                colorTarget = null
            },
            onDismiss = { colorTarget = null },
        )
    }
}

@Composable
private fun ColorRow(
    title: String,
    valueLabel: String,
    swatch: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.8f))
            .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueLabel,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(1.dp, palette.border, CircleShape),
        )
    }
}

@Composable
private fun LyricColorDialog(
    title: String,
    currentValue: String,
    coverColor: Color,
    defaultHex: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = YanTheme.palette
    var draft by remember(currentValue) { mutableStateOf(currentValue) }
    var error by remember { mutableStateOf<String?>(null) }
    val previewColor = LyricDisplaySettings.resolveColor(draft, coverColor, defaultHex)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 40.dp),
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
                    Text(
                        text = title,
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.textSecondary,
                        )
                    }
                }
                Text(
                    text = "预设、跟随当前封面取色或自定义 hex；留空恢复该行默认字色。",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                val previewShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(previewShape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.7f), previewShape)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(previewColor)
                            .border(1.dp, palette.border, CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "预览：当前歌词",
                        color = previewColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Text(
                    text = "预设颜色",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                LyricDisplaySettings.COLOR_PRESETS.chunked(3).forEach { rowColors ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowColors.forEach { hex ->
                            val selected = draft.equals(hex, ignoreCase = true)
                            val swatchShape = RoundedCornerShape(10.dp)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(swatchShape)
                                    .background(AccentSettings.colorFromHex(hex) ?: palette.track)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) palette.textPrimary else palette.border,
                                        shape = swatchShape,
                                    )
                                    .clickable {
                                        draft = hex
                                        error = null
                                    },
                            )
                        }
                        repeat(3 - rowColors.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                val coverSelected = draft == LyricDisplaySettings.COVER_COLOR
                val coverShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(coverShape)
                        .background(if (coverSelected) palette.accentSoft else palette.card.copy(alpha = 0.8f))
                        .border(
                            1.dp,
                            if (coverSelected) palette.accent else palette.border.copy(alpha = 0.7f),
                            coverShape,
                        )
                        .clickable {
                            draft = LyricDisplaySettings.COVER_COLOR
                            error = null
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(coverColor)
                            .border(1.dp, palette.border, CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "跟随封面取色",
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    if (coverSelected) {
                        Text("已选", color = palette.accent, fontSize = 11.sp)
                    }
                }

                Text(
                    text = "自定义颜色（#RGB 或 #RRGGBB）",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                val fieldShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(fieldShape)
                        .background(palette.card.copy(alpha = 0.9f))
                        .border(1.dp, palette.border.copy(alpha = 0.8f), fieldShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    val fieldValue = if (draft == LyricDisplaySettings.COVER_COLOR) "" else draft
                    if (fieldValue.isBlank()) {
                        Text(
                            text = if (coverSelected) {
                                "已选择跟随封面；输入颜色可改为自定义"
                            } else {
                                "留空使用默认（$defaultHex）"
                            },
                            color = palette.textTertiary,
                            fontSize = 12.sp,
                        )
                    }
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { value ->
                            draft = value.trim()
                            error = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                error?.let { message ->
                    Text(
                        text = message,
                        color = palette.danger,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "恢复默认",
                        color = palette.accent,
                        fontSize = 12.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                draft = ""
                                error = null
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    YanPillButton(text = "取消", filled = false, onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = "确定",
                        onClick = {
                            val raw = draft.trim()
                            val resolved = when {
                                raw.isEmpty() -> ""
                                raw == LyricDisplaySettings.COVER_COLOR -> LyricDisplaySettings.COVER_COLOR
                                else -> AccentSettings.normalizeHex(raw)?.lowercase()
                            }
                            if (resolved == null) {
                                error = "请输入有效的 #RGB 或 #RRGGBB 颜色，或选择跟随封面"
                            } else {
                                onApply(resolved)
                            }
                        },
                    )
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
    enabled: Boolean = true,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary.copy(alpha = if (enabled) 1f else 0.55f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary.copy(alpha = if (enabled) 1f else 0.55f),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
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
