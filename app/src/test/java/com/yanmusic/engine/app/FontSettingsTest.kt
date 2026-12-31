package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.text.font.FontFamily
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

class FontSettingsTest {
    @Test
    fun fontOptionsMapToSystemFamiliesAndInheritLyrics() {
        assertEquals("system-ui", AppFont.fromKey(null).key)
        assertEquals("serif", AppFont.fromKey("serif").key)
        assertEquals("system-ui", AppFont.normalizeGlobal("not-a-font"))
        assertEquals(AppFont.FOLLOW, AppFont.normalizeLyric("not-a-font"))
        assertEquals(AppFont.FOLLOW, AppFont.normalizeLyric("follow"))
        assertEquals("monospace", AppFont.normalizeLyric("monospace"))
        assertEquals("系统默认", AppFont.globalLabel("system-ui"))
        assertEquals("跟随全局（系统默认）", AppFont.lyricLabel("follow", "system-ui"))
        assertEquals("跟随全局（衬线）", AppFont.lyricLabel("follow", "serif"))
        assertEquals("等宽", AppFont.lyricLabel("monospace", "serif"))

        assertEquals(FontFamily.Serif, AppFont.resolveLyricFont("serif", "follow"))
        assertEquals(FontFamily.Monospace, AppFont.resolveLyricFont("serif", "monospace"))
        assertEquals(FontFamily.SansSerif, AppFont.fromKey("sans-serif").family())
        assertEquals(FontFamily.Cursive, AppFont.fromKey("cursive").family())
        assertEquals(FontFamily.Default, AppFont.fromKey("system-ui").family())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsFontTest {
    @Test
    fun fontsDefaultPersistAndInvalidValuesFallBack() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            val defaults = store.load()
            assertEquals("system-ui", defaults.globalFont)
            assertEquals("follow", defaults.lyricFont)

            store.saveFonts("monospace", "serif")
            val saved = SettingsStore(context).load()
            assertEquals("monospace", saved.globalFont)
            assertEquals("serif", saved.lyricFont)

            store.saveFonts("BogusFont", "also-bogus")
            val sanitized = SettingsStore(context).load()
            assertEquals("system-ui", sanitized.globalFont)
            assertEquals("follow", sanitized.lyricFont)
        } finally {
            runCatching { store.saveFonts("system-ui", "follow") }
        }
    }
}
