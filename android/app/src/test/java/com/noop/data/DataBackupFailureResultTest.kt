package com.noop.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataBackupFailureResultTest {
    @Test fun failuresBeforeClosingRoomDoNotRequireRestart() {
        assertFalse(DataBackup.failureResult("failed", databaseClosed = false).restartRequired)
    }

    @Test fun failuresAfterClosingRoomRequireRestart() {
        assertTrue(DataBackup.failureResult("failed", databaseClosed = true).restartRequired)
    }
}
