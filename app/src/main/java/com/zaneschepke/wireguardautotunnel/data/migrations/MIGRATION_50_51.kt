package com.zaneschepke.wireguardautotunnel.data.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds storage for remote proxy profiles; secrets are stored only as AES-GCM ciphertext. */
val MIGRATION_50_51 =
    object : Migration(50, 51) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `proxy_profile` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `protocol` TEXT NOT NULL,
                    `endpoint_host` TEXT,
                    `endpoint_port` INTEGER,
                    `country_code` TEXT,
                    `encrypted_config` TEXT NOT NULL,
                    `config_iv` TEXT NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `position` INTEGER NOT NULL DEFAULT 0,
                    `is_enabled` INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(`id`)
                )
                """
                    .trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_proxy_profile_position` ON `proxy_profile` (`position`)",
            )
        }
    }
