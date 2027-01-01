package com.zaneschepke.wireguardautotunnel.core.orchestration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidLibboxNetworkInterfaceMapperTest {
    @Test
    fun stringIteratorReportsLengthAndPreservesValues() {
        val iterator =
            AndroidLibboxNetworkInterfaceMapper.stringIterator(
                listOf("10.0.0.1/24", "fd00::1/64"),
            )

        assertEquals(2, iterator.len())
        assertTrue(iterator.hasNext())
        assertEquals("10.0.0.1/24", iterator.next())
        assertTrue(iterator.hasNext())
        assertEquals("fd00::1/64", iterator.next())
        assertFalse(iterator.hasNext())
    }

    @Test
    fun emptyStringIteratorIsEmpty() {
        val iterator = AndroidLibboxNetworkInterfaceMapper.stringIterator(emptyList())

        assertEquals(0, iterator.len())
        assertFalse(iterator.hasNext())
    }
}
