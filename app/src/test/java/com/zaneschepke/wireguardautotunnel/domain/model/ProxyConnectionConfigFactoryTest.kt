package com.zaneschepke.wireguardautotunnel.domain.model

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyConnectionConfigFactoryTest {
    @Test
    fun mapsVlessRealityAliasesIntoTypedFields() {
        val config =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443" +
                    "?security=reality&sni=front.example&pbk=jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0&sid=abcd&fp=chrome&flow=xtls-rprx-vision&type=ws&path=%2Fedge&host=cdn.example",
            )
        assertEquals(ProxyProtocol.VLESS, config.protocol)
        assertEquals("123e4567-e89b-12d3-a456-426614174000", config.uuid)
        assertEquals("front.example", config.tlsServerName)
        assertEquals("jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0", config.realityPublicKey)
        assertEquals("abcd", config.realityShortId)
        assertEquals("chrome", config.fingerprint)
        assertEquals("ws", config.transportType)
        assertEquals("/edge", config.transportPath)
        assertTrue(config.tlsEnabled)
    }

    @Test
    fun validatesVlessFlowAgainstPinnedSingBoxEnum() {
        val valid =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&flow=xtls-rprx-vision",
            )
        assertEquals("xtls-rprx-vision", valid.flow)

        val invalidLinks =
            listOf(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&flow=xtls-rprx-direct",
                "trojan://secret@edge.example:443?flow=xtls-rprx-vision",
            )
        invalidLinks.forEach { link ->
            assertThrows(IllegalArgumentException::class.java) {
                ProxyConnectionConfigFactory.from(link)
            }
        }
    }

    @Test
    fun validatesRealityPublicKeyShortIdAndRequiredUtlsAgainstPinnedRuntime() {
        val valid =
            "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443" +
                "?security=reality&pbk=jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0&sid=0123456789abcdef&fp=chrome"
        assertEquals(ProxyProtocol.VLESS, ProxyConnectionConfigFactory.from(valid).protocol)

        val invalidLinks =
            listOf(
                valid.replace("pbk=jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0", "pbk=pub"),
                valid.replace("sid=0123456789abcdef", "sid=0123456789abcdef00"),
                valid.replace("sid=0123456789abcdef", "sid=abc"),
                valid.replace("&fp=chrome", ""),
            )
        invalidLinks.forEach { link ->
            assertThrows(IllegalArgumentException::class.java) {
                ProxyConnectionConfigFactory.from(link)
            }
        }
    }

    @Test
    fun validatesUtlsFingerprintAgainstPinnedSingBoxEnum() {
        val accepted =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&fp=CHROME",
            )
        assertEquals("chrome", accepted.fingerprint)

        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&fp=made-up",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?fp=chrome",
            )
        }
    }

    @Test
    fun mapsVmessFieldsAndAlterId() {
        val json =
            """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","aid":"2","net":"ws","tls":"tls","path":"/v"}"""
        val link =
            "vmess://" + Base64.getEncoder().withoutPadding().encodeToString(json.toByteArray())
        val config = ProxyConnectionConfigFactory.from(link)
        assertEquals("123e4567-e89b-12d3-a456-426614174001", config.uuid)
        assertEquals(2, config.vmessAlterId)
        assertEquals("ws", config.transportType)
        assertEquals("/v", config.transportPath)
        assertTrue(config.tlsEnabled)
    }

    @Test
    fun validatesVmessSecurityAgainstPinnedSingBoxOutboundEnum() {
        fun link(security: String): String {
            val json =
                """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","aid":"0","scy":"$security"}"""
            return "vmess://" +
                Base64.getEncoder().withoutPadding().encodeToString(json.toByteArray())
        }

        val accepted = ProxyConnectionConfigFactory.from(link("AES-128-CFB"))
        assertEquals("aes-128-cfb", accepted.vmessSecurity)

        listOf("made-up", "aes-128-ctr").forEach { security ->
            assertThrows(IllegalArgumentException::class.java) {
                ProxyConnectionConfigFactory.from(link(security))
            }
        }
    }

    @Test
    fun validatesShadowsocksMethodsAgainstPinnedSingBoxOutboundEnum() {
        val acceptedMethods =
            listOf(
                "none",
                "aes-128-gcm",
                "aes-192-gcm",
                "aes-256-gcm",
                "chacha20-ietf-poly1305",
                "xchacha20-ietf-poly1305",
                "2022-blake3-aes-128-gcm",
                "2022-blake3-aes-256-gcm",
                "2022-blake3-chacha20-poly1305",
                "aes-128-ctr",
                "aes-192-ctr",
                "aes-256-ctr",
                "aes-128-cfb",
                "aes-192-cfb",
                "aes-256-cfb",
                "rc4-md5",
                "chacha20-ietf",
                "xchacha20",
            )
        acceptedMethods.forEach { method ->
            val auth =
                Base64.getEncoder().withoutPadding().encodeToString("$method:secret".toByteArray())
            assertEquals(
                method,
                ProxyConnectionConfigFactory.from("ss://$auth@node.example:8388").method,
            )
        }

        val invalidAuth =
            Base64.getEncoder().withoutPadding().encodeToString("not-a-cipher:secret".toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from("ss://$invalidAuth@node.example:8388")
        }
    }

    @Test
    fun mapsTrojanPasswordAsWholeUserInfoEvenWhenItContainsColon() {
        val config =
            ProxyConnectionConfigFactory.from(
                "trojan://part%3Asecret@node.example:443?sni=front.example",
            )
        assertEquals("part:secret", config.password)
        assertTrue(config.tlsEnabled)
    }

    @Test
    fun requiresProtocolCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from("vless://node.example:443?security=tls")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from("ss://node.example:8388")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from("tuic://user-id@node.example:443")
        }
    }

    @Test
    fun rejectsMalformedUuidForVlessVmessAndTuic() {
        val invalidLinks =
            listOf(
                "vless://not-a-uuid@node.example:443",
                "tuic://not-a-uuid:secret@node.example:443",
                "vmess://" +
                    Base64.getEncoder()
                        .encodeToString(
                            """{"add":"vmess.example","port":"443","id":"not-a-uuid","aid":"0"}"""
                                .toByteArray(),
                        ),
            )
        invalidLinks.forEach { link ->
            assertThrows(IllegalArgumentException::class.java) {
                ProxyConnectionConfigFactory.from(link)
            }
        }
    }

    @Test
    fun mapsShadowsocksMethodAndPassword() {
        val auth =
            Base64.getEncoder().withoutPadding().encodeToString("aes-128-gcm:secret".toByteArray())
        val config = ProxyConnectionConfigFactory.from("ss://$auth@node.example:8388")
        assertEquals("aes-128-gcm", config.method)
        assertEquals("secret", config.password)
        assertFalse(config.tlsEnabled)
    }

    @Test
    fun supportsOptionalSocksCredentialsAndRedactsSecretsInToString() {
        val config = ProxyConnectionConfigFactory.from("socks5://alice:secret@node.example:1080")
        assertEquals("alice", config.username)
        assertEquals("secret", config.password)
        assertNull(config.uuid)
        assertFalse(config.toString().contains("secret"))
        assertTrue(config.toString().contains("REDACTED"))
    }
}
