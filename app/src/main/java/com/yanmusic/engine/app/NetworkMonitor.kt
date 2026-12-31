package com.yanmusic.engine.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Android 默认网络回调。回调可能来自 Binder 线程，调用方负责切回主线程处理。
 * 这里只判断是否有可用互联网网络，不读取、不记录任何网络或设备标识。
 */
class NetworkMonitor(
    context: Context,
    private val onChanged: (Boolean) -> Unit,
) {
    private val connectivity = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var registered = false
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            onChanged(true)
        }

        override fun onLost(network: Network) {
            onChanged(false)
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            onChanged(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        }

        override fun onUnavailable() {
            onChanged(false)
        }
    }

    fun isOnline(): Boolean {
        val manager = connectivity ?: return true
        val active = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(active) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun start() {
        if (registered) return
        val manager = connectivity ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(callback)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
        registered = false
    }
}
