package com.zaneschepke.wireguardautotunnel.core.orchestration

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunDescriptorLeaseTest {

    @Test
    fun exposesDescriptorUntilClosed() {
        val lease = TunDescriptorLease(descriptor = 42, closeResource = {})

        assertEquals(42, lease.fileDescriptor())
        lease.close()
        assertThrowsIllegalState { lease.fileDescriptor() }
    }

    @Test
    fun repeatedCloseInvokesResourceCleanupOnlyOnce() {
        val closeCalls = AtomicInteger()
        val lease =
            TunDescriptorLease(
                descriptor = 7,
                closeResource = { closeCalls.incrementAndGet() },
            )

        lease.close()
        lease.close()

        assertEquals(1, closeCalls.get())
        assertThrowsIllegalState { lease.fileDescriptor() }
    }

    @Test
    fun concurrentCloseInvokesResourceCleanupOnlyOnce() = runBlocking {
        val closeCalls = AtomicInteger()
        val lease =
            TunDescriptorLease(
                descriptor = 11,
                closeResource = { closeCalls.incrementAndGet() },
            )

        (1..32)
            .map { async(Dispatchers.Default) { lease.close() } }
            .awaitAll()

        assertEquals(1, closeCalls.get())
        assertThrowsIllegalState { lease.fileDescriptor() }
    }

    @Test
    fun cleanupFailureIsPropagatedAndLeaseRemainsClosed() {
        val lease =
            TunDescriptorLease(
                descriptor = 13,
                closeResource = { throw IllegalStateException("descriptor close failed") },
            )

        val failure =
            try {
                lease.close()
                null
            } catch (error: IllegalStateException) {
                error
            }

        assertTrue(failure is IllegalStateException)
        assertEquals("descriptor close failed", failure?.message)
        assertThrowsIllegalState { lease.fileDescriptor() }

        // A second close does not hide the original failure by attempting a second close.
        lease.close()
    }

    private fun assertThrowsIllegalState(block: () -> Unit) {
        var thrown = false
        try {
            block()
        } catch (_: IllegalStateException) {
            thrown = true
        }
        assertTrue("Expected IllegalStateException", thrown)
    }
}
