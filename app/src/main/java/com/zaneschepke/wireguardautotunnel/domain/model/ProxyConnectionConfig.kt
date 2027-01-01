package com.zaneschepke.wireguardautotunnel.domain.model

import java.util.Base64

/**
 * Validated, in-memory connection input for a future proxy engine adapter.
 *
 * Secret-bearing values are deliberately excluded from [toString]. Do not log this object, its
 * secret properties, or the original share link. This model is not sing-box JSON.
 */
class ProxyConnectionConfig
internal constructor(
    val protocol: ProxyProtocol,
    val server: String,
    val port: Int,
    val uuid: String?,
    val username: String?,
    val password: String?,
    val method: String?,
    val tlsEnabled: Boolean,
    val tlsMode: String?,
    val tlsServerName: String?,
    val alpn: List<String>,
    val realityPublicKey: String?,
    val realityShortId: String?,
    val fingerprint: String?,
    val flow: String?,
    val transportType: String?,
    val transportPath: String?,
    val transportHost: String?,
    val transportServiceName: String?,
    val vmessAlterId: Int?,
    val vmessSecurity: String?,
    val obfuscationType: String?,
    val obfuscationPassword: String?,
    val congestionControl: String?,
) {
    override fun toString(): String =
        "ProxyConnectionConfig(protocol=$protocol, server=$server, port=$port, " +
            "tlsEnabled=$tlsEnabled, transportType=$transportType, credentials=[REDACTED])"
}

/** Converts imported links into validated protocol-neutral connection inputs. */
object ProxyConnectionConfigFactory {
    private val UTLS_FINGERPRINTS =
        setOf(
            "chrome_psk",
            "chrome_psk_shuffle",
            "chrome_padding_psk_shuffle",
            "chrome_pq",
            "chrome_pq_psk",
            "chrome",
            "firefox",
            "edge",
            "safari",
            "360",
            "qq",
            "ios",
            "android",
            "random",
            "randomized",
        )
    private val UUID_PATTERN =
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun from(link: String): ProxyConnectionConfig = from(ProxyShareLinkParser.parse(link))

    fun from(profile: ProxyShareLinkParser.ParsedProfile): ProxyConnectionConfig {
        require(profile.protocol != ProxyProtocol.UNKNOWN) { "Unsupported proxy protocol" }
        require(profile.endpointHost.isNotBlank()) { "Proxy server address is missing" }
        require(profile.endpointPort in 1..65535) { "Proxy server port is missing or invalid" }
        val p = profile.parameters
        fun value(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
            p[key]?.takeIf(String::isNotBlank)
        }

        fun required(label: String, vararg keys: String): String =
            value(*keys)
                ?: throw IllegalArgumentException("$label is required for ${profile.protocol}")

        val uuid =
            when (profile.protocol) {
                ProxyProtocol.VLESS -> required("UUID", "uuid", "id")
                ProxyProtocol.VMESS -> required("UUID", "id", "uuid")
                ProxyProtocol.TUIC -> required("UUID", "uuid", "id")
                else -> value("uuid", "id")
            }
        if (
            profile.protocol in setOf(ProxyProtocol.VLESS, ProxyProtocol.VMESS, ProxyProtocol.TUIC)
        ) {
            require(uuid != null && UUID_PATTERN.matches(uuid)) {
                "A valid UUID is required for ${profile.protocol}"
            }
        }

        val password =
            when (profile.protocol) {
                ProxyProtocol.SHADOWSOCKS -> required("Password", "password")
                ProxyProtocol.TROJAN,
                ProxyProtocol.HYSTERIA2,
                ProxyProtocol.TUIC -> required("Password", "password")
                else -> value("password")
            }
        val method =
            if (profile.protocol == ProxyProtocol.SHADOWSOCKS) {
                required("Cipher method", "method").lowercase().also { cipher ->
                    require(
                        cipher in
                            setOf(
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
                            ),
                    ) {
                        "Unsupported Shadowsocks cipher method"
                    }
                }
            } else value("method")

        // VMess cipher/security and TLS are separate settings. Never interpret its
        // "security" cipher field as the TLS mode when a "tls" field is present.
        val tlsMode =
            when (profile.protocol) {
                ProxyProtocol.VLESS -> value("security")?.lowercase()
                ProxyProtocol.VMESS -> value("tls")?.lowercase()
                else -> value("tls", "security")?.lowercase()
            }
        if (profile.protocol == ProxyProtocol.VLESS || profile.protocol == ProxyProtocol.VMESS) {
            require(tlsMode == null || tlsMode in setOf("none", "false", "0", "tls", "reality")) {
                "Unsupported TLS mode for ${profile.protocol}"
            }
            require(profile.protocol != ProxyProtocol.VMESS || tlsMode != "reality") {
                "VMess does not support the VLESS REALITY mode"
            }
        }
        val tlsEnabled =
            when (profile.protocol) {
                ProxyProtocol.VLESS,
                ProxyProtocol.VMESS -> tlsMode == "tls" || tlsMode == "reality"
                ProxyProtocol.TROJAN,
                ProxyProtocol.HYSTERIA2,
                ProxyProtocol.TUIC,
                ProxyProtocol.HTTPS -> true
                else -> tlsMode != null && tlsMode !in setOf("none", "false", "0")
            }
        val fingerprint = value("fp", "fingerprint")?.lowercase()
        require(fingerprint == null || fingerprint in UTLS_FINGERPRINTS) {
            "Unsupported uTLS fingerprint"
        }
        require(fingerprint == null || tlsEnabled) {
            "A uTLS fingerprint requires TLS to be enabled"
        }

        val flow = value("flow")?.lowercase()
        require(
            flow == null || (profile.protocol == ProxyProtocol.VLESS && flow == "xtls-rprx-vision"),
        ) {
            "Unsupported flow for ${profile.protocol}"
        }

        val realityPublicKey = value("pbk", "public_key")
        val realityShortId = value("sid", "short_id")
        if (profile.protocol == ProxyProtocol.VLESS && tlsMode == "reality") {
            require(fingerprint != null) { "REALITY requires an explicit uTLS fingerprint" }
            require(
                realityPublicKey != null && realityPublicKey.matches(Regex("^[A-Za-z0-9_-]{43}$")),
            ) {
                "REALITY public key must be an unpadded Base64URL-encoded 32-byte key"
            }
            val decodedPublicKey = runCatching {
                Base64.getUrlDecoder().decode(realityPublicKey)
            }
                .getOrNull()
            require(decodedPublicKey?.size == 32) {
                "REALITY public key must decode to exactly 32 bytes"
            }
            require(
                realityShortId == null ||
                    (realityShortId.length <= 16 &&
                        realityShortId.length % 2 == 0 &&
                        realityShortId.all { it in "0123456789abcdefABCDEF" }),
            ) {
                "REALITY short ID must contain 0 to 16 hexadecimal characters in byte pairs"
            }
        }

        val alterId = value("aid", "alterid")?.toIntOrNull()
        require(value("aid", "alterid") == null || alterId != null) {
            "VMess alterId must be a number"
        }
        val vmessSecurity = value("scy", "security")?.lowercase()
        require(
            profile.protocol != ProxyProtocol.VMESS ||
                vmessSecurity == null ||
                vmessSecurity in
                    setOf(
                        "auto",
                        "none",
                        "zero",
                        "aes-128-cfb",
                        "aes-128-gcm",
                        "chacha20-poly1305",
                    ),
        ) {
            "Unsupported VMess security method"
        }

        return ProxyConnectionConfig(
            protocol = profile.protocol,
            server = profile.endpointHost,
            port = profile.endpointPort,
            uuid = uuid,
            username = value("username"),
            password = password,
            method = method,
            tlsEnabled = tlsEnabled,
            tlsMode = tlsMode,
            tlsServerName = value("sni", "servername", "server_name"),
            alpn =
                value("alpn")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
            realityPublicKey = realityPublicKey,
            realityShortId = realityShortId,
            fingerprint = fingerprint,
            flow = flow,
            transportType = value("type", "net", "network"),
            transportPath = value("path"),
            transportHost = value("host"),
            transportServiceName = value("servicename", "service_name"),
            vmessAlterId = alterId,
            vmessSecurity = vmessSecurity,
            obfuscationType = value("obfs"),
            obfuscationPassword = value("obfs-password", "obfs_password"),
            congestionControl = value("congestion_control", "congestion"),
        )
    }
}
