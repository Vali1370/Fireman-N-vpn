package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.StringIterator

/**
 * Converts observed Android network snapshots into the generated libbox 1.14.10 model.
 *
 * A snapshot without an OS interface index or flags is omitted instead of filling required
 * libbox fields with fabricated values. VPN transport has no dedicated libbox interface type
 * in 1.14.10 and is represented as InterfaceTypeOther.
 */
internal object AndroidLibboxNetworkInterfaceMapper {
    fun map(snapshots: List<AndroidNetworkSnapshot>): NetworkInterfaceIterator {
        val interfaces = snapshots.mapNotNull(::mapInterface)
        return ListNetworkInterfaceIterator(interfaces)
    }

    internal fun stringIterator(values: List<String>): StringIterator = ListStringIterator(values)

    private fun mapInterface(snapshot: AndroidNetworkSnapshot): LibboxNetworkInterface? {
        val index = snapshot.interfaceIndex ?: return null
        val flags = snapshot.interfaceFlags ?: return null
        val result = LibboxNetworkInterface()
        result.index = index
        result.mtu = snapshot.mtu
        result.name = snapshot.interfaceName
        result.addresses = stringIterator(snapshot.addresses)
        result.flags = flags
        result.type =
            when (snapshot.transport) {
                AndroidNetworkSnapshot.Transport.WIFI -> Libbox.InterfaceTypeWIFI
                AndroidNetworkSnapshot.Transport.CELLULAR -> Libbox.InterfaceTypeCellular
                AndroidNetworkSnapshot.Transport.ETHERNET -> Libbox.InterfaceTypeEthernet
                AndroidNetworkSnapshot.Transport.VPN,
                AndroidNetworkSnapshot.Transport.OTHER,
                -> Libbox.InterfaceTypeOther
            }
        result.dnsServer = stringIterator(snapshot.dnsServers)
        result.gateway = stringIterator(snapshot.gateways)
        result.metered = snapshot.isMetered
        return result
    }
}

private class ListNetworkInterfaceIterator(
    private val interfaces: List<LibboxNetworkInterface>,
) : NetworkInterfaceIterator {
    private var index = 0

    override fun hasNext(): Boolean = index < interfaces.size

    override fun next(): LibboxNetworkInterface = interfaces[index++]
}

private class ListStringIterator(
    private val values: List<String>,
) : StringIterator {
    private var index = 0

    override fun len(): Int = values.size

    override fun hasNext(): Boolean = index < values.size

    override fun next(): String = values[index++]
}
