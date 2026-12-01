package com.noop.ui.charts

import com.noop.data.HrBucket

/** A real, timestamped HR observation and any unusually long intervals between observations. */
data class HrSeries(
    val points: List<Point>,
    val gaps: List<Gap>,
    /** Latest observation in the requested window, or null when the window contains no data. */
    val lastData: Point?,
) {
    data class Point(val timestamp: Long, val bpm: Double)
    data class Gap(val startTimestamp: Long, val endTimestamp: Long)

    companion object {
        /**
         * Builds an honest chart series from bucket starts (Unix seconds). Bounds are inclusive.
         * Duplicate timestamps resolve to the highest bpm, making the result independent of input
         * order. Gaps mark consecutive observations more than twice [bucketSec] apart; no values
         * are synthesized. Invalid arguments or non-finite bpm values throw [IllegalArgumentException].
         */
        fun from(buckets: List<HrBucket>, start: Long, end: Long, bucketSec: Long): HrSeries {
            require(start <= end) { "start must be <= end" }
            require(bucketSec > 0L) { "bucketSec must be positive" }
            require(buckets.all { it.avgBpm.isFinite() }) { "avgBpm must be finite" }

            val points = buckets.asSequence()
                .filter { it.bucket in start..end }
                .groupBy { it.bucket }
                .map { (timestamp, duplicates) -> Point(timestamp, duplicates.maxOf { it.avgBpm }) }
                .sortedBy { it.timestamp }
                .toList()
            val gaps = points.zipWithNext().mapNotNull { (previous, next) ->
                val distance = next.timestamp - previous.timestamp
                if (distance < 0L || distance > bucketSec && distance - bucketSec > bucketSec) {
                    Gap(previous.timestamp, next.timestamp)
                } else null
            }
            return HrSeries(points, gaps, points.lastOrNull())
        }
    }
}
