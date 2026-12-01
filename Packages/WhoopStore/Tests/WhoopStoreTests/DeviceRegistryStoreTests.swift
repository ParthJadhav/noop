import XCTest
import GRDB
@testable import WhoopStore

final class DeviceRegistryStoreTests: XCTestCase {
    private func makeDB() throws -> DatabaseQueue {
        let dbq = try DatabaseQueue()
        try WhoopStore.makeMigrator().migrate(dbq)   // applies through v15, seeds 'my-whoop' active
        return dbq
    }

    func testSeededWhoopIsActive() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let devices = try store.all()
        XCTAssertEqual(devices.count, 1)
        XCTAssertEqual(devices.first?.id, "my-whoop")
        XCTAssertEqual(try store.activeDeviceId(), "my-whoop")
    }

    func testSetActiveEnforcesSingleActive() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.add(PairedDevice(id: "polar-1", brand: "Polar", model: "H10", sourceKind: .liveBLE,
                                   capabilities: [.hr, .hrv], status: .paired, addedAt: 1, lastSeenAt: 1))
        try store.setActive("polar-1")
        XCTAssertEqual(try store.activeDeviceId(), "polar-1")
        let statuses = Dictionary(uniqueKeysWithValues: try store.all().map { ($0.id, $0.status) })
        XCTAssertEqual(statuses["polar-1"], .active)
        XCTAssertEqual(statuses["my-whoop"], .paired)   // the previously-active device was demoted
        XCTAssertEqual(try store.all().filter { $0.status == .active }.count, 1)  // I1
    }

    func testArchiveKeepsRowAndClearsActive() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.archive("my-whoop")
        XCTAssertEqual(try store.all().first?.status, .archived)   // I4: row kept
        XCTAssertNil(try store.activeDeviceId())
    }

    func testSeededWhoopHasNilPeripheralId() throws {
        // v16 applies cleanly: the seeded my-whoop row exists with peripheralId nil (it connects to
        // "any WHOOP" today; it adopts its peripheral id later).
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let seeded = try store.all().first
        XCTAssertEqual(seeded?.id, "my-whoop")
        XCTAssertNil(seeded?.peripheralId)
    }

    func testPeripheralIdRoundTripsThroughAddAndAll() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let pid = "8E1A2B3C-4D5E-6F70-8192-A3B4C5D6E7F8"
        try store.add(PairedDevice(id: "whoop-\(pid)", brand: "WHOOP", model: "WHOOP 5.0",
                                   peripheralId: pid, sourceKind: .liveBLE,
                                   capabilities: [.hr, .hrv], status: .paired, addedAt: 10, lastSeenAt: 10))
        let fetched = try store.all().first { $0.id == "whoop-\(pid)" }
        XCTAssertEqual(fetched?.peripheralId, pid)
    }

    func testSetPeripheralIdUpdatesIt() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        XCTAssertNil(try store.all().first { $0.id == "my-whoop" }?.peripheralId)
        let pid = "11111111-2222-3333-4444-555555555555"
        try store.setPeripheralId("my-whoop", peripheralId: pid)
        XCTAssertEqual(try store.all().first { $0.id == "my-whoop" }?.peripheralId, pid)
        // passing nil un-adopts it
        try store.setPeripheralId("my-whoop", peripheralId: nil)
        XCTAssertNil(try store.all().first { $0.id == "my-whoop" }?.peripheralId)
    }

    func testDeviceForPeripheralIdFindsIt() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let pid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
        XCTAssertNil(try store.device(forPeripheralId: pid))   // none adopted yet
        try store.setPeripheralId("my-whoop", peripheralId: pid)
        XCTAssertEqual(try store.device(forPeripheralId: pid)?.id, "my-whoop")
        XCTAssertNil(try store.device(forPeripheralId: "no-such-peripheral"))
    }

    func testPeripheralResolutionExcludesAppleHealthAndRequiresOneWhoop() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let uuid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
        try store.add(PairedDevice(id: "apple-health", brand: "Apple", model: "Watch",
                                   peripheralId: uuid, sourceKind: .liveAppleWatch,
                                   capabilities: [.hr], status: .active, addedAt: 1, lastSeenAt: 1))
        XCTAssertNil(try store.device(forPeripheralId: uuid))
        try store.add(PairedDevice(id: "whoop-a", brand: "WHOOP", model: "WHOOP 5.0",
                                   peripheralId: uuid, sourceKind: .liveBLE,
                                   capabilities: [.hr], status: .paired, addedAt: 2, lastSeenAt: 2))
        XCTAssertEqual(try store.device(forPeripheralId: uuid)?.id, "whoop-a")
        try store.add(PairedDevice(id: "whoop-b", brand: "WHOOP", model: "WHOOP 4.0",
                                   peripheralId: uuid, sourceKind: .liveBLE,
                                   capabilities: [.hr], status: .paired, addedAt: 3, lastSeenAt: 3))
        XCTAssertNil(try store.device(forPeripheralId: uuid))
    }

    func testActiveWhoopResolutionNeverSelectsAppleHealth() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.add(PairedDevice(id: "apple-health", brand: "Apple", model: "Watch",
                                   sourceKind: .liveAppleWatch, capabilities: [.hr], status: .active,
                                   addedAt: 1, lastSeenAt: 1))
        try store.setActive("apple-health")
        XCTAssertNil(try store.activeWhoopDeviceId())
    }

    func testWhoopWriterUsesPhysicalOwnerEvenWhenAppleHealthIsActive() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let uuid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
        try store.add(PairedDevice(id: "apple-health", brand: "Apple", model: "Watch",
                                   sourceKind: .liveAppleWatch, capabilities: [.hr], status: .active,
                                   addedAt: 1, lastSeenAt: 1))
        try store.setActive("apple-health")
        try store.add(PairedDevice(id: "whoop-b", brand: "WHOOP", model: "WHOOP 5.0",
                                   peripheralId: uuid, sourceKind: .liveBLE,
                                   capabilities: [.hr], status: .paired, addedAt: 2, lastSeenAt: 2))

        XCTAssertEqual(try store.whoopWriterDeviceId(peripheralId: uuid), "whoop-b")
    }

    func testWhoopWriterFailsClosedForAmbiguousOrArchivedPhysicalOwner() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let uuid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
        try store.add(PairedDevice(id: "whoop-a", brand: "WHOOP", model: "WHOOP 4.0",
                                   peripheralId: uuid, sourceKind: .liveBLE,
                                   capabilities: [.hr], status: .paired, addedAt: 1, lastSeenAt: 1))
        try store.add(PairedDevice(id: "whoop-b", brand: "WHOOP", model: "WHOOP 5.0",
                                   peripheralId: uuid, sourceKind: .liveBLE,
                                   capabilities: [.hr], status: .paired, addedAt: 2, lastSeenAt: 2))
        XCTAssertNil(try store.whoopWriterDeviceId(peripheralId: uuid, preferredDeviceId: "my-whoop"))

        try store.archive("whoop-b")
        try store.archive("whoop-a")
        XCTAssertNil(try store.device(forPeripheralId: uuid))
        XCTAssertNil(try store.whoopWriterDeviceId(peripheralId: uuid, preferredDeviceId: "my-whoop"))
    }

    func testWhoopWriterUsesSoleLegacyRowWhenAppleHealthIsActive() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.add(PairedDevice(id: "apple-health", brand: "Apple", model: "Watch",
                                   sourceKind: .liveAppleWatch, capabilities: [.hr], status: .active,
                                   addedAt: 1, lastSeenAt: 1))
        try store.setActive("apple-health")

        XCTAssertEqual(try store.whoopWriterDeviceId(peripheralId: "UNMAPPED-PERIPHERAL"), "my-whoop")
    }

    func testWhoopWriterDoesNotFallbackToActiveRowBoundToAnotherPeripheral() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let registered = "11111111-2222-3333-4444-555555555555"
        let connected = "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE"
        try store.setPeripheralId("my-whoop", peripheralId: registered)
        try store.add(PairedDevice(id: "apple-health", brand: "Apple", model: "Watch",
                                   sourceKind: .liveAppleWatch, capabilities: [.hr], status: .paired,
                                   addedAt: 2, lastSeenAt: 2))
        try store.setActive("apple-health")

        XCTAssertNil(try store.whoopWriterDeviceId(peripheralId: connected),
                     "a sole registered WHOOP cannot own notifications from a different physical UUID")
    }

    func testWhoopPeripheralOwnershipIsUniqueAcrossAddAndAdoption() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        let uuid = "ABCDEF01-2345-6789-ABCD-EF0123456789"
        try store.setPeripheralId("my-whoop", peripheralId: uuid)

        XCTAssertThrowsError(try store.add(PairedDevice(id: "whoop-\(uuid)", brand: "WHOOP",
                                                         model: "WHOOP 5.0", peripheralId: uuid,
                                                         sourceKind: .liveBLE, capabilities: [.hr],
                                                         status: .paired, addedAt: 2, lastSeenAt: 2)))
        try store.add(PairedDevice(id: "whoop-other", brand: "WHOOP", model: "WHOOP 4.0",
                                   sourceKind: .liveBLE, capabilities: [.hr], status: .paired,
                                   addedAt: 3, lastSeenAt: 3))
        XCTAssertThrowsError(try store.setPeripheralId("whoop-other", peripheralId: uuid))
        XCTAssertEqual(try store.device(forPeripheralId: uuid)?.id, "my-whoop")
    }

    func testActivatingUnknownDeviceDoesNotDemoteCurrentOwner() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.setActive("my-whoop")

        XCTAssertThrowsError(try store.setActive("not-registered"))
        XCTAssertEqual(try store.activeDeviceId(), "my-whoop")
    }

    // ah-delete (#616): deleteAllData(deviceId: "apple-health") clears every row stored under the
    // Apple-Health source across the deviceId-keyed tables, while leaving another device's rows untouched.
    func testDeleteAllDataClearsOnlyTheTargetDevicesRows() throws {
        let dbq = try makeDB()
        let store = DeviceRegistryStore(dbQueue: dbq)

        // Seed apple-health + my-whoop rows in the normal device-scoped tables and the previously
        // omitted raw/sleep-state/live-session tables.
        try dbq.write { db in
            for dev in ["apple-health", "my-whoop"] {
                try db.execute(sql: "INSERT INTO appleDaily (deviceId, day, steps) VALUES (?, ?, ?)",
                               arguments: [dev, "2026-06-15", 1234])
                try db.execute(sql: "INSERT INTO metricSeries (deviceId, day, key, value) VALUES (?, ?, ?, ?)",
                               arguments: [dev, "2026-06-15", "steps", 1234.0])
                try db.execute(sql: "INSERT INTO sleepStateSample (deviceId, ts, state) VALUES (?, ?, ?)",
                               arguments: [dev, 1_781_481_600, 2])
                try db.execute(sql: """
                    INSERT INTO rawBatch
                        (batchId, deviceId, capturedAt, deviceClockRef, wallClockRef, startTs, endTs,
                         frameCount, byteSize, framesBlob)
                    VALUES (?, ?, 1, 1, 1, 1, 2, 1, 1, X'01')
                    """, arguments: ["batch-\(dev)", dev])
                try db.execute(sql: """
                    INSERT INTO liveSession (deviceId, startTs, floorBpm, ceilingBpm, hrSource)
                    VALUES (?, 1, 90, 130, 'whoop')
                    """, arguments: [dev])
                try db.execute(sql: """
                    INSERT INTO labMarker (id, deviceId, markerKey, category, day, takenAt, unit, source)
                    VALUES (?, ?, 'ferritin', 'blood', '2026-06-15', 1, 'ug/L', 'manual')
                    """, arguments: ["marker-\(dev)", dev])
            }
        }

        func count(_ table: String, _ deviceId: String) throws -> Int {
            try dbq.read { db in
                try Int.fetchOne(db, sql: "SELECT COUNT(*) FROM \(table) WHERE deviceId = ?",
                                 arguments: [deviceId]) ?? 0
            }
        }

        // Both devices start with a row in each table.
        XCTAssertEqual(try count("appleDaily", "apple-health"), 1)
        XCTAssertEqual(try count("metricSeries", "apple-health"), 1)
        XCTAssertEqual(try count("sleepStateSample", "apple-health"), 1)
        XCTAssertEqual(try count("rawBatch", "apple-health"), 1)
        XCTAssertEqual(try count("liveSession", "apple-health"), 1)
        XCTAssertEqual(try count("labMarker", "apple-health"), 1)
        XCTAssertEqual(try count("appleDaily", "my-whoop"), 1)

        try store.deleteAllData(deviceId: "apple-health")

        // The apple-health rows are gone everywhere; my-whoop's rows survive.
        XCTAssertEqual(try count("appleDaily", "apple-health"), 0)
        XCTAssertEqual(try count("metricSeries", "apple-health"), 0)
        XCTAssertEqual(try count("sleepStateSample", "apple-health"), 0)
        XCTAssertEqual(try count("rawBatch", "apple-health"), 0)
        XCTAssertEqual(try count("liveSession", "apple-health"), 0)
        XCTAssertEqual(try count("labMarker", "apple-health"), 0)
        XCTAssertEqual(try count("appleDaily", "my-whoop"), 1)
        XCTAssertEqual(try count("metricSeries", "my-whoop"), 1)

        // The registry row itself is never touched by a delete-data op (the seeded my-whoop remains).
        XCTAssertEqual(try store.all().count, 1)
        XCTAssertEqual(try store.activeDeviceId(), "my-whoop")
    }

    func testDeleteAllDataAlsoPurgesSourceComputedSiblingAndPreservesOtherStrap() throws {
        let dbq = try makeDB()
        let store = DeviceRegistryStore(dbQueue: dbq)
        try dbq.write { db in
            for id in ["whoop-a", "whoop-b", "whoop-a-noop", "whoop-b-noop"] {
                try db.execute(sql: "INSERT INTO dailyMetric (deviceId, day, recovery) VALUES (?, '2026-06-15', 70)",
                               arguments: [id])
            }
        }

        try store.deleteAllData(deviceId: "whoop-a")

        let remaining = try dbq.read { db in
            try String.fetchAll(db, sql: "SELECT deviceId FROM dailyMetric ORDER BY deviceId")
        }
        XCTAssertEqual(remaining, ["whoop-b", "whoop-b-noop"])
    }

    func testDeleteAllDataLeavesAmbiguousComputedSiblingWhenItIsARegisteredDevice() throws {
        let dbq = try makeDB()
        let store = DeviceRegistryStore(dbQueue: dbq)
        try dbq.write { db in
            try db.execute(sql: "INSERT INTO pairedDevice (id, brand, model, sourceKind, capabilities, status, addedAt, lastSeenAt) VALUES ('whoop-a-noop', 'WHOOP', 'WHOOP 5.0', 'liveBLE', 'hr', 'paired', 2, 2)")
            for id in ["whoop-a", "whoop-a-noop"] {
                try db.execute(sql: "INSERT INTO dailyMetric (deviceId, day, recovery) VALUES (?, '2026-06-15', 70)",
                               arguments: [id])
            }
        }

        try store.deleteAllData(deviceId: "whoop-a")

        let remaining = try dbq.read { db in
            try String.fetchAll(db, sql: "SELECT deviceId FROM dailyMetric ORDER BY deviceId")
        }
        XCTAssertEqual(remaining, ["whoop-a-noop"])
    }

    func testDayOwnershipUpsertAndRead() throws {
        let store = DeviceRegistryStore(dbQueue: try makeDB())
        try store.setDayOwner(day: "2026-06-15", deviceId: "my-whoop", locked: true)
        XCTAssertEqual(try store.dayOwner("2026-06-15")?.deviceId, "my-whoop")
        XCTAssertEqual(try store.dayOwner("2026-06-15")?.locked, true)
        XCTAssertNil(try store.dayOwner("2000-01-01"))
        // upsert: re-writing the same day replaces the owner + locked flag (no duplicate row)
        try store.setDayOwner(day: "2026-06-15", deviceId: "polar-1", locked: false)
        XCTAssertEqual(try store.dayOwner("2026-06-15")?.deviceId, "polar-1")
        XCTAssertEqual(try store.dayOwner("2026-06-15")?.locked, false)
    }
}
