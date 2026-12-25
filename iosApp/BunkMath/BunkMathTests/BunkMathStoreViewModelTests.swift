import BunkMathShared
import Foundation
import XCTest
@testable import BunkMath

@MainActor
final class BunkMathStoreViewModelTests: XCTestCase {
    private var store: BunkMathStore!
    private var defaultsSuiteName: String!
    private var tempReportsDir: URL!

    // 2026-09-07 is a Monday (ISO dayOfWeek = 1)
    private let monday: Int64 = EpochDayCalendar.shared.toEpochDay(year: 2026, month: 9, day: 7)
    private var semesterStart: Int64 { monday - 14 }
    private var semesterEnd: Int64 { monday + 90 }

    override func setUpWithError() throws {
        try super.setUpWithError()
        defaultsSuiteName = "io.github.ksvxydv.bunkmath.storetests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: defaultsSuiteName))
        store = try BunkMathStore.makeInMemory(defaults: defaults)
        tempReportsDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("BunkMathStoreTests-\(UUID().uuidString)", isDirectory: true)
    }

    override func tearDownWithError() throws {
        if let tempReportsDir {
            try? FileManager.default.removeItem(at: tempReportsDir)
        }
        if let defaultsSuiteName {
            UserDefaults(suiteName: defaultsSuiteName)?.removePersistentDomain(forName: defaultsSuiteName)
        }
        store = nil
        tempReportsDir = nil
        defaultsSuiteName = nil
        try super.tearDownWithError()
    }

    func testOnboardingSemesterSubjectsSlotsMarkingUpdatesOverallSummary() throws {
        XCTAssertNil(store.activeSemester)
        XCTAssertNil(store.overallSummary())

        // 1) Onboarding creates active semester
        let semester = try XCTUnwrap(
            store.createSemester(
                name: "Fall 2026",
                startDateEpochDay: semesterStart,
                endDateEpochDay: semesterEnd,
                defaultTargetPercent: 75,
                excusedPolicy: .exclude,
                makeActive: true
            )
        )
        XCTAssertEqual(store.activeSemester?.id, semester.id)
        XCTAssertEqual(store.overallSummary()?.standing, .noClasses)

        // 2) Add two subjects with baselines
        let algorithms = IOSSubject(
            id: "sub-alg",
            semesterId: semester.id,
            name: "Algorithms",
            code: "CS301",
            colorArgb: BunkMathSubjectColors.defaultColor(forIndex: 0)
        )
        let systems = IOSSubject(
            id: "sub-sys",
            semesterId: semester.id,
            name: "Operating Systems",
            code: "CS302",
            colorArgb: BunkMathSubjectColors.defaultColor(forIndex: 1)
        )
        XCTAssertTrue(store.saveSubject(algorithms, baselines: [
            IOSSubjectBaseline(subjectId: algorithms.id, componentType: .lecture, attendedUnits: 2, totalUnits: 3)
        ]))
        XCTAssertTrue(store.saveSubject(systems))

        // 3) Add recurring Monday slots (sanitizes "Room " prefix cleanly)
        let algSlot = IOSTimetableSlot(
            id: "slot-alg",
            subjectId: algorithms.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 540,
            endTimeMinutes: 600,
            roomNumber: "Room LH-101",
            effectiveFromEpochDay: semesterStart
        )
        let sysLabSlot = IOSTimetableSlot(
            id: "slot-sys-lab",
            subjectId: systems.id,
            componentType: .lab,
            units: 2,
            dayOfWeek: 1,
            startTimeMinutes: 660,
            endTimeMinutes: 780,
            roomNumber: "Rm: B-204",
            effectiveFromEpochDay: semesterStart
        )
        XCTAssertTrue(store.saveSlot(algSlot))
        XCTAssertTrue(store.saveSlot(sysLabSlot))
        XCTAssertEqual(store.slotsForDayOfWeek(1).first?.roomNumber, "LH-101")
        XCTAssertEqual(store.slotsForDayOfWeek(1).last?.roomNumber, "B-204")

        // 4) Mark today's scheduled classes (alg: +1 present, sys lab: +2 absent)
        let scheduled = store.scheduledOccurrences(for: monday)
        XCTAssertEqual(scheduled.count, 2)
        store.markSlot(algSlot, dateEpochDay: monday, status: .present)
        store.markSlot(sysLabSlot, dateEpochDay: monday, status: .absent)

        // Overall: (2 + 1) present / (3 + 1 + 2) total = 3 / 6 = 50%
        let overall = try XCTUnwrap(store.overallSummary())
        XCTAssertEqual(overall.presentUnits, 3)
        XCTAssertEqual(overall.totalCountedUnits, 6)
        XCTAssertEqual(overall.percentageHundredths, 5000)
        XCTAssertEqual(overall.formattedPercentage, "50%")
        XCTAssertFalse(overall.isOnTrack)
        XCTAssertEqual(overall.standing, .mustAttend(mustAttendUnits: 6))

        // Toggling the same pill unmarks cleanly
        store.markSlot(sysLabSlot, dateEpochDay: monday, status: .absent)
        XCTAssertNil(store.record(forSlotId: sysLabSlot.id, dateEpochDay: monday))
        let updatedOverall = try XCTUnwrap(store.overallSummary())
        XCTAssertEqual(updatedOverall.presentUnits, 3)
        XCTAssertEqual(updatedOverall.totalCountedUnits, 4)
        XCTAssertEqual(updatedOverall.percentageHundredths, 7500)
        XCTAssertTrue(updatedOverall.isOnTrack)
    }

    func testBulkCatchUpAndUndoThroughBunkMathStore() throws {
        let semester = try XCTUnwrap(
            store.createSemester(
                name: "Fall 2026",
                startDateEpochDay: semesterStart,
                endDateEpochDay: semesterEnd,
                defaultTargetPercent: 75
            )
        )
        let subject = IOSSubject(
            id: "sub-math",
            semesterId: semester.id,
            name: "Discrete Math",
            code: "MA201",
            colorArgb: 0xFF52525B
        )
        XCTAssertTrue(store.saveSubject(subject))

        // Two slots on Monday (past day relative to Wednesday = monday + 2)
        let s1 = IOSTimetableSlot(
            id: "s-1",
            subjectId: subject.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 540,
            endTimeMinutes: 600,
            effectiveFromEpochDay: monday
        )
        let s2 = IOSTimetableSlot(
            id: "s-2",
            subjectId: subject.id,
            componentType: .tutorial,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 660,
            endTimeMinutes: 720,
            effectiveFromEpochDay: monday
        )
        XCTAssertTrue(store.saveSlot(s1))
        XCTAssertTrue(store.saveSlot(s2))

        // Explicitly pre-mark s1 Absent
        store.markSlot(s1, dateEpochDay: monday, status: .absent)

        let wednesday = monday + 2
        let unmarkedBefore = store.unmarkedPastDayGroups(before: wednesday)
        XCTAssertEqual(unmarkedBefore.count, 1)
        XCTAssertEqual(unmarkedBefore[0].epochDay, monday)
        XCTAssertEqual(unmarkedBefore[0].unmarkedCount, 1)
        XCTAssertEqual(unmarkedBefore[0].totalScheduledCount, 2)

        // Bulk mark only unmarked slots Present
        let snapshot = try XCTUnwrap(
            store.markDayGroup(dateEpochDay: monday, status: .present, overwriteExisting: false)
        )
        XCTAssertEqual(snapshot.updatedCount, 1)
        XCTAssertEqual(store.record(forSlotId: s1.id, dateEpochDay: monday)?.status, .absent)
        XCTAssertEqual(store.record(forSlotId: s2.id, dateEpochDay: monday)?.status, .present)
        XCTAssertTrue(store.unmarkedPastDayGroups(before: wednesday).isEmpty)

        // Undo restores s2 to unmarked while preserving explicit s1 Absent
        store.undoBulkSnapshot(snapshot)
        XCTAssertEqual(store.record(forSlotId: s1.id, dateEpochDay: monday)?.status, .absent)
        XCTAssertNil(store.record(forSlotId: s2.id, dateEpochDay: monday))
        XCTAssertEqual(store.unmarkedPastDayGroups(before: wednesday).count, 1)
    }

    func testLeavePlannerAndWhatIfSimulationThroughBunkMathStore() throws {
        let semester = try XCTUnwrap(
            store.createSemester(
                name: "Fall 2026",
                startDateEpochDay: semesterStart,
                endDateEpochDay: semesterEnd,
                defaultTargetPercent: 75
            )
        )
        let dbSub = IOSSubject(
            id: "sub-db",
            semesterId: semester.id,
            name: "Databases",
            code: "CS304",
            colorArgb: 0xFF2E7D32
        )
        XCTAssertTrue(store.saveSubject(dbSub, baselines: [
            IOSSubjectBaseline(subjectId: dbSub.id, componentType: .lecture, attendedUnits: 3, totalUnits: 4)
        ]))
        let monSlot = IOSTimetableSlot(
            id: "s-mon",
            subjectId: dbSub.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 540,
            endTimeMinutes: 600,
            effectiveFromEpochDay: semesterStart
        )
        let tueSlot = IOSTimetableSlot(
            id: "s-tue",
            subjectId: dbSub.id,
            componentType: .lab,
            units: 2,
            dayOfWeek: 2,
            startTimeMinutes: 600,
            endTimeMinutes: 720,
            effectiveFromEpochDay: semesterStart
        )
        XCTAssertTrue(store.saveSlot(monSlot))
        XCTAssertTrue(store.saveSlot(tueSlot))

        // Mark Tuesday as a holiday so LeavePlanner excludes its 2-unit lab
        store.toggleHoliday(for: monday + 1, label: "Midterm Break")
        XCTAssertEqual(store.dayTone(for: monday + 1), .holiday)

        let recordCountBefore = store.records.count
        let plan = try XCTUnwrap(store.planLeave(fromEpochDay: monday, toEpochDay: monday + 1))
        XCTAssertEqual(plan.excludedHolidayDays, 1)
        XCTAssertEqual(plan.totalMissedClassesCount, 1)
        XCTAssertEqual(plan.totalMissedUnits, 1)
        XCTAssertEqual(plan.dropsBelowTargetCount, 1)
        XCTAssertEqual(plan.subjectImpacts.first?.impactStatus, .dropsBelowTarget)
        // Strictly read-only: zero DB writes
        XCTAssertEqual(store.records.count, recordCountBefore)

        // What-If: 3/4 (75%) + attend 2 classes (2u each = +4 present) -> 7/8 = 87.5%
        let simAttend = try XCTUnwrap(
            store.simulateWhatIf(subjectId: dbSub.id, attendClasses: 2, skipClasses: 0, unitsPerClass: 2)
        )
        XCTAssertEqual(simAttend.simulated.presentUnits, 7)
        XCTAssertEqual(simAttend.simulated.totalCountedUnits, 8)
        XCTAssertEqual(simAttend.simulated.percentageHundredths, 8750)
        XCTAssertTrue(simAttend.simulated.isOnTrack)
        XCTAssertEqual(simAttend.deltaFormatted, "+12.5%")

        // What-If: 3/4 (75%) + skip 1 class (1u) -> 3/5 = 60%
        let simSkip = try XCTUnwrap(
            store.simulateWhatIf(subjectId: nil, attendClasses: 0, skipClasses: 1, unitsPerClass: 1)
        )
        XCTAssertEqual(simSkip.simulated.percentageHundredths, 6000)
        XCTAssertFalse(simSkip.simulated.isOnTrack)
        XCTAssertEqual(simSkip.recoveryNeededUnits, 3)
    }

    func testMonochromePDFAndPNGReportGenerationAndStartupCleanup() throws {
        let semester = try XCTUnwrap(
            store.createSemester(
                name: "Spring 2027",
                startDateEpochDay: semesterStart,
                endDateEpochDay: semesterEnd,
                defaultTargetPercent: 75
            )
        )
        let subject = IOSSubject(
            id: "sub-os",
            semesterId: semester.id,
            name: "Operating Systems",
            code: "CS310",
            colorArgb: 0xFF52525B
        )
        XCTAssertTrue(store.saveSubject(subject, baselines: [
            IOSSubjectBaseline(subjectId: subject.id, componentType: .lecture, attendedUnits: 18, totalUnits: 20)
        ]))

        let reportData = store.generateReportData(generatedEpochDay: monday)
        XCTAssertEqual(reportData.semesterName, "Spring 2027")
        XCTAssertEqual(reportData.overallPercentageLabel, "90%")
        XCTAssertEqual(reportData.rows.count, 1)

        // Generate PDF and validate %PDF- magic bytes
        let pdfURL = try AttendanceReportExporter.generatePDF(report: reportData, directory: tempReportsDir)
        let pdfData = try Data(contentsOf: pdfURL)
        XCTAssertGreaterThan(pdfData.count, 1_000)
        XCTAssertTrue(pdfData.starts(with: Data("%PDF-".utf8)), "Expected valid PDF header")

        // Generate PNG and validate PNG signature
        let pngURL = try AttendanceReportExporter.generatePNG(report: reportData, directory: tempReportsDir)
        let pngData = try Data(contentsOf: pngURL)
        XCTAssertGreaterThan(pngData.count, 1_000)
        let pngMagic: [UInt8] = [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]
        XCTAssertEqual(Array(pngData.prefix(8)), pngMagic)

        // Startup cleanup removes stale report files
        let removedCount = AttendanceReportExporter.cleanupStaleReports(directory: tempReportsDir)
        XCTAssertEqual(removedCount, 2)
        XCTAssertFalse(FileManager.default.fileExists(atPath: pdfURL.path))
        XCTAssertFalse(FileManager.default.fileExists(atPath: pngURL.path))
    }
}
