import XCTest
@testable import Strand

final class DeviceDeletionRebuildTests: XCTestCase {
    func testQueuedFullHistoryRebuildSurvivesAnInFlightRecentPass() {
        XCTAssertEqual(IntelligenceEngine.mergedForcedAnalysisWidth(21, 4_000), 4_000)
        XCTAssertEqual(IntelligenceEngine.mergedForcedAnalysisWidth(4_000, 21), 4_000)
        XCTAssertEqual(IntelligenceEngine.mergedForcedAnalysisWidth(nil, 21), 21)
    }
}
