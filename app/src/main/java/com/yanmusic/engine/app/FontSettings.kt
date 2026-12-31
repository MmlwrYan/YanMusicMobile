package com.yanmusic.engine.app

import androidx.compose.ui.text.font.FontFamily

/**
 * Android 可用的系统字体族。桌面端可枚举 Windows 已安装字体，移动端仅提供系统保证存在的
 * 字体族，并在设置界面明确说明这一映射；缺失的桌面字体名不会偷偷替换成别的字体。
 * key 与桌面默认值语义对齐：globalFont 默认 "system-ui"，lyricFont 默认 "follow"。
 */
enum class AppFont(val key: String, val label: String) {
    SYSTEM("system-ui", "系统默认"),
    SANS("sans-serif", "无衬线"),
    SERIF("serif", "衬线"),
    MONOSPACE("monospace", "等宽"),
    CURSIVE("cursive", "手写");

    fun family(): FontFamily = when (this) {
        SYSTEM -> FontFamily.Default
        SANS -> FontFamily.SansSerif
        SERIF -> FontFamily.Serif
        MONOSPACE -> FontFamily.Monospace
        CURSIVE -> FontFamily.Cursive
    }

    companion object {
        const val FOLLOW = "follow"

        fun fromKey(key: String?): AppFont = entries.firstOrNull { it.key == key } ?: SYSTEM

        /** 全局字体只接受已知系统族，非法值回退 system-ui。 */
        fun normalizeGlobal(key: String?): String = fromKey(key).key

        /** 歌词字体：follow 或已知系统族；非法值回退 follow。 */
        fun normalizeLyric(key: String?): String {
            if (key == FOLLOW) return FOLLOW
            return entries.firstOrNull { it.key == key }?.key ?: FOLLOW
        }

        fun globalLabel(key: String?): String = fromKey(key).label

        fun lyricLabel(lyricKey: String?, globalKey: String?): String =
            if (normalizeLyric(lyricKey) == FOLLOW) {
                "跟随全局（${globalLabel(globalKey)}）"
            } else {
                fromKey(lyricKey).label
            }

        fun resolveLyricFont(globalKey: String?, lyricKey: String?): FontFamily =
            if (normalizeLyric(lyricKey) == FOLLOW) {
                fromKey(normalizeGlobal(globalKey)).family()
            } else {
                fromKey(lyricKey).family()
            }
    }
}
