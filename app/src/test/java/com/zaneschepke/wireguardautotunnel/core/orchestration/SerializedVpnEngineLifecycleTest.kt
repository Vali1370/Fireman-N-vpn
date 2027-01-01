package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SerializedVpnEngineLifecycleTest {

    @Test
    fun repeatedStartWhileRunningDoesNotStartTwice() = runBlocking {
        var starts = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    starts += 1
                    Result.success(Unit)
                },
                stopEngine = { Result.success(Unit) },
            )

        assertTrue(lifecycle.start().isSuccess)
        assertTrue(lifecycle.start().isSuccess)
        assertEquals(1, starts)
        assertEquals(VpnEngineLifecycleState.RUNNING, lifecycle.state.value)
    }

    @Test
    fun stopIsIdempotentAfterSuccessfulShutdown() = runBlocking {
        var stops = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = { Result.success(Unit) },
                stopEngine = {
                    stops += 1
                    Result.success(Unit)
                },
            )

        assertTrue(lifecycle.start().isSuccess)
        assertTrue(lifecycle.stop().isSuccess)
        assertTrue(lifecycle.stop().isSuccess)
        assertEquals(1, stops)
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun failedStartupRollsBackPartialResources() = runBlocking {
        var cleanupCalls = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = { Result.failure(IllegalStateException("TUN setup failed")) },
                stopEngine = {
                    cleanupCalls += 1
                    Result.success(Unit)
                },
            )

        val result = lifecycle.start()

        assertTrue(result.isFailure)
        assertEquals("TUN setup failed", result.exceptionOrNull()?.message)
        assertEquals(1, cleanupCalls)
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun failedRollbackLeavesLifecycleFailedAndBlocksRestart() = runBlocking {
        var starts = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    starts += 1
                    Result.failure(IllegalStateException("start failed"))
                },
                stopEngine = { Result.failure(IllegalStateException("descriptor still open")) },
            )

        assertTrue(lifecycle.start().isFailure)
        val retry = lifecycle.start()

        assertTrue(retry.isFailure)
        assertEquals(1, starts)
        assertEquals(VpnEngineLifecycleState.FAILED, lifecycle.state.value)
    }

    @Test
    fun successfulStopCanRecoverFailedLifecycle() = runBlocking {
        var cleanupSucceeds = false
        var starts = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    starts += 1
                    Result.failure(IllegalStateException("partial start"))
                },
                stopEngine = {
                    if (cleanupSucceeds) Result.success(Unit)
                    else Result.failure(IllegalStateException("cleanup failed"))
                },
            )

        assertTrue(lifecycle.start().isFailure)
        assertTrue(lifecycle.start().isFailure)
        cleanupSucceeds = true
        assertTrue(lifecycle.stop().isSuccess)
        assertTrue(lifecycle.start().isFailure)
        assertEquals(2, starts)
        // The second failed start was rolled back successfully, so the lifecycle is safe to retry.
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun stopFailureNeverReportsStopped() = runBlocking {
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = { Result.success(Unit) },
                stopEngine = { Result.failure(IllegalStateException("service still alive")) },
            )

        assertTrue(lifecycle.start().isSuccess)
        assertTrue(lifecycle.stop().isFailure)
        assertFalse(lifecycle.state.value == VpnEngineLifecycleState.STOPPED)
        assertEquals(VpnEngineLifecycleState.FAILED, lifecycle.state.value)
    }

    @Test
    fun cancelledStopRetriesCleanupBeforeLeavingLifecycle() = runBlocking {
        val firstStopEntered = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        var stopCalls = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = { Result.success(Unit) },
                stopEngine = {
                    stopCalls += 1
                    if (stopCalls == 1) {
                        firstStopEntered.complete(Unit)
                        neverReleased.await()
                    }
                    Result.success(Unit)
                },
            )

        assertTrue(lifecycle.start().isSuccess)
        val stopJob = launch { lifecycle.stop() }
        firstStopEntered.await()
        stopJob.cancelAndJoin()

        assertEquals(2, stopCalls)
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun cancelledStartRunsNonCancellableCleanup() = runBlocking {
        val startEntered = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        var cleanupCalls = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    startEntered.complete(Unit)
                    neverReleased.await()
                    Result.success(Unit)
                },
                stopEngine = {
                    cleanupCalls += 1
                    Result.success(Unit)
                },
            )

        val startJob = launch { lifecycle.start() }
        startEntered.await()
        startJob.cancelAndJoin()

        assertEquals(1, cleanupCalls)
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun concurrentStartAndStopCallbacksNeverOverlap() = runBlocking {
        val startEntered = CompletableDeferred<Unit>()
        val releaseStart = CompletableDeferred<Unit>()
        var activeCallbacks = 0
        var maximumActiveCallbacks = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    activeCallbacks += 1
                    maximumActiveCallbacks = maxOf(maximumActiveCallbacks, activeCallbacks)
                    startEntered.complete(Unit)
                    releaseStart.await()
                    activeCallbacks -= 1
                    Result.success(Unit)
                },
                stopEngine = {
                    activeCallbacks += 1
                    maximumActiveCallbacks = maxOf(maximumActiveCallbacks, activeCallbacks)
                    activeCallbacks -= 1
                    Result.success(Unit)
                },
            )

        val startJob = launch { lifecycle.start() }
        startEntered.await()
        val stopJob = launch { lifecycle.stop() }
        releaseStart.complete(Unit)
        startJob.join()
        stopJob.join()

        assertEquals(1, maximumActiveCallbacks)
        assertEquals(VpnEngineLifecycleState.STOPPED, lifecycle.state.value)
    }

    @Test
    fun cancelledStopWithFailedRecoveryLeavesLifecycleFailedAndBlocksRestart() = runBlocking {
        val firstStopEntered = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        var stopCalls = 0
        var starts = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    starts += 1
                    Result.success(Unit)
                },
                stopEngine = {
                    stopCalls += 1
                    if (stopCalls == 1) {
                        firstStopEntered.complete(Unit)
                        neverReleased.await()
                        Result.success(Unit)
                    } else {
                        Result.failure(IllegalStateException("TUN descriptor remains open"))
                    }
                },
            )

        assertTrue(lifecycle.start().isSuccess)
        val stopJob = launch { lifecycle.stop() }
        firstStopEntered.await()
        stopJob.cancelAndJoin()

        assertEquals(2, stopCalls)
        assertEquals(VpnEngineLifecycleState.FAILED, lifecycle.state.value)
        assertTrue(lifecycle.start().isFailure)
        assertEquals(1, starts)
    }

    @Test
    fun cancelledStartWithFailedRecoveryLeavesLifecycleFailedAndBlocksRestart() = runBlocking {
        val startEntered = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        var cleanupCalls = 0
        var starts = 0
        val lifecycle =
            SerializedVpnEngineLifecycle(
                startEngine = {
                    starts += 1
                    startEntered.complete(Unit)
                    neverReleased.await()
                    Result.success(Unit)
                },
                stopEngine = {
                    cleanupCalls += 1
                    Result.failure(IllegalStateException("service cleanup incomplete"))
                },
            )

        val startJob = launch { lifecycle.start() }
        startEntered.await()
        startJob.cancelAndJoin()

        assertEquals(1, cleanupCalls)
        assertEquals(VpnEngineLifecycleState.FAILED, lifecycle.state.value)
        assertTrue(lifecycle.start().isFailure)
        assertEquals(1, starts)
    }
}
