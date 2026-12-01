import XCTest
@testable import Strand
import WhoopProtocol
import WhoopStore

/// `RawHistoryArchive.replay` re-decodes the durable reject archive through the CURRENT decoder and
/// inserts whatever now decodes — the only path by which already-acked banked history backfills after
/// a newly-landed layout (e.g. WHOOP 4.0 v25). These are three REAL v25 records a pre-v25 build had
/// archived as undecodable; under the current decoder each yields a gravity sample.
final class RawHistoryArchiveReplayTests: XCTestCase {
    private actor AsyncTestLatch {
        private var opened = false
        private var waiters: [CheckedContinuation<Void, Never>] = []
        func wait() async {
            if opened { return }
            await withCheckedContinuation { waiters.append($0) }
        }
        func open() {
            opened = true
            waiters.forEach { $0.resume() }
            waiters.removeAll()
        }
    }

    private actor AsyncTestFlag {
        private(set) var value = false
        func set() { value = true }
    }


    /// Minimal BackfillStoreWriting that only records how many gravity samples were handed to insert.
    private final class CaptureStore: BackfillStoreWriting {
        private(set) var insertedGravity = 0
        private(set) var insertedDeviceIds: [String] = []
        @discardableResult
        func insert(_ streams: Streams, deviceId: String) async throws
            -> (hr: Int, rr: Int, events: Int, battery: Int,
                spo2: Int, skinTemp: Int, resp: Int, gravity: Int) {
            insertedGravity += streams.gravity.count
            insertedDeviceIds.append(deviceId)
            return (0, 0, 0, 0, 0, 0, 0, streams.gravity.count)
        }
        func enqueueRawBatch(_ meta: RawBatchMeta, frames: [[UInt8]]) async throws {}
        func setCursor(_ name: String, _ value: Int) async throws {}
        func cursor(_ name: String) async throws -> Int? { nil }
    }

    /// A store whose insert always fails — stands in for a transient DB error during replay. (#152)
    private final class ThrowingStore: BackfillStoreWriting {
        struct Boom: Error {}
        func insert(_ streams: Streams, deviceId: String) async throws
            -> (hr: Int, rr: Int, events: Int, battery: Int,
                spo2: Int, skinTemp: Int, resp: Int, gravity: Int) { throw Boom() }
        func enqueueRawBatch(_ meta: RawBatchMeta, frames: [[UInt8]]) async throws {}
        func setCursor(_ name: String, _ value: Int) async throws {}
        func cursor(_ name: String) async throws -> Int? { nil }
    }

    private func bytes(_ s: String) -> [UInt8] {
        var out = [UInt8](); out.reserveCapacity(s.count / 2); var i = s.startIndex
        while i < s.endIndex { let j = s.index(i, offsetBy: 2)
            out.append(UInt8(s[i..<j], radix: 16)!); i = j }
        return out
    }

    func testReplayDecodesArchivedV25IntoGravityRows() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let archive = RawHistoryArchive(directory: dir)
        // Real WHOOP 4.0 v25 records (84 B each, 1 Hz) — undecodable on pre-v25 builds.
        let frames = [
            "aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44",
            "aa50000c2f190014390000150d2b6a487001003ab301008dfd6afdaffda9fdaffd68fddbfb0dfc09fd77fe89fe62febffec9fe91ff0bff81ff5fff3e00d600790078ff3dff4bff801d553c5005010000d7c016b3",
            "aa50000c2f190015390000160d2b6a586b01006d8f0100a3ff94ffc4ffbcffbeff22004a009400cb0048005d006b004400d700130115013301f20088001d0031ffd9fe5eff75ff0048933c50050001008bdf2c2c",
        ].map(bytes)

        // Archive durably, then confirm read-back + replay recover gravity.
        if case .failed = archive.archive(frames, trim: 70476, family: .whoop4, deviceId: "test") {
            return XCTFail("archive write should not fail")
        }
        XCTAssertEqual(archive.readAll().count, 3, "every archived line should read back")

        let store = CaptureStore()
        let rows = try await archive.replay(into: store)
        XCTAssertEqual(rows, 3, "all three v25 records should retro-decode to a gravity sample")
        XCTAssertEqual(store.insertedGravity, 3, "decoded gravity should be forwarded to the store")
        XCTAssertEqual(store.insertedDeviceIds, ["test"])
    }

    func testReplayUsesRecordedOwnersAndSkipsLegacyLinesWithoutProvenance() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-owner-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let archive = RawHistoryArchive(directory: dir)
        let frame = bytes("aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44")
        _ = archive.archive([frame], trim: 70476, family: .whoop4, deviceId: "whoop-a")
        _ = archive.archive([frame], trim: 70477, family: .whoop4, deviceId: "my-whoop")
        let legacyLine = "{\"capturedAtMs\":1,\"trim\":1,\"family\":\"whoop4\",\"frameHex\":\"\(frame.map { String(format: "%02x", $0) }.joined())\"}\n"
        let handle = try FileHandle(forWritingTo: archive.fileURL)
        try handle.seekToEnd()
        try handle.write(contentsOf: Data(legacyLine.utf8))
        try handle.close()

        let store = CaptureStore()
        let rows = try await archive.replay(into: store)
        XCTAssertEqual(rows, 2)
        XCTAssertEqual(Set(store.insertedDeviceIds), ["whoop-a", "my-whoop"])
        XCTAssertEqual(store.insertedGravity, 2, "the unowned legacy line must not be replayed")
    }

    func testReplayExcludesOwnersWithPendingDeletionTombstones() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-tombstone-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let archive = RawHistoryArchive(directory: dir)
        let frame = bytes("aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44")
        _ = archive.archive([frame], trim: 1, family: .whoop4, deviceId: "deleted-owner")
        _ = archive.archive([frame], trim: 2, family: .whoop4, deviceId: "surviving-owner")

        let store = CaptureStore()
        let rows = try await archive.replay(into: store, excludingDeviceIds: ["deleted-owner"])
        XCTAssertEqual(rows, 1)
        XCTAssertEqual(store.insertedDeviceIds, ["surviving-owner"])
    }

    func testRemoveErasesOnlyMatchingOwnerAndPreservesLegacyLines() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-remove-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let archive = RawHistoryArchive(directory: dir)
        let frame = bytes("aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44")
        _ = archive.archive([frame], trim: 1, family: .whoop4, deviceId: "whoop-a")
        _ = archive.archive([frame], trim: 2, family: .whoop4, deviceId: "whoop-b")
        let legacyLine = "{\"capturedAtMs\":1,\"trim\":3,\"family\":\"whoop4\",\"frameHex\":\"\(frame.map { String(format: "%02x", $0) }.joined())\"}\n"
        let handle = try FileHandle(forWritingTo: archive.fileURL)
        try handle.seekToEnd()
        try handle.write(contentsOf: Data(legacyLine.utf8))
        try handle.close()

        try archive.remove(deviceId: "whoop-a")

        XCTAssertEqual(archive.readAll().count, 2)
        let store = CaptureStore()
        _ = try await archive.replay(into: store)
        XCTAssertEqual(store.insertedDeviceIds, ["whoop-b"], "only the remaining identified owner should replay")

        if case .ownerPurged = archive.archive([frame], trim: 4, family: .whoop4, deviceId: "whoop-a") {
            // The late callback cannot resurrect raw data after the purge.
        } else {
            XCTFail("a late archive callback for a deleted source must be suppressed")
        }
        XCTAssertEqual(archive.readAll().count, 2)

        archive.allow(deviceId: "whoop-a")
        if case .written = archive.archive([frame], trim: 5, family: .whoop4, deviceId: "whoop-a") {
            // Explicit source reactivation permits new archive data.
        } else {
            XCTFail("reactivating a source should allow new archive records")
        }
        XCTAssertEqual(archive.readAll().count, 3)
    }

    func testExclusiveArchiveOperationSerializesUntilAsyncWorkFinishes() async {
        let firstEntered = expectation(description: "first exclusive operation entered")
        let secondAttempted = expectation(description: "second exclusive operation attempted")
        let latch = AsyncTestLatch()
        let secondEntered = AsyncTestFlag()

        let replay = Task {
            await RawHistoryArchive.withExclusiveOperation {
                firstEntered.fulfill()
                await latch.wait() // models replay awaiting SQLite inserts
            }
        }
        await fulfillment(of: [firstEntered], timeout: 1)

        let deletion = Task {
            await RawHistoryArchive.withExclusiveOperation {
                secondAttempted.fulfill()
                await secondEntered.set()
            }
        }
        await fulfillment(of: [secondAttempted], timeout: 1)
        try? await Task.sleep(nanoseconds: 50_000_000)
        let enteredBeforeRelease = await secondEntered.value
        XCTAssertFalse(enteredBeforeRelease, "delete must wait until replay's async work completes")

        await latch.open()
        await replay.value
        await deletion.value
        let enteredAfterRelease = await secondEntered.value
        XCTAssertTrue(enteredAfterRelease)
    }

    func testReplayOnEmptyArchiveIsNoOp() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-empty-\(UUID().uuidString)", isDirectory: true)
        let archive = RawHistoryArchive(directory: dir)
        XCTAssertEqual(archive.readAll().count, 0)
        let rows = try await archive.replay(into: CaptureStore())
        XCTAssertEqual(rows, 0)
    }

    /// A failed store insert must PROPAGATE, not be swallowed — that's what lets bootstrapStore keep
    /// the replay gate un-advanced so these records (only copy: the archive) retry next launch. (#152)
    func testReplayThrowsWhenStoreFailsSoGateCanHold() async throws {
        let dir = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("noop-replay-throw-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let archive = RawHistoryArchive(directory: dir)
        let frame = bytes("aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44")
        if case .failed = archive.archive([frame], trim: 70476, family: .whoop4, deviceId: "test") {
            return XCTFail("archive write should not fail")
        }

        do {
            _ = try await archive.replay(into: ThrowingStore())
            XCTFail("replay must rethrow a store-insert failure")
        } catch is ThrowingStore.Boom {
            // expected — bootstrapStore's catch leaves the gate un-advanced.
        }
    }
}
