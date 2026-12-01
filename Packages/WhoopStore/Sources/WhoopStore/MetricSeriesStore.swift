import Foundation
import GRDB

// MARK: - v9 cache: generic long-format metric store
// The substrate for a metric explorer. Where MetricsCache / JournalWorkoutAppleCache use a
// WIDE column-per-metric layout (one table per source, typed nullable columns), this is the
// TALL/EAV counterpart: one row per (deviceId, day, key) with a single REAL `value`. Any scalar
// metric — whatever its origin — can be projected into this one table and read back uniformly by
// key, so the explorer can list/compare metrics without knowing each source's schema.
// Mirrors the established pattern exactly: Codable struct, idempotent ON CONFLICT upsert keyed by
// natural key, range-read accessors, all GRDB work via the actor's syncWrite/syncRead helpers.

/// One point in the long-format metric store. Natural key (deviceId, day, key).
public struct MetricPoint: Equatable, Codable, Sendable {
    public let day: String           // YYYY-MM-DD
    public let key: String           // metric identifier, e.g. "restingHr", "steps", "recovery"
    public let value: Double
    public init(day: String, key: String, value: Double) {
        self.day = day; self.key = key; self.value = value
    }
}

extension WhoopStore {

    /// Clear only NOOP-owned projections before a full source-owner rebuild. Raw/imported tables and
    /// user-edited sleep sessions are preserved; daily metrics, detected sleep and detected workouts
    /// are regenerated from the surviving raw owners by IntelligenceEngine.
    public func purgeComputedOutputsForRebuild(deviceId: String) async throws {
        try syncWrite { db in
            let collision = try Int.fetchOne(db, sql: "SELECT 1 FROM pairedDevice WHERE id = ? LIMIT 1",
                                             arguments: [deviceId]) == 1
            guard !collision else {
                throw NSError(domain: "WhoopStore.DeviceDeletion", code: 1,
                              userInfo: [NSLocalizedDescriptionKey: "Computed output id collides with a registered device."])
            }
            try db.execute(sql: "DELETE FROM dailyMetric WHERE deviceId = ?", arguments: [deviceId])
            try db.execute(sql: """
                DELETE FROM metricSeries WHERE deviceId = ? AND key IN
                    ('sleep_performance', 'fitness_age', 'vo2max_est', 'vitality', 'body_age', 'steps_est')
                """, arguments: [deviceId])
            try db.execute(sql: "DELETE FROM sleepSession WHERE deviceId = ? AND userEdited = 0",
                           arguments: [deviceId])
            try db.execute(sql: "DELETE FROM workout WHERE deviceId = ? AND source = 'detected'",
                           arguments: [deviceId])
        }
    }

    public func deviceDeletionRebuildGeneration() async throws -> Int? {
        try syncRead { db in
            guard try db.tableExists("noopMaintenanceMarker"),
                  let value = try String.fetchOne(db, sql: "SELECT value FROM noopMaintenanceMarker WHERE key = ?",
                                                  arguments: ["deviceDeletionCanonicalRebuild"]) else { return nil }
            return Int(value)
        }
    }

    public func completeDeviceDeletionRebuild(generation: Int) async throws {
        try syncWrite { db in
            guard try db.tableExists("noopMaintenanceMarker") else { return }
            try db.execute(sql: "DELETE FROM noopMaintenanceMarker WHERE key = ? AND value = ?",
                           arguments: ["deviceDeletionCanonicalRebuild", String(generation)])
        }
    }

    public func pendingDeviceDeletionArchiveOwners() async throws -> [String] {
        try syncRead { db in
            guard try db.tableExists("deviceDeletionArchiveTombstone") else { return [] }
            return try String.fetchAll(db, sql: "SELECT deviceId FROM deviceDeletionArchiveTombstone ORDER BY deviceId")
        }
    }

    public func completeDeviceDeletionArchivePurge(deviceId: String) async throws {
        try syncWrite { db in
            guard try db.tableExists("deviceDeletionArchiveTombstone") else { return }
            try db.execute(sql: "DELETE FROM deviceDeletionArchiveTombstone WHERE deviceId = ?", arguments: [deviceId])
        }
    }

    // MARK: - Upsert (idempotent by natural key; latest value wins on conflict)

    /// Upsert metric points. Natural key (deviceId, day, key). Returns rows changed.
    /// Idempotent: re-upserting the same (deviceId, day, key) updates `value` in place rather than
    /// creating a duplicate.
    @discardableResult
    public func upsertMetricSeries(_ rows: [MetricPoint], deviceId: String) async throws -> Int {
        try syncWrite { db in
            var n = 0
            for r in rows {
                try db.execute(sql: """
                    INSERT INTO metricSeries
                        (deviceId, day, key, value)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT(deviceId, day, key) DO UPDATE SET
                        value = excluded.value
                    """, arguments: [deviceId, r.day, r.key, r.value])
                n += db.changesCount
            }
            return n
        }
    }

    // MARK: - Reads

    /// Points for a single `key` on days in [from, to] (lexicographic YYYY-MM-DD compare),
    /// oldest day first. Served index-only by idx_metricSeries_device_key_day.
    public func metricSeries(deviceId: String, key: String, from: String, to: String) async throws -> [MetricPoint] {
        try syncRead { db in
            try Row.fetchAll(db, sql: """
                SELECT day, key, value FROM metricSeries
                WHERE deviceId = ? AND key = ? AND day >= ? AND day <= ?
                ORDER BY day ASC
                """, arguments: [deviceId, key, from, to])
                .map { MetricPoint(day: $0["day"], key: $0["key"], value: $0["value"]) }
        }
    }

    /// Distinct metric keys present for a device, sorted ascending.
    public func metricKeys(deviceId: String) async throws -> [String] {
        try syncRead { db in
            try String.fetchAll(db, sql: """
                SELECT DISTINCT key FROM metricSeries
                WHERE deviceId = ?
                ORDER BY key ASC
                """, arguments: [deviceId])
        }
    }

    /// Earliest and latest day for a given metric `key`, or nil if the key has no points.
    public func metricDays(deviceId: String, key: String) async throws -> (earliest: String, latest: String)? {
        try syncRead { db in
            guard let row = try Row.fetchOne(db, sql: """
                SELECT MIN(day) AS earliest, MAX(day) AS latest FROM metricSeries
                WHERE deviceId = ? AND key = ?
                """, arguments: [deviceId, key]),
                let earliest: String = row["earliest"],
                let latest: String = row["latest"]
            else { return nil }
            return (earliest, latest)
        }
    }
}
