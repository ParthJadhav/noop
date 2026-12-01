package com.noop.ui.charts

import com.noop.data.HrBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class HrSeriesTest {
    @Test
    fun keeps_real_timestamps_bounds_and_zero_without_interpolation() {
        val result = HrSeries.from(
            listOf(HrBucket(90, 80.0), HrBucket(100, 0.0), HrBucket(110, 81.0), HrBucket(140, 90.0)),
            start = 100, end = 140, bucketSec = 10,
        )

        assertEquals(listOf(100L, 110L, 140L), result.points.map { it.timestamp })
        assertEquals(0.0, result.points.first().bpm, 0.0)
        assertEquals(listOf(HrSeries.Gap(110, 140)), result.gaps)
        assertEquals(HrSeries.Point(140, 90.0), result.lastData)
    }

    @Test
    fun sorts_and_resolves_duplicate_timestamps_independent_of_input_order() {
        val result = HrSeries.from(
            listOf(HrBucket(25, 70.0), HrBucket(10, 60.0), HrBucket(10, 65.0)),
            start = 0, end = 30, bucketSec = 5,
        )

        assertEquals(listOf(HrSeries.Point(10, 65.0), HrSeries.Point(25, 70.0)), result.points)
        assertEquals(listOf(HrSeries.Gap(10, 25)), result.gaps)
    }

    @Test
    fun empty_input_produces_an_empty_series() {
        val result = HrSeries.from(emptyList(), start = 10, end = 10, bucketSec = 1)

        assertEquals(emptyList<HrSeries.Point>(), result.points)
        assertEquals(emptyList<HrSeries.Gap>(), result.gaps)
        assertNull(result.lastData)
    }

    @Test
    fun rejects_invalid_bounds_bucket_size_and_non_finite_values() {
        assertThrows(IllegalArgumentException::class.java) { HrSeries.from(emptyList(), 2, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { HrSeries.from(emptyList(), 1, 2, 0) }
        assertThrows(IllegalArgumentException::class.java) {
            HrSeries.from(listOf(HrBucket(1, Double.NaN)), 0, 2, 1)
        }
    }
}
