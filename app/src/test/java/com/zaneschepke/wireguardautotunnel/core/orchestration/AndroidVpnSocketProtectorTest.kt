package com.zaneschepke.wireguardautotunnel.core.orchestration

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidVpnSocketProtectorTest {
    @Test
    fun forwardsValidDescriptorToPlatformProtector() {
        var receivedDescriptor = -1
        val protector =
            AndroidVpnSocketProtector { descriptor ->
                receivedDescriptor = descriptor
                true
            }

        protector.protect(42)

        assertEquals(42, receivedDescriptor)
    }

    @Test
    fun rejectsNegativeDescriptorWithoutCallingPlatform() {
        var called = false
        val protector =
            AndroidVpnSocketProtector {
                called = true
                true
            }

        assertThrows(IOException::class.java) { protector.protect(-1) }

        assertTrue(!called)
    }

    @Test
    fun failsClosedWhenAndroidReturnsFalse() {
        val protector = AndroidVpnSocketProtector { false }

        val failure = assertThrows(IOException::class.java) { protector.protect(7) }

        assertTrue(failure.message.orEmpty().contains("failed to protect"))
    }

    @Test
    fun wrapsPlatformSecurityException() {
        val cause = SecurityException("permission denied")
        val protector = AndroidVpnSocketProtector { throw cause }

        val failure = assertThrows(IOException::class.java) { protector.protect(9) }

        assertSame(cause, failure.cause)
    }
}
