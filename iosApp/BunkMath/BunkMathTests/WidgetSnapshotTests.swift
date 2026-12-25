import BunkMathShared
import Foundation
import XCTest
@testable import BunkMath

@MainActor
final class WidgetSnapshotTests: XCTestCase {
    private var tempDir: URL!
    private var snapshotURL: URL!
    private var defaultsSuiteName: String!
    private var testDefaults: UserDefaults!

    override func setUpWithError() throws {
        try super.setUpWithError()
        tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("BunkMathWidgetTests-\(UUID().uuidString)", isDirectory: true)
        snapshotURL = tempDir.appendingPathComponent("widget_snapshot.json")
        defaultsSuiteName = "io.github.ksvxydv.bunkmath.widgettests.\(UUID().uuidString)"
        testDefaults = try XCTUnwrap(UserDefaults(suiteName: defaultsSuiteName))
    }

    override func tearDownWithError() throws {
        if let tempDir {
            try? FileManager.default.removeItem(at: tempDir)
        }
        if let defaultsSuiteName {
            UserDefaults(suiteName: defaultsSuiteName)?.removePersistentDomain(forName: defaultsSuiteName)
        }
        tempDir = nil
        snapshotURL = nil
        defaultsSuiteName = nil
        testDefaults = nil
        try super.tearDownWithError()
    }

    func testCodableRoundTripAndPlaceholder() throws {
        let original = WidgetSnapshot(
            semesterName: "Autumn 2026",
            overallPercentText: "83.33%",
            overallPercentValue: 83.33,
            attendedUnits: 25,
            heldUnits: 30,
            statusText: "On track · Can skip 3",
            remainingClassesToday: 2,
            nextClassTitle: "Algorithms (L)",
            nextClassTime: "09:00 – 10:00",
            updatedEpochDay: 20_703,
            hasActiveSemester: true,
            isOnTrack: true,
            targetPercent: 75,
            nextClassEndEpochSeconds: 1_788_755_400,
            todayHolidayLabel: nil
        )

        let data = try JSONEncoder().encode(original)
        let decoded = try JSONDecoder().decode(WidgetSnapshot.self, from: data)
        XCTAssertEqual(decoded, original)
        XCTAssertEqual(decoded.unitsFractionText, "25/30")
        XCTAssertEqual(decoded.progressFraction, 0.8333, accuracy: 0.0001)

        let empty = WidgetSnapshot.noActiveSemester(updatedEpochDay: 20_703)
        let emptyData = try JSONEncoder().encode(empty)
        let decodedEmpty = try JSONDecoder().decode(WidgetSnapshot.self, from: emptyData)
        XCTAssertEqual(decodedEmpty, empty)
        XCTAssertFalse(decodedEmpty.hasActiveSemester)
        XCTAssertEqual(decodedEmpty.overallPercentText, "--%")
        XCTAssertEqual(decodedEmpty.statusText, "No active semester")
        XCTAssertEqual(decodedEmpty.remainingClassesToday, 0)
        XCTAssertNil(decodedEmpty.nextClassTitle)
        XCTAssertNil(decodedEmpty.nextClassTime)
        XCTAssertEqual(decodedEmpty.progressFraction, 0)
    }

    func testWidgetSnapshotStorePersistsAtomicallyAndReloads() throws {
        final class Counter: @unchecked Sendable {
            var reloads = 0
        }
        let counter = Counter()
        let widgetStore = WidgetSnapshotStore(
            fileURL: snapshotURL,
            userDefaults: testDefaults,
            reloadHandler: { counter.reloads += 1 }
        )

        XCTAssertNil(widgetStore.load())
        let snapshot = WidgetSnapshot.placeholder
        widgetStore.save(snapshot)

        XCTAssertEqual(counter.reloads, 1)
        XCTAssertTrue(FileManager.default.fileExists(atPath: snapshotURL.path))
        XCTAssertEqual(widgetStore.load(), snapshot)

        widgetStore.clear()
        XCTAssertEqual(counter.reloads, 2)
        XCTAssertNil(widgetStore.load())
    }

    func testStoreMutationsUpdateWidgetSnapshotAndReload() throws {
        // Local Monday 2026-09-07 08:30 so both 09:00 and 11:00 classes remain today.
        let calendar = Calendar.current
        let mondayMorning = try XCTUnwrap(
            calendar.date(from: DateComponents(year: 2026, month: 9, day: 7, hour: 8, minute: 30))
        )
        let mondayEpoch = BunkMathDate.epochDay(from: mondayMorning, calendar: calendar)
        let fixedClock = FixedEpochClock(millis: Int64((mondayMorning.timeIntervalSince1970 * 1_000.0).rounded()))

        final class ReloadCounter: @unchecked Sendable {
            var count = 0
        }
        let reloadCounter = ReloadCounter()
        let widgetStore = WidgetSnapshotStore(
            fileURL: snapshotURL,
            userDefaults: testDefaults,
            reloadHandler: { reloadCounter.count += 1 }
        )

        let store = try BunkMathStore.makeInMemory(
            defaults: testDefaults,
            clock: fixedClock,
            widgetSnapshotStore: widgetStore
        )

        // 1) Empty / no active semester state
        let initial = try XCTUnwrap(widgetStore.load())
        XCTAssertFalse(initial.hasActiveSemester)
        XCTAssertEqual(initial.overallPercentText, "--%")
        XCTAssertEqual(initial.statusText, "No active semester")
        XCTAssertEqual(initial.remainingClassesToday, 0)
        XCTAssertEqual(initial.updatedEpochDay, mondayEpoch)
        XCTAssertGreaterThanOrEqual(reloadCounter.count, 1)

        // 2) Create semester, subjects, baseline (2/3), and 2 Monday slots
        let semester = try XCTUnwrap(
            store.createSemester(
                name: "Fall 2026",
                startDateEpochDay: mondayEpoch - 10,
                endDateEpochDay: mondayEpoch + 90,
                defaultTargetPercent: 75,
                excusedPolicy: .exclude,
                makeActive: true
            )
        )
        let algorithms = IOSSubject(
            id: "sub-alg",
            semesterId: semester.id,
            name: "Algorithms",
            colorArgb: BunkMathSubjectColors.defaultColor(forIndex: 0)
        )
        let networks = IOSSubject(
            id: "sub-net",
            semesterId: semester.id,
            name: "Networks",
            colorArgb: BunkMathSubjectColors.defaultColor(forIndex: 1)
        )
        XCTAssertTrue(store.saveSubject(algorithms, baselines: [
            IOSSubjectBaseline(subjectId: algorithms.id, componentType: .lecture, attendedUnits: 2, totalUnits: 3)
        ]))
        XCTAssertTrue(store.saveSubject(networks))

        let algSlot = IOSTimetableSlot(
            id: "slot-alg-mon",
            subjectId: algorithms.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 9 * 60,
            endTimeMinutes: 10 * 60,
            effectiveFromEpochDay: mondayEpoch - 10
        )
        let netLabSlot = IOSTimetableSlot(
            id: "slot-net-lab-mon",
            subjectId: networks.id,
            componentType: .lab,
            units: 2,
            dayOfWeek: 1,
            startTimeMinutes: 11 * 60,
            endTimeMinutes: 13 * 60,
            effectiveFromEpochDay: mondayEpoch - 10
        )
        XCTAssertTrue(store.saveSlot(algSlot))
        XCTAssertTrue(store.saveSlot(netLabSlot))

        let beforeMarking = try XCTUnwrap(widgetStore.load())
        XCTAssertTrue(beforeMarking.hasActiveSemester)
        XCTAssertEqual(beforeMarking.semesterName, "Fall 2026")
        XCTAssertEqual(beforeMarking.attendedUnits, 2)
        XCTAssertEqual(beforeMarking.heldUnits, 3)
        XCTAssertEqual(beforeMarking.remainingClassesToday, 2)
        XCTAssertEqual(beforeMarking.nextClassTitle, "Algorithms (L)")
        XCTAssertEqual(beforeMarking.nextClassTime, "09:00 – 10:00")
        XCTAssertNotNil(beforeMarking.nextClassEndDate(after: mondayMorning))

        // 3) Mark first class Present: (2 + 1) / (3 + 1) = 3/4 = 75%
        let reloadsBeforeMark = reloadCounter.count
        store.markSlot(algSlot, dateEpochDay: mondayEpoch, status: .present)

        let afterFirstMark = try XCTUnwrap(widgetStore.load())
        XCTAssertGreaterThan(reloadCounter.count, reloadsBeforeMark)
        XCTAssertEqual(afterFirstMark.attendedUnits, 3)
        XCTAssertEqual(afterFirstMark.heldUnits, 4)
        XCTAssertEqual(afterFirstMark.overallPercentText, "75%")
        XCTAssertEqual(afterFirstMark.overallPercentValue, 75.0, accuracy: 0.01)
        XCTAssertTrue(afterFirstMark.isOnTrack)
        XCTAssertEqual(afterFirstMark.statusText, "On track · On target")
        XCTAssertEqual(afterFirstMark.remainingClassesToday, 1)
        XCTAssertEqual(afterFirstMark.nextClassTitle, "Networks (P)")
        XCTAssertEqual(afterFirstMark.nextClassTime, "11:00 – 13:00")

        // 4) Mark second class (2-unit lab) Absent: 3 / 6 = 50%
        store.markSlot(netLabSlot, dateEpochDay: mondayEpoch, status: .absent)

        let afterSecondMark = try XCTUnwrap(widgetStore.load())
        XCTAssertEqual(afterSecondMark.attendedUnits, 3)
        XCTAssertEqual(afterSecondMark.heldUnits, 6)
        XCTAssertEqual(afterSecondMark.overallPercentText, "50%")
        XCTAssertFalse(afterSecondMark.isOnTrack)
        XCTAssertEqual(afterSecondMark.statusText, "Attend next 6")
        XCTAssertEqual(afterSecondMark.remainingClassesToday, 0)
        XCTAssertNil(afterSecondMark.nextClassTitle)
        XCTAssertNil(afterSecondMark.nextClassTime)
        XCTAssertNil(afterSecondMark.nextClassEndEpochSeconds)

        // 5) Toggle holiday on Monday -> todayHolidayLabel populated
        store.toggleHoliday(for: mondayEpoch, label: "Mid-Sem Break")
        let onHoliday = try XCTUnwrap(widgetStore.load())
        XCTAssertEqual(onHoliday.todayHolidayLabel, "Mid-Sem Break")
        XCTAssertEqual(onHoliday.remainingClassesToday, 0)
    }

    func testPureSwiftEpochDayMatchesSharedCalendar() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(identifier: "UTC"))

        let samples: [(Int, Int, Int)] = [
            (1970, 1, 1),
            (2024, 2, 29),
            (2026, 9, 7),
            (2026, 12, 31),
        ]
        for (year, month, day) in samples {
            let date = try XCTUnwrap(calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12)))
            let pureSwiftDay = WidgetSnapshot.currentEpochDay(date: date, calendar: calendar)
            let sharedDay = EpochDayCalendar.shared.toEpochDay(year: Int32(year), month: Int32(month), day: Int32(day))
            XCTAssertEqual(pureSwiftDay, sharedDay, "Mismatch for \(year)-\(month)-\(day)")
        }
    }
}

private nonisolated struct FixedEpochClock: EpochClock {
    let millis: Int64
    func nowMillis() -> Int64 { millis }
}
