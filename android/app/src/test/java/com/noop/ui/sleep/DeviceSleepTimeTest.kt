package com.noop.ui.sleep

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceSleepTimeTest {
    @Test
    fun formatsUnixInstantsInDubaiPhoneZoneWithoutChangingThem() {
        val onset = Instant.parse("2026-09-11T00:25:00Z").epochSecond
        val wake = Instant.parse("2026-09-11T06:01:00Z").epochSecond

        val display = deviceSleepTime(onset, wake, ZoneId.of("Asia/Dubai"))

        assertEquals("04:25", display.onsetLabel)
        assertEquals("10:01", display.wakeLabel)
        assertEquals("Asia/Dubai", display.zoneId)
        assertEquals("UTC+04:00", display.onsetOffset)
        assertEquals("UTC+04:00", display.wakeOffset)
        assertEquals(5 * 60 * 60L + 36 * 60L, wake - onset)
    }

    @Test
    fun reportsBothOffsetsWhenNightCrossesDaylightSavingTransition() {
        val onset = Instant.parse("2025-03-30T00:30:00Z").epochSecond
        val wake = Instant.parse("2025-03-30T01:30:00Z").epochSecond

        val display = deviceSleepTime(onset, wake, ZoneId.of("Europe/Paris"))

        assertEquals("01:30", display.onsetLabel)
        assertEquals("03:30", display.wakeLabel)
        assertEquals("UTC+01:00", display.onsetOffset)
        assertEquals("UTC+02:00", display.wakeOffset)
        assertEquals(60 * 60L, wake - onset)
    }

    @Test
    fun dateLabelUsesThePhoneZoneForTheSameInstant() {
        val instant = Instant.parse("2026-09-11T00:25:00Z").epochSecond

        assertEquals("Thu 10 Sep", deviceSleepDateLabel(instant, ZoneId.of("America/Los_Angeles")))
    }
}
