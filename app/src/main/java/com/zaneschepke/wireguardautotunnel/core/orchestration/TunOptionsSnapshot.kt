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
                dnsMode = requireLibboxValue(options.getDNSMode(), "libbox DNS mode").getValue(),
                dnsServers =
                    snapshotStringIterator(
                        requireLibboxValue(
                            options.getDNSServerAddress(),
                            "libbox DNS server iterator",
                        ),
                    ),
                ipv4Addresses =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet4Address(),
                            "libbox IPv4 address iterator",
                        ),
                    ),
                ipv4RouteAddresses =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet4RouteAddress(),
                            "libbox IPv4 route iterator",
                        ),
                    ),
                ipv4RouteExclusions =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet4RouteExcludeAddress(),
                            "libbox IPv4 route-exclusion iterator",
                        ),
                    ),
                ipv4RouteRanges =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet4RouteRange(),
                            "libbox IPv4 route-range iterator",
                        ),
                    ),
                ipv6Addresses =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet6Address(),
                            "libbox IPv6 address iterator",
                        ),
                    ),
                ipv6RouteAddresses =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet6RouteAddress(),
                            "libbox IPv6 route iterator",
                        ),
                    ),
                ipv6RouteExclusions =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet6RouteExcludeAddress(),
                            "libbox IPv6 route-exclusion iterator",
                        ),
                    ),
                ipv6RouteRanges =
                    snapshotRouteIterator(
                        requireLibboxValue(
                            options.getInet6RouteRange(),
                            "libbox IPv6 route-range iterator",
                        ),
                    ),
                includedPackages =
                    snapshotStringIterator(
                        requireLibboxValue(
                            options.getIncludePackage(),
                            "libbox included-package iterator",
                        ),
                    ),
                excludedPackages =
                    snapshotStringIterator(
                        requireLibboxValue(
                            options.getExcludePackage(),
                            "libbox excluded-package iterator",
                        ),
                    ),
                httpProxyEnabled = options.isHTTPProxyEnabled(),
                httpProxyServer = options.getHTTPProxyServer(),
                httpProxyServerPort = options.getHTTPProxyServerPort(),
                httpProxyBypassDomains =
                    snapshotStringIterator(
                        requireLibboxValue(
                            options.getHTTPProxyBypassDomain(),
                            "libbox HTTP proxy bypass iterator",
                        ),
                    ),
                httpProxyMatchDomains =
                    snapshotStringIterator(
                        requireLibboxValue(
                            options.getHTTPProxyMatchDomain(),
                            "libbox HTTP proxy match iterator",
                        ),
                    ),
                mtu = options.getMTU(),
            )
    }
}

/** Converts a missing required libbox value into a descriptive failure. */
private fun <T : Any> requireLibboxValue(value: T?, name: String): T =
    value ?: error("$name is missing")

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
