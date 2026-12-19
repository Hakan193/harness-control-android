package io.harnesscontrol.app.chat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/**
 * Tells the chat connections when the phone gets a new network (Wi-Fi to mobile data and back, or back online after a loss). Registered once for the process;
 * needs only the network-state right the app already has. The decision "is it new" is [NetChange]; what to do is [ChatHub.onNetworkChanged].
 */
object NetWatch {
    private var started = false

    fun start(ctx: Context, onNewNetwork: () -> Unit) {
        if (started) return
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        val change = NetChange()
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { if (change.onAvailable(network.networkHandle)) onNewNetwork() }
                override fun onLost(network: Network) { change.onLost(network.networkHandle) }
            })
            started = true
        } catch (_: Exception) {
            // no callback (restricted phone): the connections still find out by their heartbeat
        }
    }
}
