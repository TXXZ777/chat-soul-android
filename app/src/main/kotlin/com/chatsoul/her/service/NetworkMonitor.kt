package com.chatsoul.her.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.chatsoul.her.bridge.PythonRuntime

/**
 * Watches default network availability and triggers immediate WebSocket/Telegram
 * reconnection when connectivity comes back after an outage.
 */
class NetworkMonitor(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var registered = false
    @Volatile
    private var wasOffline = false
    @Volatile
    private var lastNetworkHandle: Long? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val handle = network.networkHandle
            val prev = lastNetworkHandle
            lastNetworkHandle = handle
            if (wasOffline || (prev != null && prev != handle)) {
                wasOffline = false
                PythonRuntime.onNetworkRestored()
            }
        }

        override fun onLost(network: Network) {
            val active = cm.activeNetwork
            val caps = if (active != null) cm.getNetworkCapabilities(active) else null
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                wasOffline = true
            }
        }
    }

    fun register() {
        if (registered) return
        runCatching {
            val active = cm.activeNetwork
            val caps = if (active != null) cm.getNetworkCapabilities(active) else null
            lastNetworkHandle = active?.networkHandle
            wasOffline = (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            cm.registerDefaultNetworkCallback(callback)
            registered = true
        }
    }

    fun unregister() {
        if (!registered) return
        runCatching {
            cm.unregisterNetworkCallback(callback)
            registered = false
        }
    }
}
