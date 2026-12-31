package com.yanmusic.engine.app

import androidx.compose.ui.graphics.Color

enum class AccentMode(val key: String, val label: String) {
    COVER("cover", "跟随封面"),
    PRESET("preset", "预设"),
    CUSTOM("custom", "自定义");

    companion object {
        fun fromKey(key: String?): AccentMode = entries.firstOrNull { it.key == key } ?: COVER
    }
}

data class AccentPreset(
    val id: String,
    val name: String,
    val hex: String,
)

/** 主题色预设与解析，逐项对齐桌面 `utils/color.ts` 的 ACCENT_PRESETS / DEFAULT_ACCENT。 */
object AccentSettings {
    const val DEFAULT_COLOR = "#0071E3"

    val PRESETS = listOf(
        AccentPreset("default", "默认蓝", "#0071E3"),
        AccentPreset("crimson", "赤焰红", "#EF4444"),
        AccentPreset("rose", "玫瑰粉", "#EC4899"),
        AccentPreset("purple", "暮色紫", "#8B5CF6"),
        AccentPreset("indigo", "靛青", "#6366F1"),
        AccentPreset("sky", "天蓝", "#0EA5E9"),
        AccentPreset("teal", "薄荷", "#14B8A6"),
        AccentPreset("forest", "森绿", "#22C55E"),
        AccentPreset("amber", "琥珀", "#F59E0B"),
        AccentPreset("orange", "落日橙", "#F97316"),
    )

    fun preset(id: String?): AccentPreset = PRESETS.firstOrNull { it.id == id } ?: PRESETS[0]

    /** 接受 `#RGB`、`#RRGGBB`（# 可省略）；返回大写 `#RRGGBB`，非法返回 null。 */
    fun normalizeHex(input: String): String? {
        val text = input.trim().removePrefix("#")
        if (text.length != 3 && text.length != 6) return null
        if (!text.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val expanded = if (text.length == 3) text.map { "$it$it" }.joinToString("") else text
        return "#" + expanded.uppercase()
    }

    fun colorFromHex(hex: String): Color? {
        val normalized = normalizeHex(hex) ?: return null
        val rgb = normalized.removePrefix("#").toLongOrNull(16) ?: return null
        return Color(0xFF000000L or rgb)
    }

    fun resolveAccent(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        coverColor: Color,
    ): Color = when (mode) {
        AccentMode.COVER -> coverColor
        AccentMode.PRESET -> colorFromHex(preset(presetId).hex) ?: Color(0xFF0071E3)
        AccentMode.CUSTOM -> colorFromHex(customColor) ?: Color(0xFF0071E3)
    }

    fun modeDescription(
        mode: AccentMode,
        presetId: String,
        customColor: String,
        globalAccent: Boolean,
    ): String {
        val source = when (mode) {
            AccentMode.COVER -> "跟随当前封面取色"
            AccentMode.PRESET -> "预设 · ${preset(presetId).name}"
            AccentMode.CUSTOM -> "自定义 · $customColor"
        }
        val scope = if (globalAccent) "全局" else "仅播放区"
        return "$source · $scope"
    }
}
