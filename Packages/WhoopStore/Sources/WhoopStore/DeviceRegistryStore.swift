import Foundation
import GRDB

/// Synchronous GRDB access to the device registry + day-ownership tables. Kept synchronous (its own
/// queue) to mirror the existing store helpers; the app wraps it behind the WhoopStore actor / a
/// @MainActor cache. Enforces invariant I1 (at most one .active) inside setActive's transaction.
///
/// `Sendable`: the only stored property is a GRDB `DatabaseWriter` (a `DatabasePool` in production;
/// the protocol refines `Sendable` and manages its own concurrency), so this thin synchronous wrapper
/// is safe to hand across actor boundaries, e.g. the off-main `IntelligenceEngine.analyzeRecent` scan
/// loop (FIX 1). A cross-module `public` struct doesn't auto-infer `Sendable`, so it's declared here.
///
/// Takes `any DatabaseWriter` (not the concrete `DatabaseQueue`) so it works with the store's
/// `DatabasePool` (#755) AND a plain `DatabaseQueue` (in-memory tests) unchanged: both expose the
/// same synchronous `.read`/`.write` API used below.
public struct DeviceRegistryStore: Sendable {
    let dbQueue: any DatabaseWriter
    public init(dbQueue: any DatabaseWriter) { self.dbQueue = dbQueue }

    public func all() throws -> [PairedDevice] {
        try dbQueue.read { db in
            try Row.fetchAll(db, sql: "SELECT * FROM pairedDevice ORDER BY addedAt ASC").map(Self.decode)
        }
    }

    public func activeDeviceId() throws -> String? {
        try dbQueue.read { db in
            try String.fetchOne(db, sql: "SELECT id FROM pairedDevice WHERE status = 'active' LIMIT 1")
        }
    }

    public func add(_ d: PairedDevice) throws {
        try dbQueue.write { db in
            if Self.isWhoopBLE(d), let peripheralId = d.peripheralId {
                try Self.requireUniqueWhoopPeripheralId(db, peripheralId: peripheralId, excluding: d.id)
            }
            try Self.upsert(db, d)
        }
    }

    /// I1: promoting one device demotes whatever was active, atomically (single write transaction).
    public func setActive(_ id: String) throws {
        try dbQueue.write { db in
            let exists = try Int.fetchOne(db, sql: "SELECT 1 FROM pairedDevice WHERE id = ?", arguments: [id])
            guard exists == 1 else {
                throw NSError(domain: "WhoopStore.DeviceRegistry", code: 3,
                              userInfo: [NSLocalizedDescriptionKey: "The selected device is not registered."])
            }
            try db.execute(sql: "UPDATE pairedDevice SET status = 'paired' WHERE status = 'active'")
            try db.execute(sql: "UPDATE pairedDevice SET status = 'active', lastSeenAt = ? WHERE id = ?",
                           arguments: [Int(Date().timeIntervalSince1970), id])
        }
    }

    public func archive(_ id: String) throws {
        try dbQueue.write { db in
            try db.execute(sql: "UPDATE pairedDevice SET status = 'archived' WHERE id = ?", arguments: [id])
        }
    }

    public func rename(_ id: String, nickname: String?) throws {
        try dbQueue.write { db in
            try db.execute(sql: "UPDATE pairedDevice SET nickname = ? WHERE id = ?", arguments: [nickname, id])
        }
    }

    /// Adopt (or clear) the stable BLE identity for a registry row. `peripheralId` is the
    /// CBPeripheral.identifier.uuidString on iOS/Mac; passing nil un-adopts it.
    public func setPeripheralId(_ id: String, peripheralId: String?) throws {
        try dbQueue.write { db in
            if let peripheralId {
                let target = try Row.fetchOne(db,
                    sql: "SELECT sourceKind, brand FROM pairedDevice WHERE id = ?", arguments: [id])
                guard let target,
                      (target["sourceKind"] as String) == SourceKind.liveBLE.rawValue,
                      (target["brand"] as String).caseInsensitiveCompare("WHOOP") == .orderedSame else {
                    throw NSError(domain: "WhoopStore.DeviceRegistry", code: 2,
                                  userInfo: [NSLocalizedDescriptionKey: "Only a registered WHOOP can own a strap UUID."])
                }
                try Self.requireUniqueWhoopPeripheralId(db, peripheralId: peripheralId, excluding: id)
            }
            try db.execute(sql: "UPDATE pairedDevice SET peripheralId = ? WHERE id = ?",
                           arguments: [peripheralId, id])
        }
    }

    /// Find the registry row that has adopted a given BLE peripheral, if any. Used to map a
    /// connected CBPeripheral back to its `PairedDevice` so multiple straps stay distinct.
    public func device(forPeripheralId peripheralId: String) throws -> PairedDevice? {
        try dbQueue.read { db in
            let matches = try Row.fetchAll(db, sql: "SELECT * FROM pairedDevice WHERE lower(peripheralId) = lower(?)",
                                           arguments: [peripheralId]).map(Self.decode)
            // A peripheral UUID is an ownership key only when exactly one WHOOP row owns it.
            // Returning LIMIT 1 here made stale/duplicate registry rows silently steal samples.
            let whoops = matches.filter {
                $0.sourceKind == .liveBLE
                    && $0.brand.caseInsensitiveCompare("WHOOP") == .orderedSame
                    && $0.status != .archived
            }
            return whoops.count == 1 ? whoops[0] : nil
        }
    }

    /// Resolve the BLE writer for a physical WHOOP. A physical mapping takes priority over a selected
    /// WHOOP ID. An existing but archived or ambiguous mapping fails closed; it must not fall through to
    /// a different active strap. Without a physical mapping, the selected WHOOP is accepted, then a sole
    /// non-archived WHOOP is a safe legacy fallback. Apple Health and generic BLE rows are never writers.
    public func whoopWriterDeviceId(peripheralId: String?, preferredDeviceId: String? = nil) throws -> String? {
        let rows = try all()
        let whoops = rows.filter {
            $0.sourceKind == .liveBLE && $0.brand.caseInsensitiveCompare("WHOOP") == .orderedSame
        }

        if let peripheralId {
            let physicalMatches = whoops.filter {
                $0.peripheralId?.caseInsensitiveCompare(peripheralId) == .orderedSame
            }
            if !physicalMatches.isEmpty {
                let usable = physicalMatches.filter { $0.status != .archived }
                return usable.count == 1 ? usable[0].id : nil
            }
        }

        if let preferredDeviceId,
           let preferred = whoops.first(where: { $0.id == preferredDeviceId && $0.status != .archived }) {
            if let peripheralId, let registeredPeripheralId = preferred.peripheralId,
               registeredPeripheralId.caseInsensitiveCompare(peripheralId) != .orderedSame {
                return nil
            }
            return preferred.id
        }

        let usable = whoops.filter { $0.status != .archived }
        guard usable.count == 1 else { return nil }
        if let peripheralId, let registeredPeripheralId = usable[0].peripheralId,
           registeredPeripheralId.caseInsensitiveCompare(peripheralId) != .orderedSame {
            return nil
        }
        return usable[0].id
    }

    public func activeWhoopDeviceId() throws -> String? {
        try dbQueue.read { db in
            let rows = try Row.fetchAll(db, sql: "SELECT * FROM pairedDevice WHERE status = 'active'")
                .map(Self.decode)
                .filter { $0.sourceKind == .liveBLE && $0.brand.caseInsensitiveCompare("WHOOP") == .orderedSame }
            return rows.count == 1 ? rows[0].id : nil
        }
    }

    /// Permanently delete every recorded sample/derived row belonging to one device, across all
    /// `deviceId`-keyed tables, in a single transaction (all-or-nothing). Discovering the tables from
    /// their schema keeps new device-scoped tables from silently escaping this deletion path. The
    /// `pairedDevice` registry row itself is keyed by `id`, not `deviceId`, so it remains intact; the
    /// caller archives/removes that separately.
    public func deleteAllData(deviceId: String) throws {
        try dbQueue.write { db in
            try db.execute(sql: """
                CREATE TABLE IF NOT EXISTS noopMaintenanceMarker (
                    key TEXT PRIMARY KEY NOT NULL,
                    value TEXT NOT NULL
                )
                """)
            try db.execute(sql: """
                INSERT INTO noopMaintenanceMarker (key, value)
                VALUES ('deviceDeletionCanonicalRebuild', '1')
                ON CONFLICT(key) DO UPDATE SET value = CAST(noopMaintenanceMarker.value AS INTEGER) + 1
                """)
            try db.execute(sql: """
                CREATE TABLE IF NOT EXISTS deviceDeletionArchiveTombstone (
                    deviceId TEXT PRIMARY KEY NOT NULL
                )
                """)
            try Self.deleteDeviceRows(db, deviceId: deviceId)

            // IntelligenceEngine's per-source computed rows use `<source id>-noop`. Purge that
            // sibling too, unless it is also a real registered device id; in that collision case its
            // rows cannot be attributed safely and deleting them could erase another strap's history.
            let computedId = deviceId + "-noop"
            let registered = try Int.fetchOne(db, sql: "SELECT 1 FROM pairedDevice WHERE id = ? LIMIT 1",
                                              arguments: [computedId]) == 1
            if !registered { try Self.deleteDeviceRows(db, deviceId: computedId) }
            // Insert after the generic row purges because the tombstone itself is keyed by deviceId.
            try db.execute(sql: "INSERT OR IGNORE INTO deviceDeletionArchiveTombstone (deviceId) VALUES (?)",
                           arguments: [deviceId])
        }
    }

    private static func deleteDeviceRows(_ db: Database, deviceId: String) throws {
        let tables = try String.fetchAll(db, sql: """
            SELECT name FROM sqlite_master
            WHERE type = 'table' AND name NOT LIKE 'sqlite_%'
            ORDER BY name
            """)
        for table in tables {
            guard try db.columns(in: table).contains(where: { $0.name == "deviceId" }) else { continue }
            let quotedTable = "\"\(table.replacingOccurrences(of: "\"", with: "\"\""))\""
            try db.execute(sql: "DELETE FROM \(quotedTable) WHERE deviceId = ?", arguments: [deviceId])
        }
    }

    // MARK: day ownership
    public struct DayOwner: Equatable { public let deviceId: String; public let locked: Bool }

    public func setDayOwner(day: String, deviceId: String, locked: Bool) throws {
        try dbQueue.write { db in
            try db.execute(sql: """
                INSERT INTO dayOwnership (day, deviceId, locked) VALUES (?, ?, ?)
                ON CONFLICT(day) DO UPDATE SET deviceId = excluded.deviceId, locked = excluded.locked
            """, arguments: [day, deviceId, locked ? 1 : 0])
        }
    }

    public func dayOwner(_ day: String) throws -> DayOwner? {
        try dbQueue.read { db in
            guard let row = try Row.fetchOne(db, sql: "SELECT deviceId, locked FROM dayOwnership WHERE day = ?", arguments: [day])
            else { return nil }
            return DayOwner(deviceId: row["deviceId"], locked: (row["locked"] as Int) == 1)
        }
    }

    // MARK: mapping
    private static func upsert(_ db: Database, _ d: PairedDevice) throws {
        try db.execute(sql: """
            INSERT INTO pairedDevice (id, brand, model, nickname, peripheralId, sourceKind, capabilities, status, addedAt, lastSeenAt)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET brand=excluded.brand, model=excluded.model, nickname=excluded.nickname,
                peripheralId=excluded.peripheralId, sourceKind=excluded.sourceKind, capabilities=excluded.capabilities,
                status=excluded.status, lastSeenAt=excluded.lastSeenAt
        """, arguments: [d.id, d.brand, d.model, d.nickname, d.peripheralId, d.sourceKind.rawValue,
                         d.capabilities.map(\.rawValue).sorted().joined(separator: ","),
                         d.status.rawValue, d.addedAt, d.lastSeenAt])
    }

    private static func decode(_ row: Row) -> PairedDevice {
        let caps = (row["capabilities"] as String).split(separator: ",").compactMap { Metric(rawValue: String($0)) }
        return PairedDevice(id: row["id"], brand: row["brand"], model: row["model"], nickname: row["nickname"],
                            peripheralId: row["peripheralId"],
                            sourceKind: SourceKind(rawValue: row["sourceKind"]) ?? .liveBLE,
                            capabilities: Set(caps), status: DeviceStatus(rawValue: row["status"]) ?? .paired,
                            addedAt: row["addedAt"], lastSeenAt: row["lastSeenAt"])
    }

    private static func isWhoopBLE(_ device: PairedDevice) -> Bool {
        device.sourceKind == .liveBLE && device.brand.caseInsensitiveCompare("WHOOP") == .orderedSame
    }

    /// A physical WHOOP UUID is a unique data-ownership key. Enforce that invariant in the same
    /// transaction as inserts/adoption so a second registry row cannot make writes ambiguous.
    private static func requireUniqueWhoopPeripheralId(_ db: Database,
                                                        peripheralId: String,
                                                        excluding id: String) throws {
        let duplicate = try Row.fetchOne(db, sql: """
            SELECT id FROM pairedDevice
            WHERE lower(peripheralId) = lower(?) AND id != ?
              AND sourceKind = 'liveBLE' AND lower(brand) = 'whoop'
            LIMIT 1
            """, arguments: [peripheralId, id])
        guard duplicate == nil else {
            throw NSError(domain: "WhoopStore.DeviceRegistry", code: 1,
                          userInfo: [NSLocalizedDescriptionKey: "This WHOOP strap is already registered."])
        }
    }
}
