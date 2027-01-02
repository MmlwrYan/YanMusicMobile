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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsInterfaceDisplayTest {
    @Test
    fun interfaceDisplayDefaultsOnAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            val defaults = store.load()
            assertTrue(defaults.showAudioQualityBadge)
            assertTrue(defaults.showPlaylistCount)
            assertEquals(PlaylistSortOrder.DEFAULT, defaults.playlistSortOrder)

            store.saveInterfaceDisplay(showAudioQualityBadge = false, showPlaylistCount = false)
            val saved = SettingsStore(context).load()
            assertFalse(saved.showAudioQualityBadge)
            assertFalse(saved.showPlaylistCount)

            store.saveInterfaceDisplay(showAudioQualityBadge = true, showPlaylistCount = false)
            val partial = SettingsStore(context).load()
            assertTrue(partial.showAudioQualityBadge)
            assertFalse(partial.showPlaylistCount)
        } finally {
            runCatching { store.saveInterfaceDisplay(showAudioQualityBadge = true, showPlaylistCount = true) }
        }
    }

    @Test
    fun playlistSortOrderPersistsAndDefaultsToDefault() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            assertEquals(PlaylistSortOrder.DEFAULT, store.load().playlistSortOrder)
            store.savePlaylistSortOrder(PlaylistSortOrder.NAME_DESC)
            assertEquals(PlaylistSortOrder.NAME_DESC, SettingsStore(context).load().playlistSortOrder)
            store.savePlaylistSortOrder(PlaylistSortOrder.TIME_ASC)
            assertEquals(PlaylistSortOrder.TIME_ASC, SettingsStore(context).load().playlistSortOrder)
        } finally {
            runCatching { store.savePlaylistSortOrder(PlaylistSortOrder.DEFAULT) }
        }
    }
}
