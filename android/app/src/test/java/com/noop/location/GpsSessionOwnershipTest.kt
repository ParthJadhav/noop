package com.noop.location

import org.junit.Assert.assertEquals
import org.junit.Test

class GpsSessionOwnershipTest {
    @Test
    fun activeSessionKeepsItsOwnerAcrossViewModelRecreation() {
        GpsSession.start(1_700_000_000_000L, "Run", "strap-a")
        try {
            val restoredViewModelOwner = GpsSession.state.value.deviceId
            assertEquals("strap-a", restoredViewModelOwner)
        } finally {
            GpsSession.stop()
        }
    }
}
