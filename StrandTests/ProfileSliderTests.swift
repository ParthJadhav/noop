import XCTest
@testable import Strand

final class ProfileSliderTests: XCTestCase {
    func testSnapsToTheNearestStepInsideTheRange() {
        XCTAssertEqual(snapToStep(74.6, step: 0.5, range: 30...250), 74.5, accuracy: 1e-9)
        XCTAssertEqual(snapToStep(29, step: 0.5, range: 30...250), 30, accuracy: 1e-9)
        XCTAssertEqual(snapToStep(251, step: 0.5, range: 30...250), 250, accuracy: 1e-9)
        // 75 kg is 165.35 lb: in imperial it lands on a whole pound.
        XCTAssertEqual(UnitFormatter.massFromKilograms(snapToStep(75, step: 0.45359237, range: 30...250), system: .imperial),
                       "165.0 lb")
    }
}
