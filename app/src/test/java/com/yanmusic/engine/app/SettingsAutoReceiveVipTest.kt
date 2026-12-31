package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsAutoReceiveVipTest {
    @Test
    fun autoReceiveVipDefaultsOffAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        try {
            assertFalse(store.load().autoReceiveVip)
            store.saveAutoReceiveVip(true)
            assertTrue(SettingsStore(context).load().autoReceiveVip)
            store.saveAutoReceiveVip(false)
            assertFalse(SettingsStore(context).load().autoReceiveVip)
        } finally {
            // 不影响同 JVM 内其他测试读取同一 DataStore 的默认值预期。
            runCatching { store.saveAutoReceiveVip(false) }
        }
    }
}
