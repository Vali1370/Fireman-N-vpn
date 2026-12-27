package com.zaneschepke.wireguardautotunnel.domain.model

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SingBoxVpnConfigBuilderTest {
    private val tun =
        SingBoxTunConfig(
            addresses = listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126"),
            stack = "mixed",
            autoRoute = true,
            strictRoute = true,
            routeAddresses = listOf("0.0.0.0/0", "::/0"),
            routeExcludeAddresses = listOf("192.168.0.0/16"),
            dnsMode = "hijack",
        )

    @Test
    fun buildsCompleteTopLevelTunDnsAndProxyRoute() {
        val proxy =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&sni=edge.example",
            )
        val config =
            SingBoxVpnConfigBuilder.build(
                proxy = proxy,
                tun = tun,
                bootstrapDns = SingBoxBootstrapDns("1.1.1.1"),
            )

        val inbound = config.getValue("inbounds").jsonArray.single().jsonObject
        assertEquals("tun", inbound.getValue("type").jsonPrimitive.content)
        assertEquals("mixed", inbound.getValue("stack").jsonPrimitive.content)
        assertEquals("hijack", inbound.getValue("dns_mode").jsonPrimitive.content)
        assertEquals(2, inbound.getValue("address").jsonArray.size)
        assertEquals(1, inbound.getValue("route_exclude_address").jsonArray.size)

        val outbound = config.getValue("outbounds").jsonArray.single().jsonObject
        assertEquals("fireman-proxy", outbound.getValue("tag").jsonPrimitive.content)
        assertEquals("vless", outbound.getValue("type").jsonPrimitive.content)

        val dns = config.getValue("dns").jsonObject
        val dnsServers = dns.getValue("servers").jsonArray
        assertEquals(2, dnsServers.size)
        val bootstrapServer = dnsServers[0].jsonObject
        val proxyDnsServer = dnsServers[1].jsonObject
        assertEquals("udp", bootstrapServer.getValue("type").jsonPrimitive.content)
        assertEquals("1.1.1.1", bootstrapServer.getValue("server").jsonPrimitive.content)
        assertFalse(bootstrapServer.containsKey("detour"))
        assertEquals("fireman-proxy-dns", dns.getValue("final").jsonPrimitive.content)
        assertEquals("fireman-proxy", proxyDnsServer.getValue("detour").jsonPrimitive.content)

        val route = config.getValue("route").jsonObject
        assertEquals(
            "fireman-bootstrap-dns",
            route
                .getValue("default_domain_resolver")
                .jsonObject
                .getValue("server")
                .jsonPrimitive
                .content,
        )
        assertEquals("fireman-proxy", route.getValue("final").jsonPrimitive.content)
        assertTrue(route.getValue("auto_detect_interface").jsonPrimitive.content.toBoolean())
        assertFalse(config.containsKey("experimental"))
    }

    @Test
    fun assemblesFullVpnConfigForEverySupportedProxyProtocol() {
        val vmessJson =
            """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174000","aid":"0","net":"tcp","tls":"tls","scy":"auto"}"""
        val shadowsocksAuth =
            java.util.Base64.getEncoder()
                .withoutPadding()
                .encodeToString("aes-128-gcm:secret".toByteArray())
        val profiles =
            listOf(
                "vless://123e4567-e89b-12d3-a456-426614174000@vless.example:443?security=tls" to
                    "vless",
                "vmess://" +
                    java.util.Base64.getEncoder().encodeToString(vmessJson.toByteArray()) to
                    "vmess",
                "ss://$shadowsocksAuth@ss.example:8388" to "shadowsocks",
                "trojan://secret@trojan.example:443?sni=trojan.example" to "trojan",
                "hysteria2://secret@hy2.example:443?sni=hy2.example" to "hysteria2",
                "tuic://123e4567-e89b-12d3-a456-426614174000:secret@tuic.example:443" to "tuic",
                "socks5://alice:secret@socks.example:1080" to "socks",
                "http://alice:secret@http.example:8080" to "http",
                "https://alice:secret@https.example:443" to "http",
            )

        profiles.forEach { (shareLink, expectedType) ->
            val proxy = ProxyConnectionConfigFactory.from(shareLink)
            val config =
                SingBoxVpnConfigBuilder.build(
                    proxy = proxy,
                    tun = tun,
                    bootstrapDns = SingBoxBootstrapDns("2001:4860:4860::8888", serverPort = 5353),
                )
            val outbounds = config.getValue("outbounds").jsonArray
            assertEquals("Expected exactly one proxy outbound for $expectedType", 1, outbounds.size)
            assertEquals(
                "Unexpected outbound type for $expectedType",
                expectedType,
                outbounds.single().jsonObject.getValue("type").jsonPrimitive.content,
            )
            assertFalse(
                "A direct fallback must not be emitted for $expectedType",
                outbounds.any { it.jsonObject.getValue("type").jsonPrimitive.content == "direct" },
            )
            val route = config.getValue("route").jsonObject
            assertEquals(
                "fireman-proxy",
                route.getValue("final").jsonPrimitive.content,
            )
            val dnsServers = config.getValue("dns").jsonObject.getValue("servers").jsonArray
            assertEquals(
                "2001:4860:4860::8888",
                dnsServers[0].jsonObject.getValue("server").jsonPrimitive.content,
            )
            assertEquals(
                "fireman-bootstrap-dns",
                dnsServers[0].jsonObject.getValue("tag").jsonPrimitive.content,
            )
            assertEquals(
                "5353",
                dnsServers[0].jsonObject.getValue("server_port").jsonPrimitive.content,
            )
            assertEquals(
                "5353",
                dnsServers[1].jsonObject.getValue("server_port").jsonPrimitive.content,
            )
            assertEquals(
                "fireman-proxy",
                dnsServers[1].jsonObject.getValue("detour").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun acceptsValidIpv6BootstrapDnsAndRejectsMalformedIpLiterals() {
        assertEquals(
            "2001:4860:4860::8888",
            SingBoxBootstrapDns("2001:4860:4860::8888").serverAddress,
        )
        listOf("2001:::1", "1.1.1", "256.1.1.1", "999.999.999.999", "01.1.1.1", "１.1.1.1")
            .forEach { invalid ->
                assertThrows(IllegalArgumentException::class.java) {
                    SingBoxBootstrapDns(invalid)
                }
            }
    }

    @Test
    fun rejectsMalformedTunAndRouteCidrs() {
        val invalidAddresses =
            listOf(
                "172.19.0.1",
                "172.19.0.1/33",
                "2001:::1/64",
                "host.example/24",
                "01.2.3.4/24",
                "１.2.3.4/24",
            )
        invalidAddresses.forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                SingBoxTunConfig(
                    addresses = listOf(invalid),
                    stack = "mixed",
                    autoRoute = true,
                    strictRoute = true,
                    routeAddresses = listOf("0.0.0.0/0"),
                    dnsMode = "hijack",
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxTunConfig(
                addresses = listOf("172.19.0.1/30"),
                stack = "mixed",
                autoRoute = true,
                strictRoute = true,
                routeAddresses = listOf("::/129"),
                dnsMode = "hijack",
            )
        }
    }

    @Test
    fun rejectsInvalidBootstrapDnsPortsAndAmbiguousIpv4Addresses() {
        listOf(0, -1, 65536).forEach { invalidPort ->
            assertThrows(IllegalArgumentException::class.java) {
                SingBoxBootstrapDns("1.1.1.1", serverPort = invalidPort)
            }
        }
        listOf("01.1.1.1", "１.1.1.1", "1.1.1.256", "1.1.1").forEach { invalidAddress ->
            assertThrows(IllegalArgumentException::class.java) {
                SingBoxBootstrapDns(invalidAddress)
            }
        }
    }

    @Test
    fun rejectsHostnameBootstrapDnsToPreventCircularResolution() {
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxBootstrapDns("dns.example")
        }
    }

    @Test
    fun rejectsInvalidTunPolicyAndTagCollision() {
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxTunConfig(
                addresses = emptyList(),
                stack = "mixed",
                autoRoute = true,
                strictRoute = true,
                routeAddresses = listOf("0.0.0.0/0"),
                dnsMode = "hijack",
            )
        }

        val proxy =
            ProxyConnectionConfigFactory.from(
                "socks5://proxy.example:1080",
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxVpnConfigBuilder.build(
                proxy = proxy,
                tun = tun,
                bootstrapDns = SingBoxBootstrapDns("9.9.9.9", tag = "fireman-proxy"),
            )
        }
    }
}
