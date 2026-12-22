package com.zaneschepke.wireguardautotunnel.data.repository

import com.zaneschepke.wireguardautotunnel.data.dao.ProxyProfileDao
import com.zaneschepke.wireguardautotunnel.data.entity.ProxyProfileEntity
import com.zaneschepke.wireguardautotunnel.data.security.EncryptedProxyConfig
import com.zaneschepke.wireguardautotunnel.data.security.ProxyProfileCrypto
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyProfile
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyProtocol
import com.zaneschepke.wireguardautotunnel.domain.repository.ProxyProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomProxyProfileRepository(
    private val dao: ProxyProfileDao,
    private val crypto: ProxyProfileCrypto,
) : ProxyProfileRepository {
    override val profiles: Flow<List<ProxyProfile>> =
        dao.observeAll().map { rows -> rows.map(::toDomain) }

    override suspend fun getById(id: String): ProxyProfile? = dao.getById(id)?.let(::toDomain)

    override suspend fun save(profile: ProxyProfile) {
        require(profile.name.isNotBlank()) { "Profile name must not be blank" }
        require(profile.configuration.isNotBlank()) { "Proxy configuration must not be blank" }
        require(profile.endpointPort == null || profile.endpointPort in 1..65535) {
            "Endpoint port must be between 1 and 65535"
        }
        val encrypted = crypto.encrypt(profile.configuration)
        dao.upsert(
            ProxyProfileEntity(
                id = profile.id,
                name = profile.name.trim(),
                protocol = profile.protocol.name,
                endpointHost = profile.endpointHost,
                endpointPort = profile.endpointPort,
                countryCode = profile.countryCode,
                encryptedConfig = encrypted.ciphertext,
                configIv = encrypted.iv,
                createdAt = profile.createdAt,
                updatedAt = System.currentTimeMillis(),
                position = profile.position,
                enabled = profile.enabled,
            ),
        )
    }

    override suspend fun delete(id: String) = dao.deleteById(id)

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        dao.setEnabled(id, enabled, System.currentTimeMillis())
    }

    override suspend fun updatePositions(orderedIds: List<String>) {
        val updatedAt = System.currentTimeMillis()
        orderedIds.forEachIndexed { index, id -> dao.updatePosition(id, index, updatedAt) }
    }

    private fun toDomain(entity: ProxyProfileEntity): ProxyProfile {
        val config =
            crypto.decrypt(
                EncryptedProxyConfig(
                    ciphertext = entity.encryptedConfig,
                    iv = entity.configIv,
                ),
            )
        return ProxyProfile(
            id = entity.id,
            name = entity.name,
            protocol = ProxyProtocol.fromStoredValue(entity.protocol),
            configuration = config,
            endpointHost = entity.endpointHost,
            endpointPort = entity.endpointPort,
            countryCode = entity.countryCode,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            position = entity.position,
            enabled = entity.enabled,
        )
    }
}
