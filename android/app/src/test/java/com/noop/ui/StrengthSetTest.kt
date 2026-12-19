package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Strength Trainer's pure logic: the saved notes, the exercise blocks, the plan across a restart. */
class StrengthSetTest {

    private val bench60 = StrengthSet("Bench Press", 8, 60.0)
    private val bench625 = StrengthSet("Bench Press", 6, 62.5)
    private val pullUp = StrengthSet("Pull-Up", 10, 0.0)

    @Test
    fun notes_oneLinePerExercise_inFirstLoggedOrder() {
        assertEquals(
            "Bench Press: 8 × 60 kg, 6 × 62.5 kg\nPull-Up: 10 reps",
            StrengthSet.notes(listOf(bench60, pullUp, bench625), "kg"),
        )
        assertNull(StrengthSet.notes(emptyList(), "kg"))
    }

    @Test
    fun runs_groupConsecutiveSetsOfOneExercise() {
        assertEquals(listOf(0..1, 2..2, 3..3), StrengthSet.runs(listOf(bench60, bench625, pullUp, bench60)))
    }

    @Test
    fun starter_threeSetsEach_copyingTheLatestSetOfAKnownExercise() {
        val added = StrengthSet.starter(listOf("Bench Press", "Dip"), history = listOf(bench60, bench625), weight = 20.0)
        assertEquals(List(3) { bench625 } + List(3) { StrengthSet("Dip", 8, 20.0) }, added)
    }

    @Test
    fun snapshot_keepsLogAndPlan_soTheNextSetSurvivesARestart() {
        val plan = listOf(bench60, bench625, pullUp)
        val snap = ActiveWorkoutPersistence.Snapshot(
            startMs = 1_700_000_000_000L, sportName = "Strength", deviceId = "my-whoop",
            samples = emptyList(), avgHr = 0, peakHr = 0, liveStrain = 0.0,
            sets = listOf(bench60), plan = plan,
        )
        val back = ActiveWorkoutPersistence.decode(ActiveWorkoutPersistence.encode(snap))!!
        assertEquals(snap, back)
        assertEquals(bench625, back.plan[back.sets.size])   // the set to do next
    }

    @Test
    fun routines_roundTripAsJson_andGarbageIsNoRoutines() {
        val routines = listOf(StrengthRoutine(name = "Morning Routine", sets = listOf(bench60, pullUp)))
        assertEquals(routines, StrengthRoutine.decode(StrengthRoutine.encode(routines)))
        assertEquals(emptyList<StrengthRoutine>(), StrengthRoutine.decode("not json"))
        assertEquals(emptyList<StrengthRoutine>(), StrengthRoutine.decode(null))
    }
}
