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
 * Parses common proxy share-link formats into endpoint metadata and normalized parameters.
 *
 * [ParsedProfile.parameters] can contain credentials and MUST be treated as secret in memory.
 * Persist [ParsedProfile.configuration] only through the encrypted profile repository. Never log
 * parameters or the original share link. This parser does not create executable sing-box JSON.
 */
object ProxyShareLinkParser {
    data class ParsedProfile(
        val name: String,
        val protocol: ProxyProtocol,
        val configuration: String,
        val endpointHost: String,
        val endpointPort: Int,
        val parameters: Map<String, String> = emptyMap(),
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

        val uri =
            try {
                URI(raw)
            } catch (_: Exception) {
                throw IllegalArgumentException("Invalid proxy share link")
            }
        if (scheme == "ss" && (uri.host.isNullOrBlank() || uri.port == -1)) {
            return parseLegacyShadowsocks(raw)
        }
        val host =
            uri.host?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Proxy server address is missing")
        val port = uri.port
        require(port in 1..65535) { "Proxy server port is missing or invalid" }

        val parameters = linkedMapOf<String, String>()
        parameters.putAll(parseQuery(uri.rawQuery))
        parameters.putAll(parseUserInfo(uri.rawUserInfo, protocol))

        val name =
            uri.rawFragment?.let(::decodeComponent)?.takeIf { it.isNotBlank() }
                ?: "$protocol — $host"
        return ParsedProfile(name, protocol, raw, host, port, parameters)
    }

    private fun parseVmess(raw: String): ParsedProfile {
        val encoded = raw.substringAfter("://", "").substringBefore('#').trim()
        require(encoded.isNotEmpty()) { "VMess configuration is empty" }
        val decoded =
            try {
                decodeBase64(encoded)
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("VMess link contains invalid Base64 data")
            }
        val root =
            try {
                Json.parseToJsonElement(decoded).jsonObject
            } catch (_: Exception) {
                throw IllegalArgumentException("VMess link does not contain valid JSON")
            }

        fun field(vararg names: String): String? = names.firstNotNullOfOrNull { key ->
            root[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }

        val host =
            field("add", "address")
                ?: throw IllegalArgumentException("VMess server address is missing")
        val port =
            field("port")?.toIntOrNull()
                ?: throw IllegalArgumentException("VMess server port is missing or invalid")
        require(port in 1..65535) { "VMess server port is invalid" }
        val parameters = linkedMapOf<String, String>()
        root.forEach { (key, value) ->
            val primitive = runCatching { value.jsonPrimitive.contentOrNull }.getOrNull()
            if (!primitive.isNullOrBlank()) parameters[key] = primitive
        }
        val name = field("ps", "remarks", "name") ?: "VMESS — $host"
        return ParsedProfile(name, ProxyProtocol.VMESS, raw, host, port, parameters)
    }

    /**
     * Supports legacy links where method:password@host:port is Base64-encoded as the complete
     * authority rather than encoding only user information.
     */
    private fun parseLegacyShadowsocks(raw: String): ParsedProfile {
        val encoded = raw.substringAfter("://", "").substringBefore('#').trim()
        require(encoded.isNotEmpty()) { "Shadowsocks configuration is empty" }
        val decoded =
            try {
                decodeBase64(encoded)
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("Shadowsocks link contains invalid Base64 data")
            }
        val decodedUri =
            try {
                URI("ss://$decoded")
            } catch (_: Exception) {
                throw IllegalArgumentException("Invalid legacy Shadowsocks link")
            }
        val host =
            decodedUri.host?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Shadowsocks server address is missing")
        val port = decodedUri.port
        require(port in 1..65535) { "Shadowsocks server port is missing or invalid" }
        val parameters = parseShadowsocksUserInfo(decodedUri.rawUserInfo)
        val label =
            raw.substringAfter('#', "").takeIf { it.isNotBlank() }?.let(::decodeComponent)
                ?: "SHADOWSOCKS — $host"
        return ParsedProfile(label, ProxyProtocol.SHADOWSOCKS, raw, host, port, parameters)
    }

    private fun parseUserInfo(rawUserInfo: String?, protocol: ProxyProtocol): Map<String, String> {
        if (rawUserInfo.isNullOrBlank()) return emptyMap()
        if (protocol == ProxyProtocol.SHADOWSOCKS) {
            return parseShadowsocksUserInfo(rawUserInfo)
        }
        val decoded = decodeComponent(rawUserInfo)
        if (protocol == ProxyProtocol.TROJAN || protocol == ProxyProtocol.HYSTERIA2) {
            return if (decoded.isNotBlank()) mapOf("password" to decoded) else emptyMap()
        }
        val separator = decoded.indexOf(':')
        val username = if (separator >= 0) decoded.substring(0, separator) else decoded
        val password = if (separator >= 0) decoded.substring(separator + 1) else null
        return buildMap {
            if (username.isNotBlank()) {
                put(
                    if (protocol == ProxyProtocol.VLESS || protocol == ProxyProtocol.TUIC) "uuid"
                    else "username",
                    username,
                )
            }
            if (!password.isNullOrBlank()) put("password", password)
        }
    }

    private fun parseShadowsocksUserInfo(rawUserInfo: String): Map<String, String> {
        val decoded = runCatching {
            decodeBase64(decodeComponent(rawUserInfo))
        }
            .getOrElse { decodeComponent(rawUserInfo) }
        val separator = decoded.indexOf(':')
        require(separator > 0 && separator < decoded.lastIndex) {
            "Shadowsocks method or password is missing"
        }
        return mapOf(
            "method" to decoded.substring(0, separator),
            "password" to decoded.substring(separator + 1),
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val values = linkedMapOf<String, String>()
        rawQuery.split('&').forEach { item ->
            if (item.isBlank()) return@forEach
            val key = decodeComponent(item.substringBefore('=')).lowercase()
            val value = decodeComponent(item.substringAfter('=', ""))
            if (key.isNotBlank()) values[key] = value
        }
        return values
    }

    private fun decodeBase64(value: String): String {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        return String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
    }

    private fun protocolFor(scheme: String): ProxyProtocol =
        when (scheme) {
            "vless" -> ProxyProtocol.VLESS
            "ss",
            "shadowsocks" -> ProxyProtocol.SHADOWSOCKS
            "trojan" -> ProxyProtocol.TROJAN
            "hysteria2",
            "hy2" -> ProxyProtocol.HYSTERIA2
            "tuic" -> ProxyProtocol.TUIC
            "socks",
            "socks5",
            "socks5h" -> ProxyProtocol.SOCKS5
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
