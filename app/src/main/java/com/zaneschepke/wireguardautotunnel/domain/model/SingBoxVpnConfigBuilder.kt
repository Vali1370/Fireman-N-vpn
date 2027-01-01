package com.zaneschepke.wireguardautotunnel.domain.model

import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Explicit platform inputs for a sing-box TUN inbound.
 *
 * Addresses and route policy are intentionally required from the Android adapter; this builder does
 * not guess interface addresses or silently choose a routing stack.
 */
data class SingBoxTunConfig(
    val addresses: List<String>,
    val stack: String,
    val autoRoute: Boolean,
    val strictRoute: Boolean,
    val routeAddresses: List<String>,
    val routeExcludeAddresses: List<String> = emptyList(),
    val dnsMode: String,
) {
    init {
        require(addresses.isNotEmpty() && addresses.all(::isValidCidr)) {
            "At least one valid TUN interface CIDR address is required"
        }
        require(stack in setOf("system", "gvisor", "mixed")) {
            "Unsupported sing-box TUN stack"
        }
        require(routeAddresses.isNotEmpty() && routeAddresses.all(::isValidCidr)) {
            "At least one valid route CIDR is required"
        }
        require(routeExcludeAddresses.all(::isValidCidr)) {
            "TUN route exclusions must be valid CIDR values"
        }
        require(dnsMode in setOf("disabled", "native", "hijack")) {
            "Unsupported sing-box TUN DNS mode"
        }
    }

    private fun isValidCidr(value: String): Boolean {
        val parts = value.split('/')
        if (parts.size != 2 || parts[0].isBlank()) return false
        val prefix = parts[1].toIntOrNull() ?: return false
        val address = parseNumericIp(parts[0]) ?: return false
        val maxPrefix = if (address is Inet6Address) 128 else 32
        return prefix in 0..maxPrefix
    }

    private fun parseNumericIp(value: String): InetAddress? {
        if (value.contains(':')) {
            if (!value.all { it in "0123456789abcdefABCDEF:." }) return null
            return runCatching { InetAddress.getByName(value) }
                .getOrNull()
                ?.takeIf { it is Inet6Address }
        }
        val octets = value.split('.')
        if (
            octets.size != 4 ||
                octets.any { octet ->
                    octet.isEmpty() ||
                        !octet.all { it in '0'..'9' } ||
                        (octet.length > 1 && octet.startsWith('0')) ||
                        octet.toIntOrNull()?.let { it in 0..255 } != true
                }
        )
            return null
        val bytes = octets.map { it.toInt().toByte() }.toByteArray()
        return runCatching { InetAddress.getByAddress(bytes) }.getOrNull()
    }
}

/**
 * A numeric bootstrap DNS endpoint prevents a hostname resolver from depending on the proxy whose
 * endpoint may itself need resolving. The endpoint is an explicit user/app policy input.
 */
data class SingBoxBootstrapDns(
    val serverAddress: String,
    val serverPort: Int = 53,
    val tag: String = "fireman-bootstrap-dns",
) {
    init {
        require(serverAddress.isNotBlank() && isIpLiteral(serverAddress)) {
            "Bootstrap DNS must be an IPv4 or IPv6 literal address"
        }
        require(serverPort in 1..65535) { "Bootstrap DNS port is invalid" }
        require(tag.isNotBlank()) { "Bootstrap DNS tag must not be blank" }
    }

    private fun isIpLiteral(value: String): Boolean {
        if (value.contains(':')) {
            if (!value.all { it in "0123456789abcdefABCDEF:." }) return false
            return runCatching { InetAddress.getByName(value) }
                .getOrNull()
                ?.let { it is Inet6Address } == true
        }
        val octets = value.split('.')
        if (
            octets.size != 4 ||
                octets.any { octet ->
                    octet.isEmpty() ||
                        !octet.all { it in '0'..'9' } ||
                        (octet.length > 1 && octet.startsWith('0')) ||
                        octet.toIntOrNull()?.let { it in 0..255 } != true
                }
        )
            return false
        return true
    }
}

/**
 * Builds a complete sing-box top-level configuration around one validated proxy outbound.
 *
 * The generated JSON contains proxy credentials. Never log, persist in plaintext, or expose it
 * through analytics or UI diagnostics. Runtime parser validation against the shipped libbox binary
 * is still required before connecting this builder to a VPN service.
 */
object SingBoxVpnConfigBuilder {
    fun build(
        proxy: ProxyConnectionConfig,
        tun: SingBoxTunConfig,
        bootstrapDns: SingBoxBootstrapDns,
        outboundTag: String = "fireman-proxy",
    ): JsonObject {
        require(outboundTag.isNotBlank()) { "Proxy outbound tag must not be blank" }
        val proxyDnsTag = "fireman-proxy-dns"
        require(
            bootstrapDns.tag != outboundTag &&
                proxyDnsTag != outboundTag &&
                proxyDnsTag != bootstrapDns.tag,
        ) {
            "DNS server tags and proxy outbound tag must be different"
        }

        val outbound = SingBoxOutboundBuilder.build(proxy, outboundTag)
        return buildJsonObject {
            putJsonArray("inbounds") {
                add(
                    buildJsonObject {
                        put("type", "tun")
                        put("tag", "fireman-tun")
                        putJsonArray("address") {
                            tun.addresses.forEach { add(it) }
                        }
                        put("stack", tun.stack)
                        put("auto_route", tun.autoRoute)
                        put("strict_route", tun.strictRoute)
                        put("dns_mode", tun.dnsMode)
                        putJsonArray("route_address") {
                            tun.routeAddresses.forEach { add(it) }
                        }
                        if (tun.routeExcludeAddresses.isNotEmpty()) {
                            putJsonArray("route_exclude_address") {
                                tun.routeExcludeAddresses.forEach { add(it) }
                            }
                        }
                    },
                )
            }
            putJsonArray("outbounds") { add(outbound) }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    // Used only to resolve the proxy endpoint itself; its address is numeric
                    // and it deliberately stays outside the proxy to avoid a DNS bootstrap loop.
                    add(
                        buildJsonObject {
                            put("type", "udp")
                            put("tag", bootstrapDns.tag)
                            put("server", bootstrapDns.serverAddress)
                            put("server_port", bootstrapDns.serverPort)
                        },
                    )
                    // Application DNS is sent through the selected proxy, not directly to the
                    // network. The numeric resolver address avoids needing DNS to reach DNS.
                    add(
                        buildJsonObject {
                            put("type", "udp")
                            put("tag", proxyDnsTag)
                            put("server", bootstrapDns.serverAddress)
                            put("server_port", bootstrapDns.serverPort)
                            put("detour", outboundTag)
                        },
                    )
                }
                put("final", proxyDnsTag)
            }
            putJsonObject("route") {
                put("auto_detect_interface", true)
                putJsonObject("default_domain_resolver") { put("server", bootstrapDns.tag) }
                put("final", outboundTag)
            }
        }
    }
}
