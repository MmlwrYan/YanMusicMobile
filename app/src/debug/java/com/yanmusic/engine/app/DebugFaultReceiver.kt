package com.yanmusic.engine.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 仅 Debug 构建可用的验收入口：在播放过程中通过 adb 广播注入解析故障或模拟网络切换。
 * 该类和对应清单项只存在于 debug 源集，release 包不包含，也从未向普通用户暴露。
 */
class DebugFaultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        when (intent.getStringExtra(EXTRA_DEBUG_ACTION)) {
            "network_down" -> {
                (context.applicationContext as? YanApplication)?.manager?.debugSetNetworkAvailable(false)
            }
            "network_up" -> {
                (context.applicationContext as? YanApplication)?.manager?.debugSetNetworkAvailable(true)
            }
            "seek_end" -> {
                val manager = (context.applicationContext as? YanApplication)?.manager
                val snapshot = manager?.state?.value
                if (manager != null && snapshot != null && snapshot.durationMs > 6_000L) {
                    manager.seekToMs(snapshot.durationMs - 5_000L)
                }
            }
            "clear" -> DebugFaults.clear()
            else -> {
                if (intent.hasExtra("debug_resolve_fault") ||
                    intent.hasExtra("debug_resolve_delay_ms") ||
                    intent.hasExtra("debug_cdn_fail_after_ms")
                ) {
                    DebugFaults.configureFromIntent(intent)
                }
            }
        }
    }

    companion object {
        const val ACTION = "com.yanmusic.mobile.DEBUG_FAULTS"
        const val EXTRA_DEBUG_ACTION = "debug_action"
    }
}
