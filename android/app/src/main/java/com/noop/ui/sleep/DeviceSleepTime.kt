package com.noop.ui.sleep

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Display-only conversion of persisted Unix instants into the phone's current time zone. */
internal data class DeviceSleepTime(
    val onsetLabel: String,
    val wakeLabel: String,
    val zoneId: String,
    val onsetOffset: String,
    val wakeOffset: String,
)

private val sleepClockFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val sleepDateFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

internal fun deviceSleepTime(
    onsetEpochSec: Long,
    wakeEpochSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): DeviceSleepTime {
    val onset = Instant.ofEpochSecond(onsetEpochSec)
    val wake = Instant.ofEpochSecond(wakeEpochSec)
    return DeviceSleepTime(
        onsetLabel = sleepClockFormatter.withZone(zone).format(onset),
        wakeLabel = sleepClockFormatter.withZone(zone).format(wake),
        zoneId = zone.id,
        onsetOffset = utcOffsetLabel(zone.rules.getOffset(onset).id),
        wakeOffset = utcOffsetLabel(zone.rules.getOffset(wake).id),
    )
}

internal fun deviceSleepDateLabel(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    sleepDateFormatter.withZone(zone).format(Instant.ofEpochSecond(epochSec))

private fun utcOffsetLabel(offsetId: String): String =
    if (offsetId == "Z") "UTC" else "UTC$offsetId"
