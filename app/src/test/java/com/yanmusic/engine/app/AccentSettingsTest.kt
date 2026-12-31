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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccentSettingsTest {
    @Test
    fun presetsAndHexNormalizationMatchDesktopSemantics() {
        assertEquals(10, AccentSettings.PRESETS.size)
        assertEquals(
            listOf("默认蓝", "赤焰红", "玫瑰粉", "暮色紫", "靛青", "天蓝", "薄荷", "森绿", "琥珀", "落日橙"),
            AccentSettings.PRESETS.map { it.name },
        )
        assertEquals("#0071E3", AccentSettings.DEFAULT_COLOR)
        assertEquals("default", AccentSettings.preset("missing").id)
        assertEquals("crimson", AccentSettings.preset("crimson").id)

        assertEquals("#AABBCC", AccentSettings.normalizeHex("#abc"))
        assertEquals("#AABBCC", AccentSettings.normalizeHex("aabbcc"))
        assertEquals("#000000", AccentSettings.normalizeHex("#000000"))
        assertNull(AccentSettings.normalizeHex("#12"))
        assertNull(AccentSettings.normalizeHex("#GGGGGG"))
        assertNull(AccentSettings.colorFromHex("not-a-color"))
    }

    @Test
    fun accentResolvesFromCoverPresetOrCustomAndReportsScope() {
        val cover = Color(0xFF123456)
        assertEquals(
            cover,
            AccentSettings.resolveAccent(AccentMode.COVER, "default", "#0071E3", cover),
        )
        assertEquals(
            Color(0xFFEF4444),
            AccentSettings.resolveAccent(AccentMode.PRESET, "crimson", "#0071E3", cover),
        )
        assertEquals(
            Color(0xFFAABBCC),
            AccentSettings.resolveAccent(AccentMode.CUSTOM, "default", "#abc", cover),
        )
        assertEquals(
            Color(0xFF0071E3),
            AccentSettings.resolveAccent(AccentMode.CUSTOM, "default", "not-a-color", cover),
        )
        assertEquals(
            "预设 · 默认蓝 · 全局",
            AccentSettings.modeDescription(AccentMode.PRESET, "default", "#0071E3", true),
        )
        assertEquals(
            "跟随当前封面取色 · 仅播放区",
            AccentSettings.modeDescription(AccentMode.COVER, "default", "#0071E3", false),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsAccentTest {
    @Test
    fun accentSettingsDefaultAndPersistWithSanitization() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            val defaults = store.load()
            assertEquals(AccentMode.COVER, defaults.accentMode)
            assertEquals("default", defaults.accentPresetId)
            assertEquals("#0071E3", defaults.accentCustomColor)
            assertTrue(defaults.globalAccent)

            store.saveAccent(AccentMode.PRESET, "crimson", "#abc", false)
            val saved = SettingsStore(context).load()
            assertEquals(AccentMode.PRESET, saved.accentMode)
            assertEquals("crimson", saved.accentPresetId)
            assertEquals("#AABBCC", saved.accentCustomColor)
            assertFalse(saved.globalAccent)

            store.saveAccent(AccentMode.CUSTOM, "not-a-preset", "invalid", true)
            val sanitized = SettingsStore(context).load()
            assertEquals(AccentMode.CUSTOM, sanitized.accentMode)
            assertEquals("default", sanitized.accentPresetId)
            assertEquals("#0071E3", sanitized.accentCustomColor)
            assertTrue(sanitized.globalAccent)
        } finally {
            runCatching { store.saveAccent(AccentMode.COVER, "default", "#0071E3", true) }
        }
    }
}
