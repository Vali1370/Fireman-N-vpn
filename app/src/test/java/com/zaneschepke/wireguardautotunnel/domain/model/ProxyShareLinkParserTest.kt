package com.zaneschepke.wireguardautotunnel.domain.model

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxyShareLinkParserTest {
    @Test
    fun parsesVlessHostPortNameAndRealityParameters() {
        val link =
            "vless://user-id@example.com:443?security=reality&sni=cdn.example&pbk=public-key&sid=abcd&flow=xtls-rprx-vision#Frankfurt%20Node"
        val parsed = ProxyShareLinkParser.parse(link)
        assertEquals(ProxyProtocol.VLESS, parsed.protocol)
        assertEquals("example.com", parsed.endpointHost)
        assertEquals(443, parsed.endpointPort)
        assertEquals("Frankfurt Node", parsed.name)
        assertEquals(link, parsed.configuration)
        assertEquals("user-id", parsed.parameters["uuid"])
        assertEquals("reality", parsed.parameters["security"])
        assertEquals("cdn.example", parsed.parameters["sni"])
        assertEquals("public-key", parsed.parameters["pbk"])
        assertEquals("abcd", parsed.parameters["sid"])
        assertEquals("xtls-rprx-vision", parsed.parameters["flow"])
    }

    @Test
    fun parsesVmessJsonShareLinkAndRetainsTransportFields() {
        val json =
            """{"v":"2","ps":"Test VMess","add":"vmess.example","port":"8443","id":"redacted","aid":"0","net":"ws","tls":"tls","path":"/edge"}"""
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(json.toByteArray())
        val parsed = ProxyShareLinkParser.parse("vmess://$encoded")
        assertEquals(ProxyProtocol.VMESS, parsed.protocol)
        assertEquals("vmess.example", parsed.endpointHost)
        assertEquals(8443, parsed.endpointPort)
        assertEquals("Test VMess", parsed.name)
        assertEquals("redacted", parsed.parameters["id"])
        assertEquals("ws", parsed.parameters["net"])
        assertEquals("/edge", parsed.parameters["path"])
    }

    @Test
    fun parsesHysteria2AliasAndPassword() {
        val parsed =
            ProxyShareLinkParser.parse(
                "hy2://secret@example.org:443?sni=cdn.example&obfs=salamander#Fast",
            )
        assertEquals(ProxyProtocol.HYSTERIA2, parsed.protocol)
        assertEquals("example.org", parsed.endpointHost)
        assertEquals(443, parsed.endpointPort)
        assertEquals("secret", parsed.parameters["password"])
        assertEquals("cdn.example", parsed.parameters["sni"])
        assertEquals("salamander", parsed.parameters["obfs"])
    }

    @Test
    fun parsesSip002ShadowsocksCredentials() {
        val userInfo =
            Base64.getEncoder()
                .withoutPadding()
                .encodeToString("chacha20-ietf-poly1305:secret".toByteArray())
        val parsed = ProxyShareLinkParser.parse("ss://$userInfo@ss.example:8388#Home")
        assertEquals(ProxyProtocol.SHADOWSOCKS, parsed.protocol)
        assertEquals("ss.example", parsed.endpointHost)
        assertEquals(8388, parsed.endpointPort)
        assertEquals("chacha20-ietf-poly1305", parsed.parameters["method"])
        assertEquals("secret", parsed.parameters["password"])
    }

    @Test
    fun parsesLegacyBase64ShadowsocksAuthority() {
        val authority = "aes-128-gcm:secret@ss.example:8388"
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(authority.toByteArray())
        val parsed = ProxyShareLinkParser.parse("ss://$encoded#Legacy%20Server")
        assertEquals(ProxyProtocol.SHADOWSOCKS, parsed.protocol)
        assertEquals("ss.example", parsed.endpointHost)
        assertEquals(8388, parsed.endpointPort)
        assertEquals("Legacy Server", parsed.name)
        assertEquals("aes-128-gcm", parsed.parameters["method"])
        assertEquals("secret", parsed.parameters["password"])
    }

    @Test
    fun parsesTrojanCredentialsAndQuery() {
        val parsed =
            ProxyShareLinkParser.parse(
                "trojan://secret%3Apart@example.net:443?sni=front.example&alpn=h2#Node",
            )
        assertEquals("secret:part", parsed.parameters["password"])
        assertEquals("front.example", parsed.parameters["sni"])
        assertEquals("h2", parsed.parameters["alpn"])
    }

    @Test
    fun rejectsMissingPort() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyShareLinkParser.parse("trojan://secret@example.org#NoPort")
        }
    }

    @Test
    fun rejectsUnknownScheme() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyShareLinkParser.parse("ftp://example.org:21")
        }
    }

    @Test
    fun rejectsMalformedVmessPayload() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyShareLinkParser.parse("vmess://not-base64")
        }
    }
}
