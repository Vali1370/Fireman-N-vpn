package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.StringIterator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TunOptionsSnapshotTest {
    @Test
    fun snapshotsStringIteratorExactlyOnce() {
        val source = FakeStringIterator(listOf("1.1.1.1", "2606:4700:4700::1111"))

        val snapshot = snapshotStringIterator(source)

        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), snapshot)
        assertFalse(source.hasNext())
        assertEquals(listOf("1.1.1.1", "2606:4700:4700::1111"), snapshot)
    }

    @Test
    fun snapshotsEmptyStringIteratorAsEmptyList() {
        val source = FakeStringIterator(emptyList())

        assertEquals(emptyList<String>(), snapshotStringIterator(source))
        assertFalse(source.hasNext())
    }

    private class FakeStringIterator(
        private val values: List<String>,
    ) : StringIterator {
        private var index = 0

        override fun hasNext(): Boolean = index < values.size

        override fun len(): Int = values.size

        override fun next(): String = values[index++]
    }
}
