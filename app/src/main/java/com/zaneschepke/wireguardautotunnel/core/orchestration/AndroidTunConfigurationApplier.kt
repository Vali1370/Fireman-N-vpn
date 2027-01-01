package com.zaneschepke.wireguardautotunnel.core.orchestration

import android.net.IpPrefix
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import java.net.InetAddress

/**
 * Applies a validated, API-aware TUN plan to an Android VPN builder.
 *
 * This class only configures the builder. The owning VpnService remains responsible for
 * establishing the interface, retaining/closing the ParcelFileDescriptor, and reporting readiness.
 */
internal object AndroidTunConfigurationApplier {
    fun apply(
        builder: VpnService.Builder,
        plan: AndroidTunConfigurationPlan,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        builder.setMtu(plan.mtu)

        plan.interfaceAddresses.forEach { cidr ->
            val (address, prefix) = parseCidr(cidr)
            builder.addAddress(address, prefix)
        }

        plan.dnsServers.forEach { address ->
            builder.addDnsServer(InetAddress.getByName(address))
        }

        plan.routes.forEach { cidr ->
            val (address, prefix) = parseCidr(cidr)
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
                builder.addRoute(IpPrefix(InetAddress.getByName(address), prefix))
            } else {
                builder.addRoute(address, prefix)
            }
        }

        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            plan.excludedRoutes.forEach { cidr ->
                val (address, prefix) = parseCidr(cidr)
                builder.excludeRoute(IpPrefix(InetAddress.getByName(address), prefix))
            }
        } else {
            check(plan.excludedRoutes.isEmpty()) {
                "Route exclusions must be compiled into legacy route ranges before Android 13"
            }
        }

        plan.includedPackages.forEach(builder::addAllowedApplication)
        plan.excludedPackages.forEach(builder::addDisallowedApplication)

        plan.httpProxy?.let { proxy ->
            builder.setHttpProxy(
                ProxyInfo.buildDirectProxy(
                    proxy.server,
                    proxy.port,
                    proxy.bypassDomains,
                ),
            )
        }
    }

    private fun parseCidr(value: String): Pair<String, Int> {
        val separator = value.lastIndexOf('/')
        require(separator > 0 && separator < value.lastIndex) {
            "Invalid CIDR value in Android TUN plan: $value"
        }
        val address = value.substring(0, separator)
        val prefix =
            value.substring(separator + 1).toIntOrNull()
                ?: throw IllegalArgumentException("Invalid CIDR prefix in Android TUN plan: $value")
        return address to prefix
    }
}
