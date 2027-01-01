package com.zaneschepke.wireguardautotunnel.core.orchestration

import android.net.ConnectivityManager
import android.net.Network
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Observes default-network changes and publishes a fresh inventory of Android's visible networks.
 *
 * The owner must retain the returned Closeable and close it during service teardown. This monitor
 * does not own a thread or coroutine scope; callbacks run on Android's ConnectivityManager callback
 * thread and consumers should hand work to their service-owned dispatcher when needed.
 */
internal class AndroidNetworkChangeMonitor(
    private val connectivityManager: ConnectivityManager,
    private val snapshotProvider: AndroidNetworkSnapshotProvider,
) {
    fun start(
        onChanged: (List<AndroidNetworkSnapshot>) -> Unit,
        onFailure: (Exception) -> Unit,
    ): Closeable {
        val active = AtomicBoolean(true)

        fun publishIfActive() {
            if (!active.get()) return
            try {
                val current = snapshotProvider.snapshot()
                if (active.get()) onChanged(current)
            } catch (failure: Exception) {
                if (active.get()) onFailure(failure)
            }
        }

        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = publishIfActive()

                override fun onLost(network: Network) = publishIfActive()

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: android.net.NetworkCapabilities,
                ) = publishIfActive()

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: android.net.LinkProperties,
                ) = publishIfActive()
            }

        connectivityManager.registerDefaultNetworkCallback(callback)

        return Closeable {
            if (active.compareAndSet(true, false)) {
                connectivityManager.unregisterNetworkCallback(callback)
            }
        }
    }
}
