package com.noop.ble

import com.noop.data.HrRow
import com.noop.data.RrRow
import com.noop.data.StreamBatch

/** A decoded value paired with the device identity captured when it entered a buffer. */
data class OwnedRow<T>(val deviceId: String, val value: T)

data class OwnedStreamBatch(val deviceId: String, val batch: StreamBatch)

/** Gate queued history frames against the physical connection and the pinned offload session. */
object BackfillAcquisitionGuard {
    fun <F> accepts(
        callbackGattIsCurrent: Boolean,
        callbackOwnerId: String,
        callbackFamily: F,
        callbackGattToken: Any,
        sessionOwnerId: String,
        sessionFamily: F,
        sessionGattToken: Any,
    ): Boolean = callbackGattIsCurrent && callbackOwnerId.isNotBlank() &&
        callbackOwnerId == sessionOwnerId && callbackFamily == sessionFamily &&
        callbackGattToken === sessionGattToken
}

/** Pure owner-preserving grouping for asynchronous custom and standard BLE flushes. */
object OwnedStreamBatching {
    /** Keep decoded timestamps and their acquisition owner unchanged across an insert retry. */
    fun retryBatch(deviceId: String, batch: StreamBatch): OwnedRow<StreamBatch>? =
        deviceId.takeIf { it.isNotBlank() }?.let { OwnedRow(it, batch) }

    fun <T> groupRows(rows: List<OwnedRow<T>>): Map<String, List<T>> {
        val grouped = LinkedHashMap<String, MutableList<T>>()
        for (row in rows) {
            if (row.deviceId.isBlank()) continue
            grouped.getOrPut(row.deviceId) { ArrayList() }.add(row.value)
        }
        return grouped
    }

    fun groupStandardRows(
        hr: List<OwnedRow<HrRow>>,
        rr: List<OwnedRow<RrRow>>,
    ): List<OwnedStreamBatch> {
        val hrByOwner = groupRows(hr)
        val rrByOwner = groupRows(rr)
        val owners = LinkedHashSet<String>().apply {
            addAll(hrByOwner.keys)
            addAll(rrByOwner.keys)
        }
        return owners.map { owner ->
            OwnedStreamBatch(
                owner,
                StreamBatch(hr = hrByOwner[owner].orEmpty(), rr = rrByOwner[owner].orEmpty()),
            )
        }
    }
}
