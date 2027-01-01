package com.zaneschepke.wireguardautotunnel.core.orchestration

import org.junit.Assert.assertThrows
import org.junit.Test

class AndroidTunOptionsPreflightTest {
    @Test
    fun acceptsValidIpv4TunOptions() {
        AndroidTunOptionsPreflight.validate(snapshot(), sdkInt = 35)
    }

    @Test
    fun rejectsStrictRouteUntilItsAndroidSemanticsAreImplemented() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(snapshot(strictRoute = true), sdkInt = 35)
        }
    }

    @Test
    fun rejectsLegacyRouteExclusionsWithoutPrecomputedRouteRangesBeforeApi33() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(
                snapshot(ipv4RouteExclusions = listOf("192.0.2.0/24")),
                sdkInt = 32,
            )
        }
    }

    @Test
    fun rejectsExplicitRoutesWithoutLegacyRangesBeforeApi33() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(
                snapshot(ipv4RouteAddresses = listOf("10.0.0.0/8")),
                sdkInt = 32,
            )
        }
    }

    @Test
    fun acceptsLegacyRouteRangesOnAndroidBeforeApi33() {
        AndroidTunOptionsPreflight.validate(
            snapshot(
                ipv4RouteAddresses = listOf("10.0.0.0/8"),
                ipv4RouteRanges = listOf("10.0.0.0/8"),
            ),
            sdkInt = 32,
        )
    }

    @Test
    fun rejectsSimultaneousAllowedAndDisallowedPackageLists() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(
                snapshot(
                    includedPackages = listOf("com.example.allowed"),
                    excludedPackages = listOf("com.example.excluded"),
                ),
                sdkInt = 35,
            )
        }
    }

    @Test
    fun rejectsHostnameDnsBecauseAndroidBuilderRequiresNumericServers() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(
                snapshot(dnsMode = "native", dnsServers = listOf("dns.example.test")),
                sdkInt = 35,
            )
        }
    }

    @Test
    fun rejectsHttpProxyMatchDomainsThatSystemProxyCannotEnforce() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidTunOptionsPreflight.validate(
                snapshot(
                    httpProxyEnabled = true,
                    httpProxyServer = "127.0.0.1",
                    httpProxyServerPort = 8080,
                    httpProxyMatchDomains = listOf("example.test"),
                ),
                sdkInt = 35,
            )
        }
    }

    private fun snapshot(
        strictRoute: Boolean = false,
        dnsMode: String = "disabled",
        dnsServers: List<String> = emptyList(),
        ipv4RouteExclusions: List<String> = emptyList(),
        ipv4RouteAddresses: List<String> = emptyList(),
        ipv4RouteRanges: List<String> = emptyList(),
        includedPackages: List<String> = emptyList(),
        excludedPackages: List<String> = emptyList(),
        httpProxyEnabled: Boolean = false,
        httpProxyServer: String = "",
        httpProxyServerPort: Int = 0,
        httpProxyMatchDomains: List<String> = emptyList(),
    ) =
        TunOptionsSnapshot(
            autoRoute = true,
            strictRoute = strictRoute,
            dnsMode = dnsMode,
            dnsServers = dnsServers,
            ipv4Addresses = listOf("10.0.0.1/32"),
            ipv4RouteAddresses = ipv4RouteAddresses,
            ipv4RouteExclusions = ipv4RouteExclusions,
            ipv4RouteRanges = ipv4RouteRanges,
            ipv6Addresses = emptyList(),
            ipv6RouteAddresses = emptyList(),
            ipv6RouteExclusions = emptyList(),
            ipv6RouteRanges = emptyList(),
            includedPackages = includedPackages,
            excludedPackages = excludedPackages,
            httpProxyEnabled = httpProxyEnabled,
            httpProxyServer = httpProxyServer,
            httpProxyServerPort = httpProxyServerPort,
            httpProxyBypassDomains = emptyList(),
            httpProxyMatchDomains = httpProxyMatchDomains,
            mtu = 1500,
        )
}
