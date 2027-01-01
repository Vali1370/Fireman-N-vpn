package com.zaneschepke.wireguardautotunnel.core.orchestration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidTunConfigurationPlannerTest {
    @Test
    fun preservesModernExplicitRoutesAndExclusionsAndUsesFamilyDefaultWhenNeeded() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(
                    ipv4RouteAddresses = listOf("10.0.0.0/8"),
                    ipv4RouteExclusions = listOf("10.1.0.0/16"),
                    ipv6Addresses = listOf("fd00::1/128"),
                ),
                sdkInt = 33,
            )

        assertEquals(listOf("10.0.0.0/8", "::/0"), plan.routes)
        assertEquals(listOf("10.1.0.0/16"), plan.excludedRoutes)
    }

    @Test
    fun usesPrecomputedLegacyRangesBelowApi33() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(
                    ipv4RouteAddresses = listOf("10.0.0.0/8"),
                    ipv4RouteExclusions = listOf("10.1.0.0/16"),
                    ipv4RouteRanges = listOf("10.0.0.0/16", "10.2.0.0/15"),
                ),
                sdkInt = 32,
            )

        assertEquals(listOf("10.0.0.0/16", "10.2.0.0/15"), plan.routes)
        assertEquals(emptyList<String>(), plan.excludedRoutes)
    }

    @Test
    fun usesFamilyDefaultRouteWhenAutomaticRoutingHasNoExplicitRoutes() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(ipv6Addresses = listOf("fd00::1/128")),
                sdkInt = 32,
            )

        assertEquals(listOf("0.0.0.0/0", "::/0"), plan.routes)
    }

    @Test
    fun doesNotAddRoutesOrDnsWhenAutomaticRoutingIsDisabled() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(autoRoute = false, dnsMode = "disabled"),
                sdkInt = 35,
            )

        assertEquals(emptyList<String>(), plan.routes)
        assertEquals(emptyList<String>(), plan.dnsServers)
    }

    @Test
    fun preservesAllEnabledDnsServers() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(
                    dnsMode = "native",
                    dnsServers = listOf("1.1.1.1", "2606:4700:4700::1111"),
                ),
                sdkInt = 35,
            )

        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), plan.dnsServers)
    }

    @Test
    fun preservesHttpProxyBypassDomainsWhenProxyIsEnabled() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(
                    httpProxyEnabled = true,
                    httpProxyServer = "127.0.0.1",
                    httpProxyServerPort = 8080,
                    httpProxyBypassDomains = listOf("localhost", "*.internal.test"),
                ),
                sdkInt = 35,
            )

        assertEquals("127.0.0.1", plan.httpProxy?.server)
        assertEquals(8080, plan.httpProxy?.port)
        assertEquals(listOf("localhost", "*.internal.test"), plan.httpProxy?.bypassDomains)
    }

    @Test
    fun leavesHttpProxyAbsentWhenDisabled() {
        val plan =
            AndroidTunConfigurationPlanner.create(
                snapshot(),
                sdkInt = 35,
            )

        assertNull(plan.httpProxy)
    }

    private fun snapshot(
        autoRoute: Boolean = true,
        dnsMode: String = "disabled",
        dnsServers: List<String> = emptyList(),
        ipv4RouteAddresses: List<String> = emptyList(),
        ipv4RouteExclusions: List<String> = emptyList(),
        ipv4RouteRanges: List<String> = emptyList(),
        ipv6Addresses: List<String> = emptyList(),
        httpProxyEnabled: Boolean = false,
        httpProxyServer: String = "",
        httpProxyServerPort: Int = 0,
        httpProxyBypassDomains: List<String> = emptyList(),
    ) =
        TunOptionsSnapshot(
            autoRoute = autoRoute,
            strictRoute = false,
            dnsMode = dnsMode,
            dnsServers = dnsServers,
            ipv4Addresses = listOf("10.0.0.1/32"),
            ipv4RouteAddresses = ipv4RouteAddresses,
            ipv4RouteExclusions = ipv4RouteExclusions,
            ipv4RouteRanges = ipv4RouteRanges,
            ipv6Addresses = ipv6Addresses,
            ipv6RouteAddresses = emptyList(),
            ipv6RouteExclusions = emptyList(),
            ipv6RouteRanges = emptyList(),
            includedPackages = emptyList(),
            excludedPackages = emptyList(),
            httpProxyEnabled = httpProxyEnabled,
            httpProxyServer = httpProxyServer,
            httpProxyServerPort = httpProxyServerPort,
            httpProxyBypassDomains = httpProxyBypassDomains,
            httpProxyMatchDomains = emptyList(),
            mtu = 1500,
        )
}
