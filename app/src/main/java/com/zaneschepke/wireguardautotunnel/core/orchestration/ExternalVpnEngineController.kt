package com.zaneschepke.wireguardautotunnel.core.orchestration

/**
 * Shutdown bridge for a second VPN engine that may own Android's single VPN slot.
 *
 * Implementations must stop the external engine and await full TUN/service shutdown.
 * They are called while [VpnEngineLock] is held; they must not acquire that lock again.
 */
fun interface ExternalVpnEngineController {
    suspend fun stopIfRunning(): Result<Unit>
}

/** Used until the sing-box service is implemented and registered. */
object NoOpExternalVpnEngineController : ExternalVpnEngineController {
    override suspend fun stopIfRunning(): Result<Unit> = Result.success(Unit)
}
