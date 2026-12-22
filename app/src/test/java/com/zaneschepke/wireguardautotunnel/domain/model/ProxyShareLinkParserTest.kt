package com.zaneschepke.wireguardautotunnel.domain.model

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxyShareLinkParserTest {
    @Test
    fun parsesVlessHostPortAndName() {
        val link = "vless://uuid@example.com:443?security=reality#Frankfurt%20Node"
        val parsed = ProxyShareLinkParser.parse(link)
        assertEquals(ProxyProtocol.VLESS, parsed.protocol)
        assertEquals("example.com", parsed.endpointHost)
        assertEquals(443, parsed.endpointPort)
        assertEquals("Frankfurt Node", parsed.name)
        assertEquals(link, parsed.configuration)
    }

    @Test
    fun parsesVmessJsonShareLink() {
        val json = """{"v":"2","ps":"Test VMess","add":"vmess.example","port":"8443","id":"redacted"}"""
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(json.toByteArray())
        val parsed = ProxyShareLinkParser.parse("vmess://$encoded")
        assertEquals(ProxyProtocol.VMESS, parsed.protocol)
        assertEquals("vmess.example", parsed.endpointHost)
        assertEquals(8443, parsed.endpointPort)
        assertEquals("Test VMess", parsed.name)
    }

    @Test
    fun parsesHysteria2Alias() {
        val parsed = ProxyShareLinkParser.parse("hy2://secret@example.org:443#Fast")
        assertEquals(ProxyProtocol.HYSTERIA2, parsed.protocol)
        assertEquals("example.org", parsed.endpointHost)
        assertEquals(443, parsed.endpointPort)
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
