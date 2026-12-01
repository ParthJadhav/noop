package com.noop.ble

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HrMeasurementEventBufferTest {
    @Test
    fun boundedQueueDoesNotBlockAndReportsOverflow() = runBlocking {
        var reportedDrop = 0L
        val buffer = HrMeasurementEventBuffer(capacity = 1, onDrop = { reportedDrop = it })
        val first = HrMeasurementEvent("strap-a", 1_700_000_001_000L, 120)
        val second = HrMeasurementEvent("strap-a", 1_700_000_002_000L, 121)

        assertTrue(buffer.offer(first))
        assertFalse(buffer.offer(second))
        assertEquals(1L, buffer.droppedCount)
        assertEquals(1L, reportedDrop)
        assertEquals(first, buffer.events.first())
    }
}
