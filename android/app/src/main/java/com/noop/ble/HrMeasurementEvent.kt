package com.noop.ble

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.concurrent.atomic.AtomicLong

/** One accepted live HR measurement, stamped at acquisition with the owning registry device id. */
data class HrMeasurementEvent(
    val deviceId: String,
    val timestampMillis: Long,
    val bpm: Int,
    /** Intervals from this same acquisition packet when the source supplies them. */
    val rr: List<Int> = emptyList(),
)

/** Non-blocking bounded handoff from BLE callbacks to the single app collector. */
class HrMeasurementEventBuffer(
    capacity: Int = 1024,
    private val onDrop: (Long) -> Unit = {},
) {
    private val channel = Channel<HrMeasurementEvent>(capacity)
    private val dropped = AtomicLong(0L)
    val events: Flow<HrMeasurementEvent> = channel.receiveAsFlow()
    val droppedCount: Long get() = dropped.get()

    fun offer(event: HrMeasurementEvent): Boolean {
        if (channel.trySend(event).isSuccess) return true
        onDrop(dropped.incrementAndGet())
        return false
    }
}
