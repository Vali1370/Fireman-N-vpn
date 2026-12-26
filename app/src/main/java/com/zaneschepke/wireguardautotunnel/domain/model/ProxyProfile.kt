package com.zaneschepke.wireguardautotunnel.domain.model

import java.util.UUID

/**
 * A user-owned remote proxy profile. [configuration] is plaintext only in memory;
 * persistence encrypts it with an Android Keystore-backed key.
 */
data class ProxyProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: ProxyProtocol,
    val configuration: String,
    val endpointHost: String? = null,
    val endpointPort: Int? = null,
    val countryCode: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val position: Int = 0,
    val enabled: Boolean = true,
)
