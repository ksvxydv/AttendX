import BunkMathShared
import XCTest
@testable import BunkMath

final class SharedDomainBridgeTests: XCTestCase {

    func testNoClassesStanding() {
        let summary = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: 0,
            absentUnits: 0,
            excusedUnits: 0,
            cancelledUnits: 3,
            targetPercent: 75
        )

        XCTAssertEqual(summary.totalCountedUnits, 0)
        XCTAssertNil(summary.percentageHundredths)
        XCTAssertTrue(summary.isOnTrack)
        XCTAssertTrue(summary.standing is AttendanceStandingNoClasses)
    }

    func testExactSeventyFivePercentBoundaryIsSafeWithZeroBuffer() {
        let summary = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: 3,
            absentUnits: 1,
            excusedUnits: 0,
            cancelledUnits: 0,
            targetPercent: 75
        )

        XCTAssertEqual(summary.percentageHundredths?.intValue, 7500)
        XCTAssertTrue(summary.isOnTrack)
        guard let safe = summary.standing as? AttendanceStandingSafe else {
            return XCTFail("Expected AttendanceStandingSafe, got \(summary.standing)")
        }
        XCTAssertEqual(safe.canSkipUnits, 0)
    }

    func testJustBelowThresholdUsesExactIntegerArithmetic() {
        let summary = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: 7499,
            absentUnits: 2501,
            excusedUnits: 0,
            cancelledUnits: 0,
            targetPercent: 75
        )

        XCTAssertEqual(summary.percentageHundredths?.intValue, 7499)
        XCTAssertFalse(summary.isOnTrack)
        guard let mustAttend = summary.standing as? AttendanceStandingMustAttend else {
            return XCTFail("Expected AttendanceStandingMustAttend, got \(summary.standing)")
        }
        XCTAssertEqual(mustAttend.mustAttendUnits, 4)
    }

    func testBufferCalculationAtEightyPercent() {
        let snapshot = SharedDomainBridge.calculate(
            presentUnits: 24,
            absentUnits: 6,
            targetPercent: 75
        )

        XCTAssertEqual(snapshot.percentageHundredths, 8000)
        XCTAssertEqual(snapshot.formattedPercentage, "80%")
        XCTAssertTrue(snapshot.isOnTrack)
        XCTAssertEqual(snapshot.standing, .safe(canSkipUnits: 2))
    }

    func testRecoverySimulationReachesThresholdExactly() {
        let current = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: 16,
            absentUnits: 8,
            excusedUnits: 0,
            cancelledUnits: 0,
            targetPercent: 75
        )

        XCTAssertEqual(current.percentageHundredths?.intValue, 6666)
        guard let mustAttend = current.standing as? AttendanceStandingMustAttend else {
            return XCTFail("Expected AttendanceStandingMustAttend, got \(current.standing)")
        }
        XCTAssertEqual(mustAttend.mustAttendUnits, 8)

        let recovered = AttendanceSimulator.shared.simulate(
            current: current,
            attendClasses: 8,
            skipClasses: 0,
            unitsPerClass: 1
        )

        XCTAssertEqual(recovered.simulated.percentageHundredths?.intValue, 7500)
        XCTAssertTrue(recovered.simulated.isOnTrack)
        XCTAssertEqual(recovered.bufferRemainingUnits, 0)
        XCTAssertEqual(recovered.recoveryNeededUnits, 0)
        XCTAssertTrue(recovered.isPossibleToRecover)
    }

    func testThemeManagerPersistsModeInUserDefaults() {
        let suiteName = "io.github.ksvxydv.bunkmath.tests.\(UUID().uuidString)"
        guard let defaults = UserDefaults(suiteName: suiteName) else {
            return XCTFail("Could not create test UserDefaults suite")
        }
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let initial = MainActor.assumeIsolated {
            let manager = ThemeManager(defaults: defaults)
            XCTAssertEqual(manager.mode, .system)
            manager.mode = .dark
            return manager.mode
        }
        XCTAssertEqual(initial, .dark)

        let reloaded = MainActor.assumeIsolated {
            ThemeManager(defaults: defaults).mode
        }
        XCTAssertEqual(reloaded, .dark)
    }
}
