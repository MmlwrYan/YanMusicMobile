package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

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
}
