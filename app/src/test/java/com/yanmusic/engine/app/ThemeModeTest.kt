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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThemeModeTest {
    @Test
    fun resolvesAgainstSystemAndCyclesSystemLightDark() {
        assertFalse(ThemeMode.SYSTEM.resolve(systemDark = false))
        assertTrue(ThemeMode.SYSTEM.resolve(systemDark = true))
        assertFalse(ThemeMode.LIGHT.resolve(systemDark = true))
        assertTrue(ThemeMode.DARK.resolve(systemDark = false))
        assertEquals(ThemeMode.LIGHT, ThemeMode.SYSTEM.next())
        assertEquals(ThemeMode.DARK, ThemeMode.LIGHT.next())
        assertEquals(ThemeMode.SYSTEM, ThemeMode.DARK.next())
        assertEquals(ThemeMode.SYSTEM, StoredSettings().themeMode)
        assertEquals("跟随系统", ThemeMode.SYSTEM.label)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsThemeModeTest {
    @Test
    fun themeModeRoundTripsAndLegacySaveThemeBecomesExplicitMode() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            store.saveThemeMode(ThemeMode.SYSTEM)
            assertEquals(ThemeMode.SYSTEM, SettingsStore(context).load().themeMode)
            store.saveThemeMode(ThemeMode.DARK)
            val dark = SettingsStore(context).load()
            assertEquals(ThemeMode.DARK, dark.themeMode)
            assertTrue(dark.darkTheme)
            store.saveThemeMode(ThemeMode.LIGHT)
            val light = SettingsStore(context).load()
            assertEquals(ThemeMode.LIGHT, light.themeMode)
            assertFalse(light.darkTheme)
            // 旧 toggleTheme 的存储入口仍写入显式模式，不会意外变成跟随系统。
            store.saveTheme(true)
            assertEquals(ThemeMode.DARK, SettingsStore(context).load().themeMode)
        } finally {
            runCatching { store.saveThemeMode(ThemeMode.SYSTEM) }
        }
    }
}
