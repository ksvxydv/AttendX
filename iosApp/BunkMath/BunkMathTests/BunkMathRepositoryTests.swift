import BunkMathShared
import Foundation
import XCTest
@testable import BunkMath

private final class FixedEpochClock: EpochClock, @unchecked Sendable {
    var current: Int64

    init(_ initial: Int64 = 1_766_400_000_000) {
        self.current = initial
    }

    func nowMillis() -> Int64 {
        current += 10
        return current
    }
}

final class BunkMathRepositoryTests: XCTestCase {
    private var db: BunkMathDatabase!
    private var clock: FixedEpochClock!
    private var repo: BunkMathRepository!

    // 2026-09-07 is a Monday (ISO dayOfWeek = 1)
    private let monday: Int64 = EpochDayCalendar.shared.toEpochDay(year: 2026, month: 9, day: 7)
    private var semesterStart: Int64 { monday - 14 }
    private var semesterEnd: Int64 { monday + 90 }

    override func setUpWithError() throws {
        try super.setUpWithError()
        db = try BunkMathDatabase.inMemory()
        clock = FixedEpochClock()
        repo = BunkMathRepository(database: db, clock: clock)
    }

    override func tearDownWithError() throws {
        repo = nil
        clock = nil
        db = nil
        try super.tearDownWithError()
    }

    // MARK: - Helpers

    @discardableResult
    private func seedSemester(
        id: String = "sem-1",
        name: String = "Fall 2026",
        target: Int = 75,
        excusedPolicy: IOSExcusedPolicy = .exclude,
        isActive: Bool = true
    ) throws -> IOSSemester {
        let sem = IOSSemester(
            id: id,
            name: name,
            startDateEpochDay: semesterStart,
            endDateEpochDay: semesterEnd,
            defaultTargetPercent: target,
            excusedPolicy: excusedPolicy,
            isActive: isActive
        )
        try repo.upsertSemester(sem)
        return sem
    }

    @discardableResult
    private func seedSubject(
        id: String = "sub-1",
        semesterId: String = "sem-1",
        name: String = "Algorithms",
        code: String? = "CS301",
        targetOverride: Int? = nil,
        isArchived: Bool = false
    ) throws -> IOSSubject {
        let subject = IOSSubject(
            id: id,
            semesterId: semesterId,
            name: name,
            code: code,
            colorArgb: 0xFF2E7D32,
            targetPercentOverride: targetOverride,
            isArchived: isArchived
        )
        try repo.upsertSubject(subject)
        return subject
    }

    @discardableResult
    private func seedSlot(
        id: String,
        subjectId: String = "sub-1",
        component: IOSComponentType = .lecture,
        units: Int = 1,
        dayOfWeek: Int = 1,
        startMinutes: Int = 540,
        endMinutes: Int = 600,
        effectiveFrom: Int64? = nil,
        effectiveTo: Int64? = nil
    ) throws -> IOSTimetableSlot {
        let slot = IOSTimetableSlot(
            id: id,
            subjectId: subjectId,
            componentType: component,
            units: units,
            dayOfWeek: dayOfWeek,
            startTimeMinutes: startMinutes,
            endTimeMinutes: endMinutes,
            roomNumber: "LH-1",
            effectiveFromEpochDay: effectiveFrom ?? semesterStart,
            effectiveToEpochDay: effectiveTo
        )
        try repo.upsertSlot(slot)
        return slot
    }

    // MARK: - Schema, CRUD & Foreign Key Semantics

    func testSchemaPragmasAndForeignKeys() throws {
        let version = try db.perform { try $0.queryInt64("PRAGMA user_version;") }
        let foreignKeys = try db.perform { try $0.queryInt64("PRAGMA foreign_keys;") }
        XCTAssertEqual(version, 1)
        XCTAssertEqual(foreignKeys, 1)

        // Inserting a subject referencing a non-existent semester must fail FK check.
        XCTAssertThrowsError(try seedSubject(semesterId: "missing-sem"))
    }

    func testSemesterSubjectSlotRecordCRUDAndUpsertPreservesChildren() throws {
        try seedSemester(id: "sem-1", isActive: true)
        try seedSemester(id: "sem-2", name: "Spring 2027", isActive: true)

        // Activating sem-2 must deactivate sem-1.
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-2")
        XCTAssertEqual(try repo.getSemesterById("sem-1")?.isActive, false)

        try repo.setActiveSemester("sem-1")
        XCTAssertEqual(try repo.getActiveSemester()?.id, "sem-1")

        // Inclusive semester bounds parity.
        let active = try XCTUnwrap(repo.getActiveSemester())
        XCTAssertTrue(active.containsEpochDay(semesterStart))
        XCTAssertTrue(active.containsEpochDay(semesterEnd))
        XCTAssertFalse(active.containsEpochDay(semesterStart - 1))
        XCTAssertFalse(active.containsEpochDay(semesterEnd + 1))

        let subject = try seedSubject()
        let baseline = IOSSubjectBaseline(
            subjectId: subject.id,
            componentType: .lecture,
            attendedUnits: 8,
            totalUnits: 10
        )
        try repo.saveSubjectWithBaselines(subject, baselines: [baseline])
        let slot = try seedSlot(id: "slot-1", units: 2)
        let firstMark = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: slot.id,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 2,
            note: "Initial"
        )

        // Updating the semester/subject via ON CONFLICT DO UPDATE must NOT cascade delete children.
        var renamedSem = active
        renamedSem.name = "Fall 2026 Revised"
        try repo.upsertSemester(renamedSem)
        XCTAssertEqual(try repo.getSubjects(semesterId: "sem-1").count, 1)
        XCTAssertEqual(try repo.getBaselines(semesterId: "sem-1").count, 1)
        XCTAssertEqual(try repo.getActiveSlots(semesterId: "sem-1").count, 1)
        XCTAssertEqual(try repo.getRecords(semesterId: "sem-1").count, 1)

        // Re-marking same (slotId, dateEpochDay) is idempotent and preserves record UUID.
        let updatedMark = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: slot.id,
            dateEpochDay: monday,
            status: .absent,
            unitsSnapshot: 2,
            note: "Updated"
        )
        XCTAssertEqual(updatedMark.id, firstMark.id)
        XCTAssertEqual(updatedMark.status, .absent)
        XCTAssertEqual(try repo.getRecords(dateEpochDay: monday).count, 1)

        // Extra class (1/2/3 units) with nil slotId.
        let extra = try repo.mark(
            subjectId: subject.id,
            componentType: .lab,
            slotId: nil,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 3,
            note: "Extra lab"
        )
        XCTAssertEqual(try repo.getRecords(dateEpochDay: monday).count, 2)
        XCTAssertTrue(try repo.unmarkById(extra.id))
        XCTAssertEqual(try repo.getRecords(dateEpochDay: monday).count, 1)

        // Deleting a subject cascades baselines, slots, and attendance records.
        XCTAssertTrue(try repo.deleteSubject(subject.id))
        XCTAssertTrue(try repo.getBaselines(semesterId: "sem-1").isEmpty)
        XCTAssertTrue(try repo.getAllSlots().isEmpty)
        XCTAssertTrue(try repo.getAllRecords().isEmpty)
    }

    // MARK: - Slot Replacement & Closing Invariants

    func testReplaceSlotAfterMarkingTodayReassignsRecordWithZeroDoubleCount() throws {
        try seedSemester()
        let subject = try seedSubject()
        let oldSlot = try seedSlot(id: "slot-old", effectiveFrom: monday - 7)

        let marked = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: oldSlot.id,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 1
        )

        let newSlot = IOSTimetableSlot(
            id: "slot-new",
            subjectId: subject.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 600,
            endTimeMinutes: 660,
            roomNumber: "LH-2",
            effectiveFromEpochDay: monday
        )
        try repo.replaceSlot(oldSlotId: oldSlot.id, newSlot: newSlot)

        let reloadedOld = try XCTUnwrap(repo.getSlotById(oldSlot.id))
        XCTAssertEqual(reloadedOld.effectiveToEpochDay, monday - 1)

        let reloadedRecord = try XCTUnwrap(repo.getRecord(slotId: newSlot.id, dateEpochDay: monday))
        XCTAssertEqual(reloadedRecord.id, marked.id)
        XCTAssertNil(try repo.getRecord(slotId: oldSlot.id, dateEpochDay: monday))

        // Only the new slot is scheduled on Monday; total records remain 1.
        let occurrences = try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: monday)
        XCTAssertEqual(occurrences.map(\.slot.id), ["slot-new"])
        XCTAssertEqual(try repo.extraClassRecords(semesterId: "sem-1", dateEpochDay: monday).count, 0)
        XCTAssertEqual(try repo.getRecords(semesterId: "sem-1").count, 1)
    }

    func testReplaceSlotTwiceInADayAndFutureEffectiveSlot() throws {
        try seedSemester()
        let subject = try seedSubject()
        let s1 = try seedSlot(id: "slot-1", effectiveFrom: monday - 14)

        let pastRecord = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: s1.id,
            dateEpochDay: monday - 7,
            status: .present,
            unitsSnapshot: 1
        )
        let todayRecord = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: s1.id,
            dateEpochDay: monday,
            status: .absent,
            unitsSnapshot: 1
        )
        let nextWeek = monday + 7
        let futureRecord = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: s1.id,
            dateEpochDay: nextWeek,
            status: .present,
            unitsSnapshot: 1
        )

        // Replace #1 today: s1 -> s2 (effectiveFrom = monday)
        let s2 = IOSTimetableSlot(
            id: "slot-2",
            subjectId: subject.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 600,
            endTimeMinutes: 660,
            effectiveFromEpochDay: monday
        )
        try repo.replaceSlot(oldSlotId: s1.id, newSlot: s2)

        // Replace #2 today: s2 -> s3 (effectiveFrom = monday)
        let s3 = IOSTimetableSlot(
            id: "slot-3",
            subjectId: subject.id,
            componentType: .lecture,
            units: 2,
            dayOfWeek: 1,
            startTimeMinutes: 660,
            endTimeMinutes: 720,
            effectiveFromEpochDay: monday
        )
        try repo.replaceSlot(oldSlotId: s2.id, newSlot: s3)

        // Past record stays on s1; today + nextWeek followed s1 -> s2 -> s3.
        XCTAssertEqual(try repo.getRecord(slotId: "slot-1", dateEpochDay: monday - 7)?.id, pastRecord.id)
        XCTAssertEqual(try repo.getRecord(slotId: "slot-3", dateEpochDay: monday)?.id, todayRecord.id)
        XCTAssertEqual(try repo.getRecord(slotId: "slot-3", dateEpochDay: nextWeek)?.id, futureRecord.id)
        XCTAssertEqual(try repo.getSlotById("slot-1")?.effectiveToEpochDay, monday - 1)
        XCTAssertEqual(try repo.getSlotById("slot-2")?.effectiveToEpochDay, monday - 1)

        // Future-effective replacement: s3 -> s4 starting nextWeek.
        let s4 = IOSTimetableSlot(
            id: "slot-4",
            subjectId: subject.id,
            componentType: .lecture,
            units: 1,
            dayOfWeek: 1,
            startTimeMinutes: 720,
            endTimeMinutes: 780,
            effectiveFromEpochDay: nextWeek
        )
        try repo.replaceSlot(oldSlotId: s3.id, newSlot: s4)

        XCTAssertEqual(try repo.getRecord(slotId: "slot-3", dateEpochDay: monday)?.id, todayRecord.id)
        XCTAssertEqual(try repo.getRecord(slotId: "slot-4", dateEpochDay: nextWeek)?.id, futureRecord.id)
        XCTAssertEqual(try repo.getSlotById("slot-3")?.effectiveToEpochDay, nextWeek - 1)
        XCTAssertEqual(try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: monday).map(\.slot.id), ["slot-3"])
        XCTAssertEqual(try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: nextWeek).map(\.slot.id), ["slot-4"])
    }

    func testRemoveOrCloseSlotSurfacesOrphanedRecordAndExcludesArchivedSubjects() throws {
        try seedSemester()
        let activeSub = try seedSubject(id: "sub-active", name: "OS")
        let archivedSub = try seedSubject(id: "sub-archived", name: "History", code: "HS101")

        // 1) Newly created future/today slot with 0 records is hard-deleted.
        let unmarkedTodaySlot = try seedSlot(id: "slot-del", subjectId: activeSub.id, effectiveFrom: monday)
        try repo.removeOrCloseSlot(unmarkedTodaySlot, todayEpochDay: monday)
        XCTAssertNil(try repo.getSlotById("slot-del"))

        // 2) Marked slot closes strictly at today - 1 (even if future record exists),
        //    never extending effectiveTo to today or future record date.
        let recordedSlot = try seedSlot(id: "slot-recorded", subjectId: activeSub.id, effectiveFrom: monday - 7)
        let todayRecord = try repo.mark(
            subjectId: activeSub.id,
            componentType: .lecture,
            slotId: recordedSlot.id,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 1
        )
        _ = try repo.mark(
            subjectId: activeSub.id,
            componentType: .lecture,
            slotId: recordedSlot.id,
            dateEpochDay: monday + 7,
            status: .absent,
            unitsSnapshot: 1
        )
        try repo.removeOrCloseSlot(recordedSlot, todayEpochDay: monday)

        XCTAssertEqual(try repo.getSlotById("slot-recorded")?.effectiveToEpochDay, monday - 1)
        XCTAssertTrue(try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: monday).isEmpty)

        // Orphaned record stays visible as an extra class for active subject.
        let extras = try repo.extraClassRecords(semesterId: "sem-1", dateEpochDay: monday)
        XCTAssertEqual(extras.map(\.id), [todayRecord.id])

        // 3) Future-effective recorded slot closes at effectiveFrom - 1.
        let futureRecordedSlot = try seedSlot(id: "slot-fut", subjectId: activeSub.id, effectiveFrom: monday + 7)
        _ = try repo.mark(
            subjectId: activeSub.id,
            componentType: .lecture,
            slotId: futureRecordedSlot.id,
            dateEpochDay: monday + 7,
            status: .present,
            unitsSnapshot: 1
        )
        try repo.removeOrCloseSlot(futureRecordedSlot, todayEpochDay: monday)
        XCTAssertEqual(try repo.getSlotById("slot-fut")?.effectiveToEpochDay, monday + 6)

        // 4) Archived subject records are excluded from extra-class lists.
        let archivedSlot = try seedSlot(id: "slot-arch", subjectId: archivedSub.id, effectiveFrom: monday - 7)
        _ = try repo.mark(
            subjectId: archivedSub.id,
            componentType: .lecture,
            slotId: archivedSlot.id,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 1
        )
        try repo.setSubjectArchived(archivedSub.id, isArchived: true)
        let extrasAfterArchive = try repo.extraClassRecords(semesterId: "sem-1", dateEpochDay: monday)
        XCTAssertEqual(extrasAfterArchive.map(\.id), [todayRecord.id])
    }

    // MARK: - Bulk Catch-Up & Undo

    func testBulkCatchUpUpdatesOnlyUnmarkedAndUndoRestoresPriorState() throws {
        try seedSemester()
        let subject = try seedSubject()
        let s1 = try seedSlot(id: "slot-1", startMinutes: 540, endMinutes: 600)
        let s2 = try seedSlot(id: "slot-2", startMinutes: 600, endMinutes: 660)
        let s3 = try seedSlot(id: "slot-3", startMinutes: 660, endMinutes: 720)

        // Pre-mark slot-1 explicitly as ABSENT.
        let priorAbsent = try repo.mark(
            subjectId: subject.id,
            componentType: .lecture,
            slotId: s1.id,
            dateEpochDay: monday,
            status: .absent,
            unitsSnapshot: 1,
            note: "Sick"
        )

        // Bulk mark unmarked slots as PRESENT.
        let batch = try repo.markDayGroupStatus(
            semesterId: "sem-1",
            dateEpochDay: monday,
            status: .present
        )
        XCTAssertEqual(batch.updatedCount, 2)
        XCTAssertEqual(Set(batch.affectedSlotIds), Set([s2.id, s3.id]))

        // Explicit mark on slot-1 is untouched; slot-2 & slot-3 are PRESENT.
        XCTAssertEqual(try repo.getRecord(slotId: s1.id, dateEpochDay: monday), priorAbsent)
        XCTAssertEqual(try repo.getRecord(slotId: s2.id, dateEpochDay: monday)?.status, .present)
        XCTAssertEqual(try repo.getRecord(slotId: s3.id, dateEpochDay: monday)?.status, .present)

        // Undo deletes only the rows added by the batch and preserves slot-1.
        try repo.restoreDaySnapshot(batch)
        XCTAssertEqual(try repo.getRecord(slotId: s1.id, dateEpochDay: monday), priorAbsent)
        XCTAssertNil(try repo.getRecord(slotId: s2.id, dateEpochDay: monday))
        XCTAssertNil(try repo.getRecord(slotId: s3.id, dateEpochDay: monday))

        // Overwrite mode + Undo restores prior explicit mark verbatim.
        let overwriteBatch = try repo.markDayGroupStatus(
            semesterId: "sem-1",
            dateEpochDay: monday,
            status: .cancelled,
            overwriteExisting: true
        )
        XCTAssertEqual(overwriteBatch.updatedCount, 3)
        XCTAssertEqual(try repo.getRecord(slotId: s1.id, dateEpochDay: monday)?.status, .cancelled)

        try repo.restoreDaySnapshot(overwriteBatch)
        XCTAssertEqual(try repo.getRecord(slotId: s1.id, dateEpochDay: monday), priorAbsent)
        XCTAssertNil(try repo.getRecord(slotId: s2.id, dateEpochDay: monday))
        XCTAssertNil(try repo.getRecord(slotId: s3.id, dateEpochDay: monday))
    }

    // MARK: - End-to-End Shared Math Integration

    func testEndToEndSharedDomainCalculatorsFromSQLite() throws {
        try seedSemester(id: "sem-1", target: 75, excusedPolicy: .exclude)
        let alg = try seedSubject(id: "sub-alg", name: "Algorithms", code: "CS301")
        let dbSub = try seedSubject(id: "sub-db", name: "Databases", code: "CS302")

        // Algorithms: baseline 16/20 (4 absent) + 1 present on Monday = 17/21 = 80.95%
        try repo.upsertBaseline(IOSSubjectBaseline(subjectId: alg.id, componentType: .lecture, attendedUnits: 16, totalUnits: 20))
        // Databases: baseline 3/4 (1 absent) = 75.00%
        try repo.upsertBaseline(IOSSubjectBaseline(subjectId: dbSub.id, componentType: .lecture, attendedUnits: 3, totalUnits: 4))

        let algMon = try seedSlot(id: "s-alg-mon", subjectId: alg.id, units: 1, dayOfWeek: 1)
        _ = try seedSlot(id: "s-alg-tue", subjectId: alg.id, units: 2, dayOfWeek: 2)
        _ = try seedSlot(id: "s-db-wed", subjectId: dbSub.id, units: 1, dayOfWeek: 3)

        _ = try repo.mark(
            subjectId: alg.id,
            componentType: .lecture,
            slotId: algMon.id,
            dateEpochDay: monday,
            status: .present,
            unitsSnapshot: 1
        )
        // Out-of-semester record must be excluded by AttendanceCalculator.
        _ = try repo.mark(
            subjectId: alg.id,
            componentType: .lecture,
            slotId: nil,
            dateEpochDay: semesterStart - 5,
            status: .absent,
            unitsSnapshot: 5
        )

        // Holiday covering Tuesday (monday + 1).
        try repo.upsertHoliday(IOSHoliday(
            id: "hol-1",
            semesterId: "sem-1",
            startDateEpochDay: monday + 1,
            endDateEpochDay: monday + 1,
            label: "Midterm Break"
        ))

        let algSummary = try XCTUnwrap(repo.subjectSummary(subjectId: alg.id, semesterId: "sem-1"))
        XCTAssertEqual(algSummary.presentUnits, 17)
        XCTAssertEqual(algSummary.totalCountedUnits, 21)
        XCTAssertEqual(algSummary.percentageHundredths, 8095)
        XCTAssertEqual(algSummary.standing, .safe(canSkipUnits: 1))

        let dbSummary = try XCTUnwrap(repo.subjectSummary(subjectId: dbSub.id, semesterId: "sem-1"))
        XCTAssertEqual(dbSummary.percentageHundredths, 7500)
        XCTAssertEqual(dbSummary.standing, .safe(canSkipUnits: 0))

        // DayTone honors holiday on Tuesday.
        XCTAssertEqual(try repo.dayTone(semesterId: "sem-1", dateEpochDay: monday + 1), .holiday)
        XCTAssertTrue(try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: monday + 1).isEmpty)

        // LeavePlanner across Monday..Wednesday skips Tuesday holiday (1 alg + 1 db = 2 units).
        let plan = try XCTUnwrap(repo.leavePlan(
            semesterId: "sem-1",
            fromEpochDay: monday,
            toEpochDay: monday + 2
        ))
        XCTAssertEqual(plan.excludedHolidayDays, 1)
        XCTAssertEqual(plan.totalMissedClassesCount, 2)
        XCTAssertEqual(plan.totalMissedUnits, 2)
        // Databases drops from 75% (3/4) to 60% (3/5) when skipping Wednesday.
        XCTAssertEqual(plan.dropsBelowTargetCount, 1)

        // AttendanceSimulator fed directly from SQLite summary.
        let sim = SharedDomainBridge.simulate(
            presentUnits: dbSummary.presentUnits,
            absentUnits: dbSummary.absentUnits,
            targetPercent: dbSummary.targetPercent,
            attendClasses: 0,
            skipClasses: 1
        )
        XCTAssertEqual(sim.simulated.percentageHundredths, 6000)
        XCTAssertFalse(sim.simulated.isOnTrack)

        // Report formatter produces sorted active rows.
        let report = try repo.attendanceReport(semesterId: "sem-1", generatedEpochDay: monday)
        XCTAssertEqual(report.semesterName, "Fall 2026")
        XCTAssertEqual(report.rows.count, 2)
        XCTAssertEqual(report.rows.map(\.name), ["Algorithms", "Databases"])

        // Deleting holiday restores Tuesday slot expansion.
        XCTAssertTrue(try repo.deleteHoliday("hol-1"))
        XCTAssertEqual(try repo.scheduledOccurrences(semesterId: "sem-1", dateEpochDay: monday + 1).count, 1)
    }
}
