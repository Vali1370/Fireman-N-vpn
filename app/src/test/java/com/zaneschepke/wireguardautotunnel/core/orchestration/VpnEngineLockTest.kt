package com.zaneschepke.wireguardautotunnel.core.orchestration

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class VpnEngineLockTest {

    @Test
    fun serializesConcurrentEngineOperations() = runBlocking {
        val lock = VpnEngineLock()
        var activeOperations = 0
        var maxConcurrentOperations = 0

        (1..24)
            .map {
                async(Dispatchers.Default) {
                    lock.withLock {
                        activeOperations += 1
                        maxConcurrentOperations = maxOf(maxConcurrentOperations, activeOperations)
                        delay(2)
                        activeOperations -= 1
                    }
                }
            }
            .awaitAll()

        assertEquals(0, activeOperations)
        assertEquals(1, maxConcurrentOperations)
    }

    @Test
    fun releasesLockWhenOperationFails() = runBlocking {
        val lock = VpnEngineLock()

        runCatching {
            lock.withLock { error("simulated engine failure") }
        }

        val result = lock.withLock { "lock-reacquired" }
        assertEquals("lock-reacquired", result)
    }
}
