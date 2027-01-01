package com.zaneschepke.wireguardautotunnel.core.orchestration

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.system.OsConstants
import java.net.NetworkInterface

/**
 * Read-only snapshot of an Android network as reported by ConnectivityManager.
 *
 * Values are observations, not policy decisions. In particular, callers must not treat a
 * missing interface index or an empty address list as permission to invent a fallback.
 */
internal data class AndroidNetworkSnapshot(
    val network: Network,
    val interfaceName: String,
    val interfaceIndex: Int?,
    val interfaceFlags: Int?,
    val isDefault: Boolean,
    val transport: Transport,
    val isMetered: Boolean,
    val mtu: Int,
    val addresses: List<String>,
    val dnsServers: List<String>,
    val gateways: List<String>,
    val routes: List<String>,
) {
    internal enum class Transport {
        WIFI,
        CELLULAR,
        ETHERNET,
        VPN,
        OTHER,
    }
}

/**
 * Queries Android's live network inventory. This class intentionally does not implement libbox
 * iterators or register callbacks; those belong to the service-owned PlatformInterface adapter.
 */
internal class AndroidNetworkSnapshotProvider(context: Context) {
    private val connectivityManager =
        context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun hasDefaultNetwork(): Boolean = connectivityManager.activeNetwork != null

    fun snapshot(): List<AndroidNetworkSnapshot> {
        val defaultNetwork = connectivityManager.activeNetwork
        return connectivityManager.allNetworks.mapNotNull { network ->
            snapshotNetwork(network, defaultNetwork)
        }
    }

    private fun snapshotNetwork(
        network: Network,
        defaultNetwork: Network?,
    ): AndroidNetworkSnapshot? {
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return null
        val linkProperties = connectivityManager.getLinkProperties(network) ?: return null
        val interfaceName =
            linkProperties.interfaceName?.takeIf(String::isNotBlank) ?: return null

        // A VPN interface is deliberately visible in the snapshot but is explicitly identified.
        // The adapter must apply the routing policy and must not mistake it for a physical uplink.
        val osInterface =
            try {
                NetworkInterface.getByName(interfaceName)
            } catch (_: Exception) {
                null
            }
        val interfaceIndex = osInterface?.index
        val interfaceFlags =
            osInterface?.let { networkInterface ->
                try {
                    var flags = 0
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
                    }
                    if (networkInterface.isLoopback) {
                        flags = flags or OsConstants.IFF_LOOPBACK
                    }
                    if (networkInterface.isPointToPoint) {
                        flags = flags or OsConstants.IFF_POINTOPOINT
                    }
                    if (networkInterface.supportsMulticast()) {
                        flags = flags or OsConstants.IFF_MULTICAST
                    }
                    flags
                } catch (_: Exception) {
                    null
                }
            }

        return AndroidNetworkSnapshot(
            network = network,
            interfaceName = interfaceName,
            interfaceIndex = interfaceIndex,
            interfaceFlags = interfaceFlags,
            isDefault = network == defaultNetwork,
            transport = capabilities.toTransport(),
            isMetered =
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            mtu = linkProperties.mtu,
            addresses = linkProperties.linkAddresses.map { it.toString() },
            dnsServers =
                linkProperties.dnsServers
                    .map { it.hostAddress.orEmpty() }
                    .filter(String::isNotBlank),
            gateways =
                linkProperties.routes
                    .filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway }
                    .filterNot { it.isAnyLocalAddress }
                    .mapNotNull { it.hostAddress },
            routes = linkProperties.routes.map { it.destination.toString() },
        )
    }

    private fun NetworkCapabilities.toTransport(): AndroidNetworkSnapshot.Transport =
        when {
            hasTransport(NetworkCapabilities.TRANSPORT_VPN) ->
                AndroidNetworkSnapshot.Transport.VPN
            hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                AndroidNetworkSnapshot.Transport.WIFI
            hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                AndroidNetworkSnapshot.Transport.CELLULAR
            hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                AndroidNetworkSnapshot.Transport.ETHERNET
            else -> AndroidNetworkSnapshot.Transport.OTHER
        }
}
