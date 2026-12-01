import XCTest
import GRDB
@testable import WhoopStore

final class MetricSeriesStoreTests: XCTestCase {

    // MARK: - migration (v9 creates the table with the right PK + index)

    func testV9CreatesMetricSeriesTable() async throws {
        let store = try await WhoopStore.inMemory()
        let tables = try await store.tableNames()
        XCTAssertTrue(tables.contains("metricSeries"))

        let pk = try await store.primaryKeyColumns("metricSeries")
        XCTAssertEqual(pk, ["deviceId", "day", "key"])

        let cols = try await store.columnNamesForTest(table: "metricSeries")
        for c in ["deviceId", "day", "key", "value"] {
            XCTAssertTrue(cols.contains(c), "metricSeries missing column \(c)")
        }
    }

    func testV9CreatesPerMetricIndex() async throws {
        let store = try await WhoopStore.inMemory()
        let names = try await store.indexNamesForTest(table: "metricSeries")
        XCTAssertTrue(names.contains("idx_metricSeries_device_key_day"),
                      "v9 must create the (deviceId, key, day) index for fast per-metric reads")
    }

    func testExistingTablesStillPresentAfterV9() async throws {
        let store = try await WhoopStore.inMemory()
        let tables = try await store.tableNames()
        for t in ["device", "hrSample", "rrInterval", "event", "battery", "rawBatch",
                  "sleepSession", "dailyMetric", "journal", "workout", "appleDaily"] {
            XCTAssertTrue(tables.contains(t), "v9 must not drop \(t)")
        }
    }

    // MARK: - upsert + read by key + range + ordering

    func testUpsertReadByKeyAndRangeOrdering() async throws {
        let store = try await WhoopStore.inMemory()
        // Insert out of order across two keys.
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-20", key: "restingHr", value: 54),
            MetricPoint(day: "2026-05-01", key: "restingHr", value: 58),
            MetricPoint(day: "2026-05-10", key: "restingHr", value: 56),
            MetricPoint(day: "2026-05-10", key: "recovery", value: 72),
        ], deviceId: "devA")

        let hr = try await store.metricSeries(deviceId: "devA", key: "restingHr",
                                              from: "2026-05-01", to: "2026-05-31")
        XCTAssertEqual(hr.map { $0.day }, ["2026-05-01", "2026-05-10", "2026-05-20"], "day ASC")
        XCTAssertEqual(hr.map { $0.value }, [58, 56, 54])
        XCTAssertEqual(hr.map { $0.key }, ["restingHr", "restingHr", "restingHr"])

        // Range filter (lexicographic compare) + key isolation.
        let ranged = try await store.metricSeries(deviceId: "devA", key: "restingHr",
                                                  from: "2026-05-05", to: "2026-05-15")
        XCTAssertEqual(ranged.map { $0.day }, ["2026-05-10"])

        let rec = try await store.metricSeries(deviceId: "devA", key: "recovery",
                                               from: "2026-05-01", to: "2026-05-31")
        XCTAssertEqual(rec.count, 1)
        XCTAssertEqual(rec[0], MetricPoint(day: "2026-05-10", key: "recovery", value: 72))
    }

    // MARK: - idempotency + conflict-update

    func testIdempotencyAndConflictUpdate() async throws {
        let store = try await WhoopStore.inMemory()
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-10", key: "recovery", value: 60),
        ], deviceId: "devA")

        // Re-upsert same (deviceId, day, key) with a new value → no duplicate, value updated.
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-10", key: "recovery", value: 88),
        ], deviceId: "devA")

        let rows = try await store.metricSeries(deviceId: "devA", key: "recovery",
                                                from: "2026-05-01", to: "2026-05-31")
        XCTAssertEqual(rows.count, 1, "same (deviceId,day,key) must not duplicate")
        XCTAssertEqual(rows[0].value, 88, "conflict must update value in place")
    }

    func testUpsertReturnsChangeCount() async throws {
        let store = try await WhoopStore.inMemory()
        let n = try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-01", key: "steps", value: 9000),
            MetricPoint(day: "2026-05-02", key: "steps", value: 11000),
        ], deviceId: "devA")
        XCTAssertEqual(n, 2)
    }

    func testDeviceIsolation() async throws {
        let store = try await WhoopStore.inMemory()
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-10", key: "steps", value: 1),
        ], deviceId: "devA")
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-10", key: "steps", value: 2),
        ], deviceId: "devB")

        let a = try await store.metricSeries(deviceId: "devA", key: "steps",
                                             from: "2026-05-01", to: "2026-05-31")
        XCTAssertEqual(a.map { $0.value }, [1], "must not bleed devB's row")
        let keys = try await store.metricKeys(deviceId: "devB")
        XCTAssertEqual(keys, ["steps"])
    }

    func testPurgeComputedOutputsPreservesImportedAndUserEditedRows() async throws {
        let store = try await WhoopStore.inMemory()
        let computed = "my-whoop-noop"
        try await store.upsertDailyMetrics([
            DailyMetric(day: "2026-06-01", totalSleepMin: 420, efficiency: 0.9, deepMin: nil,
                        remMin: nil, lightMin: nil, disturbances: nil, restingHr: 50,
                        avgHrv: 60, recovery: 80, strain: 30, exerciseCount: nil),
        ], deviceId: computed)
        try await store.upsertDailyMetrics([
            DailyMetric(day: "2026-06-01", totalSleepMin: nil, efficiency: nil, deepMin: nil,
                        remMin: nil, lightMin: nil, disturbances: nil, restingHr: 55,
                        avgHrv: 45, recovery: nil, strain: nil, exerciseCount: nil),
        ], deviceId: "my-whoop")
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-06-01", key: "sleep_performance", value: 80),
            MetricPoint(day: "2026-06-01", key: "fitness_age", value: 42),
            MetricPoint(day: "2026-06-01", key: "vo2max_est", value: 48),
            MetricPoint(day: "2026-06-01", key: "vitality", value: 75),
            MetricPoint(day: "2026-06-01", key: "body_age", value: 39),
            MetricPoint(day: "2026-06-01", key: "steps_est", value: 8000),
            MetricPoint(day: "2026-06-01", key: "hydration_ml", value: 500),
        ], deviceId: computed)
        try await store.upsertSleepSessions([
            CachedSleepSession(startTs: 1_000, endTs: 5_000, efficiency: 0.9, restingHr: 50,
                               avgHrv: 60, stagesJSON: nil),
            CachedSleepSession(startTs: 7_000, endTs: 9_000, efficiency: 0.8, restingHr: 52,
                               avgHrv: 55, stagesJSON: nil, userEdited: true),
        ], deviceId: computed)
        try await store.upsertWorkouts([
            WorkoutRow(startTs: 1_000, endTs: 2_000, sport: "detected", source: "detected",
                       durationS: 1_000, energyKcal: 100, avgHr: 120, maxHr: 140, strain: 20,
                       distanceM: nil, zonesJSON: nil, notes: nil),
            WorkoutRow(startTs: 3_000, endTs: 4_000, sport: "run", source: "manual",
                       durationS: 1_000, energyKcal: 100, avgHr: 120, maxHr: 140, strain: 20,
                       distanceM: nil, zonesJSON: nil, notes: nil),
        ], deviceId: computed)

        try await store.purgeComputedOutputsForRebuild(deviceId: computed)

        let computedDays = try await store.dailyMetrics(deviceId: computed, from: "2026-01-01", to: "2026-12-31")
        let importedDays = try await store.dailyMetrics(deviceId: "my-whoop", from: "2026-01-01", to: "2026-12-31")
        let computedRest = try await store.metricSeries(deviceId: computed, key: "sleep_performance",
                                                        from: "2026-01-01", to: "2026-12-31")
        let remainingComputedKeys = try await store.metricKeys(deviceId: computed)
        let customSeries = try await store.metricSeries(deviceId: computed, key: "hydration_ml",
                                                        from: "2026-01-01", to: "2026-12-31")
        XCTAssertTrue(computedDays.isEmpty)
        XCTAssertEqual(importedDays.count, 1)
        XCTAssertTrue(computedRest.isEmpty)
        XCTAssertEqual(remainingComputedKeys, ["hydration_ml"])
        XCTAssertEqual(customSeries.count, 1)
        let sessions = try await store.sleepSessions(deviceId: computed, from: 0, to: 10_000, limit: 10)
        XCTAssertEqual(sessions.map(\.startTs), [7_000], "user-edited sessions survive the rebuild purge")
        let workouts = try await store.workouts(deviceId: computed, from: 0, to: 10_000, limit: 10)
        XCTAssertEqual(workouts.map(\.source), ["manual"], "manual workouts survive the rebuild purge")
    }

    func testDeviceDeletionCommitsDurableRebuildMarkerAtomically() async throws {
        let store = try await WhoopStore.inMemory()
        try await store.deleteAllData(deviceId: "my-whoop")
        let firstGeneration = try await store.deviceDeletionRebuildGeneration()
        XCTAssertNotNil(firstGeneration)
        let archiveOwnersAfterDelete = try await store.pendingDeviceDeletionArchiveOwners()
        XCTAssertEqual(archiveOwnersAfterDelete, ["my-whoop"])
        try await store.deleteAllData(deviceId: "my-whoop")
        let secondGeneration = try await store.deviceDeletionRebuildGeneration()
        XCTAssertGreaterThan(secondGeneration ?? 0, firstGeneration ?? 0)
        try await store.completeDeviceDeletionRebuild(generation: firstGeneration!)
        let stillPendingGeneration = try await store.deviceDeletionRebuildGeneration()
        XCTAssertEqual(stillPendingGeneration, secondGeneration)
        try await store.completeDeviceDeletionRebuild(generation: secondGeneration!)
        let clearedGeneration = try await store.deviceDeletionRebuildGeneration()
        XCTAssertNil(clearedGeneration)
        try await store.completeDeviceDeletionArchivePurge(deviceId: "my-whoop")
        let archiveOwnersAfterPurge = try await store.pendingDeviceDeletionArchiveOwners()
        XCTAssertTrue(archiveOwnersAfterPurge.isEmpty)
    }

    // MARK: - distinct metricKeys (sorted)

    func testMetricKeysDistinctAndSorted() async throws {
        let store = try await WhoopStore.inMemory()
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-01", key: "steps", value: 1),
            MetricPoint(day: "2026-05-02", key: "steps", value: 2),     // dup key, different day
            MetricPoint(day: "2026-05-01", key: "recovery", value: 70),
            MetricPoint(day: "2026-05-01", key: "avgHrv", value: 65),
        ], deviceId: "devA")

        let keys = try await store.metricKeys(deviceId: "devA")
        XCTAssertEqual(keys, ["avgHrv", "recovery", "steps"], "distinct + sorted ascending")
    }

    func testMetricKeysEmptyForUnknownDevice() async throws {
        let store = try await WhoopStore.inMemory()
        let keys = try await store.metricKeys(deviceId: "ghost")
        XCTAssertEqual(keys, [])
    }

    // MARK: - metricDays (min/max)

    func testMetricDaysReturnsEarliestAndLatest() async throws {
        let store = try await WhoopStore.inMemory()
        try await store.upsertMetricSeries([
            MetricPoint(day: "2026-05-20", key: "restingHr", value: 54),
            MetricPoint(day: "2026-05-01", key: "restingHr", value: 58),
            MetricPoint(day: "2026-05-10", key: "restingHr", value: 56),
            MetricPoint(day: "2026-06-01", key: "steps", value: 9000),
        ], deviceId: "devA")

        let span = try await store.metricDays(deviceId: "devA", key: "restingHr")
        XCTAssertEqual(span?.earliest, "2026-05-01")
        XCTAssertEqual(span?.latest, "2026-05-20")

        let stepsSpan = try await store.metricDays(deviceId: "devA", key: "steps")
        XCTAssertEqual(stepsSpan?.earliest, "2026-06-01")
        XCTAssertEqual(stepsSpan?.latest, "2026-06-01")
    }

    func testMetricDaysNilWhenAbsent() async throws {
        let store = try await WhoopStore.inMemory()
        let span = try await store.metricDays(deviceId: "devA", key: "missing")
        XCTAssertNil(span)
    }
}
