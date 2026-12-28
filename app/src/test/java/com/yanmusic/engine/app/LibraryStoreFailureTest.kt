package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LibraryStoreFailureTest {
    @Test
    fun storageFullWriteFailsSafelyAndReportsToUi() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failing = object : StateBackend {
            override suspend fun load(): StoredState = StoredState()
            override suspend fun saveLibrary(favorites: List<Track>, recent: List<Track>) = fail()
            override suspend fun savePlayer(snapshot: PlayerSnapshot, forcedNextIndex: Int?) = fail()
            override suspend fun savePosition(positionMs: Long) = fail()
            override suspend fun saveTheme(darkTheme: Boolean) = fail()
            override suspend fun saveQuality(quality: AudioQuality) = fail()
            private fun fail(): Nothing = throw SQLiteFullException("simulated full storage")
        }
        val store = LibraryStore(context, failing)
        val message = withTimeout(5_000L) {
            store.messages.onSubscription {
                store.savePlayer(
                    PlayerSnapshot(
                        queue = listOf(Track(id = "kugou:full", title = "写满测试", artist = "测试", hash = "full")),
                        currentIndex = 0,
                        positionMs = 1_000L,
                    ),
                )
            }.first()
        }
        assertTrue(message.contains("本地存储写入失败"))
    }
}
