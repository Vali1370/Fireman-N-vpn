package com.zaneschepke.wireguardautotunnel.core.orchestration

/**
 * Pure, API-level-aware translation of a validated libbox snapshot into Android VPN policy.
 *
 * This plan contains only values that a future VpnService adapter can apply. It does not mutate
 * VpnService.Builder, resolve packages, open a TUN, or claim that a VPN connection is running.
 */
internal data class AndroidTunConfigurationPlan(
    val mtu: Int,
    val interfaceAddresses: List<String>,
    val routes: List<String>,
    val excludedRoutes: List<String>,
    val dnsServers: List<String>,
    val includedPackages: List<String>,
    val excludedPackages: List<String>,
    val httpProxy: AndroidTunHttpProxyPlan?,
)

internal data class AndroidTunHttpProxyPlan(
    val server: String,
    val port: Int,
    val bypassDomains: List<String>,
)

internal object AndroidTunConfigurationPlanner {
    private const val ANDROID_13_API = 33

    fun create(options: TunOptionsSnapshot, sdkInt: Int): AndroidTunConfigurationPlan {
        AndroidTunOptionsPreflight.validate(options, sdkInt)

        val addresses = options.ipv4Addresses + options.ipv6Addresses
        val routes = mutableListOf<String>()
        val exclusions = mutableListOf<String>()

        if (options.autoRoute) {
            if (sdkInt >= ANDROID_13_API) {
                appendModernRoutes(
                    options.ipv4Addresses,
                    options.ipv4RouteAddresses,
                    "0.0.0.0/0",
                    routes,
                    exclusions,
                    options.ipv4RouteExclusions,
                )
                appendModernRoutes(
                    options.ipv6Addresses,
                    options.ipv6RouteAddresses,
                    "::/0",
                    routes,
                    exclusions,
                    options.ipv6RouteExclusions,
                )
            } else {
                appendLegacyRoutes(
                    options.ipv4Addresses,
                    options.ipv4RouteRanges,
                    "0.0.0.0/0",
                    routes,
                )
                appendLegacyRoutes(
                    options.ipv6Addresses,
                    options.ipv6RouteRanges,
                    "::/0",
                    routes,
                )
            }
        }

        val dnsServers =
            if (options.autoRoute && options.dnsMode != "disabled") {
                options.dnsServers.toList()
            } else {
                emptyList()
            }

        val httpProxy =
            if (options.httpProxyEnabled) {
                AndroidTunHttpProxyPlan(
                    server = options.httpProxyServer,
                    port = options.httpProxyServerPort,
                    bypassDomains = options.httpProxyBypassDomains.toList(),
                )
            } else {
                null
            }

        return AndroidTunConfigurationPlan(
            mtu = options.mtu,
            interfaceAddresses = addresses.toList(),
            routes = routes.distinct(),
            excludedRoutes = exclusions.distinct(),
            dnsServers = dnsServers,
            includedPackages = options.includedPackages.toList(),
            excludedPackages = options.excludedPackages.toList(),
            httpProxy = httpProxy,
        )
    }

    private fun appendModernRoutes(
        interfaceAddresses: List<String>,
        explicitRoutes: List<String>,
        defaultRoute: String,
        routes: MutableList<String>,
        exclusions: MutableList<String>,
        explicitExclusions: List<String>,
    ) {
        if (interfaceAddresses.isEmpty()) return
        if (explicitRoutes.isEmpty()) {
            routes.add(defaultRoute)
        } else {
            routes.addAll(explicitRoutes)
        }
        exclusions.addAll(explicitExclusions)
    }

    private fun appendLegacyRoutes(
        interfaceAddresses: List<String>,
        legacyRanges: List<String>,
        defaultRoute: String,
        routes: MutableList<String>,
    ) {
        if (interfaceAddresses.isEmpty()) return
        if (legacyRanges.isEmpty()) {
            routes.add(defaultRoute)
        } else {
            routes.addAll(legacyRanges)
        }
    }
}
