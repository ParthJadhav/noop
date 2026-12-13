package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

class ProfileSliderTest {
    @Test
    fun snapsToTheNearestStepInsideTheRange() {
        assertEquals(74.5, skinSliderSnap(74.6, 30.0..250.0, 0.5), 1e-9)
        assertEquals(30.0, skinSliderSnap(29.0, 30.0..250.0, 0.5), 1e-9)
        assertEquals(250.0, skinSliderSnap(251.0, 30.0..250.0, 0.5), 1e-9)
    }

    @Test
    fun everyWholePoundSurvivesBeingStoredAsKilograms() {
        // The imperial weight slider moves in pounds and stores kg as a float, clamped to 30..250 kg.
        for (lb in 66..551) {
            val storedKg = (lb / UnitFormatter.POUNDS_PER_KILOGRAM).coerceIn(30.0, 250.0).toFloat().toDouble()
            assertEquals(lb, UnitFormatter.kgToPounds(storedKg).roundToInt())
        }
    }
}
