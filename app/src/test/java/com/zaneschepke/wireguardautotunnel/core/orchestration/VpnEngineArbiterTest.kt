package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnEngineArbiterTest {

    @Test
    fun singBoxStartsOnlyAfterWireGuardShutdownCompletes() = runBlocking {
        val events = mutableListOf<String>()
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.SING_BOX,
                checkWireGuardHandoff = { Result.success(Unit) },
                stopWireGuard = {
                    events += "stop-wireguard"
                    Result.success(Unit)
                },
                stopSingBox = {
                    events += "stop-singbox"
                    Result.success(Unit)
                },
                startTarget = {
                    events += "start-singbox"
                    Result.success(Unit)
                },
            )

        assertTrue(result.isSuccess)
        assertEquals(listOf("stop-wireguard", "start-singbox"), events)
    }

    @Test
    fun doesNotStartTargetWhenOtherEngineCannotStop() = runBlocking {
        var targetStarted = false
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.WIREGUARD,
                checkWireGuardHandoff = { Result.success(Unit) },
                stopWireGuard = { Result.success(Unit) },
                stopSingBox = { Result.failure(IllegalStateException("TUN still active")) },
                startTarget = {
                    targetStarted = true
                    Result.success(Unit)
                },
            )

        assertTrue(result.isFailure)
        assertFalse(targetStarted)
    }

    @Test
    fun returnsTargetStartupFailure() = runBlocking {
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.SING_BOX,
                checkWireGuardHandoff = { Result.success(Unit) },
                stopWireGuard = { Result.success(Unit) },
                stopSingBox = { Result.success(Unit) },
                startTarget = { Result.failure(IllegalStateException("permission denied")) },
            )

        assertTrue(result.isFailure)
        assertEquals("permission denied", result.exceptionOrNull()?.message)
    }

    @Test
    fun lockAwareHandoffDoesNotReacquireTheSharedLock() = runBlocking {
        val events = mutableListOf<String>()
        val lock = VpnEngineLock()
        val arbiter = VpnEngineArbiter(lock)

        val result =
            lock.withLock {
                arbiter.switchToLocked(
                    target = VpnEngine.SING_BOX,
                    checkWireGuardHandoff = { Result.success(Unit) },
                    stopWireGuard = {
                        events += "stop-wireguard"
                        Result.success(Unit)
                    },
                    stopSingBox = {
                        events += "stop-singbox"
                        Result.success(Unit)
                    },
                    startTarget = {
                        events += "start-singbox"
                        Result.success(Unit)
                    },
                )
            }

        assertTrue(result.isSuccess)
        assertEquals(listOf("stop-wireguard", "start-singbox"), events)
    }

    @Test
    fun lockAwareHandoffFailsClosedWhenShutdownFails() = runBlocking {
        var targetStarted = false
        val lock = VpnEngineLock()
        val arbiter = VpnEngineArbiter(lock)

        val result =
            lock.withLock {
                arbiter.switchToLocked(
                    target = VpnEngine.SING_BOX,
                    checkWireGuardHandoff = { Result.success(Unit) },
                    stopWireGuard = { Result.failure(IllegalStateException("TUN still active")) },
                    stopSingBox = { Result.success(Unit) },
                    startTarget = {
                        targetStarted = true
                        Result.success(Unit)
                    },
                )
            }

        assertTrue(result.isFailure)
        assertFalse(targetStarted)
    }

    @Test
    fun doesNotStopWireGuardOrStartSingBoxWhenKillSwitchBlocksHandoff() = runBlocking {
        var wireGuardStopped = false
        var singBoxStarted = false
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.SING_BOX,
                checkWireGuardHandoff = {
                    WireGuardHandoffGuard.check(killSwitchEnabled = true)
                },
                stopWireGuard = {
                    wireGuardStopped = true
                    Result.success(Unit)
                },
                stopSingBox = { Result.success(Unit) },
                startTarget = {
                    singBoxStarted = true
                    Result.success(Unit)
                },
            )

        assertTrue(result.isFailure)
        assertEquals(
            "Cannot hand off to another VPN engine while the WireGuard Kill Switch is active.",
            result.exceptionOrNull()?.message,
        )
        assertFalse(wireGuardStopped)
        assertFalse(singBoxStarted)
    }

    @Test
    fun allowsWireGuardHandoffCheckWhenKillSwitchIsDisabled() = runBlocking {
        val events = mutableListOf<String>()
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.SING_BOX,
                checkWireGuardHandoff = {
                    events += "check-kill-switch"
                    WireGuardHandoffGuard.check(killSwitchEnabled = false)
                },
                stopWireGuard = {
                    events += "stop-wireguard"
                    Result.success(Unit)
                },
                stopSingBox = { Result.success(Unit) },
                startTarget = {
                    events += "start-singbox"
                    Result.success(Unit)
                },
            )

        assertTrue(result.isSuccess)
        assertEquals(
            listOf("check-kill-switch", "stop-wireguard", "start-singbox"),
            events,
        )
    }

    @Test
    fun doesNotStartSingBoxWhenWireGuardShutdownFails() = runBlocking {
        var singBoxStarted = false
        val arbiter = VpnEngineArbiter(VpnEngineLock())

        val result =
            arbiter.switchTo(
                target = VpnEngine.SING_BOX,
                checkWireGuardHandoff = { Result.success(Unit) },
                stopWireGuard = {
                    Result.failure(IllegalStateException("WireGuard TUN still active"))
                },
                stopSingBox = { Result.success(Unit) },
                startTarget = {
                    singBoxStarted = true
                    Result.success(Unit)
                },
            )

        assertTrue(result.isFailure)
        assertFalse(singBoxStarted)
    }

}
