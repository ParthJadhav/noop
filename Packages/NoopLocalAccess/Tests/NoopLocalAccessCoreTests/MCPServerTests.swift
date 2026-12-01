import XCTest
import GRDB
@testable import NoopLocalAccessCore

final class MCPServerTests: XCTestCase {
    func testInitializeIncludesReadOnlyInstructionsForCodex() throws {
        let server = NoopMCPServer(configuration: LocalAccessConfiguration(databasePath: "/unused"))
        let response = try XCTUnwrap(try server.handle(RPCRequest(id: .int(1), method: "initialize", params: nil)))
        let result = try XCTUnwrap(response.objectValue?["result"]?.objectValue)

        XCTAssertEqual(result["protocolVersion"], .string(noopLocalAccessProtocolVersion))
        XCTAssertTrue(result["instructions"]?.stringValue?.contains("read-only") == true)
        XCTAssertTrue(result["instructions"]?.stringValue?.contains("do not diagnose") == true)
    }

    func testToolsAreAnnotatedReadOnly() throws {
        let tools = try XCTUnwrap(toolsList().objectValue?["tools"])
        guard case .array(let values) = tools else {
            return XCTFail("Expected tools array")
        }

        XCTAssertFalse(values.isEmpty)
        for tool in values {
            let annotations = try XCTUnwrap(tool.objectValue?["annotations"]?.objectValue)
            XCTAssertEqual(annotations["readOnlyHint"], .bool(true))
            XCTAssertEqual(annotations["openWorldHint"], .bool(false))
        }
    }

    func testMetricSeriesUsesComputedFallbackForMissingImportedDay() throws {
        let url = try TemporaryDatabase.seeded()
        let server = NoopMCPServer(configuration: LocalAccessConfiguration(databasePath: url.path))
        let response = try XCTUnwrap(try server.handle(RPCRequest(
            id: .int(2),
            method: "tools/call",
            params: .object([
                "name": .string("metric_series"),
                "arguments": .object([
                    "key": .string("hrv"),
                    "from_day": .string("2026-06-10"),
                    "to_day": .string("2026-06-11"),
                ]),
            ])
        )))

        let structured = try XCTUnwrap(response.objectValue?["result"]?.objectValue?["structuredContent"]?.objectValue)
        XCTAssertEqual(structured["returned"], .int(2))
        guard case .array(let points) = structured["points"] else {
            return XCTFail("Expected points array")
        }
        XCTAssertEqual(points.compactMap { $0.objectValue?["source"]?.stringValue }, ["my-whoop", "my-whoop-noop"])
    }

    func testMetricCatalogIncludesHydrationSeriesAndSource() throws {
        let catalog = try XCTUnwrap(NoopDataAccess.metricCatalog().objectValue)
        guard case .array(let keys) = catalog["keys"] else {
            return XCTFail("Expected metric keys")
        }
        XCTAssertTrue(keys.contains(.string("hydration")))
        let sources = try XCTUnwrap(catalog["sources"]?.objectValue)
        XCTAssertEqual(sources["hydration"], .string("hydration"))
    }

    func testMetricSeriesReadsHydrationFromExplicitSource() throws {
        let url = try TemporaryDatabase.seeded()
        let writer = try DatabaseQueue(path: url.path)
        try writer.write { db in
            try db.execute(sql: """
                INSERT INTO metricSeries(deviceId, day, key, value)
                VALUES ('hydration', '2026-06-11', 'hydration', 1250)
                """)
        }
        let server = NoopMCPServer(configuration: LocalAccessConfiguration(databasePath: url.path))
        let response = try XCTUnwrap(try server.handle(RPCRequest(
            id: .int(3),
            method: "tools/call",
            params: .object([
                "name": .string("metric_series"),
                "arguments": .object([
                    "key": .string("hydration"),
                    "source": .string("hydration"),
                    "from_day": .string("2026-06-11"),
                    "to_day": .string("2026-06-11"),
                ]),
            ])
        )))

        let structured = try XCTUnwrap(response.objectValue?[
            "result"]?.objectValue?["structuredContent"]?.objectValue)
        guard case .array(let points) = structured["points"] else {
            return XCTFail("Expected hydration points")
        }
        XCTAssertEqual(points.first?.objectValue?["value"], .double(1250))
        XCTAssertEqual(points.first?.objectValue?["source"], .string("hydration"))
    }

    func testHrvResolutionKeepsRMSSDAndAppleHealthSDNNSeparate() throws {
        let url = try TemporaryDatabase.seeded()
        let data = try NoopDataAccess.open(configuration: LocalAccessConfiguration(databasePath: url.path))

        let rmssd = try XCTUnwrap(data.metricSeries(
            key: "hrv", source: "my-whoop", days: 4000,
            fromDay: "2026-06-10", toDay: "2026-06-11", limit: 20
        ).objectValue)
        let sdnn = try XCTUnwrap(data.metricSeries(
            key: "hrv_sdnn", source: "my-whoop", days: 4000,
            fromDay: "2026-06-10", toDay: "2026-06-11", limit: 20
        ).objectValue)

        let rmssdResolution = try XCTUnwrap(rmssd["resolution"]?.objectValue)
        guard case .array(let rmssdCandidates) = rmssdResolution["candidates"] else {
            return XCTFail("Expected RMSSD resolution candidates")
        }
        XCTAssertFalse(rmssdCandidates.contains { $0.objectValue?["source"] == .string("apple-health") })
        XCTAssertEqual(rmssd["metric"]?.objectValue?["method"], .string("RMSSD"))
        guard case .array(let rmssdPoints) = rmssd["points"] else {
            return XCTFail("Expected RMSSD points")
        }
        XCTAssertTrue(rmssdPoints.allSatisfy { $0.objectValue?["method"] == .string("RMSSD") && $0.objectValue?["unit"] == .string("ms") })

        let sdnnResolution = try XCTUnwrap(sdnn["resolution"]?.objectValue)
        guard case .array(let sdnnCandidates) = sdnnResolution["candidates"] else {
            return XCTFail("Expected SDNN resolution candidates")
        }
        XCTAssertTrue(sdnnCandidates.contains { $0.objectValue?["source"] == .string("apple-health") && $0.objectValue?["method"] == .string("SDNN") })
        XCTAssertEqual(sdnn["metric"]?.objectValue?["method"], .string("SDNN"))
        guard case .array(let sdnnPoints) = sdnn["points"] else {
            return XCTFail("Expected SDNN points")
        }
        XCTAssertTrue(sdnnPoints.contains { $0.objectValue?["source"] == .string("apple-health") && $0.objectValue?["method"] == .string("SDNN") && $0.objectValue?["unit"] == .string("ms") })

        let catalog = try XCTUnwrap(NoopDataAccess.metricCatalog().objectValue)
        XCTAssertEqual(catalog["metricDefinitions"]?.objectValue?["hrv"]?.objectValue?["method"], .string("RMSSD (WHOOP/Oura); no Apple Health SDNN fill-in"))
        XCTAssertEqual(catalog["metricDefinitions"]?.objectValue?["hrv_sdnn"]?.objectValue?["method"], .string("SDNN (Apple Health HealthKit)"))
        XCTAssertTrue(catalog["resolutionRule"]?.stringValue?.contains("No HRV conversion") == true)
    }

    func testWorkoutSummaryKeepsCrossSourceTotalsSeparate() throws {
        let url = try TemporaryDatabase.seeded()
        let writer = try DatabaseQueue(path: url.path)
        let end = Int(Date().timeIntervalSince1970)
        let start = end - 1800
        try writer.write { db in
            try db.execute(sql: """
                INSERT INTO workout(deviceId, startTs, endTs, sport, source, durationS, energyKcal, strain)
                VALUES
                    ('my-whoop', ?, ?, 'Running', 'whoop', 1800, 250, 8),
                    ('apple-health', ?, ?, 'Running', 'apple-health', 1800, 230, NULL)
                """, arguments: [start, end, start, end])
        }
        let data = try NoopDataAccess.open(configuration: LocalAccessConfiguration(databasePath: url.path))
        let summary = try XCTUnwrap(data.workoutSummary(days: 2).objectValue)

        XCTAssertEqual(summary["globalTotalsAvailable"], .bool(false))
        XCTAssertEqual(summary["totalDurationMin"], .null)
        guard case .array(let sourceSummaries) = summary["sourceSummaries"] else {
            return XCTFail("Expected per-source workout summaries")
        }
        XCTAssertEqual(sourceSummaries.count, 2)
        XCTAssertTrue(sourceSummaries.contains { $0.objectValue?["source"] == .string("my-whoop") })
        XCTAssertTrue(sourceSummaries.contains { $0.objectValue?["source"] == .string("apple-health") })
    }
}
