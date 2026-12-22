package com.zaneschepke.wireguardautotunnel.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.zaneschepke.wireguardautotunnel.data.entity.ProxyProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProxyProfileDao {
    @Upsert suspend fun upsert(profile: ProxyProfileEntity)

    @Query("SELECT * FROM proxy_profile ORDER BY position ASC, created_at ASC")
    fun observeAll(): Flow<List<ProxyProfileEntity>>

    @Query("SELECT * FROM proxy_profile WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProxyProfileEntity?

    @Query("DELETE FROM proxy_profile WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE proxy_profile SET is_enabled = :enabled, updated_at = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("UPDATE proxy_profile SET position = :position, updated_at = :updatedAt WHERE id = :id")
    suspend fun updatePosition(id: String, position: Int, updatedAt: Long)
}
