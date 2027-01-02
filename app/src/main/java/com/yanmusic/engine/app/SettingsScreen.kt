package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.demo.BuildConfig
import com.yanmusic.engine.ui.theme.YanTheme

/**
 * 独立设置页（桌面 `/main/settings` 的移动端对应）：
 * 把“我的”页里的外观、歌词、播放与数据设置集中到侧栏齿轮入口，分类对齐桌面设置分组。
 */
@Composable
fun SettingsScreen(
    manager: PlaybackManager,
    themeMode: ThemeMode,
    horizontalPadding: Dp,
    notificationsEnabled: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onImportLocal: () -> Unit,
    authState: AuthUiState,
    onSetAutoReceiveVip: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val accentMode by manager.accentMode.collectAsState()
    val accentPresetId by manager.accentPresetId.collectAsState()
    val accentCustomColor by manager.accentCustomColor.collectAsState()
    val globalAccent by manager.globalAccent.collectAsState()
    val globalFont by manager.globalFont.collectAsState()
    val lyricFont by manager.lyricFont.collectAsState()
    val showLyricTranslation by manager.showLyricTranslation.collectAsState()
    val lyricFontScale by manager.lyricFontScale.collectAsState()
    val lyricFontWeightIndex by manager.lyricFontWeightIndex.collectAsState()
    val lyricPageBackgroundBlur by manager.lyricPageBackgroundBlur.collectAsState()
    val showAudioQualityBadge by manager.showAudioQualityBadge.collectAsState()
    val showPlaylistCount by manager.showPlaylistCount.collectAsState()
    var showAccentDialog by rememberSaveable { mutableStateOf(false) }
    var showFontDialog by rememberSaveable { mutableStateOf(false) }
    var showLyricDisplayDialog by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 4.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "settingsHeader") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = palette.textPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Column {
                    Text(
                        text = "偏好设置",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "YanMusic Mobile ${BuildConfig.VERSION_NAME}",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        item(key = "appearanceTitle") {
            YanSectionTitle(title = "外观与界面", subtitle = "主题、主题色与字体与桌面端同语义")
        }
        item(key = "appearanceCard") {
            SettingsCard {
                SettingsRow(
                    icon = when (themeMode) {
                        ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                        ThemeMode.LIGHT -> Icons.Rounded.LightMode
                        ThemeMode.DARK -> Icons.Rounded.DarkMode
                    },
                    title = "主题",
                    subtitle = "${themeMode.label} · 点击切换",
                    onClick = { manager.cycleThemeMode() },
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Rounded.Palette,
                    title = "主题色",
                    subtitle = AccentSettings.modeDescription(
                        accentMode,
                        accentPresetId,
                        accentCustomColor,
                        globalAccent,
                    ),
                    onClick = { showAccentDialog = true },
                    trailing = {
                        val swatch = when (accentMode) {
                            AccentMode.PRESET -> AccentSettings.colorFromHex(
                                AccentSettings.preset(accentPresetId).hex,
                            ) ?: palette.accent
                            AccentMode.CUSTOM -> AccentSettings.colorFromHex(accentCustomColor)
                                ?: palette.accent
                            AccentMode.COVER -> palette.accent
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(swatch),
                        )
                    },
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Rounded.TextFields,
                    title = "字体",
                    subtitle = "全局：${AppFont.globalLabel(globalFont)} · 歌词：${AppFont.lyricLabel(lyricFont, globalFont)}",
                    onClick = { showFontDialog = true },
                )
            }
        }
        item(key = "interfaceTitle") {
            YanSectionTitle(title = "界面显示", subtitle = "播放器按钮上的音质音效徽标与播放列表计数")
        }
        item(key = "interfaceCard") {
            SettingsCard {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Equalizer,
                    title = "音质音效徽标",
                    subtitle = "在播放器音质按钮上显示当前实际音质或音效标识",
                    checked = showAudioQualityBadge,
                    onCheckedChange = { manager.setShowAudioQualityBadge(it) },
                )
                SettingsDivider()
                SettingsSwitchRow(
                    icon = Icons.Rounded.FormatListNumbered,
                    title = "播放列表计数",
                    subtitle = "在播放器播放列表图标上显示计数",
                    checked = showPlaylistCount,
                    onCheckedChange = { manager.setShowPlaylistCount(it) },
                )
            }
        }
        item(key = "lyricTitle") {
            YanSectionTitle(title = "页面歌词", subtitle = "播放页歌词的显示方式")
        }
        item(key = "lyricCard") {
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.Lyrics,
                    title = "歌词显示",
                    subtitle = "翻译：${if (showLyricTranslation) "显示" else "隐藏"} · 字号 " +
                        "${LyricDisplaySettings.scaleLabel(lyricFontScale)} · 字重 " +
                        "${LyricDisplaySettings.weightLabel(lyricFontWeightIndex)} · 封面模糊：" +
                        if (lyricPageBackgroundBlur) "开" else "关",
                    onClick = { showLyricDisplayDialog = true },
                )
            }
        }
        item(key = "playbackTitle") {
            YanSectionTitle(title = "播放体验", subtitle = "本地导入、通知栏与实验性开关")
        }
        item(key = "playbackCard") {
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "导入本地音乐",
                    subtitle = "保留的本地播放能力，不计入在线音源",
                    onClick = onImportLocal,
                )
                SettingsDivider()
                SettingsSwitchRow(
                    icon = Icons.Rounded.Science,
                    title = "自动领取 VIP（实验性）",
                    subtitle = "每次启动自动领取每日 VIP",
                    checked = authState.autoReceiveVip,
                    onCheckedChange = onSetAutoReceiveVip,
                )
                if (!notificationsEnabled) {
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Rounded.NotificationsOff,
                        title = "通知栏控制未开启",
                        subtitle = "通知栏播放/停止按钮不可用，播放仍会继续。点击前往系统设置开启。",
                        onClick = onOpenNotificationSettings,
                    )
                }
            }
        }
        item(key = "dataTitle") {
            YanSectionTitle(title = "数据与安全", subtitle = "脱敏事件与错误诊断")
        }
        item(key = "dataCard") {
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.Info,
                    title = "诊断与导出",
                    subtitle = "查看脱敏事件、错误分类与重试次数，手动导出",
                    onClick = onOpenDiagnostics,
                )
            }
        }
        item(key = "aboutTitle") {
            YanSectionTitle(title = "关于", subtitle = "第三方客户端与数据来源")
        }
        item(key = "aboutCard") {
            Text(
                text = "YanMusicMobile 是第三方客户端，不是酷狗官方产品。在线曲库、搜索与播放地址来自酷狗公开接口；" +
                    "版权、会员与地区限制由上游决定，应用不会绕过付费权益，也不会自动切换到其他音源。\n\n" +
                    "本机播放内核：Android MediaPlayer（系统媒体框架） · 当前版本：${BuildConfig.VERSION_NAME}",
                color = palette.textSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card.copy(alpha = 0.72f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            )
        }
    }
    if (showAccentDialog) {
        AccentSettingsDialog(manager = manager, onDismiss = { showAccentDialog = false })
    }
    if (showFontDialog) {
        FontSettingsDialog(manager = manager, onDismiss = { showFontDialog = false })
    }
    if (showLyricDisplayDialog) {
        LyricDisplayDialog(manager = manager, onDismiss = { showLyricDisplayDialog = false })
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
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
                fontSize = 11.5.sp,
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
private fun SettingsCard(content: @Composable () -> Unit) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.92f))
            .border(1.dp, palette.border.copy(alpha = 0.72f), shape),
    ) {
        content()
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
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
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsDivider() {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(palette.border.copy(alpha = 0.5f)),
    )
}
