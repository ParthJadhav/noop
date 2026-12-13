package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileSliderTest {
    @Test
    fun snapsToTheNearestStepInsideTheRange() {
        assertEquals(74.5, snapToStep(74.6, 0.5, 30.0..250.0), 1e-9)
        assertEquals(30.0, snapToStep(29.0, 0.5, 30.0..250.0), 1e-9)
        assertEquals(250.0, snapToStep(251.0, 0.5, 30.0..250.0), 1e-9)
        // 75 kg is 165.35 lb: one nudge in imperial lands on a whole pound.
        assertEquals("165.0 lb", UnitFormatter.massFromKilograms(snapToStep(75.0, 0.45359237, 30.0..250.0), UnitSystem.IMPERIAL))
    }
}
