import XCTest
@testable import StrandDesign

final class TrendShapingTests: XCTestCase {
    private let cal: Calendar = {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!; c.firstWeekday = 2; return c
    }()
    private func day(_ n: Int, _ v: Double = 1) -> TrendPoint {
        TrendPoint(date: Date(timeIntervalSince1970: 1_700_000_000 + Double(n) * 86_400), value: v)
    }

    func testTwoMissedDaysBreakTheLine_oneDoesNot() {
        // Days 0,1,2 then 4 (one missed) then 7 (two missed) then 8.
        let runs = TrendShaping.segments([0, 1, 2, 4, 7, 8].map { day($0) }, gapFactor: TrendShaping.defaultGapFactor)
        XCTAssertEqual(runs, [0, 0, 0, 0, 1, 1])
    }

    func testALoneReadingAfterALongGapIsItsOwnRun() {
        let runs = TrendShaping.segments([0, 1, 2, 3, 120].map { day($0) }, gapFactor: TrendShaping.defaultGapFactor)
        XCTAssertEqual(runs, [0, 0, 0, 0, 1])
    }

    func testAMonthOfDaysIsLeftAlone() {
        let pts = (0..<30).map { day($0, Double($0)) }
        let out = TrendShaping.bucketed(pts, calendar: cal)
        XCTAssertNil(out.unit)
        XCTAssertEqual(out.points.count, 30)
    }

    func testALongDailyHistoryBecomesWeeklyMeans() {
        let pts = (0..<180).map { day($0, Double($0 % 7)) }
        let out = TrendShaping.bucketed(pts, calendar: cal)
        XCTAssertEqual(out.unit, .weekOfYear)
        XCTAssertLessThanOrEqual(out.points.count, 27)
        // A full week of 0...6 averages 3.
        XCTAssertEqual(out.points[5].value, 3, accuracy: 0.0001)
        XCTAssertEqual(out.points.map(\.date), out.points.map(\.date).sorted())
    }

    func testPastTwoYearsItBecomesMonthlyMeans() {
        let out = TrendShaping.bucketed((0..<800).map { day($0) }, calendar: cal)
        XCTAssertEqual(out.unit, .month)
        XCTAssertLessThanOrEqual(out.points.count, 28)
    }

    func testIntradaySeriesIsNeverBucketed() {
        let pts = (0..<5000).map { TrendPoint(date: Date(timeIntervalSince1970: Double($0) * 3600), value: 1) }
        XCTAssertNil(TrendShaping.bucketed(pts, calendar: cal).unit)
    }
}
