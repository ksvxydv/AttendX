import BunkMathShared
import Foundation

// MARK: - Swift Domain Enums

/// Swift mirror of Kotlin `ComponentType` matching exact Android wire/DB strings.
nonisolated enum IOSComponentType: String, Codable, CaseIterable, Sendable, Hashable {
    case lecture = "LECTURE"
    case tutorial = "TUTORIAL"
    case lab = "LAB"

    var defaultUnits: Int { 1 }

    var toKotlin: ComponentType {
        switch self {
        case .lecture: .lecture
        case .tutorial: .tutorial
        case .lab: .lab
        }
    }

    init(kotlin: ComponentType) {
        switch kotlin {
        case .lecture: self = .lecture
        case .tutorial: self = .tutorial
        case .lab: self = .lab
        default: self = .lecture
        }
    }
}

/// Swift mirror of Kotlin `AttendanceStatus` matching exact Android wire/DB strings.
/// `UNMARKED` is intentionally absent so un-marked slots are never stored.
nonisolated enum IOSAttendanceStatus: String, Codable, CaseIterable, Sendable, Hashable {
    case present = "PRESENT"
    case absent = "ABSENT"
    case cancelled = "CANCELLED"
    case excused = "EXCUSED"

    var toKotlin: AttendanceStatus {
        switch self {
        case .present: .present
        case .absent: .absent
        case .cancelled: .cancelled
        case .excused: .excused
        }
    }

    init(kotlin: AttendanceStatus) {
        switch kotlin {
        case .present: self = .present
        case .absent: self = .absent
        case .cancelled: self = .cancelled
        case .excused: self = .excused
        default: self = .present
        }
    }
}

/// Swift mirror of Kotlin `ExcusedPolicy` matching exact Android wire/DB strings.
nonisolated enum IOSExcusedPolicy: String, Codable, CaseIterable, Sendable, Hashable {
    case countAsPresent = "COUNT_AS_PRESENT"
    case countAsAbsent = "COUNT_AS_ABSENT"
    case exclude = "EXCLUDE"

    var toKotlin: ExcusedPolicy {
        switch self {
        case .countAsPresent: .countAsPresent
        case .countAsAbsent: .countAsAbsent
        case .exclude: .exclude
        }
    }

    init(kotlin: ExcusedPolicy) {
        switch kotlin {
        case .countAsPresent: self = .countAsPresent
        case .countAsAbsent: self = .countAsAbsent
        case .exclude: self = .exclude
        default: self = .exclude
        }
    }
}

/// Android-compatible appearance mode wire strings (`SYSTEM`, `LIGHT`, `DARK`).
nonisolated enum IOSThemeMode: String, Codable, CaseIterable, Sendable, Hashable {
    case system = "SYSTEM"
    case light = "LIGHT"
    case dark = "DARK"

    var appearanceMode: AppearanceMode {
        switch self {
        case .system: .system
        case .light: .light
        case .dark: .dark
        }
    }

    init(appearanceMode: AppearanceMode) {
        switch appearanceMode {
        case .system: self = .system
        case .light: self = .light
        case .dark: self = .dark
        }
    }
}

// MARK: - Swift Entity Models (Room v1 Parity)

/// Swift mirror of Room `semesters` entity and `:shared` `Semester`.
nonisolated struct IOSSemester: Equatable, Hashable, Identifiable, Sendable {
    var id: String
    var name: String
    var startDateEpochDay: Int64
    var endDateEpochDay: Int64
    var defaultTargetPercent: Int
    var excusedPolicy: IOSExcusedPolicy
    var isActive: Bool
    var updatedAt: Int64

    init(
        id: String = UUID().uuidString,
        name: String,
        startDateEpochDay: Int64,
        endDateEpochDay: Int64,
        defaultTargetPercent: Int = 75,
        excusedPolicy: IOSExcusedPolicy = .exclude,
        isActive: Bool = true,
        updatedAt: Int64 = 0
    ) {
        self.id = id
        self.name = name
        self.startDateEpochDay = startDateEpochDay
        self.endDateEpochDay = endDateEpochDay
        self.defaultTargetPercent = defaultTargetPercent
        self.excusedPolicy = excusedPolicy
        self.isActive = isActive
        self.updatedAt = updatedAt
    }

    /// Inclusive semester range check matching Kotlin `Semester.containsEpochDay`.
    func containsEpochDay(_ epochDay: Int64) -> Bool {
        toKotlin.containsEpochDay(epochDay: epochDay)
    }

    var toKotlin: Semester {
        Semester(
            id: id,
            name: name,
            startDateEpochDay: startDateEpochDay,
            endDateEpochDay: endDateEpochDay,
            defaultTargetPercent: Int32(defaultTargetPercent),
            excusedPolicy: excusedPolicy.toKotlin,
            isActive: isActive,
            updatedAt: updatedAt
        )
    }

    init(kotlin: Semester) {
        self.init(
            id: kotlin.id,
            name: kotlin.name,
            startDateEpochDay: kotlin.startDateEpochDay,
            endDateEpochDay: kotlin.endDateEpochDay,
            defaultTargetPercent: Int(kotlin.defaultTargetPercent),
            excusedPolicy: IOSExcusedPolicy(kotlin: kotlin.excusedPolicy),
            isActive: kotlin.isActive,
            updatedAt: kotlin.updatedAt
        )
    }
}

/// Swift mirror of Room `subjects` entity and `:shared` `Subject`.
nonisolated struct IOSSubject: Equatable, Hashable, Identifiable, Sendable {
    var id: String
    var semesterId: String
    var name: String
    var code: String?
    var colorArgb: Int64
    var targetPercentOverride: Int?
    var instructorName: String?
    var meetingUrl: String?
    var isArchived: Bool
    var updatedAt: Int64

    init(
        id: String = UUID().uuidString,
        semesterId: String,
        name: String,
        code: String? = nil,
        colorArgb: Int64,
        targetPercentOverride: Int? = nil,
        instructorName: String? = nil,
        meetingUrl: String? = nil,
        isArchived: Bool = false,
        updatedAt: Int64 = 0
    ) {
        self.id = id
        self.semesterId = semesterId
        self.name = name
        self.code = code
        self.colorArgb = colorArgb
        self.targetPercentOverride = targetPercentOverride
        self.instructorName = instructorName
        self.meetingUrl = meetingUrl
        self.isArchived = isArchived
        self.updatedAt = updatedAt
    }

    func effectiveTargetPercent(semester: IOSSemester) -> Int {
        targetPercentOverride ?? semester.defaultTargetPercent
    }

    var toKotlin: Subject {
        Subject(
            id: id,
            semesterId: semesterId,
            name: name,
            code: code,
            colorArgb: colorArgb,
            targetPercentOverride: targetPercentOverride.map { KotlinInt(int: Int32($0)) },
            instructorName: instructorName,
            meetingUrl: meetingUrl,
            isArchived: isArchived,
            updatedAt: updatedAt
        )
    }

    init(kotlin: Subject) {
        self.init(
            id: kotlin.id,
            semesterId: kotlin.semesterId,
            name: kotlin.name,
            code: kotlin.code,
            colorArgb: kotlin.colorArgb,
            targetPercentOverride: kotlin.targetPercentOverride?.intValue,
            instructorName: kotlin.instructorName,
            meetingUrl: kotlin.meetingUrl,
            isArchived: kotlin.isArchived,
            updatedAt: kotlin.updatedAt
        )
    }
}

/// Swift mirror of Room `subject_baselines` entity and `:shared` `SubjectBaseline`.
nonisolated struct IOSSubjectBaseline: Equatable, Hashable, Sendable {
    var subjectId: String
    var componentType: IOSComponentType
    var attendedUnits: Int
    var totalUnits: Int
    var updatedAt: Int64

    var missedUnits: Int { totalUnits - attendedUnits }

    init(
        subjectId: String,
        componentType: IOSComponentType,
        attendedUnits: Int,
        totalUnits: Int,
        updatedAt: Int64 = 0
    ) {
        self.subjectId = subjectId
        self.componentType = componentType
        self.attendedUnits = attendedUnits
        self.totalUnits = totalUnits
        self.updatedAt = updatedAt
    }

    var toKotlin: SubjectBaseline {
        SubjectBaseline(
            subjectId: subjectId,
            componentType: componentType.toKotlin,
            attendedUnits: Int32(attendedUnits),
            totalUnits: Int32(totalUnits),
            updatedAt: updatedAt
        )
    }

    init(kotlin: SubjectBaseline) {
        self.init(
            subjectId: kotlin.subjectId,
            componentType: IOSComponentType(kotlin: kotlin.componentType),
            attendedUnits: Int(kotlin.attendedUnits),
            totalUnits: Int(kotlin.totalUnits),
            updatedAt: kotlin.updatedAt
        )
    }
}

/// Swift mirror of Room `timetable_slots` entity and `:shared` `TimetableSlot`.
nonisolated struct IOSTimetableSlot: Equatable, Hashable, Identifiable, Sendable {
    var id: String
    var subjectId: String
    var componentType: IOSComponentType
    var units: Int
    var dayOfWeek: Int
    var startTimeMinutes: Int
    var endTimeMinutes: Int
    var roomNumber: String?
    var effectiveFromEpochDay: Int64
    var effectiveToEpochDay: Int64?
    var updatedAt: Int64

    init(
        id: String = UUID().uuidString,
        subjectId: String,
        componentType: IOSComponentType,
        units: Int = 1,
        dayOfWeek: Int,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        roomNumber: String? = nil,
        effectiveFromEpochDay: Int64,
        effectiveToEpochDay: Int64? = nil,
        updatedAt: Int64 = 0
    ) {
        self.id = id
        self.subjectId = subjectId
        self.componentType = componentType
        self.units = units
        self.dayOfWeek = dayOfWeek
        self.startTimeMinutes = startTimeMinutes
        self.endTimeMinutes = endTimeMinutes
        self.roomNumber = roomNumber
        self.effectiveFromEpochDay = effectiveFromEpochDay
        self.effectiveToEpochDay = effectiveToEpochDay
        self.updatedAt = updatedAt
    }

    var toKotlin: TimetableSlot {
        TimetableSlot(
            id: id,
            subjectId: subjectId,
            componentType: componentType.toKotlin,
            units: Int32(units),
            dayOfWeek: Int32(dayOfWeek),
            startTimeMinutes: Int32(startTimeMinutes),
            endTimeMinutes: Int32(endTimeMinutes),
            roomNumber: roomNumber,
            effectiveFromEpochDay: effectiveFromEpochDay,
            effectiveToEpochDay: effectiveToEpochDay.map { KotlinLong(value: $0) },
            updatedAt: updatedAt
        )
    }

    init(kotlin: TimetableSlot) {
        self.init(
            id: kotlin.id,
            subjectId: kotlin.subjectId,
            componentType: IOSComponentType(kotlin: kotlin.componentType),
            units: Int(kotlin.units),
            dayOfWeek: Int(kotlin.dayOfWeek),
            startTimeMinutes: Int(kotlin.startTimeMinutes),
            endTimeMinutes: Int(kotlin.endTimeMinutes),
            roomNumber: kotlin.roomNumber,
            effectiveFromEpochDay: kotlin.effectiveFromEpochDay,
            effectiveToEpochDay: kotlin.effectiveToEpochDay?.int64Value,
            updatedAt: kotlin.updatedAt
        )
    }
}

/// Swift mirror of Room `attendance_records` entity and `:shared` `AttendanceRecord`.
nonisolated struct IOSAttendanceRecord: Equatable, Hashable, Identifiable, Sendable {
    var id: String
    var subjectId: String
    var componentType: IOSComponentType
    var slotId: String?
    var dateEpochDay: Int64
    var status: IOSAttendanceStatus
    var unitsSnapshot: Int
    var note: String?
    var updatedAt: Int64

    init(
        id: String = UUID().uuidString,
        subjectId: String,
        componentType: IOSComponentType,
        slotId: String? = nil,
        dateEpochDay: Int64,
        status: IOSAttendanceStatus,
        unitsSnapshot: Int,
        note: String? = nil,
        updatedAt: Int64 = 0
    ) {
        self.id = id
        self.subjectId = subjectId
        self.componentType = componentType
        self.slotId = slotId
        self.dateEpochDay = dateEpochDay
        self.status = status
        self.unitsSnapshot = unitsSnapshot
        self.note = note
        self.updatedAt = updatedAt
    }

    var toKotlin: AttendanceRecord {
        AttendanceRecord(
            id: id,
            subjectId: subjectId,
            componentType: componentType.toKotlin,
            slotId: slotId,
            dateEpochDay: dateEpochDay,
            status: status.toKotlin,
            unitsSnapshot: Int32(unitsSnapshot),
            note: note,
            updatedAt: updatedAt
        )
    }

    init(kotlin: AttendanceRecord) {
        self.init(
            id: kotlin.id,
            subjectId: kotlin.subjectId,
            componentType: IOSComponentType(kotlin: kotlin.componentType),
            slotId: kotlin.slotId,
            dateEpochDay: kotlin.dateEpochDay,
            status: IOSAttendanceStatus(kotlin: kotlin.status),
            unitsSnapshot: Int(kotlin.unitsSnapshot),
            note: kotlin.note,
            updatedAt: kotlin.updatedAt
        )
    }
}

/// Swift mirror of Room `holidays` entity and `:shared` `Holiday`.
nonisolated struct IOSHoliday: Equatable, Hashable, Identifiable, Sendable {
    var id: String
    var semesterId: String
    var startDateEpochDay: Int64
    var endDateEpochDay: Int64
    var label: String
    var updatedAt: Int64

    init(
        id: String = UUID().uuidString,
        semesterId: String,
        startDateEpochDay: Int64,
        endDateEpochDay: Int64,
        label: String,
        updatedAt: Int64 = 0
    ) {
        self.id = id
        self.semesterId = semesterId
        self.startDateEpochDay = startDateEpochDay
        self.endDateEpochDay = endDateEpochDay
        self.label = label
        self.updatedAt = updatedAt
    }

    func contains(epochDay: Int64) -> Bool {
        toKotlin.contains(epochDay: epochDay)
    }

    var toKotlin: Holiday {
        Holiday(
            id: id,
            semesterId: semesterId,
            startDateEpochDay: startDateEpochDay,
            endDateEpochDay: endDateEpochDay,
            label: label,
            updatedAt: updatedAt
        )
    }

    init(kotlin: Holiday) {
        self.init(
            id: kotlin.id,
            semesterId: kotlin.semesterId,
            startDateEpochDay: kotlin.startDateEpochDay,
            endDateEpochDay: kotlin.endDateEpochDay,
            label: kotlin.label,
            updatedAt: kotlin.updatedAt
        )
    }
}

// MARK: - Domain Helper Models

/// Reversible batch token returned by bulk day status mutations for atomic Undo.
nonisolated struct CancelledDaySnapshot: Equatable, Sendable {
    let dateEpochDay: Int64
    let affectedSlotIds: [String]
    let previousRecords: [IOSAttendanceRecord]

    var updatedCount: Int { affectedSlotIds.count }
}

/// Clock abstraction for deterministic timestamps in tests and production.
nonisolated protocol EpochClock: Sendable {
    func nowMillis() -> Int64
}

nonisolated struct SystemEpochClock: EpochClock {
    init() {}
    func nowMillis() -> Int64 {
        Int64((Date().timeIntervalSince1970 * 1_000.0).rounded())
    }
}

/// Concrete scheduled class occurrence paired with its Swift value types.
nonisolated struct IOSScheduledOccurrence: Equatable, Sendable {
    let epochDay: Int64
    let slot: IOSTimetableSlot

    init(epochDay: Int64, slot: IOSTimetableSlot) {
        self.epochDay = epochDay
        self.slot = slot
    }

    init(kotlin: ScheduledOccurrence) {
        self.epochDay = kotlin.epochDay
        self.slot = IOSTimetableSlot(kotlin: kotlin.slot)
    }
}

// MARK: - Preferences Model

/// Local iOS user preferences stored in `UserDefaults`.
nonisolated struct IOSPreferences: Equatable, Sendable {
    var targetPercent: Int
    var excusedPolicy: IOSExcusedPolicy
    var defaultLabUnits: Int
    var remindersEnabled: Bool
    var exactAlarmEnabled: Bool
    var themeMode: IOSThemeMode
    var favoriteSubjectIds: Set<String>

    static let `default` = IOSPreferences(
        targetPercent: 75,
        excusedPolicy: .exclude,
        defaultLabUnits: 1,
        remindersEnabled: true,
        exactAlarmEnabled: true,
        themeMode: .system,
        favoriteSubjectIds: []
    )

    init(
        targetPercent: Int = 75,
        excusedPolicy: IOSExcusedPolicy = .exclude,
        defaultLabUnits: Int = 1,
        remindersEnabled: Bool = true,
        exactAlarmEnabled: Bool = true,
        themeMode: IOSThemeMode = .system,
        favoriteSubjectIds: Set<String> = []
    ) {
        self.targetPercent = min(max(targetPercent, 1), 100)
        self.excusedPolicy = excusedPolicy
        self.defaultLabUnits = defaultLabUnits == 2 ? 2 : 1
        self.remindersEnabled = remindersEnabled
        self.exactAlarmEnabled = exactAlarmEnabled
        self.themeMode = themeMode
        self.favoriteSubjectIds = favoriteSubjectIds
    }

    var toBackupPreferences: BackupPreferences {
        BackupPreferences(
            remindersEnabled: remindersEnabled,
            exactAlarmEnabled: exactAlarmEnabled,
            themeMode: themeMode.rawValue,
            favoriteSubjectIds: favoriteSubjectIds.sorted(),
            defaultLabUnits: defaultLabUnits
        )
    }
}

// MARK: - Shared Domain Convenience Helpers

extension SharedDomainBridge {
    /// Calculates a subject's attendance summary directly through `:shared`'s `AttendanceCalculator`.
    nonisolated static func calculateForSubject(
        subject: IOSSubject,
        semester: IOSSemester,
        baselines: [IOSSubjectBaseline],
        records: [IOSAttendanceRecord]
    ) -> AttendanceSnapshot {
        let summary = AttendanceCalculator.shared.calculateForSubject(
            subject: subject.toKotlin,
            semester: semester.toKotlin,
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin)
        )
        return AttendanceSnapshot(summary: summary)
    }

    /// Calculates overall semester attendance directly through `:shared`'s `OverallSummaryUseCase`.
    nonisolated static func calculateOverall(
        semester: IOSSemester,
        subjects: [IOSSubject],
        baselines: [IOSSubjectBaseline],
        records: [IOSAttendanceRecord]
    ) -> AttendanceSnapshot {
        let summary = OverallSummaryUseCase.shared.calculate(
            semester: semester.toKotlin,
            subjects: subjects.map(\.toKotlin),
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin)
        )
        return AttendanceSnapshot(summary: summary)
    }

    /// Runs a read-only Leave Plan simulation directly through `:shared`'s `LeavePlanner`.
    nonisolated static func planLeave(
        semester: IOSSemester,
        subjects: [IOSSubject],
        baselines: [IOSSubjectBaseline],
        records: [IOSAttendanceRecord],
        slots: [IOSTimetableSlot],
        holidays: [IOSHoliday],
        fromEpochDay: Int64,
        toEpochDay: Int64
    ) -> LeavePlanResult {
        LeavePlanner.shared.plan(
            semester: semester.toKotlin,
            subjects: subjects.map(\.toKotlin),
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin),
            slots: slots.map(\.toKotlin),
            holidays: holidays.map(\.toKotlin),
            fromEpochDay: fromEpochDay,
            toEpochDay: toEpochDay
        )
    }

    /// Computes a calendar day's visual tone directly through `:shared`'s `DayToneCalculator`.
    nonisolated static func computeDayTone(
        activeSubjectIds: Set<String>,
        dayRecords: [IOSAttendanceRecord],
        excusedPolicy: IOSExcusedPolicy,
        isHoliday: Bool,
        scheduledCount: Int
    ) -> CalendarDayTone {
        DayToneCalculator.shared.compute(
            activeSubjectIds: activeSubjectIds,
            dayRecords: dayRecords.map(\.toKotlin),
            excusedPolicy: excusedPolicy.toKotlin,
            isHoliday: isHoliday,
            scheduledCount: Int32(scheduledCount)
        )
    }

    /// Formats a monochrome attendance report directly through `:shared`'s `AttendanceReportFormatter`.
    nonisolated static func formatReport(
        semester: IOSSemester?,
        subjects: [IOSSubject],
        baselines: [IOSSubjectBaseline],
        records: [IOSAttendanceRecord],
        generatedEpochDay: Int64
    ) -> AttendanceReportData {
        AttendanceReportFormatter.shared.format(
            semester: semester?.toKotlin,
            subjects: subjects.map(\.toKotlin),
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin),
            generatedEpochDay: generatedEpochDay
        )
    }
}
