package com.zaneschepke.wireguardautotunnel.domain.model

/** Protocol families accepted by the future sing-box profile importer. */
enum class ProxyProtocol {
    VLESS,
    VMESS,
    SHADOWSOCKS,
    TROJAN,
    HYSTERIA2,
    TUIC,
    SOCKS5,
    HTTP,
    HTTPS,
    UNKNOWN;

    companion object {
        fun fromStoredValue(value: String): ProxyProtocol =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}
