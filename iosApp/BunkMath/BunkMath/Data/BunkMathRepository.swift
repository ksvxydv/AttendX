import BunkMathShared
import Combine
import Foundation

/// Validation errors thrown by `BunkMathRepository` for invalid domain mutations.
nonisolated enum BunkMathRepositoryError: Error, LocalizedError, Equatable {
    case invalidUnits(Int)
    case storedUnitsOutOfRange
    case invalidTargetPercent(Int)
    case invalidDateRange(start: Int64, end: Int64)
    case invalidDayOfWeek(Int)
    case invalidTimeRange(start: Int, end: Int)
    case invalidEffectiveRange(from: Int64, to: Int64)
    case invalidBaseline(attended: Int, total: Int)
    case blankField(String)

    var errorDescription: String? {
        switch self {
        case .invalidUnits(let units):
            "Units must be in 1...\(Int32.max), got \(units)"
        case .storedUnitsOutOfRange:
            "Saved attendance data contains unsupported unit counts. Undo the last restore or import a valid backup."
        case .invalidTargetPercent(let target):
            "targetPercent must be in 1..100, got \(target)"
        case .invalidDateRange(let start, let end):
            "endDateEpochDay (\(end)) must be >= startDateEpochDay (\(start))"
        case .invalidDayOfWeek(let day):
            "dayOfWeek must be in 1..7, got \(day)"
        case .invalidTimeRange(let start, let end):
            "Invalid slot time range: \(start)..\(end)"
        case .invalidEffectiveRange(let from, let to):
            "effectiveToEpochDay (\(to)) must be >= effectiveFromEpochDay - 1 (\(from - 1))"
        case .invalidBaseline(let attended, let total):
            "Baseline totalUnits (\(total)) must be >= attendedUnits (\(attended)) and both must be in 0...\(Int32.max)"
        case .blankField(let field):
            "\(field) cannot be blank"
        }
    }
}

/// Notification hook invoked on the main actor after any committed repository or backup mutation.
typealias RepositoryMutationHandler = @Sendable () -> Void

/// Single write-path offline-first repository matching Android `AttendanceRepository.kt` v1.3.0.
///
/// All upserts use SQLite `INSERT ... ON CONFLICT(...) DO UPDATE SET ...` rather than
/// `INSERT OR REPLACE` so foreign-key `ON DELETE CASCADE` / `ON DELETE SET NULL` semantics
/// are never triggered accidentally.
nonisolated final class BunkMathRepository: @unchecked Sendable {
    let database: BunkMathDatabase
    private let clock: EpochClock
    var onDidMutate: RepositoryMutationHandler?

    init(
        database: BunkMathDatabase,
        clock: EpochClock = SystemEpochClock(),
        onDidMutate: RepositoryMutationHandler? = nil
    ) {
        self.database = database
        self.clock = clock
        self.onDidMutate = onDidMutate
    }

    // MARK: - Reads (Semesters, Subjects, Baselines, Slots, Records, Holidays)

    func getAllSemesters() throws -> [IOSSemester] {
        try database.perform { try Self.fetchAllSemesters($0) }
    }

    func getActiveSemester() throws -> IOSSemester? {
        try database.perform { conn in
            try conn.queryOne(
                """
                SELECT id, name, startDateEpochDay, endDateEpochDay, defaultTargetPercent, excusedPolicy, isActive, updatedAt
                FROM semesters
                WHERE isActive = 1
                LIMIT 1
                """,
                mapper: Self.mapSemester
            )
        }
    }

    func getSemesterById(_ semesterId: String) throws -> IOSSemester? {
        try database.perform { conn in
            try conn.queryOne(
                """
                SELECT id, name, startDateEpochDay, endDateEpochDay, defaultTargetPercent, excusedPolicy, isActive, updatedAt
                FROM semesters
                WHERE id = ?
                LIMIT 1
                """,
                bindings: [.text(semesterId)],
                mapper: Self.mapSemester
            )
        }
    }

    func getAllSubjects() throws -> [IOSSubject] {
        try database.perform { try Self.fetchAllSubjects($0) }
    }

    func getSubjects(semesterId: String) throws -> [IOSSubject] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT id, semesterId, name, code, colorArgb, targetPercentOverride, instructorName, meetingUrl, isArchived, updatedAt
                FROM subjects
                WHERE semesterId = ?
                ORDER BY isArchived ASC, name ASC
                """,
                bindings: [.text(semesterId)],
                mapper: Self.mapSubject
            )
        }
    }

    func getActiveSubjects(semesterId: String) throws -> [IOSSubject] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT id, semesterId, name, code, colorArgb, targetPercentOverride, instructorName, meetingUrl, isArchived, updatedAt
                FROM subjects
                WHERE semesterId = ? AND isArchived = 0
                ORDER BY name ASC
                """,
                bindings: [.text(semesterId)],
                mapper: Self.mapSubject
            )
        }
    }

    func getSubjectById(_ subjectId: String) throws -> IOSSubject? {
        try database.perform { conn in
            try conn.queryOne(
                """
                SELECT id, semesterId, name, code, colorArgb, targetPercentOverride, instructorName, meetingUrl, isArchived, updatedAt
                FROM subjects
                WHERE id = ?
                LIMIT 1
                """,
                bindings: [.text(subjectId)],
                mapper: Self.mapSubject
            )
        }
    }

    func getAllBaselines() throws -> [IOSSubjectBaseline] {
        try database.perform { try Self.fetchAllBaselines($0) }
    }

    func getBaselines(semesterId: String) throws -> [IOSSubjectBaseline] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT sb.subjectId, sb.componentType, sb.attendedUnits, sb.totalUnits, sb.updatedAt
                FROM subject_baselines sb
                INNER JOIN subjects s ON sb.subjectId = s.id
                WHERE s.semesterId = ?
                ORDER BY sb.subjectId ASC, sb.componentType ASC
                """,
                bindings: [.text(semesterId)],
                mapper: { try Self.mapBaseline($0) }
            )
        }
    }

    func getAllSlots() throws -> [IOSTimetableSlot] {
        try database.perform { try Self.fetchAllSlots($0) }
    }

    func getActiveSlots(semesterId: String) throws -> [IOSTimetableSlot] {
        try database.perform { try Self.fetchActiveSlots($0, semesterId: semesterId) }
    }

    func getSlotById(_ slotId: String) throws -> IOSTimetableSlot? {
        try database.perform { conn in
            try conn.queryOne(
                """
                SELECT id, subjectId, componentType, units, dayOfWeek, startTimeMinutes, endTimeMinutes, roomNumber, effectiveFromEpochDay, effectiveToEpochDay, updatedAt
                FROM timetable_slots
                WHERE id = ?
                LIMIT 1
                """,
                bindings: [.text(slotId)],
                mapper: { try Self.mapSlot($0) }
            )
        }
    }

    func getAllRecords() throws -> [IOSAttendanceRecord] {
        try database.perform { try Self.fetchAllRecords($0) }
    }

    func getRecords(semesterId: String) throws -> [IOSAttendanceRecord] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT ar.id, ar.subjectId, ar.componentType, ar.slotId, ar.dateEpochDay, ar.status, ar.unitsSnapshot, ar.note, ar.updatedAt
                FROM attendance_records ar
                INNER JOIN subjects s ON ar.subjectId = s.id
                WHERE s.semesterId = ?
                ORDER BY ar.dateEpochDay DESC, ar.updatedAt DESC
                """,
                bindings: [.text(semesterId)],
                mapper: { try Self.mapRecord($0) }
            )
        }
    }

    func getRecords(subjectId: String) throws -> [IOSAttendanceRecord] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt
                FROM attendance_records
                WHERE subjectId = ?
                ORDER BY dateEpochDay DESC, updatedAt DESC
                """,
                bindings: [.text(subjectId)],
                mapper: { try Self.mapRecord($0) }
            )
        }
    }

    func getRecords(dateEpochDay: Int64) throws -> [IOSAttendanceRecord] {
        try database.perform { conn in
            try conn.query(
                """
                SELECT id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt
                FROM attendance_records
                WHERE dateEpochDay = ?
                ORDER BY updatedAt ASC
                """,
                bindings: [.integer(dateEpochDay)],
                mapper: { try Self.mapRecord($0) }
            )
        }
    }

    func getRecord(slotId: String, dateEpochDay: Int64) throws -> IOSAttendanceRecord? {
        try database.perform { conn in
            try Self.fetchRecord(conn, slotId: slotId, dateEpochDay: dateEpochDay)
        }
    }

    func getAllHolidays() throws -> [IOSHoliday] {
        try database.perform { try Self.fetchAllHolidays($0) }
    }

    func getHolidays(semesterId: String) throws -> [IOSHoliday] {
        try database.perform { try Self.fetchHolidays($0, semesterId: semesterId) }
    }

    // MARK: - Schedule Expansion & Shared Math Queries

    /// Expands active (non-archived) timetable slots onto `dateEpochDay`, honoring holidays.
    func scheduledOccurrences(semesterId: String, dateEpochDay: Int64) throws -> [IOSScheduledOccurrence] {
        try database.perform { conn in
            let slots = try Self.fetchActiveSlots(conn, semesterId: semesterId)
            let holidays = try Self.fetchHolidays(conn, semesterId: semesterId)
            return TimetableExpander.shared.expand(
                slots: slots.map(\.toKotlin),
                holidays: holidays.map(\.toKotlin),
                fromEpochDay: dateEpochDay,
                toEpochDay: dateEpochDay
            ).map(IOSScheduledOccurrence.init(kotlin:))
        }
    }

    /// Returns extra classes and orphaned records (from closed or deleted slots) for `dateEpochDay`.
    /// Archived subjects are strictly excluded from extra-class lists.
    func extraClassRecords(semesterId: String, dateEpochDay: Int64) throws -> [IOSAttendanceRecord] {
        try database.perform { conn in
            let activeSubjectIds = Set(
                try conn.query(
                    "SELECT id FROM subjects WHERE semesterId = ? AND isArchived = 0",
                    bindings: [.text(semesterId)]
                ) { try $0.text(at: 0) }
            )
            guard !activeSubjectIds.isEmpty else { return [] }

            let slots = try Self.fetchActiveSlots(conn, semesterId: semesterId)
            let holidays = try Self.fetchHolidays(conn, semesterId: semesterId)
            let scheduledSlotIds = Set(
                TimetableExpander.shared.expand(
                    slots: slots.map(\.toKotlin),
                    holidays: holidays.map(\.toKotlin),
                    fromEpochDay: dateEpochDay,
                    toEpochDay: dateEpochDay
                ).map { $0.slot.id }
            )

            let dayRecords = try conn.query(
                """
                SELECT ar.id, ar.subjectId, ar.componentType, ar.slotId, ar.dateEpochDay, ar.status, ar.unitsSnapshot, ar.note, ar.updatedAt
                FROM attendance_records ar
                INNER JOIN subjects s ON ar.subjectId = s.id
                WHERE ar.dateEpochDay = ? AND s.semesterId = ? AND s.isArchived = 0
                ORDER BY ar.updatedAt ASC
                """,
                bindings: [.integer(dateEpochDay), .text(semesterId)],
                mapper: { try Self.mapRecord($0) }
            )

            return dayRecords.filter { record in
                guard activeSubjectIds.contains(record.subjectId) else { return false }
                guard let slotId = record.slotId else { return true }
                return !scheduledSlotIds.contains(slotId)
            }
        }
    }

    /// Computes a subject's exact attendance summary using `:shared`'s `AttendanceCalculator`.
    func subjectSummary(subjectId: String, semesterId: String) throws -> AttendanceSnapshot? {
        guard let semester = try getSemesterById(semesterId),
              let subject = try getSubjectById(subjectId) else {
            return nil
        }
        let baselines = try getBaselines(semesterId: semesterId)
        let records = try getRecords(semesterId: semesterId)
        return SharedDomainBridge.calculateForSubject(
            subject: subject,
            semester: semester,
            baselines: baselines,
            records: records
        )
    }

    /// Computes overall semester attendance using `:shared`'s `OverallSummaryUseCase`.
    func overallSummary(semesterId: String) throws -> AttendanceSnapshot? {
        guard let semester = try getSemesterById(semesterId) else { return nil }
        let subjects = try getSubjects(semesterId: semesterId)
        let baselines = try getBaselines(semesterId: semesterId)
        let records = try getRecords(semesterId: semesterId)
        return SharedDomainBridge.calculateOverall(
            semester: semester,
            subjects: subjects,
            baselines: baselines,
            records: records
        )
    }

    /// Plans leave impact across `[fromEpochDay, toEpochDay]` via `:shared`'s `LeavePlanner`.
    func leavePlan(semesterId: String, fromEpochDay: Int64, toEpochDay: Int64) throws -> LeavePlanResult? {
        guard let semester = try getSemesterById(semesterId) else { return nil }
        let subjects = try getSubjects(semesterId: semesterId)
        let baselines = try getBaselines(semesterId: semesterId)
        let records = try getRecords(semesterId: semesterId)
        let slots = try getActiveSlots(semesterId: semesterId)
        let holidays = try getHolidays(semesterId: semesterId)
        return SharedDomainBridge.planLeave(
            semester: semester,
            subjects: subjects,
            baselines: baselines,
            records: records,
            slots: slots,
            holidays: holidays,
            fromEpochDay: fromEpochDay,
            toEpochDay: toEpochDay
        )
    }

    /// Computes a calendar cell tone via `:shared`'s `DayToneCalculator`.
    func dayTone(semesterId: String, dateEpochDay: Int64) throws -> CalendarDayTone? {
        guard let semester = try getSemesterById(semesterId) else { return nil }
        let activeSubjects = try getActiveSubjects(semesterId: semesterId)
        let activeIds = Set(activeSubjects.map(\.id))
        let holidays = try getHolidays(semesterId: semesterId)
        let isHoliday = TimetableExpander.shared.isHoliday(
            epochDay: dateEpochDay,
            holidays: holidays.map(\.toKotlin)
        )
        let scheduled = try scheduledOccurrences(semesterId: semesterId, dateEpochDay: dateEpochDay)
        let dayRecords = try getRecords(dateEpochDay: dateEpochDay)
        return SharedDomainBridge.computeDayTone(
            activeSubjectIds: activeIds,
            dayRecords: dayRecords,
            excusedPolicy: semester.excusedPolicy,
            isHoliday: isHoliday,
            scheduledCount: scheduled.count
        )
    }

    /// Formats a monochrome report via `:shared`'s `AttendanceReportFormatter`.
    func attendanceReport(semesterId: String, generatedEpochDay: Int64) throws -> AttendanceReportData {
        let semester = try getSemesterById(semesterId)
        let subjects = semester != nil ? try getSubjects(semesterId: semesterId) : []
        let baselines = semester != nil ? try getBaselines(semesterId: semesterId) : []
        let records = semester != nil ? try getRecords(semesterId: semesterId) : []
        return SharedDomainBridge.formatReport(
            semester: semester,
            subjects: subjects,
            baselines: baselines,
            records: records,
            generatedEpochDay: generatedEpochDay
        )
    }

    // MARK: - Single Write Path: Attendance Mutations

    /// Records or updates attendance for a scheduled slot or extra class (`1`/`2`/`3`+ units).
    /// When `slotId` is non-nil, writes are idempotent on `(slotId, dateEpochDay)`.
    @discardableResult
    func mark(
        subjectId: String,
        componentType: IOSComponentType,
        slotId: String?,
        dateEpochDay: Int64,
        status: IOSAttendanceStatus,
        unitsSnapshot: Int,
        note: String? = nil,
        recordId: String? = nil
    ) throws -> IOSAttendanceRecord {
        guard unitsSnapshot >= 1, Int32(exactly: unitsSnapshot) != nil else {
            throw BunkMathRepositoryError.invalidUnits(unitsSnapshot)
        }
        let now = clock.nowMillis()
        let persisted = try database.inTransaction { conn -> IOSAttendanceRecord in
            let existing: IOSAttendanceRecord?
            if let slotId {
                existing = try Self.fetchRecord(conn, slotId: slotId, dateEpochDay: dateEpochDay)
            } else if let recordId {
                existing = try Self.fetchRecord(conn, id: recordId)
            } else {
                existing = nil
            }

            let record = IOSAttendanceRecord(
                id: existing?.id ?? recordId ?? UUID().uuidString,
                subjectId: subjectId,
                componentType: componentType,
                slotId: slotId,
                dateEpochDay: dateEpochDay,
                status: status,
                unitsSnapshot: unitsSnapshot,
                note: note,
                updatedAt: now
            )
            try Self.upsertRecord(conn, record)
            return record
        }
        onDidMutate?()
        return persisted
    }

    /// Removes a recorded status for `(slotId, dateEpochDay)`. Returns `true` if a row was deleted.
    @discardableResult
    func unmark(slotId: String, dateEpochDay: Int64) throws -> Bool {
        let deleted = try database.perform { conn in
            try conn.execute(
                "DELETE FROM attendance_records WHERE slotId = ? AND dateEpochDay = ?",
                bindings: [.text(slotId), .integer(dateEpochDay)]
            ) > 0
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    /// Removes a recorded status by `recordId` (for extra classes or orphaned records).
    @discardableResult
    func unmarkById(_ recordId: String) throws -> Bool {
        let deleted = try database.perform { conn in
            try conn.execute(
                "DELETE FROM attendance_records WHERE id = ?",
                bindings: [.text(recordId)]
            ) > 0
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    /// Bulk catch-up: atomically applies `status` only to **unmarked** scheduled slots in a day
    /// group by default (`overwriteExisting = false`), returning a reversible token for Undo.
    @discardableResult
    func markDayGroupStatus(
        semesterId: String,
        dateEpochDay: Int64,
        status: IOSAttendanceStatus,
        overwriteExisting: Bool = false
    ) throws -> CancelledDaySnapshot {
        let now = clock.nowMillis()
        let snapshot = try database.inTransaction { conn -> CancelledDaySnapshot in
            let slots = try Self.fetchActiveSlots(conn, semesterId: semesterId)
            let holidays = try Self.fetchHolidays(conn, semesterId: semesterId)
            let occurrences = TimetableExpander.shared.expand(
                slots: slots.map(\.toKotlin),
                holidays: holidays.map(\.toKotlin),
                fromEpochDay: dateEpochDay,
                toEpochDay: dateEpochDay
            )

            var affectedSlotIds: [String] = []
            var previousRecords: [IOSAttendanceRecord] = []

            for occurrence in occurrences {
                let slot = occurrence.slot
                let existing = try Self.fetchRecord(conn, slotId: slot.id, dateEpochDay: dateEpochDay)
                if existing != nil && !overwriteExisting {
                    continue
                }
                affectedSlotIds.append(slot.id)
                if let existing {
                    previousRecords.append(existing)
                }
                let updated = IOSAttendanceRecord(
                    id: existing?.id ?? UUID().uuidString,
                    subjectId: slot.subjectId,
                    componentType: IOSComponentType(kotlin: slot.componentType),
                    slotId: slot.id,
                    dateEpochDay: dateEpochDay,
                    status: status,
                    unitsSnapshot: Int(slot.units),
                    note: existing?.note,
                    updatedAt: now
                )
                try Self.upsertRecord(conn, updated)
            }

            return CancelledDaySnapshot(
                dateEpochDay: dateEpochDay,
                affectedSlotIds: affectedSlotIds,
                previousRecords: previousRecords
            )
        }
        if snapshot.updatedCount > 0 {
            onDidMutate?()
        }
        return snapshot
    }

    /// Convenience wrapper mirroring Android's `markDayCancelledWithSnapshot`.
    @discardableResult
    func markDayCancelledWithSnapshot(
        semesterId: String,
        dateEpochDay: Int64,
        overwriteExisting: Bool = false
    ) throws -> CancelledDaySnapshot {
        try markDayGroupStatus(
            semesterId: semesterId,
            dateEpochDay: dateEpochDay,
            status: .cancelled,
            overwriteExisting: overwriteExisting
        )
    }

    /// Atomically restores all slot statuses captured in `snapshot`.
    func restoreDaySnapshot(_ snapshot: CancelledDaySnapshot) throws {
        guard !snapshot.affectedSlotIds.isEmpty else { return }
        let previousBySlotId = Dictionary(
            snapshot.previousRecords.compactMap { record in
                record.slotId.map { ($0, record) }
            },
            uniquingKeysWith: { _, latest in latest }
        )

        try database.inTransaction { conn in
            for slotId in snapshot.affectedSlotIds {
                if let prior = previousBySlotId[slotId] {
                    try Self.upsertRecord(conn, prior)
                } else {
                    try conn.execute(
                        "DELETE FROM attendance_records WHERE slotId = ? AND dateEpochDay = ?",
                        bindings: [.text(slotId), .integer(snapshot.dateEpochDay)]
                    )
                }
            }
        }
        onDidMutate?()
    }

    // MARK: - Semesters

    func upsertSemester(_ semester: IOSSemester) throws {
        try Self.validateSemester(semester)
        var stamped = semester
        stamped.updatedAt = clock.nowMillis()
        try database.inTransaction { conn in
            if stamped.isActive {
                try conn.execute(
                    "UPDATE semesters SET isActive = 0, updatedAt = ? WHERE isActive = 1",
                    bindings: [.integer(stamped.updatedAt)]
                )
            }
            try Self.upsertSemester(conn, stamped)
        }
        onDidMutate?()
    }

    func setActiveSemester(_ semesterId: String) throws {
        let now = clock.nowMillis()
        try database.inTransaction { conn in
            try conn.execute(
                "UPDATE semesters SET isActive = 0, updatedAt = ? WHERE isActive = 1",
                bindings: [.integer(now)]
            )
            try conn.execute(
                "UPDATE semesters SET isActive = 1, updatedAt = ? WHERE id = ?",
                bindings: [.integer(now), .text(semesterId)]
            )
        }
        onDidMutate?()
    }

    @discardableResult
    func deleteSemester(_ semesterId: String) throws -> Bool {
        let now = clock.nowMillis()
        let deleted = try database.inTransaction { conn -> Bool in
            let wasActive = try conn.queryOne(
                "SELECT isActive FROM semesters WHERE id = ? LIMIT 1",
                bindings: [.text(semesterId)]
            ) { $0.bool(at: 0) } ?? false

            let removed = try conn.execute(
                "DELETE FROM semesters WHERE id = ?",
                bindings: [.text(semesterId)]
            ) > 0

            if removed && wasActive {
                let fallbackId = try conn.queryOne(
                    """
                    SELECT id FROM semesters
                    ORDER BY startDateEpochDay DESC, updatedAt DESC
                    LIMIT 1
                    """,
                    mapper: { try $0.text(at: 0) }
                )
                if let fallbackId {
                    try conn.execute(
                        "UPDATE semesters SET isActive = 1, updatedAt = ? WHERE id = ?",
                        bindings: [.integer(now), .text(fallbackId)]
                    )
                }
            }
            return removed
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    // MARK: - Subjects & Baselines

    func upsertSubject(_ subject: IOSSubject) throws {
        try Self.validateSubject(subject)
        var stamped = subject
        stamped.updatedAt = clock.nowMillis()
        try database.perform { try Self.upsertSubject($0, stamped) }
        onDidMutate?()
    }

    /// Atomically saves a subject and its mid-semester baselines in one SQLite transaction.
    func saveSubjectWithBaselines(_ subject: IOSSubject, baselines: [IOSSubjectBaseline]) throws {
        try Self.validateSubject(subject)
        for baseline in baselines {
            try Self.validateBaseline(baseline)
        }
        let now = clock.nowMillis()
        var stampedSubject = subject
        stampedSubject.updatedAt = now
        try database.inTransaction { conn in
            try Self.upsertSubject(conn, stampedSubject)
            for var baseline in baselines {
                baseline.updatedAt = now
                try Self.upsertBaseline(conn, baseline)
            }
        }
        onDidMutate?()
    }

    func setSubjectArchived(_ subjectId: String, isArchived: Bool) throws {
        let now = clock.nowMillis()
        _ = try database.perform { conn in
            try conn.execute(
                "UPDATE subjects SET isArchived = ?, updatedAt = ? WHERE id = ?",
                bindings: [.bool(isArchived), .integer(now), .text(subjectId)]
            )
        }
        onDidMutate?()
    }

    @discardableResult
    func deleteSubject(_ subjectId: String) throws -> Bool {
        let deleted = try database.perform { conn in
            try conn.execute(
                "DELETE FROM subjects WHERE id = ?",
                bindings: [.text(subjectId)]
            ) > 0
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    func upsertBaseline(_ baseline: IOSSubjectBaseline) throws {
        try Self.validateBaseline(baseline)
        var stamped = baseline
        stamped.updatedAt = clock.nowMillis()
        try database.perform { try Self.upsertBaseline($0, stamped) }
        onDidMutate?()
    }

    @discardableResult
    func deleteBaseline(subjectId: String, componentType: IOSComponentType) throws -> Bool {
        let deleted = try database.perform { conn in
            try conn.execute(
                "DELETE FROM subject_baselines WHERE subjectId = ? AND componentType = ?",
                bindings: [.text(subjectId), .text(componentType.rawValue)]
            ) > 0
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    // MARK: - Timetable Slots (Hardened v1.3.0 Invariants)

    func upsertSlot(_ slot: IOSTimetableSlot) throws {
        try Self.validateSlot(slot)
        var stamped = slot
        stamped.updatedAt = clock.nowMillis()
        try database.perform { try Self.upsertSlot($0, stamped) }
        onDidMutate?()
    }

    func closeSlot(_ slotId: String, effectiveToEpochDay: Int64) throws {
        let now = clock.nowMillis()
        try database.perform { conn in
            try Self.closeSlot(conn, slotId: slotId, effectiveToEpochDay: effectiveToEpochDay, updatedAt: now)
        }
        onDidMutate?()
    }

    /// Removes a newly created slot (`effectiveFromEpochDay >= todayEpochDay` with zero records)
    /// directly, or closes an existing/recorded slot strictly at `todayEpochDay - 1` (or
    /// `effectiveFromEpochDay - 1` if future-dated) without extending `effectiveTo` to today or
    /// future record dates. Any recorded marks on or after `todayEpochDay` remain visible as
    /// orphaned extra classes.
    func removeOrCloseSlot(_ slot: IOSTimetableSlot, todayEpochDay: Int64) throws {
        let now = clock.nowMillis()
        try database.inTransaction { conn in
            let recordCount = try conn.queryInt64(
                "SELECT COUNT(*) FROM attendance_records WHERE slotId = ?",
                bindings: [.text(slot.id)]
            )
            if slot.effectiveFromEpochDay >= todayEpochDay && recordCount == 0 {
                try conn.execute(
                    "DELETE FROM timetable_slots WHERE id = ?",
                    bindings: [.text(slot.id)]
                )
            } else {
                let effectiveTo = slot.effectiveFromEpochDay <= todayEpochDay
                    ? todayEpochDay - 1
                    : slot.effectiveFromEpochDay - 1
                try Self.closeSlot(conn, slotId: slot.id, effectiveToEpochDay: effectiveTo, updatedAt: now)
            }
        }
        onDidMutate?()
    }

    /// Replaces `oldSlotId` with `newSlot` inside a single transaction:
    /// 1. Upserts `newSlot`.
    /// 2. Re-points attendance records for `oldSlotId` on or after `newSlot.effectiveFromEpochDay`
    ///    to `newSlot.id` (zero hidden or double-counted marks).
    /// 3. Closes `oldSlotId` at `newSlot.effectiveFromEpochDay - 1`.
    func replaceSlot(oldSlotId: String, newSlot: IOSTimetableSlot) throws {
        try Self.validateSlot(newSlot)
        let now = clock.nowMillis()
        var stamped = newSlot
        stamped.updatedAt = now
        try database.inTransaction { conn in
            try Self.upsertSlot(conn, stamped)
            if oldSlotId != stamped.id {
                try conn.execute(
                    """
                    UPDATE attendance_records
                    SET slotId = ?, updatedAt = ?
                    WHERE slotId = ? AND dateEpochDay >= ?
                    """,
                    bindings: [
                        .text(stamped.id),
                        .integer(now),
                        .text(oldSlotId),
                        .integer(stamped.effectiveFromEpochDay),
                    ]
                )
                try Self.closeSlot(
                    conn,
                    slotId: oldSlotId,
                    effectiveToEpochDay: stamped.effectiveFromEpochDay - 1,
                    updatedAt: now
                )
            }
        }
        onDidMutate?()
    }

    // MARK: - Holidays & Breaks

    func upsertHoliday(_ holiday: IOSHoliday) throws {
        try Self.validateHoliday(holiday)
        var stamped = holiday
        stamped.updatedAt = clock.nowMillis()
        try database.perform { try Self.upsertHoliday($0, stamped) }
        onDidMutate?()
    }

    @discardableResult
    func deleteHoliday(_ holidayId: String) throws -> Bool {
        let deleted = try database.perform { conn in
            try conn.execute(
                "DELETE FROM holidays WHERE id = ?",
                bindings: [.text(holidayId)]
            ) > 0
        }
        if deleted {
            onDidMutate?()
        }
        return deleted
    }

    // MARK: - Validation Helpers

    private static func validateSemester(_ semester: IOSSemester) throws {
        if semester.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw BunkMathRepositoryError.blankField("semester.name")
        }
        if !(1...100).contains(semester.defaultTargetPercent) {
            throw BunkMathRepositoryError.invalidTargetPercent(semester.defaultTargetPercent)
        }
        if semester.endDateEpochDay < semester.startDateEpochDay {
            throw BunkMathRepositoryError.invalidDateRange(
                start: semester.startDateEpochDay,
                end: semester.endDateEpochDay
            )
        }
    }

    private static func validateSubject(_ subject: IOSSubject) throws {
        if subject.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw BunkMathRepositoryError.blankField("subject.name")
        }
        if let override = subject.targetPercentOverride, !(1...100).contains(override) {
            throw BunkMathRepositoryError.invalidTargetPercent(override)
        }
    }

    private static func validateBaseline(_ baseline: IOSSubjectBaseline) throws {
        if baseline.attendedUnits < 0 || baseline.totalUnits < baseline.attendedUnits ||
            Int32(exactly: baseline.totalUnits) == nil {
            throw BunkMathRepositoryError.invalidBaseline(
                attended: baseline.attendedUnits,
                total: baseline.totalUnits
            )
        }
    }

    private static func validateSlot(_ slot: IOSTimetableSlot) throws {
        if slot.units < 1 || Int32(exactly: slot.units) == nil {
            throw BunkMathRepositoryError.invalidUnits(slot.units)
        }
        if !(1...7).contains(slot.dayOfWeek) {
            throw BunkMathRepositoryError.invalidDayOfWeek(slot.dayOfWeek)
        }
        if !(0...1439).contains(slot.startTimeMinutes) ||
            !((slot.startTimeMinutes + 1)...1440).contains(slot.endTimeMinutes) {
            throw BunkMathRepositoryError.invalidTimeRange(
                start: slot.startTimeMinutes,
                end: slot.endTimeMinutes
            )
        }
        if let end = slot.effectiveToEpochDay, end < slot.effectiveFromEpochDay - 1 {
            throw BunkMathRepositoryError.invalidEffectiveRange(from: slot.effectiveFromEpochDay, to: end)
        }
    }

    private static func validateHoliday(_ holiday: IOSHoliday) throws {
        if holiday.label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw BunkMathRepositoryError.blankField("holiday.label")
        }
        if holiday.endDateEpochDay < holiday.startDateEpochDay {
            throw BunkMathRepositoryError.invalidDateRange(
                start: holiday.startDateEpochDay,
                end: holiday.endDateEpochDay
            )
        }
    }

    // MARK: - Internal SQLite Helpers (Reused by IOSBackupManager)

    static func fetchAllSemesters(_ conn: SQLiteConnection) throws -> [IOSSemester] {
        try conn.query(
            """
            SELECT id, name, startDateEpochDay, endDateEpochDay, defaultTargetPercent, excusedPolicy, isActive, updatedAt
            FROM semesters
            ORDER BY startDateEpochDay DESC
            """,
            mapper: mapSemester
        )
    }

    static func fetchAllSubjects(_ conn: SQLiteConnection) throws -> [IOSSubject] {
        try conn.query(
            """
            SELECT id, semesterId, name, code, colorArgb, targetPercentOverride, instructorName, meetingUrl, isArchived, updatedAt
            FROM subjects
            ORDER BY semesterId ASC, isArchived ASC, name ASC
            """,
            mapper: mapSubject
        )
    }

    static func fetchAllBaselines(_ conn: SQLiteConnection, forBackup: Bool = false) throws -> [IOSSubjectBaseline] {
        try conn.query(
            """
            SELECT subjectId, componentType, attendedUnits, totalUnits, updatedAt
            FROM subject_baselines
            ORDER BY subjectId ASC, componentType ASC
            """,
            mapper: { try mapBaseline($0, forBackup: forBackup) }
        )
    }

    static func fetchAllSlots(_ conn: SQLiteConnection, forBackup: Bool = false) throws -> [IOSTimetableSlot] {
        try conn.query(
            """
            SELECT id, subjectId, componentType, units, dayOfWeek, startTimeMinutes, endTimeMinutes, roomNumber, effectiveFromEpochDay, effectiveToEpochDay, updatedAt
            FROM timetable_slots
            ORDER BY subjectId ASC, dayOfWeek ASC, startTimeMinutes ASC
            """,
            mapper: { try mapSlot($0, forBackup: forBackup) }
        )
    }

    static func fetchActiveSlots(_ conn: SQLiteConnection, semesterId: String) throws -> [IOSTimetableSlot] {
        try conn.query(
            """
            SELECT ts.id, ts.subjectId, ts.componentType, ts.units, ts.dayOfWeek, ts.startTimeMinutes, ts.endTimeMinutes, ts.roomNumber, ts.effectiveFromEpochDay, ts.effectiveToEpochDay, ts.updatedAt
            FROM timetable_slots ts
            INNER JOIN subjects s ON ts.subjectId = s.id
            WHERE s.semesterId = ? AND s.isArchived = 0
            ORDER BY ts.dayOfWeek ASC, ts.startTimeMinutes ASC
            """,
            bindings: [.text(semesterId)],
            mapper: { try mapSlot($0) }
        )
    }

    static func fetchAllRecords(_ conn: SQLiteConnection, forBackup: Bool = false) throws -> [IOSAttendanceRecord] {
        try conn.query(
            """
            SELECT id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt
            FROM attendance_records
            ORDER BY dateEpochDay DESC, updatedAt DESC
            """,
            mapper: { try mapRecord($0, forBackup: forBackup) }
        )
    }

    static func fetchAllHolidays(_ conn: SQLiteConnection) throws -> [IOSHoliday] {
        try conn.query(
            """
            SELECT id, semesterId, startDateEpochDay, endDateEpochDay, label, updatedAt
            FROM holidays
            ORDER BY startDateEpochDay ASC
            """,
            mapper: mapHoliday
        )
    }

    static func fetchHolidays(_ conn: SQLiteConnection, semesterId: String) throws -> [IOSHoliday] {
        try conn.query(
            """
            SELECT id, semesterId, startDateEpochDay, endDateEpochDay, label, updatedAt
            FROM holidays
            WHERE semesterId = ?
            ORDER BY startDateEpochDay ASC
            """,
            bindings: [.text(semesterId)],
            mapper: mapHoliday
        )
    }

    static func fetchRecord(_ conn: SQLiteConnection, slotId: String, dateEpochDay: Int64) throws -> IOSAttendanceRecord? {
        try conn.queryOne(
            """
            SELECT id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt
            FROM attendance_records
            WHERE slotId = ? AND dateEpochDay = ?
            LIMIT 1
            """,
            bindings: [.text(slotId), .integer(dateEpochDay)],
            mapper: { try mapRecord($0) }
        )
    }

    static func fetchRecord(_ conn: SQLiteConnection, id: String) throws -> IOSAttendanceRecord? {
        try conn.queryOne(
            """
            SELECT id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt
            FROM attendance_records
            WHERE id = ?
            LIMIT 1
            """,
            bindings: [.text(id)],
            mapper: { try mapRecord($0) }
        )
    }

    static func upsertSemester(_ conn: SQLiteConnection, _ s: IOSSemester) throws {
        try conn.execute(
            """
            INSERT INTO semesters (id, name, startDateEpochDay, endDateEpochDay, defaultTargetPercent, excusedPolicy, isActive, updatedAt)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                startDateEpochDay = excluded.startDateEpochDay,
                endDateEpochDay = excluded.endDateEpochDay,
                defaultTargetPercent = excluded.defaultTargetPercent,
                excusedPolicy = excluded.excusedPolicy,
                isActive = excluded.isActive,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(s.id),
                .text(s.name),
                .integer(s.startDateEpochDay),
                .integer(s.endDateEpochDay),
                .integer(Int64(s.defaultTargetPercent)),
                .text(s.excusedPolicy.rawValue),
                .bool(s.isActive),
                .integer(s.updatedAt),
            ]
        )
    }

    static func upsertSubject(_ conn: SQLiteConnection, _ s: IOSSubject) throws {
        try conn.execute(
            """
            INSERT INTO subjects (id, semesterId, name, code, colorArgb, targetPercentOverride, instructorName, meetingUrl, isArchived, updatedAt)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                semesterId = excluded.semesterId,
                name = excluded.name,
                code = excluded.code,
                colorArgb = excluded.colorArgb,
                targetPercentOverride = excluded.targetPercentOverride,
                instructorName = excluded.instructorName,
                meetingUrl = excluded.meetingUrl,
                isArchived = excluded.isArchived,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(s.id),
                .text(s.semesterId),
                .text(s.name),
                .optionalText(s.code),
                .integer(s.colorArgb),
                .optionalInt(s.targetPercentOverride),
                .optionalText(s.instructorName),
                .optionalText(s.meetingUrl),
                .bool(s.isArchived),
                .integer(s.updatedAt),
            ]
        )
    }

    static func upsertBaseline(_ conn: SQLiteConnection, _ b: IOSSubjectBaseline) throws {
        try conn.execute(
            """
            INSERT INTO subject_baselines (subjectId, componentType, attendedUnits, totalUnits, updatedAt)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(subjectId, componentType) DO UPDATE SET
                attendedUnits = excluded.attendedUnits,
                totalUnits = excluded.totalUnits,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(b.subjectId),
                .text(b.componentType.rawValue),
                .integer(Int64(b.attendedUnits)),
                .integer(Int64(b.totalUnits)),
                .integer(b.updatedAt),
            ]
        )
    }

    static func upsertSlot(_ conn: SQLiteConnection, _ slot: IOSTimetableSlot) throws {
        try conn.execute(
            """
            INSERT INTO timetable_slots (id, subjectId, componentType, units, dayOfWeek, startTimeMinutes, endTimeMinutes, roomNumber, effectiveFromEpochDay, effectiveToEpochDay, updatedAt)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                subjectId = excluded.subjectId,
                componentType = excluded.componentType,
                units = excluded.units,
                dayOfWeek = excluded.dayOfWeek,
                startTimeMinutes = excluded.startTimeMinutes,
                endTimeMinutes = excluded.endTimeMinutes,
                roomNumber = excluded.roomNumber,
                effectiveFromEpochDay = excluded.effectiveFromEpochDay,
                effectiveToEpochDay = excluded.effectiveToEpochDay,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(slot.id),
                .text(slot.subjectId),
                .text(slot.componentType.rawValue),
                .integer(Int64(slot.units)),
                .integer(Int64(slot.dayOfWeek)),
                .integer(Int64(slot.startTimeMinutes)),
                .integer(Int64(slot.endTimeMinutes)),
                .optionalText(slot.roomNumber),
                .integer(slot.effectiveFromEpochDay),
                .optionalInt64(slot.effectiveToEpochDay),
                .integer(slot.updatedAt),
            ]
        )
    }

    static func closeSlot(_ conn: SQLiteConnection, slotId: String, effectiveToEpochDay: Int64, updatedAt: Int64) throws {
        try conn.execute(
            "UPDATE timetable_slots SET effectiveToEpochDay = ?, updatedAt = ? WHERE id = ?",
            bindings: [.integer(effectiveToEpochDay), .integer(updatedAt), .text(slotId)]
        )
    }

    static func upsertRecord(_ conn: SQLiteConnection, _ r: IOSAttendanceRecord) throws {
        try conn.execute(
            """
            INSERT INTO attendance_records (id, subjectId, componentType, slotId, dateEpochDay, status, unitsSnapshot, note, updatedAt)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                subjectId = excluded.subjectId,
                componentType = excluded.componentType,
                slotId = excluded.slotId,
                dateEpochDay = excluded.dateEpochDay,
                status = excluded.status,
                unitsSnapshot = excluded.unitsSnapshot,
                note = excluded.note,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(r.id),
                .text(r.subjectId),
                .text(r.componentType.rawValue),
                .optionalText(r.slotId),
                .integer(r.dateEpochDay),
                .text(r.status.rawValue),
                .integer(Int64(r.unitsSnapshot)),
                .optionalText(r.note),
                .integer(r.updatedAt),
            ]
        )
    }

    static func upsertHoliday(_ conn: SQLiteConnection, _ h: IOSHoliday) throws {
        try conn.execute(
            """
            INSERT INTO holidays (id, semesterId, startDateEpochDay, endDateEpochDay, label, updatedAt)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                semesterId = excluded.semesterId,
                startDateEpochDay = excluded.startDateEpochDay,
                endDateEpochDay = excluded.endDateEpochDay,
                label = excluded.label,
                updatedAt = excluded.updatedAt
            """,
            bindings: [
                .text(h.id),
                .text(h.semesterId),
                .integer(h.startDateEpochDay),
                .integer(h.endDateEpochDay),
                .text(h.label),
                .integer(h.updatedAt),
            ]
        )
    }

    // MARK: - Row Mappers

    private static func mapSemester(_ row: SQLiteRow) throws -> IOSSemester {
        let policyRaw = try row.text(at: 5)
        guard let policy = IOSExcusedPolicy(rawValue: policyRaw) else {
            throw BackupValidationError.invalidValue("Invalid excusedPolicy '\(policyRaw)' in database.")
        }
        return IOSSemester(
            id: try row.text(at: 0),
            name: try row.text(at: 1),
            startDateEpochDay: row.int64(at: 2),
            endDateEpochDay: row.int64(at: 3),
            defaultTargetPercent: row.int(at: 4),
            excusedPolicy: policy,
            isActive: row.bool(at: 6),
            updatedAt: row.int64(at: 7)
        )
    }

    private static func mapSubject(_ row: SQLiteRow) throws -> IOSSubject {
        IOSSubject(
            id: try row.text(at: 0),
            semesterId: try row.text(at: 1),
            name: try row.text(at: 2),
            code: row.optionalText(at: 3),
            colorArgb: row.int64(at: 4),
            targetPercentOverride: row.optionalInt(at: 5),
            instructorName: row.optionalText(at: 6),
            meetingUrl: row.optionalText(at: 7),
            isArchived: row.bool(at: 8),
            updatedAt: row.int64(at: 9)
        )
    }

    private static func mapBaseline(_ row: SQLiteRow, forBackup: Bool = false) throws -> IOSSubjectBaseline {
        let componentRaw = try row.text(at: 1)
        guard let component = IOSComponentType(rawValue: componentRaw) else {
            throw BackupValidationError.invalidValue("Invalid componentType '\(componentRaw)' in database.")
        }
        return IOSSubjectBaseline(
            subjectId: try row.text(at: 0),
            componentType: component,
            attendedUnits: try readUnits(row, at: 2, forBackup: forBackup),
            totalUnits: try readUnits(row, at: 3, forBackup: forBackup),
            updatedAt: row.int64(at: 4)
        )
    }

    private static func mapSlot(_ row: SQLiteRow, forBackup: Bool = false) throws -> IOSTimetableSlot {
        let componentRaw = try row.text(at: 2)
        guard let component = IOSComponentType(rawValue: componentRaw) else {
            throw BackupValidationError.invalidValue("Invalid componentType '\(componentRaw)' in database.")
        }
        return IOSTimetableSlot(
            id: try row.text(at: 0),
            subjectId: try row.text(at: 1),
            componentType: component,
            units: try readUnits(row, at: 3, forBackup: forBackup),
            dayOfWeek: row.int(at: 4),
            startTimeMinutes: row.int(at: 5),
            endTimeMinutes: row.int(at: 6),
            roomNumber: row.optionalText(at: 7),
            effectiveFromEpochDay: row.int64(at: 8),
            effectiveToEpochDay: row.optionalInt64(at: 9),
            updatedAt: row.int64(at: 10)
        )
    }

    private static func mapRecord(_ row: SQLiteRow, forBackup: Bool = false) throws -> IOSAttendanceRecord {
        let componentRaw = try row.text(at: 2)
        guard let component = IOSComponentType(rawValue: componentRaw) else {
            throw BackupValidationError.invalidValue("Invalid componentType '\(componentRaw)' in database.")
        }
        let statusRaw = try row.text(at: 5)
        guard let status = IOSAttendanceStatus(rawValue: statusRaw) else {
            throw BackupValidationError.invalidValue("Invalid attendance status '\(statusRaw)' in database.")
        }
        return IOSAttendanceRecord(
            id: try row.text(at: 0),
            subjectId: try row.text(at: 1),
            componentType: component,
            slotId: row.optionalText(at: 3),
            dateEpochDay: row.int64(at: 4),
            status: status,
            unitsSnapshot: try readUnits(row, at: 6, forBackup: forBackup),
            note: row.optionalText(at: 7),
            updatedAt: row.int64(at: 8)
        )
    }

    // Preserve raw values in safety snapshots so legacy invalid rows do not block a restore.
    private static func readUnits(_ row: SQLiteRow, at index: Int32, forBackup: Bool) throws -> Int {
        let units = row.int(at: index)
        guard forBackup || Int32(exactly: units) != nil else {
            throw BunkMathRepositoryError.storedUnitsOutOfRange
        }
        return units
    }

    private static func mapHoliday(_ row: SQLiteRow) throws -> IOSHoliday {
        IOSHoliday(
            id: try row.text(at: 0),
            semesterId: try row.text(at: 1),
            startDateEpochDay: row.int64(at: 2),
            endDateEpochDay: row.int64(at: 3),
            label: try row.text(at: 4),
            updatedAt: row.int64(at: 5)
        )
    }
}

// MARK: - Observable SwiftUI Store

/// Main-actor observable façade over `BunkMathRepository` and `IOSBackupManager`.
/// Automatically publishes fresh snapshots after any committed mutation.
@MainActor
final class BunkMathStore: ObservableObject {
    let repository: BunkMathRepository
    let preferencesStore: IOSPreferencesStore
    let backupManager: IOSBackupManager
    let widgetSnapshotStore: WidgetSnapshotStoring
    let widgetClock: EpochClock

    @Published private(set) var semesters: [IOSSemester] = []
    @Published private(set) var activeSemester: IOSSemester?
    @Published private(set) var subjects: [IOSSubject] = []
    @Published private(set) var baselines: [IOSSubjectBaseline] = []
    @Published private(set) var activeSlots: [IOSTimetableSlot] = []
    @Published private(set) var records: [IOSAttendanceRecord] = []
    @Published private(set) var holidays: [IOSHoliday] = []
    @Published private(set) var preferences: IOSPreferences = .default
    @Published private(set) var lastError: String?
    @Published private(set) var requiresBackupRecovery = false
    /// Invoked after semester, timetable, holiday, or backup changes in production builds only.
    var onScheduleDidChange: (() -> Void)?
    private let refreshCounter = RefreshGenerationCounter()

    init(
        repository: BunkMathRepository,
        preferencesStore: IOSPreferencesStore,
        backupManager: IOSBackupManager,
        widgetSnapshotStore: WidgetSnapshotStoring = NoopWidgetSnapshotStore(),
        widgetClock: EpochClock = SystemEpochClock()
    ) {
        self.repository = repository
        self.preferencesStore = preferencesStore
        self.backupManager = backupManager
        self.widgetSnapshotStore = widgetSnapshotStore
        self.widgetClock = widgetClock

        let counter = self.refreshCounter
        self.repository.onDidMutate = { [weak self] in
            let capturedGen = counter.current()
            Task { @MainActor [weak self] in
                guard let self, counter.current() == capturedGen else { return }
                self.refresh()
            }
        }
        refresh()
    }

    /// Reloads all published state from SQLite and `UserDefaults`, then syncs the widget snapshot.
    func refresh() {
        refreshCounter.increment()
        do {
            let allSemesters = try repository.getAllSemesters()
            let active = allSemesters.first(where: \.isActive)
            semesters = allSemesters
            activeSemester = active

            if let semesterId = active?.id {
                subjects = try repository.getSubjects(semesterId: semesterId)
                baselines = try repository.getBaselines(semesterId: semesterId)
                activeSlots = try repository.getActiveSlots(semesterId: semesterId)
                records = try repository.getRecords(semesterId: semesterId)
                holidays = try repository.getHolidays(semesterId: semesterId)
            } else {
                subjects = []
                baselines = []
                activeSlots = []
                records = []
                holidays = []
            }
            preferences = preferencesStore.currentPreferences()
            lastError = nil
            requiresBackupRecovery = false
            syncWidgetSnapshot()
        } catch {
            requiresBackupRecovery = (error as? BunkMathRepositoryError) == .storedUnitsOutOfRange
            lastError = error.localizedDescription
        }
    }

    func recordError(_ message: String) {
        lastError = message
    }

    func clearError() {
        lastError = nil
    }
}

private nonisolated final class RefreshGenerationCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Int = 0

    func current() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return value
    }

    func increment() {
        lock.lock()
        value &+= 1
        lock.unlock()
    }
}
