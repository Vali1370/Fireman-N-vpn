package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes ownership-changing operations for the app's single Android VPN slot.
 *
 * WireGuard and future VPN engines must receive the same singleton instance. Callers must
 * perform cross-engine shutdown and await completion inside this critical section before
 * starting their own engine. Do not call [withLock] recursively from a block already holding it.
 */
class VpnEngineLock {
    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}
