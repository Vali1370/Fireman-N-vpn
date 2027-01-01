package com.zaneschepke.wireguardautotunnel.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** The configuration and its IV are encrypted/base64 encoded before reaching Room. */
@Entity(
    tableName = "proxy_profile",
    indices = [Index(value = ["position"])],
)
data class ProxyProfileEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "protocol") val protocol: String,
    @ColumnInfo(name = "endpoint_host") val endpointHost: String?,
    @ColumnInfo(name = "endpoint_port") val endpointPort: Int?,
    @ColumnInfo(name = "country_code") val countryCode: String?,
    @ColumnInfo(name = "encrypted_config") val encryptedConfig: String,
    @ColumnInfo(name = "config_iv") val configIv: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "position", defaultValue = "0") val position: Int = 0,
    @ColumnInfo(name = "is_enabled", defaultValue = "1") val enabled: Boolean = true,
)
