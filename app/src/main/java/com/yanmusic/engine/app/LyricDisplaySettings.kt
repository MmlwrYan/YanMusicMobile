package com.yanmusic.engine.app

import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt

/**
 * 页面歌词显示的数值规则，对照桌面 lyric store：
 * fontScale 0.7–1.4（步进 0.1，默认 1）、fontWeightIndex 0–8 映射 W100–W900（默认 8=W900）、
 * wantTranslation 默认 false（桌面默认不显示翻译行）。封面模糊背景默认 false（桌面默认关闭，
 * 关闭时使用主题色背景而不是封面模糊图）。
 */
object LyricDisplaySettings {
    const val MIN_SCALE = 0.7f
    const val MAX_SCALE = 1.4f
    const val DEFAULT_SCALE = 1.0f
    const val DEFAULT_WEIGHT_INDEX = 8
    val WEIGHTS = intArrayOf(100, 200, 300, 400, 500, 600, 700, 800, 900)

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
}
