package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class JournalStoreTest {
    private suspend fun await(condition: () -> Boolean) {
        withTimeout(5_000) {
            while (!condition()) delay(50)
        }
    }

    @Test
    fun baselineRealEventsMoodAndClearPersistInIndependentRoomDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(JournalDatabase.DATABASE_NAME)
        val track = Track(
            id = "kugou:journal",
            title = "档案歌曲",
            artist = "歌手",
            album = "专辑",
            durationMs = 200_000L,
            hash = "journal",
        )
        val history = listOf(HistoryEntry(track = track, playedAtMs = 1_700_000_000_000L, playCount = 3))
        val store = JournalStore(context)
        store.ensureBaseline(history)
        val baseline = store.events.value.single()
        assertTrue(baseline.synthetic)
        assertEquals(3, baseline.baselinePlayCount)
        assertEquals("baseline:${track.id}:1700000000000", baseline.id)

        store.recordPlay(track, 1_800_000_000_000L)
        assertEquals(2, store.events.value.size)
        assertTrue(store.events.value.any { !it.synthetic })

        store.setMood(baseline.id, "  专注  ")
        assertEquals("专注", store.events.value.first { it.id == baseline.id }.mood)

        await {
            val reopened = JournalStore(context)
            reopened.events.value.size == 2 &&
                reopened.events.value.firstOrNull { it.id == baseline.id }?.mood == "专注"
        }

        val reopened = JournalStore(context)
        assertEquals(2, reopened.events.value.size)
        assertEquals("专注", reopened.events.value.first { it.id == baseline.id }.mood)
        assertEquals(listOf(1_800_000_000_000L, 1_700_000_000_000L), reopened.events.value.map { it.playedAtMs })

        store.clear()
        await { JournalStore(context).events.value.isEmpty() }
        val afterClear = JournalStore(context)
        afterClear.ensureBaseline(history)
        // 清空后基线标记保持 true：旧历史不会把档案重新填回。
        assertTrue(afterClear.events.value.isEmpty())
    }
}
