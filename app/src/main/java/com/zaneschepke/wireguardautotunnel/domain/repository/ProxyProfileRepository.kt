package com.zaneschepke.wireguardautotunnel.domain.repository

import com.zaneschepke.wireguardautotunnel.domain.model.ProxyProfile
import kotlinx.coroutines.flow.Flow

interface ProxyProfileRepository {
    val profiles: Flow<List<ProxyProfile>>

    suspend fun getById(id: String): ProxyProfile?

    suspend fun save(profile: ProxyProfile)

    suspend fun delete(id: String)

    suspend fun setEnabled(id: String, enabled: Boolean)

    suspend fun updatePositions(orderedIds: List<String>)
}
