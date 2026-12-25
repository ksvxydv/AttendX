import XCTest
@testable import BunkMath

final class TodayStateAnimationsTests: XCTestCase {
    func testResolveNoClassesWhenEmpty() {
        XCTAssertEqual(
            TodayIllustrationState.resolve(scheduledStatuses: [], extraStatuses: []),
            .noClasses
        )
    }

    func testResolveAllCancelled() {
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.cancelled, .cancelled],
                extraStatuses: []
            ),
            .allCancelled
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.cancelled],
                extraStatuses: [.cancelled]
            ),
            .allCancelled
        )
    }

    func testResolveAllAttendedWithPresentExcusedAndCancelled() {
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.present, .present],
                extraStatuses: []
            ),
            .allAttended
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.present, .cancelled],
                extraStatuses: []
            ),
            .allAttended
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.excused],
                extraStatuses: []
            ),
            .allAttended
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [],
                extraStatuses: [.present]
            ),
            .allAttended
        )
    }

    func testResolveAllMissedWithAbsentAndCancelled() {
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.absent, .absent],
                extraStatuses: []
            ),
            .allMissed
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.absent, .cancelled],
                extraStatuses: []
            ),
            .allMissed
        )
        XCTAssertEqual(
            TodayIllustrationState.resolve(
                scheduledStatuses: [],
                extraStatuses: [.absent]
            ),
            .allMissed
        )
    }

    func testResolveNilForPartialOrMixedStates() {
        // Remaining unmarked scheduled slot
        XCTAssertNil(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.present, nil],
                extraStatuses: []
            )
        )
        // Mixed present and absent
        XCTAssertNil(
            TodayIllustrationState.resolve(
                scheduledStatuses: [.present, .absent],
                extraStatuses: []
            )
        )
        // All unmarked
        XCTAssertNil(
            TodayIllustrationState.resolve(
                scheduledStatuses: [nil, nil],
                extraStatuses: []
            )
        )
        // Unmarked scheduled slot even when extra class is present
        XCTAssertNil(
            TodayIllustrationState.resolve(
                scheduledStatuses: [nil],
                extraStatuses: [.present]
            )
        )
    }

    func testNoClassesSubtitleOverrides() {
        XCTAssertEqual(
            TodayIllustrationState.noClasses.subtitle(hasSubjects: false, isHoliday: false),
            "Add subjects and timetable slots to see your daily classes."
        )
        XCTAssertEqual(
            TodayIllustrationState.noClasses.subtitle(hasSubjects: true, isHoliday: true),
            "Enjoy your holiday! Use Extra Class for makeup sessions."
        )
        XCTAssertEqual(
            TodayIllustrationState.noClasses.subtitle(hasSubjects: true, isHoliday: false),
            "Enjoy your free day!"
        )
        XCTAssertEqual(
            TodayIllustrationState.allAttended.subtitle(hasSubjects: false, isHoliday: true),
            "Keep the streak going!"
        )
    }

    func testAnimationPhaseHelpersStayNormalized() {
        XCTAssertEqual(TodayAnimationMath.orbitalPhase(elapsed: 0, period: 12), 0, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.orbitalPhase(elapsed: 6, period: 12), 0.5, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.orbitalPhase(elapsed: 15, period: 12), 0.25, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.orbitalPhase(elapsed: -3, period: 12), 0.75, accuracy: 0.0001)

        XCTAssertEqual(TodayAnimationMath.breathPhase(elapsed: 0, halfCycle: 3.2), 0, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.breathPhase(elapsed: 3.2, halfCycle: 3.2), 1, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.breathPhase(elapsed: 6.4, halfCycle: 3.2), 0, accuracy: 0.0001)

        XCTAssertEqual(TodayAnimationMath.orbitalGlowPulse(elapsed: 0, halfCycle: 2.8), 0.7, accuracy: 0.0001)
        XCTAssertEqual(TodayAnimationMath.orbitalGlowPulse(elapsed: 2.8, halfCycle: 2.8), 1.0, accuracy: 0.0001)
    }
}
