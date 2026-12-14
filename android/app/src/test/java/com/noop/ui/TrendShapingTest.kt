package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.temporal.ChronoUnit

class TrendShapingTest {
    private fun days(vararg d: Long) = d.map { DatedValue(it, 1.0) }

    @Test
    fun twoMissedDaysBreakTheLine_oneDoesNot() {
        // Days 0,1,2 then 4 (one missed) then 7 (two missed) then 8.
        assertEquals(listOf(0, 0, 0, 0, 1, 1), TrendShaping.runs(days(0, 1, 2, 4, 7, 8)))
    }

    @Test
    fun aLoneReadingAfterALongGapIsItsOwnRun() {
        assertEquals(listOf(0, 0, 0, 0, 1), TrendShaping.runs(days(0, 1, 2, 3, 120)))
        assertEquals(listOf(0..3, 4..4), runSpans(listOf(0, 0, 0, 0, 1), 5))
    }

    @Test
    fun aMonthOfDaysIsLeftAlone_aLongHistoryBecomesWeeklyThenMonthlyMeans() {
        assertEquals(30, TrendShaping.bucketed((0L until 30L).map { DatedValue(it, 1.0) }).size)
        // Epoch day 4 is a Monday, so each run of seven days from there is one whole week of 0..6.
        val weekly = TrendShaping.bucketed((4L until 4L + 182L).map { DatedValue(it, ((it - 4) % 7).toDouble()) })
        assertEquals(26, weekly.size)
        assertEquals(3.0, weekly[5].value, 0.0001)
        assertEquals(weekly.map { it.epochDay }.sorted(), weekly.map { it.epochDay })
        assertTrue(TrendShaping.bucketed((0L until 800L).map { DatedValue(it, 1.0) }).size <= 28)
        val unit = { n: Long -> TrendShaping.averagingUnit((0L until n).map { DatedValue(it, 1.0) }) }
        assertEquals(listOf(null, ChronoUnit.WEEKS, ChronoUnit.MONTHS), listOf(unit(30), unit(182), unit(800)))
    }

    @Test
    fun zoomLevels_wholeDayResets_othersEndOnTheLatestReading_orKeepTheCentre() {
        val bounds = -172_800L..86_400L
        assertNull(zoomLevelWindow(86_400L, current = 0L..3_600L, latestTs = 40_000L, bounds = bounds))
        assertEquals(36_400L..40_000L, zoomLevelWindow(3_600L, current = null, latestTs = 40_000L, bounds = bounds))
        assertEquals(9_700L..10_300L, zoomLevelWindow(600L, current = 0L..20_000L, latestTs = 40_000L, bounds = bounds))
        assertEquals(3_600L, nearestZoomLevel(4_000L))
        assertEquals(listOf("24h", "6h", "1h", "10m"), TIMELINE_ZOOM_LEVELS.map { zoomLevelLabel(it) })
    }
}
