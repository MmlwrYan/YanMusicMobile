package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricDisplaySettingsTest {
    @Test
    fun scaleAndWeightNormalizationMatchesDesktopRanges() {
        assertEquals(1.0f, LyricDisplaySettings.normalizeScale(Float.NaN))
        assertEquals(1.0f, LyricDisplaySettings.normalizeScale(Float.POSITIVE_INFINITY))
        assertEquals(1.0f, LyricDisplaySettings.normalizeScale(Float.NEGATIVE_INFINITY))
        assertEquals(0.7f, LyricDisplaySettings.normalizeScale(0.65f))
        assertEquals(0.7f, LyricDisplaySettings.normalizeScale(0.7f))
        assertEquals(1.0f, LyricDisplaySettings.normalizeScale(1.04f))
        assertEquals(1.4f, LyricDisplaySettings.normalizeScale(1.4f))
        assertEquals(1.4f, LyricDisplaySettings.normalizeScale(2.0f))
        assertEquals(0.9f, LyricDisplaySettings.normalizeScale(0.88f))

        assertEquals(0, LyricDisplaySettings.normalizeWeightIndex(-1))
        assertEquals(8, LyricDisplaySettings.normalizeWeightIndex(8))
        assertEquals(8, LyricDisplaySettings.normalizeWeightIndex(9))
        assertEquals(100, LyricDisplaySettings.weightValue(-1))
        assertEquals(500, LyricDisplaySettings.weightValue(4))
        assertEquals(900, LyricDisplaySettings.weightValue(8))

        assertEquals("100%", LyricDisplaySettings.scaleLabel(1.0f))
        assertEquals("70%", LyricDisplaySettings.scaleLabel(0.7f))
        assertEquals("140%", LyricDisplaySettings.scaleLabel(1.4f))
        assertEquals("W100", LyricDisplaySettings.weightLabel(0))
        assertEquals("W900", LyricDisplaySettings.weightLabel(8))
        assertEquals("W900", LyricDisplaySettings.weightLabel(99))
    }

    @Test
    fun stepScaleAndWeightClampAtBounds() {
        assertEquals(1.1f, LyricDisplaySettings.stepScale(1.0f, 0.1f))
        assertEquals(0.9f, LyricDisplaySettings.stepScale(1.0f, -0.1f))
        assertEquals(1.4f, LyricDisplaySettings.stepScale(1.4f, 0.1f))
        assertEquals(0.7f, LyricDisplaySettings.stepScale(0.7f, -0.1f))
        assertEquals(0, LyricDisplaySettings.stepWeight(0, -1))
        assertEquals(8, LyricDisplaySettings.stepWeight(8, 1))
        assertEquals(5, LyricDisplaySettings.stepWeight(4, 1))
        assertEquals(3, LyricDisplaySettings.stepWeight(4, -1))
        assertEquals(100, LyricDisplaySettings.fontWeight(0).weight)
        assertEquals(900, LyricDisplaySettings.fontWeight(8).weight)
    }

    @Test
    fun lyricColorsNormalizeAndResolveCoverAndFallback() {
        assertEquals("", LyricDisplaySettings.normalizeColor(null))
        assertEquals("", LyricDisplaySettings.normalizeColor(""))
        assertEquals("", LyricDisplaySettings.normalizeColor("not-a-color"))
        assertEquals("", LyricDisplaySettings.normalizeColor("#12345"))
        assertEquals(LyricDisplaySettings.COVER_COLOR, LyricDisplaySettings.normalizeColor(" __cover__ "))
        assertEquals("#aabbcc", LyricDisplaySettings.normalizeColor("#AbC"))
        assertEquals("#123456", LyricDisplaySettings.normalizeColor("123456"))

        val cover = Color(0xFF123456)
        assertEquals(
            Color(0xFF31CFA1),
            LyricDisplaySettings.resolveColor("", cover, LyricDisplaySettings.DEFAULT_PLAYED_COLOR),
        )
        assertEquals(
            Color.White,
            LyricDisplaySettings.resolveColor(null, cover, LyricDisplaySettings.DEFAULT_UNPLAYED_COLOR),
        )
        assertEquals(
            cover,
            LyricDisplaySettings.resolveColor(
                LyricDisplaySettings.COVER_COLOR,
                cover,
                LyricDisplaySettings.DEFAULT_PLAYED_COLOR,
            ),
        )
        assertEquals(
            Color(0xFFABCDEF),
            LyricDisplaySettings.resolveColor("#ABCDEF", cover, LyricDisplaySettings.DEFAULT_PLAYED_COLOR),
        )
        assertEquals(
            "默认（${LyricDisplaySettings.DEFAULT_PLAYED_COLOR}）",
            LyricDisplaySettings.colorLabel("", LyricDisplaySettings.DEFAULT_PLAYED_COLOR),
        )
        assertEquals("跟随封面", LyricDisplaySettings.colorLabel(LyricDisplaySettings.COVER_COLOR, "#000000"))
        assertEquals("#abcdef", LyricDisplaySettings.colorLabel("#ABCDEF", "#000000"))
    }

    @Test
    fun lyricFilterUsesDefaultPatternAndVisibleLineFallback() {
        assertTrue(LyricFilter.shouldFilter("作词：方文山", true, ""))
        assertTrue(LyricFilter.shouldFilter("作词：方文山", true, "   "))
        assertTrue(LyricFilter.shouldFilter("这里有广告", true, "广告"))
        assertFalse(LyricFilter.shouldFilter("作曲：周杰伦", true, "作词"))
        assertFalse(LyricFilter.shouldFilter("作词：方文山", false, ""))
        assertFalse(LyricFilter.shouldFilter("", true, ""))
        assertFalse(LyricFilter.shouldFilter("作词：方文山", true, "("))
        assertFalse(LyricFilter.isPatternValid("("))
        assertTrue(LyricFilter.isPatternValid(""))
        assertTrue(LyricFilter.isPatternValid("作词.*"))

        val lines = listOf(
            LyricLine(0, "作词：方文山"),
            LyricLine(1_000, "第一句歌词"),
            LyricLine(2_000, "作曲：周杰伦"),
            LyricLine(3_000, "第二句歌词"),
        )
        assertEquals(listOf(1, 3), LyricFilter.visibleIndices(lines, true, ""))
        assertEquals(listOf(0, 1, 2, 3), LyricFilter.visibleIndices(lines, false, ""))
        assertEquals(listOf(0, 1, 2, 3), LyricFilter.visibleIndices(lines, true, "("))
        assertEquals(1, LyricFilter.resolveActiveLineIndex(listOf(1, 3), 1))
        assertEquals(1, LyricFilter.resolveActiveLineIndex(listOf(1, 3), 2))
        assertEquals(-1, LyricFilter.resolveActiveLineIndex(listOf(3), 1))
        assertEquals(-1, LyricFilter.resolveActiveLineIndex(emptyList(), 2))
        assertEquals(-1, LyricFilter.resolveActiveLineIndex(listOf(1, 3), -1))
        assertEquals(2_000, LyricFilter.sanitizePattern("x".repeat(2_500)).length)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsLyricDisplayTest {
    @Test
    fun lyricDisplayDefaultsPersistAndSanitize() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            val defaults = store.load()
            assertEquals(false, defaults.showLyricTranslation)
            assertEquals(1.0f, defaults.lyricFontScale)
            assertEquals(8, defaults.lyricFontWeightIndex)
            assertEquals(false, defaults.lyricPageBackgroundBlur)

            store.saveLyricDisplay(
                showTranslation = true,
                fontScale = 1.3f,
                fontWeightIndex = 5,
                backgroundBlur = true,
            )
            val saved = SettingsStore(context).load()
            assertEquals(true, saved.showLyricTranslation)
            assertEquals(1.3f, saved.lyricFontScale, 0.0001f)
            assertEquals(5, saved.lyricFontWeightIndex)
            assertEquals(true, saved.lyricPageBackgroundBlur)

            store.saveLyricDisplay(false, Float.NaN, -3, false)
            val sanitizedLow = SettingsStore(context).load()
            assertEquals(1.0f, sanitizedLow.lyricFontScale)
            assertEquals(0, sanitizedLow.lyricFontWeightIndex)
            assertEquals(false, sanitizedLow.showLyricTranslation)

            store.saveLyricDisplay(true, 5.0f, 99, true)
            val sanitizedHigh = SettingsStore(context).load()
            assertEquals(1.4f, sanitizedHigh.lyricFontScale)
            assertEquals(8, sanitizedHigh.lyricFontWeightIndex)
        } finally {
            runCatching { store.saveLyricDisplay(false, 1.0f, 8, false) }
        }
    }

    @Test
    fun showLyricRomanizationDefaultsFalseAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            assertEquals(false, store.load().showLyricRomanization)
            store.saveLyricRomanization(true)
            assertEquals(true, SettingsStore(context).load().showLyricRomanization)
            store.saveLyricRomanization(false)
            assertEquals(false, SettingsStore(context).load().showLyricRomanization)
        } finally {
            runCatching { store.saveLyricRomanization(false) }
        }
    }

    @Test
    fun backgroundRhythmDefaultsFalseAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            assertEquals(false, store.load().lyricPageBackgroundRhythm)
            store.saveLyricBackgroundRhythm(true)
            assertEquals(true, SettingsStore(context).load().lyricPageBackgroundRhythm)
            store.saveLyricBackgroundRhythm(false)
            assertEquals(false, SettingsStore(context).load().lyricPageBackgroundRhythm)
        } finally {
            runCatching { store.saveLyricBackgroundRhythm(false) }
        }
    }

    @Test
    fun lyricColorsAndFilterPersistSanitized() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            val defaults = store.load()
            assertEquals("", defaults.lyricPlayedColor)
            assertEquals("", defaults.lyricUnplayedColor)
            assertEquals(false, defaults.lyricFilterEnabled)
            assertEquals("", defaults.lyricFilterPattern)

            store.saveLyricColors("#ABCDEF", LyricDisplaySettings.COVER_COLOR)
            store.saveLyricFilter(true, "广告")
            val saved = SettingsStore(context).load()
            assertEquals("#abcdef", saved.lyricPlayedColor)
            assertEquals(LyricDisplaySettings.COVER_COLOR, saved.lyricUnplayedColor)
            assertTrue(saved.lyricFilterEnabled)
            assertEquals("广告", saved.lyricFilterPattern)

            store.saveLyricColors("not-a-color", "#123")
            store.saveLyricFilter(false, "x".repeat(2_500))
            val sanitized = SettingsStore(context).load()
            assertEquals("", sanitized.lyricPlayedColor)
            assertEquals("#112233", sanitized.lyricUnplayedColor)
            assertFalse(sanitized.lyricFilterEnabled)
            assertEquals(2_000, sanitized.lyricFilterPattern.length)
        } finally {
            runCatching {
                store.saveLyricColors("", "")
                store.saveLyricFilter(false, "")
            }
        }
    }
}
