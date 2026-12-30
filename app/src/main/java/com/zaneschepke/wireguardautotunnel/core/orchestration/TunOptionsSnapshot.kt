package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions

/**
 * Immutable, single-pass copy of libbox's mutable/stateful TUN option iterators.
 *
 * This class deliberately does not apply Android policy or silently normalize unsupported options.
 * A later API-level-aware translator must validate and consume this snapshot before opening a TUN.
 */
internal data class TunOptionsSnapshot(
    val autoRoute: Boolean,
    val strictRoute: Boolean,
    val dnsMode: String,
    val dnsServers: List<String>,
    val ipv4Addresses: List<String>,
    val ipv4RouteAddresses: List<String>,
    val ipv4RouteExclusions: List<String>,
    val ipv4RouteRanges: List<String>,
    val ipv6Addresses: List<String>,
    val ipv6RouteAddresses: List<String>,
    val ipv6RouteExclusions: List<String>,
    val ipv6RouteRanges: List<String>,
    val includedPackages: List<String>,
    val excludedPackages: List<String>,
    val httpProxyEnabled: Boolean,
    val httpProxyServer: String,
    val httpProxyServerPort: Int,
    val httpProxyBypassDomains: List<String>,
    val httpProxyMatchDomains: List<String>,
    val mtu: Int,
) {
    companion object {
        /**
         * Reads every libbox getter exactly once. Each iterator is exhausted once and copied into
         * an immutable list so validation and Android Builder application cannot double-consume it.
         */
        fun from(options: TunOptions): TunOptionsSnapshot =
            TunOptionsSnapshot(
                autoRoute = options.getAutoRoute(),
                strictRoute = options.getStrictRoute(),
                dnsMode = (options.getDNSMode() ?: error("libbox DNS mode is missing")).getValue(),
                dnsServers =
                    snapshotStringIterator(
                        options.getDNSServerAddress()
                            ?: error("libbox DNS server iterator is missing"),
                    ),
                ipv4Addresses =
                    snapshotRouteIterator(
                        options.getInet4Address() ?: error("libbox IPv4 address iterator is missing"),
                    ),
                ipv4RouteAddresses =
                    snapshotRouteIterator(
                        options.getInet4RouteAddress()
                            ?: error("libbox IPv4 route iterator is missing"),
                    ),
                ipv4RouteExclusions =
                    snapshotRouteIterator(
                        options.getInet4RouteExcludeAddress()
                            ?: error("libbox IPv4 route-exclusion iterator is missing"),
                    ),
                ipv4RouteRanges =
                    snapshotRouteIterator(
                        options.getInet4RouteRange()
                            ?: error("libbox IPv4 route-range iterator is missing"),
                    ),
                ipv6Addresses =
                    snapshotRouteIterator(
                        options.getInet6Address() ?: error("libbox IPv6 address iterator is missing"),
                    ),
                ipv6RouteAddresses =
                    snapshotRouteIterator(
                        options.getInet6RouteAddress()
                            ?: error("libbox IPv6 route iterator is missing"),
                    ),
                ipv6RouteExclusions =
                    snapshotRouteIterator(
                        options.getInet6RouteExcludeAddress()
                            ?: error("libbox IPv6 route-exclusion iterator is missing"),
                    ),
                ipv6RouteRanges =
                    snapshotRouteIterator(
                        options.getInet6RouteRange()
                            ?: error("libbox IPv6 route-range iterator is missing"),
                    ),
                includedPackages =
                    snapshotStringIterator(
                        options.getIncludePackage()
                            ?: error("libbox included-package iterator is missing"),
                    ),
                excludedPackages =
                    snapshotStringIterator(
                        options.getExcludePackage()
                            ?: error("libbox excluded-package iterator is missing"),
                    ),
                httpProxyEnabled = options.isHTTPProxyEnabled(),
                httpProxyServer = options.getHTTPProxyServer(),
                httpProxyServerPort = options.getHTTPProxyServerPort(),
                httpProxyBypassDomains =
                    snapshotStringIterator(
                        options.getHTTPProxyBypassDomain()
                            ?: error("libbox HTTP proxy bypass iterator is missing"),
                    ),
                httpProxyMatchDomains =
                    snapshotStringIterator(
                        options.getHTTPProxyMatchDomain()
                            ?: error("libbox HTTP proxy match iterator is missing"),
                    ),
                mtu = options.getMTU(),
            )
    }
}

/** Exhausts a libbox string iterator once and returns an independent snapshot. */
internal fun snapshotStringIterator(iterator: StringIterator): List<String> =
    buildList {
        while (iterator.hasNext()) {
            add(iterator.next())
        }
    }

/** Exhausts a libbox route iterator once, retaining its canonical CIDR representation. */
private fun snapshotRouteIterator(iterator: RoutePrefixIterator): List<String> =
    buildList {
        while (iterator.hasNext()) {
            add(iterator.next().string())
        }
    }
