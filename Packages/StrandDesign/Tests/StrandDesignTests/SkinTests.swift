import XCTest
@testable import StrandDesign

final class SkinTests: XCTestCase {
    func testLitMarks() {
        XCTAssertEqual(SkinMarks.lit(0, of: 48), 0)
        XCTAssertEqual(SkinMarks.lit(.nan, of: 48), 0)
        XCTAssertEqual(SkinMarks.lit(0.001, of: 48), 1)
        XCTAssertEqual(SkinMarks.lit(0.5, of: 48), 24)
        XCTAssertEqual(SkinMarks.lit(0.999, of: 48), 47)
        XCTAssertEqual(SkinMarks.lit(1.2, of: 48), 48)
    }

    func testSheetFollowsTheClock() {
        XCTAssertEqual([0, 4, 5, 7, 15, 18, 20, 23].map(SkinSheet.init(hour:)),
                       [.night, .night, .dawn, .day, .afternoon, .dusk, .night, .night])
    }
}
