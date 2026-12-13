#if !os(watchOS)
import XCTest
@testable import StrandDesign

final class YearHeatStripTests: XCTestCase {
    private func day(_ key: String) -> RecoveryDay {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd"
        return RecoveryDay(date: f.date(from: key)!, score: 50)
    }

    func testMissingMondayStartsANewColumn() {
        // Sun 6 Dec 2026, no Mon 7, then Tue 8: the Tuesday belongs to the next week's column.
        let weeks = YearHeatStrip.buildWeeks(from: [day("2026-12-06"), day("2026-12-08")])
        XCTAssertEqual(weeks.count, 2)
        XCTAssertNotNil(weeks[0].cells[6])
        XCTAssertNotNil(weeks[1].cells[1])
        // The missing Monday is an empty day, not a hole.
        XCTAssertNotNil(weeks[1].cells[0])
        XCTAssertNil(weeks[1].cells[0]?.score)
    }

    func testMonthNamesAndOneColumnTail() {
        // November gets one column before December starts, so it has no room for a name.
        let weeks = YearHeatStrip.buildWeeks(from: [day("2026-11-23"), day("2026-11-30"), day("2026-12-01"), day("2027-01-04")])
        // Fri 1 Jan falls in the week of Mon 28 Dec, a day with no entry: the name goes on that column.
        XCTAssertEqual(weeks.map(\.monthLabel), [nil, "Dec", nil, nil, nil, "Jan", nil])
    }
}
#endif
