package com.noop.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHOOP 5.0 ("puffin") HISTORICAL_DATA (type 47) **version 20 / 21** decode (Android twin of the macOS
 * `Whoop5HistoricalV2021Tests`) — the bulk multi-channel sensor stream the strap serves alongside the
 * v18 per-second summary (issue #344). Earlier Android builds fell back to "unmapped layout" and archived
 * these raw; they now decode to their raw channel arrays so they are recognised, not counted as failed.
 *
 * Both versions reuse the v18 header (layout version @9, marker @10, record index u32 @11, unix u32 @15).
 * v21 (1244 B) carries three 100-sample i16 channels at @28/@228/@428; v20 (2140 B) carries five blocks of
 * two 50-sample i32 channels, each gated by a presence byte (0x19 active / 0x00 empty). Frames are
 * assembled with valid header-CRC16 and trailer-CRC32 envelopes so [decodeHistorical]'s integrity gate passes.
 */
class Whoop5HistoricalV2021Test {

    /** Assemble a valid WHOOP 5.0 type-47 frame of the given total length and layout version. */
    private fun makeFrame(total: Int, version: Int, build: (ByteArray) -> Unit): ByteArray {
        val f = ByteArray(total)
        f[0] = 0xAA.toByte(); f[1] = 0x01
        val declared = total - 8
        f[2] = (declared and 0xff).toByte(); f[3] = ((declared shr 8) and 0xff).toByte()
        f[4] = 0x01; f[5] = 0x00
        f[8] = 0x2f          // packet type 47 (HISTORICAL_DATA)
        f[9] = version.toByte()
        build(f)
        val h = Crc.crc16Modbus(f, 0, 6)
        f[6] = (h and 0xff).toByte(); f[7] = ((h shr 8) and 0xff).toByte()
        val payloadEnd = total - 4
        val c = Crc.crc32(f, 8, payloadEnd)
        f[payloadEnd] = (c and 0xFF).toByte(); f[payloadEnd + 1] = ((c shr 8) and 0xFF).toByte()
        f[payloadEnd + 2] = ((c shr 16) and 0xFF).toByte(); f[payloadEnd + 3] = ((c shr 24) and 0xFF).toByte()
        return f
    }

    private fun putU32(f: ByteArray, off: Int, v: Long) {
        f[off] = (v and 0xff).toByte(); f[off + 1] = ((v shr 8) and 0xff).toByte()
        f[off + 2] = ((v shr 16) and 0xff).toByte(); f[off + 3] = ((v shr 24) and 0xff).toByte()
    }

    private fun putI16(f: ByteArray, off: Int, v: Int) {
        f[off] = (v and 0xff).toByte(); f[off + 1] = ((v shr 8) and 0xff).toByte()
    }

    private fun putI32(f: ByteArray, off: Int, v: Int) {
        f[off] = (v and 0xff).toByte(); f[off + 1] = ((v shr 8) and 0xff).toByte()
        f[off + 2] = ((v shr 16) and 0xff).toByte(); f[off + 3] = ((v shr 24) and 0xff).toByte()
    }

    @Test
    fun v21HeaderAndThreeOpticalChannels() {
        val unix = 1781556371L
        val idx = 0x01A8CF25L
        val frame = makeFrame(1244, 21) { f ->
            f[10] = 0x80.toByte()
            putU32(f, 11, idx)
            putU32(f, 15, unix)
            for (i in 0 until 100) putI16(f, 28 + i * 2, 1800 + (i % 7))
            for (i in 0 until 100) putI16(f, 228 + i * 2, 700 + (i % 5))
            for (i in 0 until 100) putI16(f, 428 + i * 2, 3600 + (i % 3))
        }
        val p = decodeHistorical(frame, DeviceFamily.WHOOP5)
        assertNull("v21 record must be recognised, not archived as failed",
            rejectedHistoricalRecords(listOf(frame), DeviceFamily.WHOOP5).firstOrNull())
        p!!
        assertEquals(21, p["hist_version"])
        assertEquals(0x80, p["layout_marker"])
        assertEquals(idx.toInt(), p["record_index"])
        assertEquals(unix.toInt(), p["unix"])
        assertEquals(100, p["sensor_channel_samples"])
        @Suppress("UNCHECKED_CAST")
        val ch0 = p["optical_ch0"] as List<Int>
        assertEquals(100, ch0.size)
        assertEquals(1800, ch0.first())
        assertEquals(1803, ch0[3])
        @Suppress("UNCHECKED_CAST")
        assertEquals(3600, (p["optical_ch2"] as List<Int>).first())
    }

    @Test
    fun v20HeaderActiveAndEmptyBlocks() {
        val unix = 1781556372L
        val idx = 0x01A8CF26L
        val frame = makeFrame(2140, 20) { f ->
            f[10] = 0x81.toByte()
            putU32(f, 11, idx)
            putU32(f, 15, unix)
            // Block 0 active: presence byte + two i32 channels.
            f[0x1a] = 0x19
            for (i in 0 until 50) putI32(f, 0x2f + i * 4, 100000 + i)
            for (i in 0 until 50) putI32(f, 0xf7 + i * 4, 200000 - i)
            // Block 1 empty: presence byte stays 0x00.
            f[0x1c0] = 0x00
            // Block 3 active (gated tail block): presence + two channels.
            f[0x50c] = 0x19
            for (i in 0 until 50) putI32(f, 0x521 + i * 4, 140 + i)
            for (i in 0 until 50) putI32(f, 0x5e9 + i * 4, 130 + i)
        }
        val p = decodeHistorical(frame, DeviceFamily.WHOOP5)!!
        assertEquals(20, p["hist_version"])
        assertEquals(0x81, p["layout_marker"])
        assertEquals(idx.toInt(), p["record_index"])
        assertEquals(unix.toInt(), p["unix"])
        assertEquals(50, p["sensor_channel_samples"])
        // Active blocks 0 and 3 -> 4 channels; empty block 1 contributes none.
        assertEquals(4, p["sensor_channels_present"])
        @Suppress("UNCHECKED_CAST")
        val b00 = p["channel_b0_0"] as List<Int>
        assertEquals(50, b00.size)
        assertEquals(100000, b00.first())
        assertEquals(100049, b00.last())
        @Suppress("UNCHECKED_CAST")
        assertEquals(200000, (p["channel_b0_1"] as List<Int>).first())
        @Suppress("UNCHECKED_CAST")
        assertEquals(140, (p["channel_b3_0"] as List<Int>).first())
        assertNull(p["channel_b1_0"]) // empty block produced no channel
    }

    @Test
    fun v20V21RecordsAreNotArchivedAsFailed() {
        // The #344 parity point: before the port these decoded to null and were archived as unmapped-failed.
        val v21 = makeFrame(1244, 21) { f -> putU32(f, 15, 1781556371L) }
        val v20 = makeFrame(2140, 20) { f -> putU32(f, 15, 1781556372L) }
        assertTrue(rejectedHistoricalRecords(listOf(v21, v20), DeviceFamily.WHOOP5).isEmpty())
        // ...and they still contribute no biometric rows (raw channels only).
        val st = extractHistoricalStreams(listOf(v21, v20), 0, 0, DeviceFamily.WHOOP5)
        assertTrue(st.hr.isEmpty())
    }
}
