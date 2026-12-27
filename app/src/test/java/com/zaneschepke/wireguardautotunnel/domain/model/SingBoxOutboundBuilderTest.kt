package com.zaneschepke.wireguardautotunnel.domain.model

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SingBoxOutboundBuilderTest {
    @Test
    fun buildsVlessRealityTlsAndWebsocketOutbound() {
        val profile =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443" +
                    "?security=reality&sni=front.example&pbk=jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0&sid=abcd&fp=chrome" +
                    "&type=ws&path=%2Fedge&host=cdn.example",
            )
        val outbound = SingBoxOutboundBuilder.build(profile).jsonObject
        assertEquals("vless", outbound.getValue("type").jsonPrimitive.content)
        assertEquals("edge.example", outbound.getValue("server").jsonPrimitive.content)
        val tls = outbound.getValue("tls").jsonObject
        assertEquals("front.example", tls.getValue("server_name").jsonPrimitive.content)
        assertTrue(
            tls.getValue("reality")
                .jsonObject
                .getValue("enabled")
                .jsonPrimitive
                .content
                .toBoolean(),
        )
        assertEquals(
            "jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0",
            tls.getValue("reality").jsonObject.getValue("public_key").jsonPrimitive.content,
        )
        assertEquals(
            "ws",
            outbound.getValue("transport").jsonObject.getValue("type").jsonPrimitive.content,
        )
        assertEquals(
            "/edge",
            outbound.getValue("transport").jsonObject.getValue("path").jsonPrimitive.content,
        )
    }

    @Test
    fun rejectsUnsupportedFlowEvenWhenConfigIsConstructedDirectly() {
        val valid =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls",
            )
        val invalid =
            ProxyConnectionConfig(
                protocol = valid.protocol,
                server = valid.server,
                port = valid.port,
                uuid = valid.uuid,
                username = valid.username,
                password = valid.password,
                method = valid.method,
                tlsEnabled = valid.tlsEnabled,
                tlsMode = valid.tlsMode,
                tlsServerName = valid.tlsServerName,
                alpn = valid.alpn,
                realityPublicKey = valid.realityPublicKey,
                realityShortId = valid.realityShortId,
                fingerprint = valid.fingerprint,
                flow = "xtls-rprx-direct",
                transportType = valid.transportType,
                transportPath = valid.transportPath,
                transportHost = valid.transportHost,
                transportServiceName = valid.transportServiceName,
                vmessAlterId = valid.vmessAlterId,
                vmessSecurity = valid.vmessSecurity,
                obfuscationType = valid.obfuscationType,
                obfuscationPassword = valid.obfuscationPassword,
                congestionControl = valid.congestionControl,
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxOutboundBuilder.build(invalid)
        }
    }

    @Test
    fun buildsVmessWithAeadDefaultsAndTls() {
        val config =
            ProxyConnectionConfigFactory.from(
                "vmess://" +
                    java.util.Base64.getEncoder()
                        .encodeToString(
                            """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","aid":"0","net":"tcp","tls":"tls","scy":"auto"}"""
                                .toByteArray(),
                        ),
            )
        val outbound = SingBoxOutboundBuilder.build(config)
        assertEquals("vmess", outbound.getValue("type").jsonPrimitive.content)
        assertEquals("auto", outbound.getValue("security").jsonPrimitive.content)
        assertEquals("0", outbound.getValue("alter_id").jsonPrimitive.content)
        assertTrue(outbound.containsKey("tls"))
    }

    @Test
    fun keepsVmessCipherSecuritySeparateFromTlsMode() {
        val config =
            ProxyConnectionConfigFactory.from(
                "vmess://" +
                    java.util.Base64.getEncoder()
                        .encodeToString(
                            """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","tls":"tls","security":"aes-128-gcm"}"""
                                .toByteArray(),
                        ),
            )
        val outbound = SingBoxOutboundBuilder.build(config)
        assertEquals("aes-128-gcm", outbound.getValue("security").jsonPrimitive.content)
        assertTrue(outbound.containsKey("tls"))
    }

    @Test
    fun rejectsUnsupportedVmessTlsAndCipherModes() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from(
                "vmess://" +
                    java.util.Base64.getEncoder()
                        .encodeToString(
                            """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","tls":"reality"}"""
                                .toByteArray(),
                        ),
            )
        }

        listOf("not-a-cipher", "aes-128-ctr").forEach { unsupportedCipher ->
            assertThrows(IllegalArgumentException::class.java) {
                ProxyConnectionConfigFactory.from(
                    "vmess://" +
                        java.util.Base64.getEncoder()
                            .encodeToString(
                                """{"add":"vmess.example","port":"443","id":"123e4567-e89b-12d3-a456-426614174001","scy":"$unsupportedCipher"}"""
                                    .toByteArray(),
                            ),
                )
            }
        }
    }

    @Test
    fun buildsTuicAndMapsUuidPasswordAndCongestion() {
        val config =
            ProxyConnectionConfigFactory.from(
                "tuic://123e4567-e89b-12d3-a456-426614174002:secret@tuic.example:443?congestion_control=bbr",
            )
        val outbound = SingBoxOutboundBuilder.build(config)
        assertEquals("tuic", outbound.getValue("type").jsonPrimitive.content)
        assertEquals(
            "123e4567-e89b-12d3-a456-426614174002",
            outbound.getValue("uuid").jsonPrimitive.content,
        )
        assertEquals("secret", outbound.getValue("password").jsonPrimitive.content)
        assertEquals("bbr", outbound.getValue("congestion_control").jsonPrimitive.content)
        assertTrue(outbound.containsKey("tls"))
    }

    @Test
    fun buildsHysteria2ObfuscationAndShadowsocksCredentials() {
        val hysteria =
            ProxyConnectionConfigFactory.from(
                "hysteria2://secret@hy.example:443?obfs=salamander&obfs-password=mask&sni=hy.example",
            )
        val hyOutbound = SingBoxOutboundBuilder.build(hysteria)
        assertEquals("hysteria2", hyOutbound.getValue("type").jsonPrimitive.content)
        assertEquals(
            "mask",
            hyOutbound.getValue("obfs").jsonObject.getValue("password").jsonPrimitive.content,
        )

        val auth =
            java.util.Base64.getEncoder()
                .withoutPadding()
                .encodeToString("aes-128-gcm:secret".toByteArray())
        val shadowsocks = ProxyConnectionConfigFactory.from("ss://$auth@ss.example:8388")
        val ssOutbound = SingBoxOutboundBuilder.build(shadowsocks)
        assertEquals("shadowsocks", ssOutbound.getValue("type").jsonPrimitive.content)
        assertEquals("aes-128-gcm", ssOutbound.getValue("method").jsonPrimitive.content)

        val invalidCipher =
            java.util.Base64.getEncoder()
                .withoutPadding()
                .encodeToString("not-a-cipher:secret".toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from("ss://$invalidCipher@ss.example:8388")
        }

        val invalidObfs =
            ProxyConnectionConfigFactory.from(
                "hysteria2://secret@hy.example:443?obfs=unknown&obfs-password=mask",
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxOutboundBuilder.build(invalidObfs)
        }
    }

    @Test
    fun buildsSocksAndHttpsAndWrapsOutboundSection() {
        val socks = ProxyConnectionConfigFactory.from("socks5://alice:secret@socks.example:1080")
        val socksOutbound = SingBoxOutboundBuilder.build(socks)
        assertEquals("5", socksOutbound.getValue("version").jsonPrimitive.content)

        val https = ProxyConnectionConfigFactory.from("https://alice:secret@http.example:443")
        val section = SingBoxOutboundBuilder.buildOutboundSection(https)
        val outbound = section.getValue("outbounds").jsonArray.single().jsonObject
        assertEquals("http", outbound.getValue("type").jsonPrimitive.content)
        assertTrue(outbound.containsKey("tls"))
        assertFalse(outbound.getValue("password").jsonPrimitive.content.isBlank())
    }

    @Test
    fun rejectsMissingRealityKeyAndUnknownTransport() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174003@edge.example:443?security=reality&sid=abcd",
            )
        }

        val unknownTransport =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174003@edge.example:443?security=tls&type=kcp",
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxOutboundBuilder.build(unknownTransport)
        }

        val unsupportedProtocolTransport =
            ProxyConnectionConfigFactory.from(
                "ss://YWVzLTI1Ni1nY206c2VjcmV0@ss.example:8388?type=ws",
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxOutboundBuilder.build(unsupportedProtocolTransport)
        }

        val httpUpgrade =
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&type=httpupgrade&host=cdn.example&path=%2Fedge",
            )
        val httpUpgradeTransport =
            SingBoxOutboundBuilder.build(httpUpgrade).getValue("transport").jsonObject
        assertEquals("cdn.example", httpUpgradeTransport.getValue("host").jsonPrimitive.content)
        assertFalse(httpUpgradeTransport.containsKey("headers"))
    }

    @Test
    fun rejectsInvalidRealityShortIdAndUnsupportedCongestionControl() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyConnectionConfigFactory.from(
                "vless://123e4567-e89b-12d3-a456-426614174003@edge.example:443?security=reality&pbk=jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0&sid=not-hex&fp=chrome",
            )
        }

        val badTuic =
            ProxyConnectionConfigFactory.from(
                "tuic://123e4567-e89b-12d3-a456-426614174002:secret@tuic.example:443?congestion_control=fastest",
            )
        assertThrows(IllegalArgumentException::class.java) {
            SingBoxOutboundBuilder.build(badTuic)
        }
    }
}
