package com.zaneschepke.wireguardautotunnel.core.orchestration

import java.net.Inet6Address
import java.net.InetAddress

/**
 * Fail-closed capability and input checks that must pass before an Android VpnService.Builder is
 * mutated. This is deliberately not the TUN builder: it prevents unsupported policy from being
 * silently weakened while the platform adapter is still being implemented.
 */
internal object AndroidTunOptionsPreflight {
    fun validate(options: TunOptionsSnapshot, sdkInt: Int) {
        require(sdkInt >= 26) { "Android API level is below the app's supported minimum" }
        require(options.mtu in 1..65535) { "TUN MTU is outside the supported range" }
        require(options.ipv4Addresses.isNotEmpty() || options.ipv6Addresses.isNotEmpty()) {
            "At least one IPv4 or IPv6 TUN address is required"
        }

        options.ipv4Addresses.forEach { requireCidr(it, ipv6 = false, "IPv4 TUN address") }
        options.ipv4RouteAddresses.forEach { requireCidr(it, ipv6 = false, "IPv4 route") }
        options.ipv4RouteExclusions.forEach {
            requireCidr(it, ipv6 = false, "IPv4 route exclusion")
        }
        options.ipv4RouteRanges.forEach { requireCidr(it, ipv6 = false, "IPv4 route range") }
        options.ipv6Addresses.forEach { requireCidr(it, ipv6 = true, "IPv6 TUN address") }
        options.ipv6RouteAddresses.forEach { requireCidr(it, ipv6 = true, "IPv6 route") }
        options.ipv6RouteExclusions.forEach { requireCidr(it, ipv6 = true, "IPv6 route exclusion") }
        options.ipv6RouteRanges.forEach { requireCidr(it, ipv6 = true, "IPv6 route range") }

        if (options.ipv6Addresses.isNotEmpty()) {
            require(options.mtu >= 1280) { "IPv6 requires a TUN MTU of at least 1280" }
        }

        require(options.dnsMode in setOf("disabled", "native", "hijack")) {
            "Unsupported libbox DNS mode: ${options.dnsMode}"
        }
        if (options.dnsMode != "disabled" && options.autoRoute) {
            require(options.dnsServers.isNotEmpty()) {
                "DNS is enabled but libbox supplied no Android DNS servers"
            }
            options.dnsServers.forEach(::requireNumericAddress)
        }

        require(options.includedPackages.none(String::isBlank)) {
            "Included package list contains a blank package name"
        }
        require(options.excludedPackages.none(String::isBlank)) {
            "Excluded package list contains a blank package name"
        }
        require(options.includedPackages.isEmpty() || options.excludedPackages.isEmpty()) {
            "Android VpnService cannot combine allowed and disallowed application lists"
        }
        if (!options.autoRoute) {
            require(options.includedPackages.isEmpty() && options.excludedPackages.isEmpty()) {
                "Per-app routing cannot be applied when automatic routing is disabled"
            }
        }

        if (sdkInt < 33) {
            requireLegacyRouteRanges(
                options.ipv4RouteAddresses,
                options.ipv4RouteExclusions,
                options.ipv4RouteRanges,
                "IPv4",
            )
            requireLegacyRouteRanges(
                options.ipv6RouteAddresses,
                options.ipv6RouteExclusions,
                options.ipv6RouteRanges,
                "IPv6",
            )
        }

        if (options.strictRoute) {
            throw IllegalArgumentException(
                "Strict-route semantics are not implemented by the Fireman Android TUN adapter yet",
            )
        }

        if (options.httpProxyEnabled) {
            require(sdkInt >= 29) { "Android system HTTP proxy requires API level 29 or newer" }
            require(options.httpProxyServer.isNotBlank()) { "HTTP proxy server is missing" }
            require(options.httpProxyServerPort in 1..65535) { "HTTP proxy port is invalid" }
            require(options.httpProxyMatchDomains.isEmpty()) {
                "HTTP proxy match-domain policy cannot be enforced by Android's system proxy"
            }
        }
    }

    private fun requireLegacyRouteRanges(
        explicitRoutes: List<String>,
        exclusions: List<String>,
        legacyRanges: List<String>,
        family: String,
    ) {
        if (explicitRoutes.isNotEmpty() || exclusions.isNotEmpty()) {
            require(legacyRanges.isNotEmpty()) {
                "$family route policy cannot be represented on Android below API 33 without libbox route ranges"
            }
        }
    }

    private fun requireCidr(value: String, ipv6: Boolean, label: String) {
        val parts = value.split('/')
        require(parts.size == 2) { "$label must be a CIDR value" }
        val address =
            parseNumericAddress(parts[0])
                ?: throw IllegalArgumentException("$label contains an invalid numeric IP address")
        require((address is Inet6Address) == ipv6) { "$label has the wrong IP address family" }
        val prefix =
            parts[1].toIntOrNull()
                ?: throw IllegalArgumentException("$label has an invalid prefix length")
        val maxPrefix = if (ipv6) 128 else 32
        require(prefix in 0..maxPrefix) { "$label prefix length is out of range" }
    }

    private fun requireNumericAddress(value: String) {
        require(parseNumericAddress(value) != null) {
            "DNS server must be a numeric IPv4 or IPv6 address"
        }
    }

    private fun parseNumericAddress(value: String): InetAddress? {
        if (value.isBlank()) return null
        if (value.contains(':')) {
            if (!value.all { it in "0123456789abcdefABCDEF:." }) return null
            return runCatching { InetAddress.getByName(value) }
                .getOrNull()
                ?.takeIf { it is Inet6Address }
        }
        val octets = value.split('.')
        if (
            octets.size != 4 ||
                octets.any { octet ->
                    octet.isEmpty() ||
                        !octet.all { it in '0'..'9' } ||
                        (octet.length > 1 && octet.startsWith('0')) ||
                        octet.toIntOrNull()?.let { it in 0..255 } != true
                }
        )
            return null
        return runCatching {
            InetAddress.getByAddress(octets.map { it.toInt().toByte() }.toByteArray())
        }
            .getOrNull()
    }
}
