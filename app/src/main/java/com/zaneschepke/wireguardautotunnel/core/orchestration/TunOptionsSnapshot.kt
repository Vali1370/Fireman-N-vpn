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
                dnsMode =
                    requireNotNull(options.getDNSMode()) {
                        "libbox DNS mode is missing"
                    }.getValue(),
                dnsServers =
                    snapshotStringIterator(
                        requireNotNull(options.getDNSServerAddress()) {
                            "libbox DNS server iterator is missing"
                        },
                    ),
                ipv4Addresses =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet4Address()) {
                            "libbox IPv4 address iterator is missing"
                        },
                    ),
                ipv4RouteAddresses =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet4RouteAddress()) {
                            "libbox IPv4 route iterator is missing"
                        },
                    ),
                ipv4RouteExclusions =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet4RouteExcludeAddress()) {
                            "libbox IPv4 route-exclusion iterator is missing"
                        },
                    ),
                ipv4RouteRanges =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet4RouteRange()) {
                            "libbox IPv4 route-range iterator is missing"
                        },
                    ),
                ipv6Addresses =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet6Address()) {
                            "libbox IPv6 address iterator is missing"
                        },
                    ),
                ipv6RouteAddresses =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet6RouteAddress()) {
                            "libbox IPv6 route iterator is missing"
                        },
                    ),
                ipv6RouteExclusions =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet6RouteExcludeAddress()) {
                            "libbox IPv6 route-exclusion iterator is missing"
                        },
                    ),
                ipv6RouteRanges =
                    snapshotRouteIterator(
                        requireNotNull(options.getInet6RouteRange()) {
                            "libbox IPv6 route-range iterator is missing"
                        },
                    ),
                includedPackages =
                    snapshotStringIterator(
                        requireNotNull(options.getIncludePackage()) {
                            "libbox included-package iterator is missing"
                        },
                    ),
                excludedPackages =
                    snapshotStringIterator(
                        requireNotNull(options.getExcludePackage()) {
                            "libbox excluded-package iterator is missing"
                        },
                    ),
                httpProxyEnabled = options.isHTTPProxyEnabled(),
                httpProxyServer = options.getHTTPProxyServer(),
                httpProxyServerPort = options.getHTTPProxyServerPort(),
                httpProxyBypassDomains =
                    snapshotStringIterator(
                        requireNotNull(options.getHTTPProxyBypassDomain()) {
                            "libbox HTTP proxy bypass iterator is missing"
                        },
                    ),
                httpProxyMatchDomains =
                    snapshotStringIterator(
                        requireNotNull(options.getHTTPProxyMatchDomain()) {
                            "libbox HTTP proxy match iterator is missing"
                        },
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
