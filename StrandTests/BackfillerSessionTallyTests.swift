import XCTest
import Dispatch
@testable import Strand
import WhoopProtocol
import WhoopStore

/// Pins the success-side observability the log forensics flagged as the blind spot (#150): NOOP logged
/// FAILURES (decoded-to-0) but never SUCCESSES, so a strap log couldn't tell a banking strap from a
/// broken one. These cover the pure tally + summary helpers that drive the new
/// "Backfill: session persisted N rows (M with motion) across K night(s)" line.
final class BackfillerSessionTallyTests: XCTestCase {

    func testBackfillProtocolWritesBLEEvidenceThroughWhoopStoreWitness() async throws {
        let backing = try await WhoopStore.inMemory()
        let ordinaryWriter: StoreWriting = backing
        _ = try await ordinaryWriter.insert(Streams(hr: [HRSample(ts: 499, bpm: 60)]), deviceId: "strap")
        let ordinaryInputHasNoBLEProof = try await backing.bleEvidenceMatches(
            deviceId: "strap", stream: "hr", from: 499, to: 499,
            samples: [(ts: 499, payloadKey: "60")])
        XCTAssertFalse(ordinaryInputHasNoBLEProof)

        let writer: BackfillStoreWriting = backing
        _ = try await writer.insertBLEObserved(Streams(hr: [HRSample(ts: 500, bpm: 61)]), deviceId: "strap")
        let proven = try await backing.bleEvidenceMatches(
            deviceId: "strap", stream: "hr", from: 500, to: 500,
            samples: [(ts: 500, payloadKey: "61")])
        XCTAssertTrue(proven)
    }

    // rows = biometric streams only (HR, R-R, SpO2, skin-temp, resp, gravity) — battery/events are
    // housekeeping, NOT biometric history, so they must not inflate the count. motion = gravity.
    func testChunkTallySumsBiometricRowsAndGravityOnly() {
        let counts = (hr: 10, rr: 4, events: 99, battery: 7, spo2: 3, skinTemp: 2, resp: 1, gravity: 5)
        let tally = Backfiller.chunkTally(counts: counts, timestamps: [])
        XCTAssertEqual(tally.rows, 10 + 4 + 3 + 2 + 1 + 5)   // 25 — events(99)/battery(7) excluded
        XCTAssertEqual(tally.motion, 5)
        XCTAssertTrue(tally.nights.isEmpty)
    }

    // nights collapse timestamps to distinct day-keys (ts / 86400), so a chunk spanning a day boundary
    // counts two nights and same-day samples count once.
    func testChunkTallyNightsAreDistinctDayKeys() {
        let day0 = 1_700_000_000
        let sameDay = day0 + 3_600
        let nextDay = day0 + 86_400
        let tally = Backfiller.chunkTally(counts: (0, 0, 0, 0, 0, 0, 0, 0), timestamps: [day0, sameDay, nextDay])
        XCTAssertEqual(tally.nights, Set([day0 / 86_400, nextDay / 86_400]))
        XCTAssertEqual(tally.nights.count, 2)
    }

    // The summary stays SILENT when nothing persisted, so a console-only / caught-up session doesn't
    // claim a false success — the existing empty-banking diagnostics speak for that case instead.
    func testSessionSummaryNilWhenNoRows() {
        XCTAssertNil(Backfiller.sessionSummaryLine(rows: 0, motion: 0, skinTemp: 0, nights: 0))
    }

    func testSessionSummaryFormat() {
        XCTAssertEqual(
            Backfiller.sessionSummaryLine(rows: 240, motion: 180, skinTemp: 12, nights: 3),
            "Backfill: session persisted 240 rows (180 with motion, 12 skin-temp) across 3 night(s).")
    }

    // #727: a strap banking HR/RR-only records (no DSP sleep block) persists rows but ZERO skin-temp,
    // so the line surfaces that 0 and "skin temp never appears" reports are self-diagnosing from the log.
    func testSessionSummaryShowsZeroSkinTemp() {
        XCTAssertEqual(
            Backfiller.sessionSummaryLine(rows: 872, motion: 172, skinTemp: 0, nights: 1),
            "Backfill: session persisted 872 rows (172 with motion, 0 skin-temp) across 1 night(s).")
    }

    // #783: trim=0xFFFFFFFF on a fresh run that banked NOTHING means "no banked history": the genuine
    // clock/charge guidance with the "fully charge it" hint.
    func testNoCursorLineNoRowsGivesNoHistoryGuidance() {
        let line = Backfiller.noCursorLine(rowsPersisted: 0)
        XCTAssertTrue(line.contains("no banked history to offload"))
        XCTAssertTrue(line.contains("fully charge it"))
    }

    // #783: trim=0xFFFFFFFF AFTER the auto-continuation has already persisted rows means "caught up",
    // NOT "no history". It must NOT emit the scary fully-charge guidance (that falsely alarmed users
    // whose strap had just synced fine).
    func testNoCursorLineAfterRowsGivesCaughtUpLine() {
        let line = Backfiller.noCursorLine(rowsPersisted: 240)
        XCTAssertTrue(line.contains("reached the end of available history"))
        XCTAssertTrue(line.contains("240 row(s)"))
        XCTAssertFalse(line.contains("no banked history"))
        XCTAssertFalse(line.contains("fully charge"))
    }

    // No em-dash leaks into either branch (project hard rule).
    func testNoCursorLineHasNoEmDash() {
        XCTAssertFalse(Backfiller.noCursorLine(rowsPersisted: 0).contains("\u{2014}"))
        XCTAssertFalse(Backfiller.noCursorLine(rowsPersisted: 5).contains("\u{2014}"))
    }

    // MARK: - #773 corrupt future-RTC detection

    // A genuine offload is PAST-dated; a past timestamp is never flagged.
    func testFutureRtcNotFlaggedForPastDate() {
        let now = 1_700_000_000
        XCTAssertFalse(Backfiller.isCorruptFutureRtc(endUnix: now - 86_400, wallNowUnix: now))
        XCTAssertFalse(Backfiller.isCorruptFutureRtc(endUnix: now, wallNowUnix: now))
    }

    // Ordinary forward skew under the 1-day tolerance is NOT a corrupt clock (no false alarm).
    func testFutureRtcToleratesSmallSkew() {
        let now = 1_700_000_000
        XCTAssertFalse(Backfiller.isCorruptFutureRtc(endUnix: now + 3_600, wallNowUnix: now))
        // Exactly at the tolerance boundary is still OK (strictly greater trips it).
        XCTAssertFalse(Backfiller.isCorruptFutureRtc(endUnix: now + Backfiller.futureRtcToleranceSeconds, wallNowUnix: now))
    }

    // A date days into the future can only be a corrupt strap RTC, so it's flagged.
    func testFutureRtcFlaggedForFarFutureDate() {
        let now = 1_700_000_000
        XCTAssertTrue(Backfiller.isCorruptFutureRtc(endUnix: now + 10 * 86_400, wallNowUnix: now))
    }

    // The recovery hint names the cause + the fix and reports the days-ahead, with no em-dash.
    func testFutureRtcLineWording() {
        let now = 1_700_000_000
        let line = Backfiller.futureRtcLine(endUnix: now + 10 * 86_400, wallNowUnix: now)
        XCTAssertTrue(line.contains("10 day(s) in the FUTURE"))
        XCTAssertTrue(line.contains("clock (RTC) is corrupt"))
        XCTAssertTrue(line.contains("Fully charge"))
        XCTAssertFalse(line.contains("\u{2014}"))
    }

    // MARK: - #1 records-bearing 0xFFFFFFFF END must NOT false-alarm "no banked history"

    /// A store that forwards the real decoded counts so the session tally reflects rows that genuinely
    /// landed (the v25 record frames below each decode to one gravity sample).
    private final class TallyStore: BackfillStoreWriting {
        var insertCount = 0
        @discardableResult
        func insert(_ streams: Streams, deviceId: String) async throws
            -> (hr: Int, rr: Int, events: Int, battery: Int,
                spo2: Int, skinTemp: Int, resp: Int, gravity: Int) {
            insertCount += 1
            (streams.hr.count, streams.rr.count, 0, 0,
             streams.spo2.count, streams.skinTemp.count, streams.resp.count, streams.gravity.count)
        }
        func enqueueRawBatch(_ meta: RawBatchMeta, frames: [[UInt8]]) async throws {}
        func setCursor(_ name: String, _ value: Int) async throws {}
        func cursor(_ name: String) async throws -> Int? { nil }
    }

    private final class ActivatingBStore: BackfillStoreWriting {
        let activateB: () -> Void
        var insertedOwners: [String] = []
        var cursors: [Int] = []
        init(activateB: @escaping () -> Void) { self.activateB = activateB }
        func insert(_ streams: Streams, deviceId: String) async throws
            -> (hr: Int, rr: Int, events: Int, battery: Int, spo2: Int, skinTemp: Int, resp: Int, gravity: Int) {
            insertedOwners.append(deviceId)
            activateB() // deterministically change source while A's chunk is suspended in its store write
            return (streams.hr.count, streams.rr.count, 0, 0, streams.spo2.count,
                    streams.skinTemp.count, streams.resp.count, streams.gravity.count)
        }
        func enqueueRawBatch(_ meta: RawBatchMeta, frames: [[UInt8]]) async throws {}
        func setCursor(_ name: String, _ value: Int) async throws { cursors.append(value) }
        func cursor(_ name: String) async throws -> Int? { nil }
    }

    private func hexBytes(_ s: String) -> [UInt8] {
        var out = [UInt8](); out.reserveCapacity(s.count / 2); var i = s.startIndex
        while i < s.endIndex { let j = s.index(i, offsetBy: 2)
            out.append(UInt8(s[i..<j], radix: 16)!); i = j }
        return out
    }

    /// Three REAL WHOOP 4.0 v25 records (84 B, 1 Hz); each retro-decodes to one gravity sample. Reused
    /// from RawHistoryArchiveReplayTests so the chunk genuinely persists rows this END.
    private var v25RecordFrames: [[UInt8]] {
        [
            "aa50000c2f190013390000140d2b6a4075010068a2010032fdbcfd98fdd3fdccfd47ffb00366064f073e06c103d3016cffa2fc87fa2ffae5fdbe03140675060c0510012dff1bfec0018f3c500500010068dc8f44",
            "aa50000c2f190014390000150d2b6a487001003ab301008dfd6afdaffda9fdaffd68fddbfb0dfc09fd77fe89fe62febffec9fe91ff0bff81ff5fff3e00d600790078ff3dff4bff801d553c5005010000d7c016b3",
            "aa50000c2f190015390000160d2b6a586b01006d8f0100a3ff94ffc4ffbcffbeff22004a009400cb0048005d006b004400d700130115013301f20088001d0031ffd9fe5eff75ff0048933c50050001008bdf2c2c",
        ].map(hexBytes)
    }

    /// Build a real WHOOP4 HISTORY_END frame (type 49, cmd 2) carrying the given trim. Payload layout is
    /// unix(4) + subsec(2) + unk0(4) + trim(4), matching the metadata post-hook (HistoricalMetaTests).
    private func historyEndFrame(trim: UInt32, unix: UInt32 = 1_700_000_000) -> [UInt8] {
        func le32(_ v: UInt32) -> [UInt8] {
            [UInt8(v & 0xFF), UInt8((v >> 8) & 0xFF), UInt8((v >> 16) & 0xFF), UInt8((v >> 24) & 0xFF)]
        }
        let payload = le32(unix) + [0, 0] + le32(0) + le32(trim)
        return frameFromPayload(payload, type: 49, seq: 0, cmd: 2)
    }

    /// #1: a bad-clock/flash strap can emit records on the SAME no-cursor (0xFFFFFFFF) END. Before the
    /// fix the no-cursor gate read sessionRowsPersisted at the TOP of finishChunk, before this END's own
    /// rows were tallied, so it logged the alarming "no banked history, fully charge it" line even though
    /// the END had just delivered rows. After the relocation it sees those rows and logs the neutral
    /// caught-up line instead.
    @MainActor func testRecordsBearingNoCursorEndDoesNotFalseAlarm() async {
        var lines: [String] = []
        let backfiller = Backfiller(
            store: TallyStore(),
            deviceId: "test",
            ackTrim: { _, _ in },
            log: { lines.append($0) })
        backfiller.begin(family: .whoop4)
        for f in v25RecordFrames { await backfiller.ingest(f) }     // records arrive on the open chunk
        await backfiller.ingest(historyEndFrame(trim: 0xFFFFFFFF))  // ...then a no-cursor END carrying them

        XCTAssertTrue(backfiller.sessionRowsPersisted > 0, "the v25 records must have persisted rows")
        let joined = lines.joined(separator: "\n")
        XCTAssertFalse(joined.contains("no banked history to offload"),
                       "a records-bearing 0xFFFFFFFF END must NOT emit the false no-history alarm")
        XCTAssertFalse(joined.contains("fully charge it"))
        XCTAssertTrue(joined.contains("reached the end of available history"),
                      "it should log the neutral caught-up line instead")
    }

    /// #1 (the critical other half): a genuinely empty session (a 0xFFFFFFFF END with no accumulated
    /// records, so zero rows persisted) STILL emits the real no-history guidance. The relocation must not
    /// silence the legitimate case.
    @MainActor func testTrulyEmptyNoCursorEndStillWarnsNoHistory() async {
        var lines: [String] = []
        let backfiller = Backfiller(
            store: TallyStore(),
            deviceId: "test",
            ackTrim: { _, _ in },
            log: { lines.append($0) })
        backfiller.begin(family: .whoop4)
        await backfiller.ingest(historyEndFrame(trim: 0xFFFFFFFF))  // no records this session

        XCTAssertEqual(backfiller.sessionRowsPersisted, 0)
        let joined = lines.joined(separator: "\n")
        XCTAssertTrue(joined.contains("no banked history to offload"),
                      "a truly-empty no-cursor session must still warn the strap has no banked history")
        XCTAssertTrue(joined.contains("fully charge it"))
    }

    @MainActor func testActivationBWhileAChunkAwaitsStorePreventsAChunkAck() async {
        var acknowledgements: [UInt32] = []
        var backfiller: Backfiller!
        let store = ActivatingBStore {
            backfiller.deviceId = "whoop-b"
            backfiller.invalidateSession()
            backfiller.begin(family: .whoop4)
        }
        backfiller = Backfiller(store: store, deviceId: "whoop-a", ackTrim: { trim, _ in acknowledgements.append(trim) })
        backfiller.begin(family: .whoop4)
        for frame in v25RecordFrames { await backfiller.ingest(frame) }
        await backfiller.ingest(historyEndFrame(trim: 1234))

        XCTAssertEqual(store.insertedOwners, ["whoop-a"], "the suspended chunk remains owned by A")
        XCTAssertTrue(store.cursors.isEmpty, "invalidated A must not advance the shared trim cursor")
        XCTAssertTrue(acknowledgements.isEmpty, "a delayed ACK from A must not reach the newly active B link")
        XCTAssertTrue(backfiller.isBackfilling, "the new B session remains active after A's suspended insert returns")
    }

    @MainActor func testInvalidatedChunkDoesNotInsertAfterDetachedDecodeReturns() async {
        let decodeStarted = expectation(description: "detached decode started")
        let releaseDecode = DispatchSemaphore(value: 0)
        let store = TallyStore()
        var acknowledgements: [UInt32] = []
        let backfiller = Backfiller(
            store: store,
            deviceId: "whoop-a",
            ackTrim: { trim, _ in acknowledgements.append(trim) },
            extract: { _, _, _, _, _ in
                decodeStarted.fulfill()
                _ = releaseDecode.wait(timeout: .now() + 3)
                return .empty
            })
        backfiller.begin(family: .whoop4)
        for frame in v25RecordFrames { await backfiller.ingest(frame) }
        let endTask = Task { await backfiller.ingest(historyEndFrame(trim: 88)) }
        await fulfillment(of: [decodeStarted], timeout: 1)

        backfiller.invalidateSession()
        releaseDecode.signal()
        await endTask.value

        XCTAssertEqual(store.insertCount, 0, "a purged owner must not be recreated by a detached decode")
        XCTAssertTrue(acknowledgements.isEmpty, "an invalidated chunk must not trim strap history")
    }
}
