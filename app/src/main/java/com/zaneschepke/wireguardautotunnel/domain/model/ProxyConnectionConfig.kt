package com.zaneschepke.wireguardautotunnel.domain.model

/**
 * Validated, in-memory connection input for a future proxy engine adapter.
 *
 * Secret-bearing values are deliberately excluded from [toString]. Do not log this object,
 * its secret properties, or the original share link. This model is not sing-box JSON.
 */
class ProxyConnectionConfig internal constructor(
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
            "tlsEnabled=$tlsEnabled, transportType=$transportType, secrets=[REDACTED])"
}

/** Converts imported links into validated protocol-neutral connection inputs. */
object ProxyConnectionConfigFactory {
    fun from(link: String): ProxyConnectionConfig =
        from(ProxyShareLinkParser.parse(link))

    fun from(profile: ProxyShareLinkParser.ParsedProfile): ProxyConnectionConfig {
        require(profile.protocol != ProxyProtocol.UNKNOWN) { "Unsupported proxy protocol" }
        require(profile.endpointHost.isNotBlank()) { "Proxy server address is missing" }
        require(profile.endpointPort in 1..65535) { "Proxy server port is missing or invalid" }
        val p = profile.parameters
        fun value(vararg keys: String): String? =
            keys.firstNotNullOfOrNull { key -> p[key]?.takeIf(String::isNotBlank) }

        fun required(label: String, vararg keys: String): String =
            value(*keys) ?: throw IllegalArgumentException("$label is required for ${profile.protocol}")

        val uuid = when (profile.protocol) {
            ProxyProtocol.VLESS -> required("UUID", "uuid", "id")
            ProxyProtocol.VMESS -> required("UUID", "id", "uuid")
            ProxyProtocol.TUIC -> required("UUID", "uuid", "id")
            else -> value("uuid", "id")
        }
        val password = when (profile.protocol) {
            ProxyProtocol.SHADOWSOCKS -> required("Password", "password")
            ProxyProtocol.TROJAN, ProxyProtocol.HYSTERIA2, ProxyProtocol.TUIC ->
                required("Password", "password")
            else -> value("password")
        }
        val method = if (profile.protocol == ProxyProtocol.SHADOWSOCKS) {
            required("Cipher method", "method")
        } else value("method")

        val tlsMode = value("security", "tls")?.lowercase()
        val tlsEnabled = when (profile.protocol) {
            ProxyProtocol.VLESS, ProxyProtocol.VMESS -> tlsMode != null && tlsMode !in setOf("none", "false", "0")
            ProxyProtocol.TROJAN, ProxyProtocol.HYSTERIA2, ProxyProtocol.TUIC, ProxyProtocol.HTTPS -> true
            else -> tlsMode != null && tlsMode !in setOf("none", "false", "0")
        }
        val alterId = value("aid", "alterid")?.toIntOrNull()
        require(value("aid", "alterid") == null || alterId != null) { "VMess alterId must be a number" }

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
            alpn = value("alpn")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
            realityPublicKey = value("pbk", "public_key"),
            realityShortId = value("sid", "short_id"),
            fingerprint = value("fp", "fingerprint"),
            flow = value("flow"),
            transportType = value("type", "net", "network"),
            transportPath = value("path"),
            transportHost = value("host"),
            transportServiceName = value("servicename", "service_name"),
            vmessAlterId = alterId,
            vmessSecurity = value("scy", "security"),
            obfuscationType = value("obfs"),
            obfuscationPassword = value("obfs-password", "obfs_password"),
            congestionControl = value("congestion_control", "congestion"),
        )
    }
}
