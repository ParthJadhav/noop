package com.noop.ingest

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Percentage
import com.noop.data.WhoopRepository
import com.noop.data.DataOrigin
import com.noop.data.WorkoutRow
import com.noop.ui.NoopPrefs
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * OPT-IN writeback: publishes only values whose persisted lineage proves local BLE sensor acquisition.
 * Inverse of [HealthConnectImporter]; default OFF (NoopPrefs.hcWriteback), toggled in Data Sources.
 *
 * Two deliberate scope limits:
 *  - **Verified local lineage only**. Null/legacy, imported, and unknown values are omitted.
 *  - **Single active source**: each call exports only the explicitly captured active device. Non-legacy
 *    owner identities are isolated; the legacy `my-whoop` owner retains its original IDs so existing
 *    records continue to upsert in place.
 *  - **Idempotent by clientRecordId**: Health Connect does NOT auto-dedupe
 *    on re-insert the way HealthKit does — without a client id every 15-min recompute would stack
 *    duplicates. With it, HC upserts: same id + higher [Metadata.clientRecordVersion] replaces, so
 *    we stamp the version with the write time and the latest computation always wins.
 */
object HealthConnectWriter {

    internal fun isVerifiedSensorOrigin(origin: String?): Boolean = origin == DataOrigin.LOCAL_SENSOR

    internal fun exportableDailyInput(d: com.noop.data.DailyMetric) = HealthExportPlan.DayInput(
        d.day,
        d.steps?.takeIf { isVerifiedSensorOrigin(d.stepsOrigin) },
        d.activeKcalEst?.takeIf { isVerifiedSensorOrigin(d.activeKcalEstOrigin) },
    )

    internal fun exportableHeartRate(rows: List<com.noop.data.HrSample>): List<HealthExportPlan.HrPoint> =
        rows.filter { isVerifiedSensorOrigin(it.origin) }.map { HealthExportPlan.HrPoint(it.ts, it.bpm) }

    internal fun nextHeartRateFrontier(current: Long, planned: Long, newestScanned: Long): Long =
        maxOf(current, planned, newestScanned)

    /** How far back to write. Recomputation only ever touches recent nights; 60 days is generous. */
    private const val WINDOW_DAYS = 60L

    private val WRITE_RECORDS: List<KClass<out Record>> = listOf(
        RestingHeartRateRecord::class,
        HeartRateVariabilityRmssdRecord::class,
        OxygenSaturationRecord::class,
        RespiratoryRateRecord::class,
        // #528: also share back the strap's raw-derived series + daily totals.
        ActiveCaloriesBurnedRecord::class,
        StepsRecord::class,
        HeartRateRecord::class,
        SleepSessionRecord::class,
    )

    /** The write-permission strings the UI must request before calling [write]. */
    val PERMISSIONS: Set<String> =
        WRITE_RECORDS.map { HealthPermission.getWritePermission(it) }.toSet()

    /**
     * Write the last [WINDOW_DAYS] of computed metrics. Returns the number of records written,
     * 0 when HC is unavailable / nothing computed yet. Assumes [PERMISSIONS] are granted (HC
     * throws SecurityException otherwise — callers wrap in runCatching).
     */
    suspend fun write(context: Context, repo: WhoopRepository, deviceId: String): Int {
        if (!NoopPrefs.hcWriteback(context)) return 0
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return 0
        val client = HealthConnectClient.getOrCreate(context)

        val cutoff = LocalDate.now().minusDays(WINDOW_DAYS).toString()
        val days = repo.days(repo.computedDeviceId(deviceId)).filter { it.day >= cutoff }

        val zone = ZoneId.systemDefault()
        // Stamp every record in this batch with one version so a later recompute (higher stamp)
        // replaces the whole day consistently.
        val version = System.currentTimeMillis() / 1000

        val records = ArrayList<Record>()
        for (d in days) {
            // Noon local on the metric's day: an unambiguous, stable instant for a daily summary
            // (midnight would straddle the previous night across DST shifts).
            val date = runCatching { LocalDate.parse(d.day) }.getOrNull() ?: continue
            val time = date.atTime(LocalTime.NOON).atZone(zone)
            val instant: Instant = time.toInstant()
            val offset = time.offset

            d.restingHr?.takeIf { isVerifiedSensorOrigin(d.restingHrOrigin) }?.let {
                records.add(RestingHeartRateRecord(
                    time = instant, zoneOffset = offset, beatsPerMinute = it.toLong(),
                    metadata = meta(deviceId, "rhr", d.day, version),
                ))
            }
            d.avgHrv?.takeIf { isVerifiedSensorOrigin(d.avgHrvOrigin) }?.let {
                records.add(HeartRateVariabilityRmssdRecord(
                    time = instant, zoneOffset = offset, heartRateVariabilityMillis = it,
                    metadata = meta(deviceId, "hrv", d.day, version),
                ))
            }
            d.spo2Pct?.takeIf { isVerifiedSensorOrigin(d.spo2PctOrigin) }?.let {
                records.add(OxygenSaturationRecord(
                    time = instant, zoneOffset = offset, percentage = Percentage(it),
                    metadata = meta(deviceId, "spo2", d.day, version),
                ))
            }
            d.respRateBpm?.takeIf { isVerifiedSensorOrigin(d.respRateBpmOrigin) }?.let {
                records.add(RespiratoryRateRecord(
                    time = instant, zoneOffset = offset, rate = it,
                    metadata = meta(deviceId, "resp", d.day, version),
                ))
            }
        }

        // #528 — Active Energy + Steps: one interval record per day, riding the same 60-day window.
        // Kept in a SEPARATE list + insert from the vitals above so a revoked steps/energy WRITE
        // permission can't fail the (already-reliable) vitals insert: HC insertRecords is
        // all-or-nothing per call.
        val aggRecords = ArrayList<Record>()
        val aggs = HealthExportPlan.dailyAggregates(
            days.map(::exportableDailyInput),
        ) { day ->
            val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return@dailyAggregates null
            val s = date.atStartOfDay(zone).toEpochSecond()
            val e = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
            s to e
        }
        for (a in aggs) {
            val start = Instant.ofEpochSecond(a.startEpochSec)
            val end = Instant.ofEpochSecond(a.endEpochSec)
            // Per-endpoint offsets: a day spanning a DST transition has different start/end offsets.
            val offStart = zone.rules.getOffset(start)
            val offEnd = zone.rules.getOffset(end)
            a.activeKcal?.let {
                aggRecords.add(ActiveCaloriesBurnedRecord(
                    startTime = start, startZoneOffset = offStart, endTime = end, endZoneOffset = offEnd,
                    energy = Energy.kilocalories(it),
                    metadata = meta(deviceId, "energy", a.day, version),
                ))
            }
            a.steps?.let {
                aggRecords.add(StepsRecord(
                    startTime = start, startZoneOffset = offStart, endTime = end, endZoneOffset = offEnd,
                    count = it,
                    metadata = meta(deviceId, "steps", a.day, version),
                ))
            }
        }

        // Each export concern inserts independently (own runCatching) so a failure in one — e.g. a
        // revoked per-type WRITE permission — can't suppress the others.
        var total = 0
        if (records.isNotEmpty() && NoopPrefs.hcWriteback(context)) {
            total += runCatching { client.insertRecords(records); records.size }.getOrDefault(0)
        }
        if (aggRecords.isNotEmpty() && NoopPrefs.hcWriteback(context)) {
            total += runCatching { client.insertRecords(aggRecords); aggRecords.size }.getOrDefault(0)
        }
        if (NoopPrefs.hcWriteback(context)) {
            total += runCatching { writeHeartRate(client, context, repo, deviceId, version) }.getOrDefault(0)
        }
        if (NoopPrefs.hcWriteback(context)) {
            total += runCatching { writeSleep(context, client, repo, deviceId) }.getOrDefault(0)
        }
        return total
    }

    private fun meta(ownerId: String, metric: String, day: String, version: Long) = Metadata(
        clientRecordId = HealthExportPlan.clientRecordId(ownerId, "$metric-$day"),
        clientRecordVersion = version,
    )

    /** Health Connect caps records per insert call; insert in batches to stay well under it. */
    private suspend fun insertChunked(
        context: Context,
        client: HealthConnectClient,
        records: List<Record>,
        batch: Int = 1000,
    ): Int {
        var n = 0
        for (chunk in records.chunked(batch)) {
            if (!NoopPrefs.hcWriteback(context)) break
            client.insertRecords(chunk)
            n += chunk.size
        }
        return n
    }

    /**
     * #528 — export NOOP's heart-rate samples (raw [deviceId], not computed) above the persisted
     * frontier. Inside workout/sleep windows the series is kept at full resolution; elsewhere it is
     * decimated to ~1 sample / 30 s so a continuous day doesn't flood Health Connect. The frontier
     * (a single epoch-second cursor in [NoopPrefs]) advances past every sample seen, so each 15-min
     * writeback only emits NEW samples and decimated-away points are never reconsidered.
     */
    private suspend fun writeHeartRate(client: HealthConnectClient, context: Context, repo: WhoopRepository, deviceId: String, version: Long): Int {
        val now = System.currentTimeMillis() / 1000
        val floor = now - WINDOW_DAYS * 86_400
        val frontier = maxOf(NoopPrefs.hcHrFrontier(context, deviceId), floor)

        val scanned = repo.hrSamples(deviceId, from = frontier + 1, to = now, limit = 200_000)
        val newestScanned = scanned.maxOfOrNull { it.ts } ?: frontier
        val samples = exportableHeartRate(scanned)
        if (samples.isEmpty()) {
            // Unknown/imported rows still move the scan cursor; otherwise they would be re-read forever
            // and could delay later verified BLE rows beyond the bounded query window.
            val next = nextHeartRateFrontier(frontier, frontier, newestScanned)
            if (next > frontier) NoopPrefs.setHcHrFrontier(context, deviceId, next)
            return 0
        }

        // Workout + sleep windows where the full-resolution series matters; everything else decimates.
        val windows = buildList {
            repo.workouts(deviceId, frontier, now).forEach { add(HealthExportPlan.Window(it.startTs, it.endTs)) }
            repo.sleepSessions(deviceId, frontier, now).forEach { add(HealthExportPlan.Window(it.startTs, it.endTs)) }
        }

        val plan = HealthExportPlan.heartRate(samples, windows, frontier, ownerId = deviceId)
        if (plan.chunks.isEmpty()) {
            val next = nextHeartRateFrontier(frontier, plan.newFrontierSec, newestScanned)
            if (next > frontier) NoopPrefs.setHcHrFrontier(context, deviceId, next)
            return 0
        }

        val zone = ZoneId.systemDefault()
        val records = plan.chunks.map { c ->
            val startTs = c.startSec
            val endTs = if (c.endSec > c.startSec) c.endSec else c.startSec + 1 // HC needs end > start
            val start = Instant.ofEpochSecond(startTs)
            val end = Instant.ofEpochSecond(endTs)
            HeartRateRecord(
                startTime = start, startZoneOffset = zone.rules.getOffset(start),
                endTime = end, endZoneOffset = zone.rules.getOffset(end),
                samples = c.points.map {
                    HeartRateRecord.Sample(time = Instant.ofEpochSecond(it.tsSec), beatsPerMinute = it.bpm.toLong())
                },
                metadata = Metadata(clientRecordId = c.clientId, clientRecordVersion = version),
            )
        }
        val n = insertChunked(context, client, records)
        if (n < records.size) return n // opt-in was revoked during batching; retain the old frontier
        NoopPrefs.setHcHrFrontier(context, deviceId, nextHeartRateFrontier(frontier, plan.newFrontierSec, newestScanned))
        return n
    }

    /**
     * #528 — export finalized sleep sessions as a session + AWAKE/SLEEPING stages (no deep/REM/light
     * split yet — only the validated asleep-vs-awake distinction is shared so we don't over-claim the
     * stager's precision). Export only locally computed sessions from this device. The merged sleep
     * view includes imported sessions, including Health Connect records owned by other apps.
     * The clientRecordId keys off the immutable detected startTs so a re-write upserts in place.
     */
    private suspend fun writeSleep(context: Context, client: HealthConnectClient, repo: WhoopRepository, deviceId: String): Int {
        val now = System.currentTimeMillis() / 1000
        val floor = now - WINDOW_DAYS * 86_400
        val plans = planComputedSleepWriteback(repo, deviceId, from = floor, to = now)
        if (plans.isEmpty()) return 0

        val zone = ZoneId.systemDefault()
        val records = plans.map { p ->
            val start = Instant.ofEpochSecond(p.startSec)
            val end = Instant.ofEpochSecond(p.endSec)
            SleepSessionRecord(
                startTime = start, startZoneOffset = zone.rules.getOffset(start),
                endTime = end, endZoneOffset = zone.rules.getOffset(end),
                title = null, notes = null,
                stages = p.stages.map { s ->
                    SleepSessionRecord.Stage(
                        startTime = Instant.ofEpochSecond(s.startSec),
                        endTime = Instant.ofEpochSecond(s.endSec),
                        stage = if (s.asleep) SleepSessionRecord.STAGE_TYPE_SLEEPING
                                else SleepSessionRecord.STAGE_TYPE_AWAKE,
                    )
                },
                metadata = Metadata(clientRecordId = p.clientId, clientRecordVersion = p.endSec),
            )
        }
        return insertChunked(context, client, records)
    }

    /** The exact computed namespace excludes imported and legacy-device sessions from writeback. */
    internal suspend fun planComputedSleepWriteback(
        repo: WhoopRepository,
        deviceId: String,
        from: Long,
        to: Long,
    ): List<HealthExportPlan.SleepPlan> {
        val sessions = repo.sleepSessions(repo.computedDeviceId(deviceId), from = from, to = to)
            .filter { isVerifiedSensorOrigin(it.origin) }
            .map { HealthExportPlan.SleepInput(it.startTs, it.endTs, it.stagesJSON) }
        return HealthExportPlan.sleepSessions(sessions, to, ownerId = deviceId)
    }

    // --- Workout (ExerciseSession) writeback (GPS workouts, v1.71) ---

    /** Write-permission strings for exercise sessions + distance; union into the writeback request. */
    val EXERCISE_PERMISSIONS: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
    )

    /** Pure: build the records for one workout (testable without a client). */
    fun buildExerciseRecords(row: WorkoutRow, exerciseType: Int, ownerId: String): List<Record> {
        val start = Instant.ofEpochSecond(row.startTs)
        val end = Instant.ofEpochSecond(row.endTs)
        val offset = ZoneId.systemDefault().rules.getOffset(start)
        val out = ArrayList<Record>()
        out.add(
            ExerciseSessionRecord(
                startTime = start, startZoneOffset = offset, endTime = end, endZoneOffset = offset,
                exerciseType = exerciseType, title = row.sport,
                metadata = Metadata(clientRecordId = HealthExportPlan.clientRecordId(ownerId, "workout-${row.startTs}"), clientRecordVersion = row.endTs),
            ),
        )
        row.distanceM?.let {
            out.add(
                DistanceRecord(
                    startTime = start, startZoneOffset = offset, endTime = end, endZoneOffset = offset,
                    distance = Length.meters(it),
                    metadata = Metadata(clientRecordId = HealthExportPlan.clientRecordId(ownerId, "workout-dist-${row.startTs}"), clientRecordVersion = row.endTs),
                ),
            )
        }
        return out
    }

    /** Insert one workout's records into Health Connect. Opt-in caller; wrap in runCatching. */
    suspend fun writeExercise(context: Context, row: WorkoutRow, exerciseType: Int, ownerId: String): Int {
        if (!NoopPrefs.hcWriteback(context)) return 0
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return 0
        val recs = buildExerciseRecords(row, exerciseType, ownerId)
        if (!NoopPrefs.hcWriteback(context)) return 0
        HealthConnectClient.getOrCreate(context).insertRecords(recs)
        return recs.size
    }
}
