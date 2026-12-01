package com.noop.ble

import com.noop.protocol.DeviceFamily
import com.noop.data.DataOrigin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Read-back parsing for the reject-archive retro-decode (#151, Android parity with the macOS
 * RawHistoryArchiveReplayTests). Verifies one archived JSONL line round-trips to the exact frame bytes
 * + family, and that malformed lines are skipped rather than crashing the replay.
 */
class RawHistoryArchiveTest {

    private fun bytes(s: String): ByteArray =
        ByteArray(s.length / 2) { ((s[it * 2].digitToInt(16) shl 4) or s[it * 2 + 1].digitToInt(16)).toByte() }

    @Test fun parsesWhoop4V25Line() {
        // A real archived v25 record line, in the exact shape encodeLine() writes.
        val hex = "aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06" +
            "c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44"
        val line = """{"capturedAtMs":1781200000000,"trim":70476,"family":"whoop4","frameHex":"$hex"}"""
        val parsed = RawHistoryArchive.parseArchiveLine(line)!!
        assertEquals(DeviceFamily.WHOOP4, parsed.family)
        assertNull(parsed.deviceId) // legacy line remains readable but cannot be routed safely
        assertArrayEquals(bytes(hex), parsed.frame)
    }

    @Test fun parsesWhoop5Family() {
        val line = """{"capturedAtMs":1,"trim":2,"family":"whoop5","frameHex":"aabb"}"""
        assertEquals(DeviceFamily.WHOOP5, RawHistoryArchive.parseArchiveLine(line)!!.family)
    }

    @Test fun archiveProvenanceRoutesOnlyToItsRecordedDevice() {
        fun line(id: String?) = """{"family":"whoop4","deviceId":${id?.let { "\"$it\"" } ?: "null"},"frameHex":"aabb"}"""
        val parsed = listOf("device-a", "device-b", null).map { RawHistoryArchive.parseArchiveLine(line(it))!! }
        val batches = RawHistoryArchive.replayBatches(parsed)
        assertEquals(listOf("device-a", "device-b"), batches.map { it.deviceId })
        assertEquals(1, batches[0].frames.size)
        assertEquals(1, batches[1].frames.size)
    }

    @Test fun replayPreservesCaptureImportAndBleAcquisitionOrigins() {
        fun line(origin: String?) = """{"family":"whoop4","deviceId":"strap","origin":${origin?.let { "\"$it\"" } ?: "null"},"frameHex":"aabb"}"""
        val batches = RawHistoryArchive.replayBatches(
            listOf(DataOrigin.IMPORTED, DataOrigin.LOCAL_SENSOR, null).map {
                RawHistoryArchive.parseArchiveLine(line(it))!!
            },
        )
        assertEquals(listOf(DataOrigin.IMPORTED, DataOrigin.LOCAL_SENSOR, null), batches.map { it.origin })
        assertEquals(DataOrigin.IMPORTED, batches[0].origin)
        assertEquals(DataOrigin.LOCAL_SENSOR, batches[1].origin)
        assertNull(batches[2].origin) // legacy archive entries remain unknown
    }

    @Test fun removingDeviceKeepsOtherAndLegacyLines() {
        fun line(id: String?) = """{"family":"whoop4","deviceId":${id?.let { "\"$it\"" } ?: "null"},"frameHex":"aabb"}"""
        val removed = line("device-a")
        val other = line("device-b")
        val legacy = """{"family":"whoop4","frameHex":"ccdd"}"""
        val malformed = "not json"
        assertEquals(
            listOf(other, legacy, malformed),
            RawHistoryArchive.linesAfterRemoval(listOf(removed, other, legacy, malformed), "device-a"),
        )
    }

    @Test fun staleOrRemovedDeviceCannotAppendAfterPurge() {
        val tombstones = mutableSetOf<String>()
        RawHistoryArchive.tombstoneDevice("device-a", tombstones)
        assertFalse(RawHistoryArchive.canAppendForDevice("device-a", "device-a", tombstones))
        RawHistoryArchive.clearDeviceTombstone("device-a", tombstones)
        assertTrue(RawHistoryArchive.canAppendForDevice("device-a", "device-a", tombstones))
        assertFalse(RawHistoryArchive.canAppendForDevice("device-a", "device-b", tombstones))
    }

    @Test fun malformedLinesAreSkipped() {
        assertNull(RawHistoryArchive.parseArchiveLine("""{"family":"whoop4"}""")) // no frameHex
        assertNull(RawHistoryArchive.parseArchiveLine("""{"frameHex":"aabb"}"""))  // no family
        assertNull(RawHistoryArchive.parseArchiveLine("""{"family":"whoop4","frameHex":"abc"}""")) // odd hex
        assertNull(RawHistoryArchive.parseArchiveLine("not json at all"))
    }
}
