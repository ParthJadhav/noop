package com.noop.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [DeviceRegistry] contract tests — mirror the Swift DeviceRegistryStoreTests in
 * Packages/WhoopStore. The project ships NO Robolectric (junit + kotlinx-coroutines-test only — see
 * app/build.gradle.kts and MoodStoreTest), so rather than build a real Room DB these run the REAL
 * [DeviceRegistry] over an in-memory [FakeRegistryDao] that reproduces the DAO's SQL semantics exactly:
 *   - pairedDevices()  ORDER BY addedAt ASC
 *   - activeDeviceId() the single row WHERE status='active', LIMIT 1
 *   - upsertPairedDevice() / setDayOwner()  INSERT OR REPLACE by PK
 *   - demoteActive() + promote()  the single-active swap (run together via the pass-through transactor)
 * The fake is seeded with `my-whoop` active, exactly as MIGRATION_7_8 seeds the real DB.
 */
class DeviceRegistryTest {

    /** In-memory stand-in for [DeviceRegistryDao]. The (deviceId, status) bookkeeping reproduces the
     *  pairedDevice table; [day] map reproduces dayOwnership. No transaction isolation is modelled —
     *  the registry's [DeviceRegistry.setActive] is what couples demote+promote, and the test's
     *  transactor runs the block straight through, exactly as Room's withTransaction would commit it. */
    private class FakeRegistryDao : DeviceRegistryDao {
        val devices = LinkedHashMap<String, PairedDeviceRow>() // insertion order ≈ addedAt order
        val owners = LinkedHashMap<String, DayOwnershipRow>()
        var transactionActive = false

        override suspend fun pairedDevices(): List<PairedDeviceRow> =
            devices.values.sortedBy { it.addedAt }

        override suspend fun activeDeviceId(): String? =
            devices.values.firstOrNull { it.status == DeviceStatus.active.name }?.id

        override suspend fun upsertPairedDevice(row: PairedDeviceRow) {
            devices[row.id] = row // INSERT OR REPLACE by id PK
        }

        override suspend fun demoteActive() {
            for ((id, row) in devices) {
                if (row.status == DeviceStatus.active.name) {
                    devices[id] = row.copy(status = DeviceStatus.paired.name)
                }
            }
        }

        override suspend fun promote(id: String, now: Long) {
            devices[id]?.let { devices[id] = it.copy(status = DeviceStatus.active.name, lastSeenAt = now) }
        }

        override suspend fun archiveDevice(id: String) {
            devices[id]?.let { devices[id] = it.copy(status = DeviceStatus.archived.name) }
        }

        override suspend fun renameDevice(id: String, nickname: String?) {
            devices[id]?.let { devices[id] = it.copy(nickname = nickname) }
        }

        override suspend fun setPeripheralId(id: String, peripheralId: String?) {
            devices[id]?.let { devices[id] = it.copy(peripheralId = peripheralId) }
        }

        override suspend fun deviceForPeripheralId(peripheralId: String): PairedDeviceRow? =
            devices.values.firstOrNull { it.peripheralId == peripheralId }

        override suspend fun setDayOwner(row: DayOwnershipRow) {
            owners[row.day] = row // INSERT OR REPLACE by day PK
        }

        override suspend fun dayOwner(day: String): DayOwnershipRow? = owners[day]

        // deleteAllData: this fake models the registry tables only (pairedDevice/dayOwnership). The
        // each delete records the table name + deviceId it was asked to clear (into [deletedTables]) so
        // tests can assert the fan-out reaches every device-scoped table for the right deviceId. The
        // fake transactor also verifies every delete stays inside the transaction; dayOwnership mutates
        // the state the fake holds.
        val deletedTables = mutableListOf<Pair<String, String>>() // (table, deviceId), in call order
        private fun recordDelete(table: String, deviceId: String) {
            check(transactionActive) { "$table delete escaped the DeviceRegistry transaction" }
            deletedTables += table to deviceId
        }

        override suspend fun deleteHrFor(deviceId: String) = recordDelete("hrSample", deviceId)
        override suspend fun deleteRrFor(deviceId: String) = recordDelete("rrInterval", deviceId)
        override suspend fun deleteSpo2For(deviceId: String) = recordDelete("spo2Sample", deviceId)
        override suspend fun deleteSkinTempFor(deviceId: String) = recordDelete("skinTempSample", deviceId)
        override suspend fun deleteRespFor(deviceId: String) = recordDelete("respSample", deviceId)
        override suspend fun deleteGravityFor(deviceId: String) = recordDelete("gravitySample", deviceId)
        override suspend fun deleteStepsFor(deviceId: String) = recordDelete("stepSample", deviceId)
        override suspend fun deleteSleepStateSamplesFor(deviceId: String) = recordDelete("sleepStateSample", deviceId)
        override suspend fun deletePpgHrFor(deviceId: String) = recordDelete("ppgHrSample", deviceId)
        override suspend fun deleteEventsFor(deviceId: String) = recordDelete("event", deviceId)
        override suspend fun deleteBatteryFor(deviceId: String) = recordDelete("battery", deviceId)
        override suspend fun deleteDailyMetricsFor(deviceId: String) = recordDelete("dailyMetric", deviceId)
        override suspend fun deleteSleepSessionsFor(deviceId: String) = recordDelete("sleepSession", deviceId)
        override suspend fun deleteJournalFor(deviceId: String) = recordDelete("journal", deviceId)
        override suspend fun deleteWorkoutsFor(deviceId: String) = recordDelete("workout", deviceId)
        override suspend fun deleteAppleDailyFor(deviceId: String) = recordDelete("appleDaily", deviceId)
        override suspend fun deleteMetricSeriesFor(deviceId: String) = recordDelete("metricSeries", deviceId)
        override suspend fun deleteLabMarkersFor(deviceId: String) = recordDelete("labMarker", deviceId)
        override suspend fun deleteDismissedWorkoutsFor(deviceId: String) = recordDelete("dismissedWorkout", deviceId)
        override suspend fun deleteDismissedSleepFor(deviceId: String) = recordDelete("dismissedSleep", deviceId)
        override suspend fun deleteLiveSessionsFor(deviceId: String) = recordDelete("liveSession", deviceId)
        override suspend fun deleteDayOwnershipFor(deviceId: String) {
            recordDelete("dayOwnership", deviceId)
            owners.entries.removeIf { it.value.deviceId == deviceId }
        }
    }

    /** Registry over the fake DAO with a pass-through transactor (Room's withTransaction stand-in). */
    private fun registryWith(dao: FakeRegistryDao) =
        DeviceRegistry(
            dao,
            object : DeviceRegistry.Transactor {
                override suspend fun <R> run(block: suspend () -> R): R {
                    dao.transactionActive = true
                    return try {
                        block()
                    } finally {
                        dao.transactionActive = false
                    }
                }
            },
        )

    /** Seed the fake exactly as MIGRATION_7_8 does: `my-whoop`, brand/model WHOOP, liveBLE, active. */
    private fun seededDao(): FakeRegistryDao = FakeRegistryDao().apply {
        devices["my-whoop"] = PairedDeviceRow(
            id = "my-whoop", brand = "WHOOP", model = "WHOOP", nickname = null,
            sourceKind = SourceKind.liveBLE.name,
            capabilities = "hr,hrv,spo2,skinTemp,sleep,strainLoad",
            status = DeviceStatus.active.name, addedAt = 100, lastSeenAt = 100,
        )
    }

    @Test
    fun seededWhoopIsActive() = runBlocking {
        val reg = registryWith(seededDao())
        val all = reg.all()
        assertEquals(1, all.size)
        assertEquals("my-whoop", all.first().id)
        assertEquals("my-whoop", reg.activeDeviceId())
    }

    @Test
    fun setActiveDemotesPreviousAndKeepsExactlyOneActive() = runBlocking {
        val dao = seededDao()
        val reg = registryWith(dao)
        reg.add(
            PairedDeviceRow(
                id = "polar-1", brand = "Polar", model = "H10", nickname = null,
                sourceKind = SourceKind.liveBLE.name, capabilities = "hr,hrv",
                status = DeviceStatus.paired.name, addedAt = 200, lastSeenAt = 200,
            ),
        )

        reg.setActive("polar-1", now = 999)

        assertEquals("polar-1", reg.activeDeviceId())
        val byId = reg.all().associate { it.id to it.status }
        assertEquals(DeviceStatus.active.name, byId["polar-1"])
        assertEquals(DeviceStatus.paired.name, byId["my-whoop"]) // the previously-active device demoted
        // Invariant I1: exactly one active row.
        assertEquals(1, reg.all().count { it.status == DeviceStatus.active.name })
        assertEquals(999L, reg.all().first { it.id == "polar-1" }.lastSeenAt) // promote stamped lastSeenAt
    }

    @Test
    fun archiveKeepsRowAndClearsActive() = runBlocking {
        val reg = registryWith(seededDao())
        reg.archive("my-whoop")
        // I4: the row is kept (not deleted), just archived.
        assertEquals(1, reg.all().size)
        assertEquals(DeviceStatus.archived.name, reg.all().first().status)
        assertNull(reg.activeDeviceId())
    }

    @Test
    fun renameSetsAndClearsNickname() = runBlocking {
        val reg = registryWith(seededDao())
        reg.rename("my-whoop", "  Left wrist  ")
        assertEquals("Left wrist", reg.all().first().nickname) // trimmed
        reg.rename("my-whoop", "   ")
        assertNull(reg.all().first().nickname) // blank clears it
    }

    @Test
    fun deleteDeviceDataKeepsRegistryRowAndClearsOwnership() = runBlocking {
        val reg = registryWith(seededDao())
        reg.setDayOwner("2026-06-15", "my-whoop", locked = true)
        assertNotNull(reg.dayOwner("2026-06-15"))

        reg.deleteDeviceData("my-whoop")

        // I4: the pairedDevice registry row is NOT removed by a delete-data op.
        assertEquals(1, reg.all().size)
        assertEquals("my-whoop", reg.all().first().id)
        // dayOwnership rows for the device are cleared from the fake's in-memory state.
        assertNull(reg.dayOwner("2026-06-15"))
    }

    @Test
    fun deleteDeviceDataForAppleHealthFansOutToEveryDeviceScopedTableAndKeepsRegistry() = runBlocking {
        // ah-delete (#616): "Remove Apple Health imported data" calls deleteDeviceData("apple-health").
        // It must clear every deviceId-keyed table for THAT source (not my-whoop) and never touch the
        // pairedDevice registry row. This mirrors the Swift store's deviceScopedTables fan-out.
        val dao = seededDao()
        val reg = registryWith(dao)

        reg.deleteDeviceData("apple-health")

        // Delete both imported rows and any IntelligenceEngine-derived rows for this source.
        val expectedTables = setOf(
            "hrSample", "rrInterval", "spo2Sample", "skinTempSample", "respSample", "gravitySample",
            "stepSample", "sleepStateSample", "ppgHrSample", "event", "battery", "dailyMetric", "sleepSession",
            "journal", "workout", "appleDaily", "metricSeries", "labMarker", "dismissedWorkout",
            "dismissedSleep", "liveSession", "dayOwnership",
        )
        assertEquals(expectedTables, dao.deletedTables.map { it.first }.toSet())
        assertEquals(expectedTables.size * 2, dao.deletedTables.size)
        assertFalse(dao.transactionActive)
        // Deletes target the source and its computed sibling, never the seeded my-whoop.
        assertEquals(setOf("apple-health", "apple-health-noop"), dao.deletedTables.map { it.second }.toSet())
        // I4: the pairedDevice registry row is left intact (apple-health is a source, not a device row).
        assertEquals(1, reg.all().size)
        assertEquals("my-whoop", reg.all().first().id)
        assertEquals("my-whoop", reg.activeDeviceId())
    }

    @Test
    fun deleteDeviceDataAlsoPurgesItsComputedSiblingButPreservesOtherStrap() = runBlocking {
        val dao = seededDao().apply {
            devices["whoop-a"] = PairedDeviceRow(
                id = "whoop-a", brand = "WHOOP", model = "WHOOP 4.0", nickname = null,
                sourceKind = SourceKind.liveBLE.name, capabilities = "hr,hrv",
                status = DeviceStatus.archived.name, addedAt = 200, lastSeenAt = 200,
            )
            devices["whoop-b"] = PairedDeviceRow(
                id = "whoop-b", brand = "WHOOP", model = "WHOOP 5.0", nickname = null,
                sourceKind = SourceKind.liveBLE.name, capabilities = "hr,hrv",
                status = DeviceStatus.active.name, addedAt = 300, lastSeenAt = 300,
            )
        }
        val reg = registryWith(dao)

        reg.deleteDeviceData("whoop-a")

        assertEquals(setOf("whoop-a", "whoop-a-noop"), dao.deletedTables.map { it.second }.toSet())
        assertEquals(44, dao.deletedTables.size) // 22 device-scoped tables for each owner key
        assertFalse(dao.deletedTables.any { it.second == "whoop-b" || it.second == "whoop-b-noop" })
        assertEquals(setOf("my-whoop", "whoop-a", "whoop-b"), reg.all().map { it.id }.toSet())
    }

    @Test
    fun deleteDeviceDataDoesNotTreatRegisteredSiblingIdAsComputedOwnership() = runBlocking {
        val dao = seededDao().apply {
            devices["whoop-a"] = PairedDeviceRow(
                id = "whoop-a", brand = "WHOOP", model = "WHOOP 4.0", nickname = null,
                sourceKind = SourceKind.liveBLE.name, capabilities = "hr,hrv",
                status = DeviceStatus.archived.name, addedAt = 200, lastSeenAt = 200,
            )
            devices["whoop-a-noop"] = PairedDeviceRow(
                id = "whoop-a-noop", brand = "WHOOP", model = "WHOOP 5.0", nickname = null,
                sourceKind = SourceKind.liveBLE.name, capabilities = "hr,hrv",
                status = DeviceStatus.paired.name, addedAt = 300, lastSeenAt = 300,
            )
        }

        registryWith(dao).deleteDeviceData("whoop-a")

        assertEquals(setOf("whoop-a"), dao.deletedTables.map { it.second }.toSet())
        assertEquals(22, dao.deletedTables.size)
    }

    @Test
    fun seededWhoopHasNoPeripheralIdUntilSet() = runBlocking {
        // The v8→v9 migration adds peripheralId as a nullable column; the seeded "my-whoop" row keeps it
        // NULL until the strap is (re)paired and adopts its address. (MW-1 parity)
        val reg = registryWith(seededDao())
        assertNull(reg.all().first().peripheralId)
        assertNull(reg.deviceForPeripheralId("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun setPeripheralIdRoundTrips() = runBlocking {
        val reg = registryWith(seededDao())
        reg.setPeripheralId("my-whoop", "AA:BB:CC:DD:EE:FF")
        assertEquals("AA:BB:CC:DD:EE:FF", reg.all().first().peripheralId)
        // Resolvable back from the address.
        assertEquals("my-whoop", reg.deviceForPeripheralId("AA:BB:CC:DD:EE:FF")!!.id)
        // A null clears it (back to "no stored MAC").
        reg.setPeripheralId("my-whoop", null)
        assertNull(reg.all().first().peripheralId)
        assertNull(reg.deviceForPeripheralId("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun dayOwnerUpsertAndRead() = runBlocking {
        val reg = registryWith(seededDao())
        assertNull(reg.dayOwner("2000-01-01"))

        reg.setDayOwner("2026-06-15", "my-whoop", locked = true)
        assertNotNull(reg.dayOwner("2026-06-15"))
        assertEquals("my-whoop", reg.dayOwner("2026-06-15")!!.deviceId)
        assertEquals(true, reg.dayOwner("2026-06-15")!!.locked)

        // Upsert: re-writing the same day replaces the owner + locked flag (no duplicate row).
        reg.setDayOwner("2026-06-15", "polar-1", locked = false)
        assertEquals("polar-1", reg.dayOwner("2026-06-15")!!.deviceId)
        assertEquals(false, reg.dayOwner("2026-06-15")!!.locked)
    }
}
