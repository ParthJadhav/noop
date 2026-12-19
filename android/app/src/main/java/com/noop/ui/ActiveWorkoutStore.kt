package com.noop.ui

import android.content.Context
import android.content.SharedPreferences
import com.noop.data.HrSample

/**
 * Durable persistence for an in-flight MANUALLY-STARTED workout that is NOT GPS-tracked (#529).
 *
 * The GPS path already survives the screen turning off because the route lives in the process-level
 * [com.noop.location.GpsSession] fed by the foreground service, and the ViewModel rebuilds the active
 * card from it on relaunch ([AppViewModel.rehydrateActiveGpsWorkout]). A non-GPS session, by contrast,
 * lived ONLY in the ViewModel's in-memory `_activeWorkout`, so if Android killed the process mid-session
 * the whole thing was lost — you could never End + save it.
 *
 * This is the lighter, non-GPS analogue of that durability: a tiny snapshot (start time, sport, and the
 * accumulated HR samples + running stats) is written to its own SharedPreferences file on start and on
 * every sample update, and read back on launch so an interrupted session can still be ended and saved.
 * Mirrors the [com.noop.alarm.SmartAlarmStore] SharedPreferences pattern (own prefs file, simple keys).
 *
 * On-device only; nothing leaves the phone. The encode/decode is factored into the pure
 * [ActiveWorkoutPersistence] so the round-trip is unit-testable without a Context.
 */
class ActiveWorkoutStore(private val prefs: SharedPreferences) {

    /** Persist (overwrite) the active non-GPS workout snapshot. Cheap; called on start + each sample. */
    fun save(snapshot: ActiveWorkoutPersistence.Snapshot) {
        prefs.edit().putString(KEY_SNAPSHOT, ActiveWorkoutPersistence.encode(snapshot)).apply()
    }

    /** Read the persisted snapshot, or null if none is stored (or it was corrupt). */
    fun load(): ActiveWorkoutPersistence.Snapshot? =
        ActiveWorkoutPersistence.decode(prefs.getString(KEY_SNAPSHOT, null))

    /** Clear the snapshot — called the instant a session ends (saved or discarded). */
    fun clear() {
        prefs.edit().remove(KEY_SNAPSHOT).apply()
    }

    companion object {
        private const val PREFS = "noop_active_workout"
        private const val KEY_SNAPSHOT = "activeWorkout.snapshot"

        fun from(context: Context): ActiveWorkoutStore =
            ActiveWorkoutStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}

/**
 * Pure (Context-free) codec for the durable non-GPS active-workout snapshot. Kept separate from the
 * SharedPreferences wrapper so the persist/rehydrate round-trip can be unit-tested on the JVM.
 *
 * Serialization is a deliberately small, forward-tolerant line format — NOT a schema-versioned blob —
 * because the snapshot is ephemeral (it only ever survives one process death) and is rewritten in full
 * on every sample. A header line carries start/sport/derived stats; subsequent lines are `ts,bpm` HR
 * samples. Anything malformed decodes to null (treated as "no in-flight session"), so a corrupt or
 * partial write can never crash the rehydrate or revive a bogus card.
 */
object ActiveWorkoutPersistence {

    /** The minimal durable shape of an in-flight non-GPS workout. Distinct from
     *  [AppViewModel.ActiveWorkout] (which also carries GPS-only fields) — this only persists the
     *  non-GPS state, and the ViewModel maps between the two. */
    data class Snapshot(
        val startMs: Long,
        val sportName: String,
        val deviceId: String,
        val samples: List<HrSample>,
        val avgHr: Int,
        val peakHr: Int,
        val liveStrain: Double,
        /** Strength Trainer log, and the plan it is working through. Empty for every other workout. */
        val sets: List<StrengthSet> = emptyList(),
        val plan: List<StrengthSet> = emptyList(),
    )

    /** Encode a snapshot to the compact line format. */
    fun encode(s: Snapshot): String {
        val sb = StringBuilder()
        // Header: version | startMs | avgHr | peakHr | liveStrain | sportName | deviceId
        // sportName/deviceId go LAST so a name containing the delimiter can't shift the numeric fields
        // (deviceId is a stable token; sportName is the only free-ish text and is the final field).
        sb.append("v1").append(FIELD)
            .append(s.startMs).append(FIELD)
            .append(s.avgHr).append(FIELD)
            .append(s.peakHr).append(FIELD)
            .append(s.liveStrain).append(FIELD)
            .append(sanitize(s.sportName)).append(FIELD)
            .append(sanitize(s.deviceId))
        for (hr in s.samples) {
            sb.append(LINE).append(hr.ts).append(',').append(hr.bpm)
        }
        // Strength sets ride as their own tagged lines: S = logged, P = planned. The name goes last, as
        // above. A build from before these lines reads them as torn HR lines and skips them.
        for ((tag, list) in listOf(SET to s.sets, PLAN to s.plan)) {
            for (set in list) {
                sb.append(LINE).append(tag).append(FIELD).append(set.reps).append(FIELD)
                    .append(set.weight).append(FIELD).append(sanitize(set.exercise))
            }
        }
        return sb.toString()
    }

    /** Decode the line format back to a snapshot. Returns null for null/blank/malformed input so a
     *  corrupt write is treated as "no session" rather than reviving a broken card. */
    fun decode(raw: String?): Snapshot? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.split(LINE)
        val header = lines.firstOrNull()?.split(FIELD) ?: return null
        // version | startMs | avgHr | peakHr | liveStrain | sportName | deviceId
        if (header.size < 7 || header[0] != "v1") return null
        val startMs = header[1].toLongOrNull() ?: return null
        if (startMs <= 0L) return null
        val avgHr = header[2].toIntOrNull() ?: return null
        val peakHr = header[3].toIntOrNull() ?: return null
        val liveStrain = header[4].toDoubleOrNull() ?: return null
        val sportName = header[5]
        val deviceId = header[6]
        if (deviceId.isBlank()) return null
        val samples = ArrayList<HrSample>(lines.size - 1)
        val sets = ArrayList<StrengthSet>()
        val plan = ArrayList<StrengthSet>()
        for (i in 1 until lines.size) {
            val tagged = lines[i].split(FIELD)
            if (tagged.size == 4 && (tagged[0] == SET || tagged[0] == PLAN)) {
                val reps = tagged[1].toIntOrNull() ?: continue
                val weight = tagged[2].toDoubleOrNull() ?: continue
                if (reps <= 0 || !weight.isFinite() || weight < 0) continue
                (if (tagged[0] == SET) sets else plan).add(StrengthSet(tagged[3], reps, weight))
                continue
            }
            val parts = lines[i].split(',')
            if (parts.size != 2) continue   // tolerate a torn final line — skip it, don't fail
            val ts = parts[0].toLongOrNull() ?: continue
            val bpm = parts[1].toIntOrNull() ?: continue
            // Bound-check untrusted persisted values: a plausible epoch-seconds ts and a real bpm only.
            if (ts <= 0L) continue
            if (bpm !in 1..300) continue
            samples.add(HrSample(deviceId = deviceId, ts = ts, bpm = bpm))
        }
        return Snapshot(
            startMs = startMs,
            sportName = sportName,
            deviceId = deviceId,
            samples = samples,
            avgHr = avgHr.coerceAtLeast(0),
            peakHr = peakHr.coerceAtLeast(0),
            liveStrain = if (liveStrain.isFinite()) liveStrain.coerceAtLeast(0.0) else 0.0,
            sets = sets,
            plan = plan,
        )
    }

    /** Strip the two structural delimiters from a free-text field so it can't corrupt the framing. */
    private fun sanitize(s: String): String = s.replace(FIELD, " ").replace(LINE, " ")

    // Delimiters chosen to never appear in a sport name or device id: a unit/record separator pair.
    private const val FIELD = "\u001F"   // field separator (ASCII unit separator) within the header
    private const val SET = "S"
    private const val PLAN = "P"
    private const val LINE = "\u001E"    // record separator (ASCII record separator) between header and each sample
}

/**
 * One strength set (Strength Trainer), planned or logged. [weight] is in the unit the user had selected
 * when they set it; 0 means bodyweight.
 */
// ponytail: sets are saved as readable text in WorkoutRow.notes, not their own table. Add a strength-set
// table (both platforms) when per-exercise history or volume charts are wanted.
data class StrengthSet(val exercise: String, val reps: Int, val weight: Double) {

    /** "8 × 60 kg", or just "8 reps" for bodyweight. */
    fun label(unit: String): String =
        if (weight > 0) "$reps × ${weightText(weight)} $unit" else "$reps reps"

    companion object {
        /** A weight with at most one decimal: 60, 62.5. */
        fun weightText(weight: Double): String =
            if (weight % 1.0 == 0.0) weight.toLong().toString() else String.format(java.util.Locale.US, "%.1f", weight)

        /** The saved workout's notes: one line per exercise, in the order each was first logged. */
        fun notes(sets: List<StrengthSet>, unit: String): String? {
            if (sets.isEmpty()) return null
            val lines = LinkedHashMap<String, MutableList<String>>()
            for (s in sets) lines.getOrPut(s.exercise) { mutableListOf() }.add(s.label(unit))
            return lines.entries.joinToString("\n") { (name, labels) -> "$name: ${labels.joinToString(", ")}" }
        }

        /** Runs of consecutive sets of the same exercise, as index ranges: the exercise blocks of a workout. */
        fun runs(sets: List<StrengthSet>): List<IntRange> {
            val runs = ArrayList<IntRange>()
            for (i in sets.indices) {
                val last = runs.lastOrNull()
                if (last != null && sets[last.first].exercise == sets[i].exercise) {
                    runs[runs.size - 1] = last.first..i
                } else {
                    runs.add(i..i)
                }
            }
            return runs
        }

        /** Three sets for each newly picked exercise, copied from its latest set in [history] when there is one. */
        fun starter(names: List<String>, history: List<StrengthSet>, weight: Double): List<StrengthSet> =
            names.flatMap { name ->
                val set = history.lastOrNull { it.exercise == name } ?: StrengthSet(name, 8, weight)
                List(3) { set }
            }

        /** Sports that get the set log (the Live Workout / Log split). */
        fun isStrength(sport: String): Boolean =
            sport.lowercase() in setOf("strength", "bodybuilding", "weightlifting")
    }
}

/** A saved strength workout: its sets in order (WHOOP's Workout Library). */
// ponytail: routines live in SharedPreferences as JSON, on this device only. Move them to the database
// when they should sync or ride along in a backup.
data class StrengthRoutine(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val sets: List<StrengthSet>,
) {
    companion object {
        const val PREFS_KEY = "strength.routines"

        /** Anything unreadable decodes to no routines; a broken set is dropped, not the whole list. */
        fun decode(raw: String?): List<StrengthRoutine> = runCatching {
            val array = org.json.JSONArray(raw ?: return emptyList())
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val sets = o.optJSONArray("sets") ?: org.json.JSONArray()
                StrengthRoutine(
                    id = o.optString("id").ifEmpty { return@mapNotNull null },
                    name = o.optString("name"),
                    sets = (0 until sets.length()).mapNotNull { j ->
                        val s = sets.optJSONObject(j) ?: return@mapNotNull null
                        val reps = s.optInt("reps")
                        val weight = s.optDouble("weight", 0.0)
                        if (reps <= 0 || !weight.isFinite() || weight < 0) null
                        else StrengthSet(s.optString("exercise"), reps, weight)
                    },
                )
            }
        }.getOrDefault(emptyList())

        fun encode(routines: List<StrengthRoutine>): String = org.json.JSONArray().apply {
            for (r in routines) put(
                org.json.JSONObject().put("id", r.id).put("name", r.name).put(
                    "sets",
                    org.json.JSONArray().apply {
                        for (s in r.sets) put(
                            org.json.JSONObject().put("exercise", s.exercise).put("reps", s.reps).put("weight", s.weight),
                        )
                    },
                ),
            )
        }.toString()
    }
}
