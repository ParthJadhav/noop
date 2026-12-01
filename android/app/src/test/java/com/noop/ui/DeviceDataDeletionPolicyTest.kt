package com.noop.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDataDeletionPolicyTest {
    @Test fun appleHealthWithoutRegistryRowCanStillBeDeleted() {
        assertTrue(
            shouldAllowDeviceDataDeletion(
                isWhoop = false,
                targetExists = false,
                isArchived = false,
                isActive = true,
            ),
        )
    }

    @Test fun whoopDeletionRequiresArchivedAndNonActiveDevice() {
        assertTrue(shouldAllowDeviceDataDeletion(true, true, true, false))
        assertFalse(shouldAllowDeviceDataDeletion(true, true, false, false))
        assertFalse(shouldAllowDeviceDataDeletion(true, true, true, true))
    }
}
