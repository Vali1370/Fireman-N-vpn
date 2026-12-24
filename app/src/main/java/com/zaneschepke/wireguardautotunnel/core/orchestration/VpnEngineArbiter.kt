package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.CancellationException

/**
 * The Android VPN permission/TUN slot is exclusive. This arbiter serializes a cross-engine
 * handoff and never starts the requested engine unless shutdown of the other engine succeeds.
 *
 * Use [switchTo] from outside [VpnEngineLock.withLock]. Code already inside a coordinator
 * exclusive section must use [switchToLocked] so the non-reentrant mutex is not acquired twice.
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
        switchToLocked(target, stopWireGuard, stopSingBox, startTarget)
    }

    /**
     * Performs the handoff while the caller already owns [VpnEngineLock].
     *
     * This method deliberately does not acquire the mutex. Only call it from a critical section
     * established by the same singleton lock, such as [TunnelCoordinator.exclusively].
     * Shutdown callbacks must await actual service/TUN release; a stop intent is insufficient.
     */
    internal suspend fun switchToLocked(
        target: VpnEngine,
        stopWireGuard: suspend () -> Result<Unit>,
        stopSingBox: suspend () -> Result<Unit>,
        startTarget: suspend () -> Result<Unit>,
    ): Result<Unit> {
        return try {
            val stopOther =
                when (target) {
                    VpnEngine.WIREGUARD -> stopSingBox
                    VpnEngine.SING_BOX -> stopWireGuard
                }

            val shutdown = stopOther()
            val shutdownFailure = shutdown.exceptionOrNull()
            if (shutdownFailure != null) {
                Result.failure(shutdownFailure)
            } else {
                startTarget()
            }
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
