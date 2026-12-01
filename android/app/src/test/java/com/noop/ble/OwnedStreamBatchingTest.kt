package com.noop.ble

import com.noop.data.HrRow
import com.noop.data.RrRow
import com.noop.data.StreamBatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnedStreamBatchingTest {
    @Test
    fun backfillFramesRequireCurrentGattAndPinnedSessionOwnerAndFamily() {
        val gattA = Any()
        val gattB = Any()
        assertTrue(BackfillAcquisitionGuard.accepts(true, "strap-a", "WHOOP4", gattA, "strap-a", "WHOOP4", gattA))
        assertTrue(!BackfillAcquisitionGuard.accepts(false, "strap-a", "WHOOP4", gattA, "strap-a", "WHOOP4", gattA))
        assertTrue(!BackfillAcquisitionGuard.accepts(true, "strap-a", "WHOOP4", gattA, "strap-b", "WHOOP4", gattB))
        assertTrue(!BackfillAcquisitionGuard.accepts(true, "strap-a", "WHOOP4", gattA, "strap-a", "WHOOP5", gattB))
        assertTrue(!BackfillAcquisitionGuard.accepts(true, "strap-a", "WHOOP4", gattA, "strap-a", "WHOOP4", gattB))
        assertTrue(!BackfillAcquisitionGuard.accepts(true, "", "WHOOP4", gattA, "strap-a", "WHOOP4", gattA))
    }

    @Test
    fun emptyFlushHasNoBatches() {
        assertTrue(OwnedStreamBatching.groupStandardRows(emptyList(), emptyList()).isEmpty())
        assertTrue(OwnedStreamBatching.groupRows(emptyList<OwnedRow<ByteArray>>()).isEmpty())
    }

    @Test
    fun mixedOwnersNeverShareAStandardBatchAndBlankOwnersFailClosed() {
        val batches = OwnedStreamBatching.groupStandardRows(
            hr = listOf(
                OwnedRow("strap-a", HrRow(10, 90)),
                OwnedRow("strap-b", HrRow(11, 100)),
                OwnedRow("", HrRow(12, 110)),
            ),
            rr = listOf(
                OwnedRow("strap-b", RrRow(11, 800)),
                OwnedRow("strap-a", RrRow(10, 900)),
            ),
        ).associateBy { it.deviceId }

        assertEquals(setOf("strap-a", "strap-b"), batches.keys)
        assertEquals(listOf(HrRow(10, 90)), batches.getValue("strap-a").batch.hr)
        assertEquals(listOf(RrRow(10, 900)), batches.getValue("strap-a").batch.rr)
        assertEquals(listOf(HrRow(11, 100)), batches.getValue("strap-b").batch.hr)
        assertEquals(listOf(RrRow(11, 800)), batches.getValue("strap-b").batch.rr)
    }

    @Test
    fun retryRowsRetainTheOriginalOwnerAcrossActiveDeviceSwitch() {
        val retryOwner = "my-whoop" // captured from the legacy WHOOP GATT before teardown
        val snapshot = listOf(OwnedRow(retryOwner, HrRow(42, 123)))
        val activeDeviceAfterSwitch = "whoop-b"
        val groupedRetry = OwnedStreamBatching.groupRows(snapshot)

        assertEquals("whoop-b", activeDeviceAfterSwitch)
        assertEquals(listOf(HrRow(42, 123)), groupedRetry.getValue(retryOwner))
        assertTrue(!groupedRetry.containsKey(activeDeviceAfterSwitch))
    }

    @Test
    fun decodedRetryRetainsOwnerAndExactBatchTimestamps() {
        val decoded = StreamBatch(
            hr = listOf(HrRow(1_800_000_001, 123)),
            rr = listOf(RrRow(1_800_000_001, 900)),
        )
        val retry = OwnedStreamBatching.retryBatch("strap-a", decoded)!!

        assertEquals("strap-a", retry.deviceId)
        assertTrue(retry.value === decoded)
        assertEquals(1_800_000_001, retry.value.hr.single().ts)
        assertEquals(1_800_000_001, retry.value.rr.single().ts)
        assertTrue(OwnedStreamBatching.retryBatch("", decoded) == null)
    }
}
