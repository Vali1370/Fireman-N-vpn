package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Serializes one VPN engine's start/stop lifecycle.
 *
 * Callbacks represent completed operations, not Android start/stop intents: start succeeds only
 * after core and TUN readiness; stop succeeds only after core, monitors, descriptor, and owning
 * service reach their terminal state.
 *
 * Platform-independent: an Android Service adapter must own the callbacks and scope.
 */
class SerializedVpnEngineLifecycle(
    private val startEngine: suspend () -> Result<Unit>,
    private val stopEngine: suspend () -> Result<Unit>,
) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(VpnEngineLifecycleState.STOPPED)
    val state: StateFlow<VpnEngineLifecycleState> = mutableState.asStateFlow()

    private suspend fun retryCleanupAfterCancellation(): Boolean =
        withContext(NonCancellable) {
            runCatching { stopEngine() }.getOrNull()?.isSuccess == true
        }

    suspend fun start(): Result<Unit> = mutex.withLock {
        when (mutableState.value) {
            VpnEngineLifecycleState.RUNNING -> return@withLock Result.success(Unit)
            VpnEngineLifecycleState.STOPPED -> Unit
            VpnEngineLifecycleState.STARTING,
            VpnEngineLifecycleState.STOPPING,
            VpnEngineLifecycleState.FAILED -> {
                return@withLock Result.failure(
                    IllegalStateException(
                        "VPN engine is ${mutableState.value}; cleanup is required before start",
                    ),
                )
            }
        }

        mutableState.value = VpnEngineLifecycleState.STARTING
        val startResult =
            try {
                startEngine()
            } catch (cancelled: CancellationException) {
                val cleanup = retryCleanupAfterCancellation()
                mutableState.value =
                    if (cleanup) VpnEngineLifecycleState.STOPPED else VpnEngineLifecycleState.FAILED
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }

        val startFailure = startResult.exceptionOrNull()
        if (startFailure == null) {
            mutableState.value = VpnEngineLifecycleState.RUNNING
            return@withLock Result.success(Unit)
        }

        // Startup can fail after partially creating a TUN. Roll back before another engine starts.
        val cleanup =
            try {
                stopEngine()
            } catch (cancelled: CancellationException) {
                val recovered = retryCleanupAfterCancellation()
                mutableState.value =
                    if (recovered) VpnEngineLifecycleState.STOPPED
                    else VpnEngineLifecycleState.FAILED
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }

        if (cleanup.isSuccess) {
            mutableState.value = VpnEngineLifecycleState.STOPPED
        } else {
            cleanup.exceptionOrNull()?.let(startFailure::addSuppressed)
            mutableState.value = VpnEngineLifecycleState.FAILED
        }
        Result.failure(startFailure)
    }

    suspend fun stop(): Result<Unit> = mutex.withLock {
        if (mutableState.value == VpnEngineLifecycleState.STOPPED) {
            return@withLock Result.success(Unit)
        }

        mutableState.value = VpnEngineLifecycleState.STOPPING
        val stopResult =
            try {
                stopEngine()
            } catch (cancelled: CancellationException) {
                val recovered = retryCleanupAfterCancellation()
                mutableState.value =
                    if (recovered) VpnEngineLifecycleState.STOPPED
                    else VpnEngineLifecycleState.FAILED
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }

        mutableState.value =
            if (stopResult.isSuccess) VpnEngineLifecycleState.STOPPED
            else VpnEngineLifecycleState.FAILED
        stopResult
    }
}

enum class VpnEngineLifecycleState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    FAILED,
}
