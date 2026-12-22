package com.zaneschepke.wireguardautotunnel.domain.model

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses common proxy share-link formats into metadata plus the original URI.
 * The original URI is retained as encrypted profile configuration. This parser
 * does not make the profile executable; sing-box conversion is a separate step.
 */
object ProxyShareLinkParser {
    data class ParsedProfile(
        val name: String,
        val protocol: ProxyProtocol,
        val configuration: String,
        val endpointHost: String,
        val endpointPort: Int,
    )

    fun parse(link: String): ParsedProfile {
        val raw = link.trim()
        require(raw.isNotEmpty()) { "Share link is empty" }
        require(raw.length <= MAX_LINK_LENGTH) { "Share link is too long" }

        val scheme = raw.substringBefore("://", missingDelimiterValue = "").lowercase()
        require(scheme.isNotEmpty()) { "Unsupported share-link format" }
        if (scheme == "vmess") return parseVmess(raw)

        val protocol = protocolFor(scheme)
        require(protocol != ProxyProtocol.UNKNOWN) { "Unsupported proxy protocol: $scheme" }

        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid proxy share link")
        }
        val host = uri.host?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Proxy server address is missing")
        val port = uri.port
        require(port in 1..65535) { "Proxy server port is missing or invalid" }

        val name = uri.rawFragment?.let(::decodeComponent)?.takeIf { it.isNotBlank() }
            ?: "$protocol — $host"
        return ParsedProfile(name, protocol, raw, host, port)
    }

    private fun parseVmess(raw: String): ParsedProfile {
        val encoded = raw.substringAfter("://", "").substringBefore('#').trim()
        require(encoded.isNotEmpty()) { "VMess configuration is empty" }
        val normalized = encoded.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        val decoded = try {
            String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("VMess link contains invalid Base64 data")
        }
        val root = try {
            Json.parseToJsonElement(decoded).jsonObject
        } catch (_: Exception) {
            throw IllegalArgumentException("VMess link does not contain valid JSON")
        }

        fun field(vararg names: String): String? =
            names.firstNotNullOfOrNull { key ->
                root[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            }

        val host = field("add", "address")
            ?: throw IllegalArgumentException("VMess server address is missing")
        val port = field("port")?.toIntOrNull()
            ?: throw IllegalArgumentException("VMess server port is missing or invalid")
        require(port in 1..65535) { "VMess server port is invalid" }
        val name = field("ps", "remarks", "name") ?: "VMESS — $host"
        return ParsedProfile(name, ProxyProtocol.VMESS, raw, host, port)
    }

    private fun protocolFor(scheme: String): ProxyProtocol =
        when (scheme) {
            "vless" -> ProxyProtocol.VLESS
            "ss", "shadowsocks" -> ProxyProtocol.SHADOWSOCKS
            "trojan" -> ProxyProtocol.TROJAN
            "hysteria2", "hy2" -> ProxyProtocol.HYSTERIA2
            "tuic" -> ProxyProtocol.TUIC
            "socks", "socks5", "socks5h" -> ProxyProtocol.SOCKS5
            "http" -> ProxyProtocol.HTTP
            "https" -> ProxyProtocol.HTTPS
            else -> ProxyProtocol.UNKNOWN
        }

    private fun decodeComponent(value: String): String =
        try {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }

    private const val MAX_LINK_LENGTH = 32_768
}
