package com.noop.data

import androidx.room.withTransaction

/**
 * Device-registry façade over [WhoopDao] + [WhoopDatabase] — the Android port of the Swift
 * `DeviceRegistryStore` (Packages/WhoopStore). Owns the device list, the single-active invariant, and
 * the day-ownership override table.
 *
 * Invariant I1 (at most one `active` device) is enforced in [setActive]: the demote+promote pair runs
 * inside one transaction, so a crash mid-swap can never leave two active rows (or none).
 *
 * The transaction boundary is injected as [transactor] (defaulting to Room's `db.withTransaction`) so
 * the registry's logic is exercisable on the plain JVM without a real Room database — mirroring how the
 * rest of the test suite stays Robolectric-free (see DeviceRegistryTest / MoodStoreTest).
 */
class DeviceRegistry(
    private val dao: DeviceRegistryDao,
    private val transactor: Transactor,
) {
    /** A single-transaction boundary. Production wraps Room's `withTransaction`; tests pass through.
     *  Not a `fun interface` — a SAM method may not be generic — so implementors use the object form. */
    interface Transactor {
        suspend fun <R> run(block: suspend () -> R): R
    }

    /** Production constructor: wraps the DAO + Room transaction over [db]. */
    constructor(db: WhoopDatabase) : this(
        dao = db.whoopDao(),
        transactor = object : Transactor {
            override suspend fun <R> run(block: suspend () -> R): R = db.withTransaction { block() }
        },
    )

    /** All paired devices, oldest first. */
    suspend fun all(): List<PairedDeviceRow> = dao.pairedDevices()

    /** The single active device id, or null if none. */
    suspend fun activeDeviceId(): String? = dao.activeDeviceId()

    /** Add (or update) a device. */
    suspend fun add(row: PairedDeviceRow) = dao.upsertPairedDevice(row)

    /**
     * Make [id] the single active device. The demote-old + promote-new pair is ONE transaction so the
     * "exactly one active" invariant (I1) holds even across a crash mid-swap — mirrors the Swift
     * store's single write transaction.
     */
    suspend fun setActive(id: String, now: Long = System.currentTimeMillis() / 1000) {
        transactor.run {
            dao.demoteActive()
            dao.promote(id, now)
        }
    }

    /** Archive a device — keeps its row and samples (invariant I4). */
    suspend fun archive(id: String) = dao.archiveDevice(id)

    /** Persist (or clear) a device's stable BLE peripheral identifier (the MAC address on Android). Lets
     *  the seeded "my-whoop" adopt its strap's address on first connect and a specific WHOOP confirm its
     *  identity. Façade over [DeviceRegistryDao.setPeripheralId]; mirrors the Swift store. */
    suspend fun setPeripheralId(id: String, peripheralId: String?) = dao.setPeripheralId(id, peripheralId)

    /** The paired device whose `peripheralId` matches [peripheralId], or null if none — resolves a strap
     *  discovered by its MAC address back to its registry row. Mirrors the Swift store. */
    suspend fun deviceForPeripheralId(peripheralId: String): PairedDeviceRow? =
        dao.deviceForPeripheralId(peripheralId)

    /** Rename a device. A blank [nickname] clears it so the UI falls back to brand+model. Trims
     *  whitespace, mirroring the Swift `DeviceRegistry.rename`. */
    suspend fun rename(id: String, nickname: String?) {
        val trimmed = nickname?.trim()
        dao.renameDevice(id, if (!trimmed.isNullOrEmpty()) trimmed else null)
    }

    /**
     * Permanently delete every recorded sample/derived row for [id] across all deviceId-keyed tables, in
     * ONE transaction (all-or-nothing) — the Android twin of the Swift
     * `DeviceRegistryStore.deleteAllData(deviceId:)`. The `pairedDevice` registry row is left intact: a
     * delete-data op empties recordings; archiving/removing the registry entry is a separate op (I4).
     *
     * The table set is every Room entity keyed by `deviceId`: hrSample, rrInterval, spo2Sample,
     * skinTempSample, respSample, gravitySample, stepSample, sleepStateSample, ppgHrSample, event,
     * battery, dailyMetric, sleepSession, journal, workout, appleDaily, metricSeries, labMarker,
     * dismissedWorkout, dismissedSleep, liveSession, and dayOwnership. The `pairedDevice` registry row
     * remains intact.
     */
    suspend fun deleteDeviceData(id: String) {
        transactor.run {
            deleteRowsFor(id)
            // IntelligenceEngine persists computed rows under "<source id>-noop". They belong to
            // this source even though their deviceId differs. Do not infer ownership if that key is
            // also an actual registered device id: in that case deleting it could erase that strap's
            // raw history, so fail closed and leave the ambiguous rows intact.
            val computedId = "$id-noop"
            if (dao.pairedDevices().none { it.id == computedId }) deleteRowsFor(computedId)
        }
    }

    /** Delete every deviceId-keyed table for one exact owner. Caller holds the transaction. */
    private suspend fun deleteRowsFor(deviceId: String) {
        dao.deleteHrFor(deviceId)
        dao.deleteRrFor(deviceId)
        dao.deleteSpo2For(deviceId)
        dao.deleteSkinTempFor(deviceId)
        dao.deleteRespFor(deviceId)
        dao.deleteGravityFor(deviceId)
        dao.deleteStepsFor(deviceId)
        dao.deleteSleepStateSamplesFor(deviceId)
        dao.deletePpgHrFor(deviceId)
        dao.deleteEventsFor(deviceId)
        dao.deleteBatteryFor(deviceId)
        dao.deleteDailyMetricsFor(deviceId)
        dao.deleteSleepSessionsFor(deviceId)
        dao.deleteJournalFor(deviceId)
        dao.deleteWorkoutsFor(deviceId)
        dao.deleteAppleDailyFor(deviceId)
        dao.deleteMetricSeriesFor(deviceId)
        dao.deleteLabMarkersFor(deviceId)
        dao.deleteDismissedWorkoutsFor(deviceId)
        dao.deleteDismissedSleepFor(deviceId)
        dao.deleteLiveSessionsFor(deviceId)
        dao.deleteDayOwnershipFor(deviceId)
    }

    /** Set the owner override for a day (insert-or-replace). */
    suspend fun setDayOwner(day: String, deviceId: String, locked: Boolean) =
        dao.setDayOwner(DayOwnershipRow(day = day, deviceId = deviceId, locked = locked))

    /** The owner override for a day, or null if none. */
    suspend fun dayOwner(day: String): DayOwnershipRow? = dao.dayOwner(day)
}
