package com.noop.ingest

/**
 * Pure (Android-free, HC-SDK-free) planning logic for what NOOP exports INTO Health Connect.
 *
 * Everything here operates on plain Kotlin types so it is unit-testable on the JVM, mirroring
 * [HealthConnectImporter.sumActiveKcalInWindow]. [HealthConnectWriter] turns these descriptors into
 * actual Health Connect records (the untestable SDK glue is kept thin, as in `buildExerciseRecords`).
 *
 * #528 (reimplemented from @sunny-noop): close the export gaps so a strap-only user surfaces the
 * metrics NOOP genuinely computed — daily steps, active energy, heart-rate series, sleep sessions —
 * into Health Connect for other apps. Honest: only days/samples NOOP actually has are emitted; a
 * day with no steps and no active kcal produces nothing (never a fabricated zero).
 */
object HealthExportPlan {

    // ---- Daily aggregates: Active Energy + Steps (one record per local calendar day) ----

    data class DayInput(val day: String, val steps: Int?, val activeKcal: Double?)

    data class DailyAgg(
        val day: String,
        val startEpochSec: Long,
        val endEpochSec: Long,
        val steps: Long?,
        val activeKcal: Double?,
    )

    /**
     * One descriptor per day that has positive steps and/or positive active kcal and resolvable
     * day bounds. [bounds] maps a "YYYY-MM-DD" day to (startOfDayEpochSec, startOfNextDayEpochSec);
     * inject it so zone math stays out of this pure function.
     */
    fun dailyAggregates(
        days: List<DayInput>,
        bounds: (String) -> Pair<Long, Long>?,
    ): List<DailyAgg> {
        val out = ArrayList<DailyAgg>()
        for (d in days) {
            val steps = d.steps?.toLong()?.takeIf { it > 0 }
            val kcal = d.activeKcal?.takeIf { it > 0.0 }
            if (steps == null && kcal == null) continue
            val b = bounds(d.day) ?: continue
            out.add(DailyAgg(d.day, b.first, b.second, steps, kcal))
        }
        return out
    }

    // ---- Heart-rate series: full-res inside workout/sleep windows, decimated elsewhere ----

    data class HrPoint(val tsSec: Long, val bpm: Int)
    data class Window(val startSec: Long, val endSec: Long)
    data class HrChunk(
        val clientId: String,
        val startSec: Long,
        val endSec: Long,
        val points: List<HrPoint>,
    )
    data class HrPlan(val chunks: List<HrChunk>, val newFrontierSec: Long)

    /** Stable compact token for isolating non-legacy active sensor owners in Health Connect. */
    fun ownerNamespace(ownerId: String): String = java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(ownerId.toByteArray(Charsets.UTF_8))
        .take(12)
        .joinToString("") { "%02x".format(it) }

    /** Keep the legacy default owner's historical IDs byte-for-byte so old records are upserted. */
    fun clientRecordId(ownerId: String, recordKey: String): String = if (ownerId == "my-whoop") {
        "noop-$recordKey"
    } else {
        "noop-${ownerNamespace(ownerId)}-$recordKey"
    }

    /**
     * Build chunked HR series from samples newer than [frontierSec]. Inside any [windows] interval
     * every sample is kept; outside, at most one sample per [decimateSec]. Each chunk spans at most
     * [chunkSec] seconds and holds at most [maxSamplesPerChunk] points. [HrPlan.newFrontierSec]
     * advances past every fresh sample seen (so decimated-away tail samples are not revisited).
     */
    fun heartRate(
        samples: List<HrPoint>,
        windows: List<Window>,
        frontierSec: Long,
        ownerId: String = "my-whoop",
        decimateSec: Long = 30,
        chunkSec: Long = 3600,
        maxSamplesPerChunk: Int = 1000,
    ): HrPlan {
        val fresh = samples.filter { it.tsSec > frontierSec }.sortedBy { it.tsSec }
        if (fresh.isEmpty()) return HrPlan(emptyList(), frontierSec)

        fun inWindow(ts: Long) = windows.any { ts >= it.startSec && ts <= it.endSec }

        val kept = ArrayList<HrPoint>()
        var lastOut = Long.MIN_VALUE / 2
        for (p in fresh) {
            if (inWindow(p.tsSec)) {
                kept.add(p); lastOut = p.tsSec
            } else if (p.tsSec - lastOut >= decimateSec) {
                kept.add(p); lastOut = p.tsSec
            }
        }

        val chunks = ArrayList<HrChunk>()
        var cur = ArrayList<HrPoint>()
        fun flush() {
            if (cur.isEmpty()) return
            chunks.add(HrChunk(clientRecordId(ownerId, "hr-${cur.first().tsSec}"), cur.first().tsSec, cur.last().tsSec, ArrayList(cur)))
            cur = ArrayList()
        }
        for (p in kept) {
            if (cur.isNotEmpty() &&
                (p.tsSec - cur.first().tsSec >= chunkSec || cur.size >= maxSamplesPerChunk)) {
                flush()
            }
            cur.add(p)
        }
        flush()

        return HrPlan(chunks, fresh.last().tsSec)
    }

    // ---- Sleep sessions: AWAKE vs SLEEPING only (fine stages deferred until stager validated) ----

    data class SleepInput(val startTs: Long, val endTs: Long, val stagesJSON: String?)
    data class StagePlan(val startSec: Long, val endSec: Long, val asleep: Boolean)
    data class SleepPlan(
        val clientId: String,
        val startSec: Long,
        val endSec: Long,
        val stages: List<StagePlan>,
    )

    /** Finalized sessions (endTs <= [nowSec]) only; never the currently-open night. */
    fun sleepSessions(sessions: List<SleepInput>, nowSec: Long, ownerId: String = "my-whoop"): List<SleepPlan> {
        val out = ArrayList<SleepPlan>()
        for (s in sessions) {
            if (s.endTs <= s.startTs) continue
            if (s.endTs > nowSec) continue
            out.add(SleepPlan(clientRecordId(ownerId, "sleep-${s.startTs}"), s.startTs, s.endTs, parseStages(s.stagesJSON)))
        }
        return out
    }

    /** Parse the `{start,end,stage}` segment array; classify `wake`/`awake` as awake, else asleep;
     *  coalesce consecutive same-class segments. Returns empty on null/malformed JSON.
     *
     *  The asleep test mirrors [HealthConnectImporter] / `WhoopRepository.sleepEfficiency`, which
     *  treat any stage that is not `wake`/`awake` as asleep — so the exported AWAKE/SLEEPING split
     *  matches what the rest of NOOP already considers asleep. */
    private fun parseStages(json: String?): List<StagePlan> {
        json ?: return emptyList()
        val arr = runCatching { org.json.JSONArray(json) }.getOrNull() ?: return emptyList()
        val raw = ArrayList<StagePlan>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val st = o.optLong("start", -1L)
            val en = o.optLong("end", -1L)
            if (st < 0 || en <= st) continue
            val name = o.optString("stage")
            if (name.isEmpty()) continue // no stage label: leave a gap rather than fabricate asleep
            raw.add(StagePlan(st, en, asleep = name != "wake" && name != "awake"))
        }
        val merged = ArrayList<StagePlan>()
        for (seg in raw.sortedBy { it.startSec }) {
            val last = merged.lastOrNull()
            if (last != null && last.asleep == seg.asleep && seg.startSec <= last.endSec) {
                merged[merged.size - 1] = last.copy(endSec = maxOf(last.endSec, seg.endSec))
            } else {
                merged.add(seg)
            }
        }
        return merged
    }
}
