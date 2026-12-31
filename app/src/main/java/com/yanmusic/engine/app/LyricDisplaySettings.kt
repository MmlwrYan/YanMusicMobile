package com.yanmusic.engine.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt

/**
 * 页面歌词显示的数值规则，对照桌面 lyric store：
 * fontScale 0.7–1.4（步进 0.1，默认 1）、fontWeightIndex 0–8 映射 W100–W900（默认 8=W900）、
 * wantTranslation 默认 false（桌面默认不显示翻译行）。封面模糊背景默认 false（桌面默认关闭，
 * 关闭时使用主题色背景而不是封面模糊图）。歌词颜色默认已播 #31cfa1、未播 #ffffff，
 * 同时支持 `__cover__`（跟随当前封面取色）与自定义 hex；歌词过滤默认关闭，
 * 留空使用桌面同一默认正则（制作人、版权声明等行）。
 */
object LyricDisplaySettings {
    const val MIN_SCALE = 0.7f
    const val MAX_SCALE = 1.4f
    const val DEFAULT_SCALE = 1.0f
    const val DEFAULT_WEIGHT_INDEX = 8
    const val DEFAULT_PLAYED_COLOR = "#31cfa1"
    const val DEFAULT_UNPLAYED_COLOR = "#ffffff"
    const val COVER_COLOR = "__cover__"
    val WEIGHTS = intArrayOf(100, 200, 300, 400, 500, 600, 700, 800, 900)
    val COLOR_PRESETS = listOf(
        "#31cfa1", "#0071e3", "#8b5cf6", "#ef476f", "#f59e0b", "#22c55e",
        "#60a5fa", "#f97316", "#e11d48", "#14b8a6", "#a855f7", "#ffffff",
    )

    fun normalizeScale(scale: Float): Float {
        if (!scale.isFinite()) return DEFAULT_SCALE
        val clamped = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        return ((clamped * 10f).roundToInt() / 10f).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    fun normalizeWeightIndex(index: Int): Int = index.coerceIn(0, WEIGHTS.lastIndex)

    fun weightValue(index: Int): Int = WEIGHTS[normalizeWeightIndex(index)]

    fun fontWeight(index: Int): FontWeight = FontWeight(weightValue(index))

    fun scaleLabel(scale: Float): String = "${(normalizeScale(scale) * 100f).roundToInt()}%"

    fun weightLabel(index: Int): String = "W${weightValue(index)}"

    fun stepScale(scale: Float, delta: Float): Float = normalizeScale(normalizeScale(scale) + delta)

    fun stepWeight(index: Int, delta: Int): Int = normalizeWeightIndex(index + delta)

    /**
     * 归一化歌词颜色：空 = 使用默认；`__cover__` = 跟随封面；`#RGB/#RRGGBB` 归一化为小写
     * `#rrggbb`；其他非法值回退为空（默认），避免把非法 CSS 颜色带入渲染。
     */
    fun normalizeColor(value: String?): String {
        val raw = value?.trim().orEmpty()
        if (raw == COVER_COLOR) return COVER_COLOR
        if (raw.isEmpty()) return ""
        return AccentSettings.normalizeHex(raw)?.lowercase() ?: ""
    }

    fun resolveColor(value: String?, coverColor: Color, defaultHex: String): Color {
        val fallback = AccentSettings.colorFromHex(defaultHex) ?: Color.White
        return when (val normalized = normalizeColor(value)) {
            COVER_COLOR -> coverColor
            "" -> fallback
            else -> AccentSettings.colorFromHex(normalized) ?: fallback
        }
    }

    fun colorLabel(value: String?, defaultHex: String): String = when (val normalized = normalizeColor(value)) {
        "" -> "默认（$defaultHex）"
        COVER_COLOR -> "跟随封面"
        else -> normalized
    }
}

/** 页面歌词过滤，语义对照桌面 `testLyricFilter`（正则包含匹配，非法表达式不过滤任何行）。 */
object LyricFilter {
    const val MAX_PATTERN_LENGTH = 2_000
    const val DEFAULT_PATTERN =
        "^(作词|作曲|编曲|制作人|录音|混音|母带|出品|发行|企划|监制|和声|吉他|贝斯|鼓|键盘|弦乐|词|曲|编|唱片|OP|SP|原唱|翻唱|许可|音乐人|纯音乐|宣推|协作推广|策划|统筹|营销|推广|制作|配唱|和音|弦乐编写|人声录音|人声编辑)[：:]|^(Lyrics|Composed|Produced|Written|Arranged|Mixed|Mastered|Recorded|Performed) by[：:]|^[『「【].*[』」】]$|未经著作权人许可|不得翻唱|翻录或使用|听歌就在"

    fun sanitizePattern(pattern: String): String = pattern.take(MAX_PATTERN_LENGTH)

    fun effectivePattern(pattern: String?): String =
        pattern?.trim()?.ifBlank { DEFAULT_PATTERN } ?: DEFAULT_PATTERN

    /** 编译失败返回 null；调用方按“无效表达式不过滤”处理，与桌面一致。 */
    fun compile(pattern: String?): Regex? = runCatching { Regex(effectivePattern(pattern)) }.getOrNull()

    fun isPatternValid(pattern: String?): Boolean = compile(pattern) != null

    fun shouldFilter(text: String, enabled: Boolean, pattern: String?): Boolean {
        if (!enabled || text.isEmpty()) return false
        val regex = compile(pattern) ?: return false
        return regex.containsMatchIn(text)
    }

    /** 返回未被过滤的行索引（保持原顺序）；禁用/非法表达式时返回全部行。 */
    fun visibleIndices(lines: List<LyricLine>, enabled: Boolean, pattern: String?): List<Int> {
        if (!enabled) return lines.indices.toList()
        val regex = compile(pattern) ?: return lines.indices.toList()
        return lines.indices.filter { index ->
            lines[index].text.isEmpty() || !regex.containsMatchIn(lines[index].text)
        }
    }

    /**
     * 当前实际行被过滤时回退到上一条可见行（桌面 resolveVisibleIndex 行为）；
     * 没有更早的可见行时返回 -1（不把别的歌词当作当前行高亮）。
     */
    fun resolveActiveLineIndex(visibleIndices: List<Int>, activeLineIndex: Int): Int {
        if (activeLineIndex < 0 || visibleIndices.isEmpty()) return -1
        if (activeLineIndex in visibleIndices) return activeLineIndex
        return visibleIndices.lastOrNull { it < activeLineIndex } ?: -1
    }
}
