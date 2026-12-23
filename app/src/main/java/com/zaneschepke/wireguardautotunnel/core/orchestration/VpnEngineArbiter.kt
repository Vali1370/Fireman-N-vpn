package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.CancellationException

/**
 * The Android VPN permission/TUN slot is exclusive. This arbiter serializes a cross-engine
 * handoff and never starts the requested engine unless shutdown of the other engine succeeds.
 *
 * The supplied callbacks must await actual service/TUN shutdown; accepting a start request or
 * sending a stop intent is not sufficient. Call this from outside [VpnEngineLock.withLock]:
 * the arbiter owns the shared lock for the complete handoff.
 */
class VpnEngineArbiter(
    private val lock: VpnEngineLock,
) {
    suspend fun switchTo(
        target: VpnEngine,
        stopWireGuard: suspend () -> Result<Unit>,
        stopSingBox: suspend () -> Result<Unit>,
        startTarget: suspend () -> Result<Unit>,
    ): Result<Unit> = lock.withLock {
        try {
            val stopOther =
                when (target) {
                    VpnEngine.WIREGUARD -> stopSingBox
                    VpnEngine.SING_BOX -> stopWireGuard
                }

            val shutdown = stopOther()
            val shutdownFailure = shutdown.exceptionOrNull()
            if (shutdownFailure != null) {
                return@withLock Result.failure(shutdownFailure)
            }

            startTarget()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}

enum class VpnEngine {
    WIREGUARD,
    SING_BOX,
}
