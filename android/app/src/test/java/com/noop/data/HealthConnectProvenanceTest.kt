package com.noop.data

import com.noop.ingest.HealthConnectWriter
import com.noop.ingest.HealthExportPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectProvenanceTest {
    @Test fun migration_isAdditiveNullableAndCoversEveryWritebackInput() {
        val sql = WhoopDatabase.PROVENANCE_MIGRATION_SQL
        assertEquals(15, sql.size)
        sql.forEach {
            assertTrue(it.startsWith("ALTER TABLE") && it.contains("ADD COLUMN"))
            assertTrue(it.endsWith("TEXT"))
            assertFalse(it.contains("NOT NULL") || it.contains("DEFAULT") || it.contains("DROP"))
        }
        assertEquals(16, WhoopDatabase.MIGRATION_16_17.startVersion)
        assertEquals(17, WhoopDatabase.MIGRATION_16_17.endVersion)
    }

    @Test fun hrSamplesDaoProjectsPersistedLineageAndLeavesPpgUnknown() {
        val query = HR_SAMPLES_QUERY.replace(" ", "").lowercase()
        assertTrue(query.contains("selectdeviceid,ts,bpm,synced,originfrom("))
        assertTrue(query.contains("selectdeviceid,ts,bpm,synced,originfromhrsample"))
        assertTrue(query.contains("0assynced,nullasoriginfromppghrsample"))
        assertTrue(WhoopDatabase.PROVENANCE_MIGRATION_SQL.contains("ALTER TABLE `hrSample` ADD COLUMN `origin` TEXT"))
    }

    @Test fun restagingEditedSleepClearsLineageUntilInputsAreReverified() {
        val query = UPDATE_SLEEP_STAGES_QUERY
        assertTrue(query.contains("origin = NULL"))
    }

    @Test fun migratedRowsRemainUnknownAndFailClosed() {
        val legacyHr = HrSample("my-whoop", 1L, 70)
        val legacyDaily = DailyMetric("my-whoop-noop", "2026-01-01", restingHr = 55)
        val legacySleep = SleepSession("my-whoop-noop", 1L, 2L)
        assertNull(legacyHr.origin)
        assertNull(legacyDaily.restingHrOrigin)
        assertNull(legacySleep.origin)
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(legacyHr.origin))
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(legacyDaily.restingHrOrigin))
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(legacySleep.origin))
    }

    @Test fun importedAndUnknownAreExcludedButLiveAndHistoricalSensorRowsRemainEligible() {
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(DataOrigin.IMPORTED))
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(DataOrigin.UNKNOWN))
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(null))
        assertTrue(HealthConnectWriter.isVerifiedSensorOrigin(DataOrigin.LOCAL_SENSOR))

        val importedCapture = HrSample("my-whoop", 10L, 80, origin = DataOrigin.IMPORTED)
        val liveBle = HrSample("my-whoop", 11L, 81, origin = DataOrigin.LOCAL_SENSOR)
        val historicalBle = RrInterval("my-whoop", 12L, 900, origin = DataOrigin.LOCAL_SENSOR)
        assertFalse(HealthConnectWriter.isVerifiedSensorOrigin(importedCapture.origin))
        assertTrue(HealthConnectWriter.isVerifiedSensorOrigin(liveBle.origin))
        assertTrue(HealthConnectWriter.isVerifiedSensorOrigin(historicalBle.origin))
    }

    @Test fun writebackFiltersImportedAndUnknownFieldsIndependently() {
        val day = DailyMetric(
            "my-whoop-noop", "2026-01-02", steps = 9000, activeKcalEst = 400.0,
            stepsOrigin = DataOrigin.IMPORTED, activeKcalEstOrigin = DataOrigin.LOCAL_SENSOR,
        )
        val dailyPlan = HealthConnectWriter.exportableDailyInput(day)
        assertNull(dailyPlan.steps)
        assertEquals(400.0, dailyPlan.activeKcal!!, 0.001)
        val hr = HealthConnectWriter.exportableHeartRate(listOf(
            HrSample("my-whoop", 1L, 80, origin = DataOrigin.IMPORTED),
            HrSample("my-whoop", 2L, 81),
            HrSample("my-whoop", 3L, 82, origin = DataOrigin.LOCAL_SENSOR),
        ))
        assertEquals(listOf(HealthExportPlan.HrPoint(3L, 82)), hr)
        // Reconciliation may re-scan old ineligible points; successful scans advance past them,
        // while a failed HC insert leaves the caller's cursor untouched.
        assertEquals(20L, HealthConnectWriter.nextHeartRateFrontier(5L, 12L, 20L))
        assertEquals(5L, HealthConnectWriter.nextHeartRateFrontier(5L, 5L, 4L))
    }
}
