package com.zaneschepke.wireguardautotunnel.domain.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Builds one sing-box 1.14-compatible outbound object from validated profile input.
 *
 * The returned JSON contains credentials. Never log, analytics-track, or display it. This
 * intentionally does not build the TUN inbound, DNS, routing, or VPN service config.
 */
object SingBoxOutboundBuilder {
    fun build(config: ProxyConnectionConfig, tag: String = "fireman-proxy"): JsonObject {
        require(tag.isNotBlank()) { "Outbound tag must not be blank" }
        val outboundType =
            when (config.protocol) {
                ProxyProtocol.VLESS -> "vless"
                ProxyProtocol.VMESS -> "vmess"
                ProxyProtocol.SHADOWSOCKS -> "shadowsocks"
                ProxyProtocol.TROJAN -> "trojan"
                ProxyProtocol.HYSTERIA2 -> "hysteria2"
                ProxyProtocol.TUIC -> "tuic"
                ProxyProtocol.SOCKS5 -> "socks"
                ProxyProtocol.HTTP,
                ProxyProtocol.HTTPS -> "http"
                ProxyProtocol.UNKNOWN ->
                    throw IllegalArgumentException("Unsupported proxy protocol")
            }

        return buildJsonObject {
            put("type", outboundType)
            put("tag", tag)
            put("server", config.server)
            put("server_port", config.port)

            when (config.protocol) {
                ProxyProtocol.VLESS -> {
                    put("uuid", config.uuid ?: error("VLESS UUID is missing"))
                    config.flow?.let { flow ->
                        require(flow == "xtls-rprx-vision") { "Unsupported VLESS flow" }
                        put("flow", flow)
                    }
                }
                ProxyProtocol.VMESS -> {
                    put("uuid", config.uuid ?: error("VMess UUID is missing"))
                    put("security", config.vmessSecurity ?: "auto")
                    put("alter_id", config.vmessAlterId ?: 0)
                }
                ProxyProtocol.SHADOWSOCKS -> {
                    put("method", config.method ?: error("Shadowsocks method is missing"))
                    put("password", config.password ?: error("Shadowsocks password is missing"))
                }
                ProxyProtocol.TROJAN,
                ProxyProtocol.HYSTERIA2 -> {
                    put("password", config.password ?: error("Proxy password is missing"))
                }
                ProxyProtocol.TUIC -> {
                    put("uuid", config.uuid ?: error("TUIC UUID is missing"))
                    put("password", config.password ?: error("TUIC password is missing"))
                    val congestion = config.congestionControl ?: "cubic"
                    require(congestion in setOf("cubic", "new_reno", "bbr")) {
                        "Unsupported TUIC congestion-control algorithm"
                    }
                    put("congestion_control", congestion)
                }
                ProxyProtocol.SOCKS5 -> {
                    put("version", "5")
                    config.username?.let { put("username", it) }
                    config.password?.let { put("password", it) }
                }
                ProxyProtocol.HTTP,
                ProxyProtocol.HTTPS -> {
                    config.username?.let { put("username", it) }
                    config.password?.let { put("password", it) }
                }
                ProxyProtocol.UNKNOWN -> error("Unsupported proxy protocol")
            }

            if (
                config.protocol == ProxyProtocol.HYSTERIA2 &&
                    !config.obfuscationType.isNullOrBlank()
            ) {
                require(config.obfuscationType in setOf("salamander", "gecko")) {
                    "Unsupported Hysteria2 obfuscation type"
                }
                require(!config.obfuscationPassword.isNullOrBlank()) {
                    "Hysteria2 obfuscation password is required when obfuscation is enabled"
                }
                putJsonObject("obfs") {
                    put("type", config.obfuscationType)
                    put("password", config.obfuscationPassword)
                }
            }

            if (config.tlsEnabled) {
                putJsonObject("tls") {
                    put("enabled", true)
                    config.tlsServerName?.let { put("server_name", it) }
                    if (config.alpn.isNotEmpty()) {
                        putJsonArray("alpn") { config.alpn.forEach { add(JsonPrimitive(it)) } }
                    }
                    config.fingerprint?.let { fingerprint ->
                        putJsonObject("utls") {
                            put("enabled", true)
                            put("fingerprint", fingerprint)
                        }
                    }
                    if (config.tlsMode.equals("reality", ignoreCase = true)) {
                        val publicKey =
                            config.realityPublicKey
                                ?: throw IllegalArgumentException("REALITY public key is missing")
                        val shortId = config.realityShortId.orEmpty()
                        require(
                            shortId.length <= 16 && shortId.all { it in "0123456789abcdefABCDEF" },
                        ) {
                            "REALITY short ID must be at most 16 hexadecimal characters"
                        }
                        putJsonObject("reality") {
                            put("enabled", true)
                            put("public_key", publicKey)
                            put("short_id", shortId)
                        }
                    }
                }
            }

            buildTransport(config)?.let { transport ->
                put("transport", transport)
            }
        }
    }

    /** Wraps the outbound in a minimal top-level config fragment; this is not a full VPN config. */
    fun buildOutboundSection(
        config: ProxyConnectionConfig,
        tag: String = "fireman-proxy",
    ): JsonObject {
        val outbound = build(config, tag)
        return buildJsonObject {
            putJsonArray("outbounds") { add(outbound) }
        }
    }

    private fun buildTransport(config: ProxyConnectionConfig): JsonObject? {
        val rawType = config.transportType?.lowercase()?.trim() ?: return null
        if (rawType.isEmpty() || rawType in setOf("tcp", "raw", "none")) return null
        require(
            config.protocol in
                setOf(ProxyProtocol.VLESS, ProxyProtocol.VMESS, ProxyProtocol.TROJAN),
        ) {
            "V2Ray transport is not supported for ${config.protocol}"
        }
        val type =
            when (rawType) {
                "",
                "tcp",
                "raw",
                "none" -> return null
                "ws",
                "websocket" -> "ws"
                "grpc" -> "grpc"
                "http",
                "h2" -> "http"
                "httpupgrade",
                "http-upgrade" -> "httpupgrade"
                "quic" -> "quic"
                else -> throw IllegalArgumentException("Unsupported V2Ray transport: $rawType")
            }
        return buildJsonObject {
            put("type", type)
            when (type) {
                "ws" -> {
                    config.transportPath?.let { put("path", it) }
                    config.transportHost?.let { host ->
                        putJsonObject("headers") { put("Host", host) }
                    }
                }
                "httpupgrade" -> {
                    config.transportPath?.let { put("path", it) }
                    config.transportHost?.let { put("host", it) }
                }
                "http" -> {
                    config.transportPath?.let { put("path", it) }
                    config.transportHost?.let { host ->
                        putJsonArray("host") { add(JsonPrimitive(host)) }
                    }
                }
                "grpc" -> config.transportServiceName?.let { put("service_name", it) }
            }
        }
    }
}
