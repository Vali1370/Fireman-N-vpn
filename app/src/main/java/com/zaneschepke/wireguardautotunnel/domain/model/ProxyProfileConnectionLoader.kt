package com.zaneschepke.wireguardautotunnel.domain.model

import com.zaneschepke.wireguardautotunnel.domain.repository.ProxyProfileRepository

/**
 * Loads one enabled, encrypted-at-rest profile through the repository and converts its decrypted
 * share link into validated in-memory connection input. The returned object contains secrets:
 * callers must not log it, its secret properties, or any generated sing-box JSON.
 */
class ProxyProfileConnectionLoader(
    private val repository: ProxyProfileRepository,
) {
    suspend fun load(profileId: String): ProxyConnectionConfig {
        require(profileId.isNotBlank()) { "Profile ID must not be blank" }
        val profile =
            repository.getById(profileId)
                ?: throw NoSuchElementException("Proxy profile was not found")
        require(profile.enabled) { "Proxy profile is disabled" }

        val parsed = ProxyShareLinkParser.parse(profile.configuration)
        require(parsed.protocol == profile.protocol) {
            "Stored proxy protocol does not match the imported configuration"
        }
        require(
            profile.endpointHost == null ||
                parsed.endpointHost.equals(profile.endpointHost, ignoreCase = true),
        ) {
            "Stored proxy endpoint does not match the imported configuration"
        }
        require(profile.endpointPort == null || parsed.endpointPort == profile.endpointPort) {
            "Stored proxy port does not match the imported configuration"
        }

        return ProxyConnectionConfigFactory.from(parsed)
    }
}
