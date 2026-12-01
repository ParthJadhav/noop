package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportSummaryTest {
    @Test fun completedEmptyImportAndFailureHaveDifferentOutcomes() {
        val empty = ImportSummary(
            source = "Health Connect",
            counts = emptyMap(),
            message = "No Health Connect data found to import.",
        )
        val failed = ImportSummary.failure("Health Connect", "Saving Health Connect data failed.")

        assertEquals(0, empty.totalRows)
        assertEquals(0, failed.totalRows)
        assertTrue(empty.succeeded)
        assertFalse(failed.succeeded)
    }
}
