package com.zaneschepke.wireguardautotunnel.core.orchestration

/**
 * Blocks a cross-engine handoff while WireGuard's Android Kill Switch owns the VPN interface. The
 * caller must read the live backend status while holding [VpnEngineLock].
 */
internal object WireGuardHandoffGuard {
    fun check(killSwitchEnabled: Boolean): Result<Unit> =
        if (killSwitchEnabled) {
            Result.failure(
                IllegalStateException(
                    "Cannot hand off to another VPN engine while the WireGuard Kill Switch is active.",
                ),
            )
        } else {
            Result.success(Unit)
        }
}
