import CoreFoundation
import Foundation

// MARK: - Wire DTOs (Exact Parity with Android `BackupModels.kt`, schemaVersion = 1)

nonisolated struct BunkMathBackupPayload: Codable, Equatable, Sendable {
    static let currentSchemaVersion = 1

    let schemaVersion: Int
    let exportedAtMillis: Int64
    let semesters: [BackupSemester]
    let subjects: [BackupSubject]
    let baselines: [BackupSubjectBaseline]
    let timetableSlots: [BackupTimetableSlot]
    let attendanceRecords: [BackupAttendanceRecord]
    let holidays: [BackupHoliday]
    let preferences: BackupPreferences?

    init(
        schemaVersion: Int = Self.currentSchemaVersion,
        exportedAtMillis: Int64,
        semesters: [BackupSemester],
        subjects: [BackupSubject],
        baselines: [BackupSubjectBaseline] = [],
        timetableSlots: [BackupTimetableSlot] = [],
        attendanceRecords: [BackupAttendanceRecord] = [],
        holidays: [BackupHoliday] = [],
        preferences: BackupPreferences? = nil
    ) {
        self.schemaVersion = schemaVersion
        self.exportedAtMillis = exportedAtMillis
        self.semesters = semesters
        self.subjects = subjects
        self.baselines = baselines
        self.timetableSlots = timetableSlots
        self.attendanceRecords = attendanceRecords
        self.holidays = holidays
        self.preferences = preferences
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.schemaVersion = try container.decode(Int.self, forKey: .schemaVersion)
        self.exportedAtMillis = try container.decode(Int64.self, forKey: .exportedAtMillis)
        self.semesters = try container.decode([BackupSemester].self, forKey: .semesters)
        self.subjects = try container.decode([BackupSubject].self, forKey: .subjects)
        self.baselines = try container.decodeIfPresent([BackupSubjectBaseline].self, forKey: .baselines) ?? []
        self.timetableSlots = try container.decodeIfPresent([BackupTimetableSlot].self, forKey: .timetableSlots) ?? []
        self.attendanceRecords = try container.decodeIfPresent([BackupAttendanceRecord].self, forKey: .attendanceRecords) ?? []
        self.holidays = try container.decodeIfPresent([BackupHoliday].self, forKey: .holidays) ?? []
        self.preferences = try container.decodeIfPresent(BackupPreferences.self, forKey: .preferences)
    }
}

nonisolated struct BackupSemester: Codable, Equatable, Sendable {
    let id: String
    let name: String
    let startDateEpochDay: Int64
    let endDateEpochDay: Int64
    let defaultTargetPercent: Int
    let excusedPolicy: String
    let isActive: Bool
    let updatedAt: Int64
}

nonisolated struct BackupSubject: Codable, Equatable, Sendable {
    let id: String
    let semesterId: String
    let name: String
    let code: String?
    let colorArgb: Int64
    let targetPercentOverride: Int?
    let instructorName: String?
    let meetingUrl: String?
    let isArchived: Bool
    let updatedAt: Int64

    init(
        id: String,
        semesterId: String,
        name: String,
        code: String? = nil,
        colorArgb: Int64,
        targetPercentOverride: Int? = nil,
        instructorName: String? = nil,
        meetingUrl: String? = nil,
        isArchived: Bool,
        updatedAt: Int64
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

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        semesterId = try c.decode(String.self, forKey: .semesterId)
        name = try c.decode(String.self, forKey: .name)
        code = try c.decodeIfPresent(String.self, forKey: .code)
        colorArgb = try c.decode(Int64.self, forKey: .colorArgb)
        targetPercentOverride = try c.decodeIfPresent(Int.self, forKey: .targetPercentOverride)
        instructorName = try c.decodeIfPresent(String.self, forKey: .instructorName)
        meetingUrl = try c.decodeIfPresent(String.self, forKey: .meetingUrl)
        isArchived = try c.decode(Bool.self, forKey: .isArchived)
        updatedAt = try c.decode(Int64.self, forKey: .updatedAt)
    }
}

nonisolated struct BackupSubjectBaseline: Codable, Equatable, Sendable {
    let subjectId: String
    let componentType: String
    let attendedUnits: Int
    let totalUnits: Int
    let updatedAt: Int64
}

nonisolated struct BackupTimetableSlot: Codable, Equatable, Sendable {
    let id: String
    let subjectId: String
    let componentType: String
    let units: Int
    let dayOfWeek: Int
    let startTimeMinutes: Int
    let endTimeMinutes: Int
    let roomNumber: String?
    let effectiveFromEpochDay: Int64
    let effectiveToEpochDay: Int64?
    let updatedAt: Int64

    init(
        id: String,
        subjectId: String,
        componentType: String,
        units: Int,
        dayOfWeek: Int,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        roomNumber: String? = nil,
        effectiveFromEpochDay: Int64,
        effectiveToEpochDay: Int64? = nil,
        updatedAt: Int64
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

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        subjectId = try c.decode(String.self, forKey: .subjectId)
        componentType = try c.decode(String.self, forKey: .componentType)
        units = try c.decode(Int.self, forKey: .units)
        dayOfWeek = try c.decode(Int.self, forKey: .dayOfWeek)
        startTimeMinutes = try c.decode(Int.self, forKey: .startTimeMinutes)
        endTimeMinutes = try c.decode(Int.self, forKey: .endTimeMinutes)
        roomNumber = try c.decodeIfPresent(String.self, forKey: .roomNumber)
        effectiveFromEpochDay = try c.decode(Int64.self, forKey: .effectiveFromEpochDay)
        effectiveToEpochDay = try c.decodeIfPresent(Int64.self, forKey: .effectiveToEpochDay)
        updatedAt = try c.decode(Int64.self, forKey: .updatedAt)
    }
}

nonisolated struct BackupAttendanceRecord: Codable, Equatable, Sendable {
    let id: String
    let subjectId: String
    let componentType: String
    let slotId: String?
    let dateEpochDay: Int64
    let status: String
    let unitsSnapshot: Int
    let note: String?
    let updatedAt: Int64

    init(
        id: String,
        subjectId: String,
        componentType: String,
        slotId: String? = nil,
        dateEpochDay: Int64,
        status: String,
        unitsSnapshot: Int,
        note: String? = nil,
        updatedAt: Int64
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

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        subjectId = try c.decode(String.self, forKey: .subjectId)
        componentType = try c.decode(String.self, forKey: .componentType)
        slotId = try c.decodeIfPresent(String.self, forKey: .slotId)
        dateEpochDay = try c.decode(Int64.self, forKey: .dateEpochDay)
        status = try c.decode(String.self, forKey: .status)
        unitsSnapshot = try c.decode(Int.self, forKey: .unitsSnapshot)
        note = try c.decodeIfPresent(String.self, forKey: .note)
        updatedAt = try c.decode(Int64.self, forKey: .updatedAt)
    }
}

nonisolated struct BackupHoliday: Codable, Equatable, Sendable {
    let id: String
    let semesterId: String
    let startDateEpochDay: Int64
    let endDateEpochDay: Int64
    let label: String
    let updatedAt: Int64
}

nonisolated struct BackupPreferences: Codable, Equatable, Sendable {
    let remindersEnabled: Bool
    let exactAlarmEnabled: Bool
    let themeMode: String
    let favoriteSubjectIds: [String]
    let defaultLabUnits: Int

    init(
        remindersEnabled: Bool = true,
        exactAlarmEnabled: Bool = true,
        themeMode: String = "DARK",
        favoriteSubjectIds: [String] = [],
        defaultLabUnits: Int = 1
    ) {
        self.remindersEnabled = remindersEnabled
        self.exactAlarmEnabled = exactAlarmEnabled
        self.themeMode = themeMode
        self.favoriteSubjectIds = favoriteSubjectIds
        self.defaultLabUnits = defaultLabUnits
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        remindersEnabled = try c.decodeIfPresent(Bool.self, forKey: .remindersEnabled) ?? true
        exactAlarmEnabled = try c.decodeIfPresent(Bool.self, forKey: .exactAlarmEnabled) ?? true
        themeMode = try c.decodeIfPresent(String.self, forKey: .themeMode) ?? "DARK"
        favoriteSubjectIds = try c.decodeIfPresent([String].self, forKey: .favoriteSubjectIds) ?? []
        defaultLabUnits = try c.decodeIfPresent(Int.self, forKey: .defaultLabUnits) ?? 1
    }
}

// MARK: - Validation Summary & Result Models

nonisolated struct BackupSummary: Equatable, Sendable {
    let schemaVersion: Int
    let exportedAtMillis: Int64
    let semesterCount: Int
    let subjectCount: Int
    let baselineCount: Int
    let timetableSlotCount: Int
    let attendanceRecordCount: Int
    let holidayCount: Int
    let preferencesRestoreWarning: String?

    init(
        schemaVersion: Int,
        exportedAtMillis: Int64,
        semesterCount: Int,
        subjectCount: Int,
        baselineCount: Int,
        timetableSlotCount: Int,
        attendanceRecordCount: Int,
        holidayCount: Int,
        preferencesRestoreWarning: String? = nil
    ) {
        self.schemaVersion = schemaVersion
        self.exportedAtMillis = exportedAtMillis
        self.semesterCount = semesterCount
        self.subjectCount = subjectCount
        self.baselineCount = baselineCount
        self.timetableSlotCount = timetableSlotCount
        self.attendanceRecordCount = attendanceRecordCount
        self.holidayCount = holidayCount
        self.preferencesRestoreWarning = preferencesRestoreWarning
    }

    func withPreferencesWarning(_ warning: String?) -> BackupSummary {
        BackupSummary(
            schemaVersion: schemaVersion,
            exportedAtMillis: exportedAtMillis,
            semesterCount: semesterCount,
            subjectCount: subjectCount,
            baselineCount: baselineCount,
            timetableSlotCount: timetableSlotCount,
            attendanceRecordCount: attendanceRecordCount,
            holidayCount: holidayCount,
            preferencesRestoreWarning: warning
        )
    }
}

nonisolated struct ValidatedBackup: Equatable, Sendable {
    let semesters: [IOSSemester]
    let subjects: [IOSSubject]
    let baselines: [IOSSubjectBaseline]
    let timetableSlots: [IOSTimetableSlot]
    let attendanceRecords: [IOSAttendanceRecord]
    let holidays: [IOSHoliday]
    let preferences: BackupPreferences?
    let summary: BackupSummary
}

nonisolated struct BackupExportResult: Equatable, Sendable {
    let json: String
    let summary: BackupSummary
}

nonisolated enum BackupValidationError: Error, LocalizedError, Equatable {
    case invalidValue(String)

    var errorDescription: String? {
        switch self {
        case .invalidValue(let message): message
        }
    }
}

// MARK: - Strict Versioned Codec

/// Versioned JSON codec matching Android's `BunkMathBackupCodec.kt` (`schemaVersion = 1`).
nonisolated enum BunkMathBackupCodec {
    private static let utf8BOM = "\u{FEFF}"

    static func encode(_ payload: BunkMathBackupPayload) throws -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        let data = try encoder.encode(payload)
        guard let string = String(data: data, encoding: .utf8) else {
            throw BackupValidationError.invalidValue("Failed to encode backup payload as UTF-8.")
        }
        return string
    }

    /// Strips any leading UTF-8 BOM, validates JSON syntax, strict `schemaVersion == 1`,
    /// primary-key uniqueness, foreign-key integrity, enum values, and domain ranges before
    /// returning a `ValidatedBackup`.
    static func decodeAndValidate(_ rawJson: String) throws -> ValidatedBackup {
        let normalized = rawJson.hasPrefix(utf8BOM)
            ? String(rawJson.dropFirst())
            : rawJson

        guard !normalized.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw BackupValidationError.invalidValue("Backup file is empty.")
        }
        guard let data = normalized.data(using: .utf8) else {
            throw BackupValidationError.invalidValue("Backup file is not valid UTF-8.")
        }

        let rootObject: [String: Any]
        do {
            let parsed = try JSONSerialization.jsonObject(with: data, options: [])
            guard let object = parsed as? [String: Any] else {
                throw BackupValidationError.invalidValue("Backup root must be a JSON object.")
            }
            rootObject = object
        } catch let error as BackupValidationError {
            throw error
        } catch {
            throw BackupValidationError.invalidValue("Malformed JSON backup file.")
        }

        guard let versionRaw = rootObject["schemaVersion"] else {
            throw BackupValidationError.invalidValue("Missing required field: schemaVersion.")
        }
        guard let schemaVersion = strictInt(from: versionRaw) else {
            throw BackupValidationError.invalidValue("Field schemaVersion must be an integer.")
        }
        guard schemaVersion == BunkMathBackupPayload.currentSchemaVersion else {
            throw BackupValidationError.invalidValue(
                "Unsupported backup schema version: \(schemaVersion) (expected \(BunkMathBackupPayload.currentSchemaVersion))."
            )
        }

        let payload: BunkMathBackupPayload
        do {
            payload = try JSONDecoder().decode(BunkMathBackupPayload.self, from: data)
        } catch {
            throw BackupValidationError.invalidValue("Invalid backup structure: \(error.localizedDescription)")
        }

        return try validatePayload(payload)
    }

    private static func strictInt(from raw: Any) -> Int? {
        guard let number = raw as? NSNumber else { return nil }
        if CFGetTypeID(number) == CFBooleanGetTypeID() { return nil }
        let doubleValue = number.doubleValue
        guard doubleValue.isFinite, doubleValue.rounded() == doubleValue else { return nil }
        guard doubleValue >= Double(Int.min), doubleValue <= Double(Int.max) else { return nil }
        return number.intValue
    }

    private static func validatePayload(_ payload: BunkMathBackupPayload) throws -> ValidatedBackup {
        guard payload.exportedAtMillis >= 0 else {
            throw BackupValidationError.invalidValue("exportedAtMillis must be >= 0.")
        }

        // Semesters
        var semesterIds = Set<String>()
        var activeSemesterCount = 0
        var semesters: [IOSSemester] = []
        semesters.reserveCapacity(payload.semesters.count)

        for dto in payload.semesters {
            try requireNonBlank(dto.id, label: "semester id")
            guard semesterIds.insert(dto.id).inserted else {
                throw BackupValidationError.invalidValue("Duplicate semester id: \(dto.id)")
            }
            if dto.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                throw BackupValidationError.invalidValue("Semester \(dto.id) has a blank name.")
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "semester \(dto.id)")
            if dto.isActive {
                activeSemesterCount += 1
                if activeSemesterCount > 1 {
                    throw BackupValidationError.invalidValue("Backup cannot have more than one active semester.")
                }
            }
            guard (1...100).contains(dto.defaultTargetPercent) else {
                throw BackupValidationError.invalidValue(
                    "Invalid semester \(dto.id): defaultTargetPercent must be in 1..100, got \(dto.defaultTargetPercent)"
                )
            }
            guard dto.endDateEpochDay >= dto.startDateEpochDay else {
                throw BackupValidationError.invalidValue(
                    "Invalid semester \(dto.id): endDateEpochDay must be >= startDateEpochDay"
                )
            }
            guard let policy = IOSExcusedPolicy(rawValue: dto.excusedPolicy) else {
                throw BackupValidationError.invalidValue(
                    "Invalid value '\(dto.excusedPolicy)' for semester \(dto.id) excusedPolicy."
                )
            }
            semesters.append(
                IOSSemester(
                    id: dto.id,
                    name: dto.name,
                    startDateEpochDay: dto.startDateEpochDay,
                    endDateEpochDay: dto.endDateEpochDay,
                    defaultTargetPercent: dto.defaultTargetPercent,
                    excusedPolicy: policy,
                    isActive: dto.isActive,
                    updatedAt: dto.updatedAt
                )
            )
        }

        guard activeSemesterCount == 1 else {
            throw BackupValidationError.invalidValue(
                "Backup must contain exactly one active semester (found \(activeSemesterCount))."
            )
        }

        // Subjects
        var subjectIds = Set<String>()
        var subjects: [IOSSubject] = []
        subjects.reserveCapacity(payload.subjects.count)

        for dto in payload.subjects {
            try requireNonBlank(dto.id, label: "subject id")
            guard subjectIds.insert(dto.id).inserted else {
                throw BackupValidationError.invalidValue("Duplicate subject id: \(dto.id)")
            }
            guard semesterIds.contains(dto.semesterId) else {
                throw BackupValidationError.invalidValue(
                    "Subject \(dto.id) references missing semesterId: \(dto.semesterId)"
                )
            }
            if dto.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                throw BackupValidationError.invalidValue("Subject \(dto.id) has a blank name.")
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "subject \(dto.id)")
            if let override = dto.targetPercentOverride, !(1...100).contains(override) {
                throw BackupValidationError.invalidValue(
                    "Invalid subject \(dto.id): targetPercentOverride must be in 1..100, got \(override)"
                )
            }
            subjects.append(
                IOSSubject(
                    id: dto.id,
                    semesterId: dto.semesterId,
                    name: dto.name,
                    code: dto.code,
                    colorArgb: dto.colorArgb,
                    targetPercentOverride: dto.targetPercentOverride,
                    instructorName: dto.instructorName,
                    meetingUrl: dto.meetingUrl,
                    isArchived: dto.isArchived,
                    updatedAt: dto.updatedAt
                )
            )
        }

        // Baselines
        var baselineKeys = Set<String>()
        var baselines: [IOSSubjectBaseline] = []
        baselines.reserveCapacity(payload.baselines.count)

        for dto in payload.baselines {
            guard subjectIds.contains(dto.subjectId) else {
                throw BackupValidationError.invalidValue(
                    "Baseline references missing subjectId: \(dto.subjectId)"
                )
            }
            guard let component = IOSComponentType(rawValue: dto.componentType) else {
                throw BackupValidationError.invalidValue(
                    "Invalid value '\(dto.componentType)' for baseline (\(dto.subjectId)) componentType."
                )
            }
            let compositeKey = "\(dto.subjectId)\u{0}\(component.rawValue)"
            guard baselineKeys.insert(compositeKey).inserted else {
                throw BackupValidationError.invalidValue(
                    "Duplicate baseline for subjectId=\(dto.subjectId), componentType=\(component.rawValue)"
                )
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "baseline (\(dto.subjectId), \(component.rawValue))")
            guard dto.attendedUnits >= 0, dto.totalUnits >= dto.attendedUnits,
                  Int32(exactly: dto.totalUnits) != nil else {
                throw BackupValidationError.invalidValue(
                    "Invalid baseline (\(dto.subjectId), \(component.rawValue)): expected 0 <= attendedUnits <= totalUnits <= \(Int32.max)"
                )
            }
            baselines.append(
                IOSSubjectBaseline(
                    subjectId: dto.subjectId,
                    componentType: component,
                    attendedUnits: dto.attendedUnits,
                    totalUnits: dto.totalUnits,
                    updatedAt: dto.updatedAt
                )
            )
        }

        // Timetable Slots
        var slotById: [String: IOSTimetableSlot] = [:]
        var slots: [IOSTimetableSlot] = []
        slots.reserveCapacity(payload.timetableSlots.count)

        for dto in payload.timetableSlots {
            try requireNonBlank(dto.id, label: "timetableSlot id")
            guard slotById[dto.id] == nil else {
                throw BackupValidationError.invalidValue("Duplicate timetableSlot id: \(dto.id)")
            }
            guard subjectIds.contains(dto.subjectId) else {
                throw BackupValidationError.invalidValue(
                    "TimetableSlot \(dto.id) references missing subjectId: \(dto.subjectId)"
                )
            }
            guard let component = IOSComponentType(rawValue: dto.componentType) else {
                throw BackupValidationError.invalidValue(
                    "Invalid value '\(dto.componentType)' for timetableSlot \(dto.id) componentType."
                )
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "timetableSlot \(dto.id)")
            guard dto.units >= 1, Int32(exactly: dto.units) != nil else {
                throw BackupValidationError.invalidValue("Invalid timetableSlot \(dto.id): units must be in 1...\(Int32.max)")
            }
            guard (1...7).contains(dto.dayOfWeek) else {
                throw BackupValidationError.invalidValue("Invalid timetableSlot \(dto.id): dayOfWeek must be in 1..7")
            }
            guard (0...1439).contains(dto.startTimeMinutes),
                  ((dto.startTimeMinutes + 1)...1440).contains(dto.endTimeMinutes) else {
                throw BackupValidationError.invalidValue("Invalid timetableSlot \(dto.id): invalid time range")
            }
            if let endDay = dto.effectiveToEpochDay, endDay < dto.effectiveFromEpochDay - 1 {
                throw BackupValidationError.invalidValue(
                    "Invalid timetableSlot \(dto.id): effectiveToEpochDay must be >= effectiveFromEpochDay - 1"
                )
            }
            let slot = IOSTimetableSlot(
                id: dto.id,
                subjectId: dto.subjectId,
                componentType: component,
                units: dto.units,
                dayOfWeek: dto.dayOfWeek,
                startTimeMinutes: dto.startTimeMinutes,
                endTimeMinutes: dto.endTimeMinutes,
                roomNumber: dto.roomNumber,
                effectiveFromEpochDay: dto.effectiveFromEpochDay,
                effectiveToEpochDay: dto.effectiveToEpochDay,
                updatedAt: dto.updatedAt
            )
            slotById[slot.id] = slot
            slots.append(slot)
        }

        // Attendance Records
        var recordIds = Set<String>()
        var slotDateKeys = Set<String>()
        var records: [IOSAttendanceRecord] = []
        records.reserveCapacity(payload.attendanceRecords.count)

        for dto in payload.attendanceRecords {
            try requireNonBlank(dto.id, label: "attendanceRecord id")
            guard recordIds.insert(dto.id).inserted else {
                throw BackupValidationError.invalidValue("Duplicate attendanceRecord id: \(dto.id)")
            }
            guard subjectIds.contains(dto.subjectId) else {
                throw BackupValidationError.invalidValue(
                    "AttendanceRecord \(dto.id) references missing subjectId: \(dto.subjectId)"
                )
            }
            if let slotId = dto.slotId {
                if slotId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    throw BackupValidationError.invalidValue("AttendanceRecord \(dto.id) has a blank slotId.")
                }
                guard let referencedSlot = slotById[slotId] else {
                    throw BackupValidationError.invalidValue(
                        "AttendanceRecord \(dto.id) references missing slotId: \(slotId)"
                    )
                }
                guard referencedSlot.subjectId == dto.subjectId else {
                    throw BackupValidationError.invalidValue(
                        "AttendanceRecord \(dto.id) subjectId (\(dto.subjectId)) does not match slot \(slotId) subjectId (\(referencedSlot.subjectId))."
                    )
                }
                let slotDateKey = "\(slotId)\u{0}\(dto.dateEpochDay)"
                guard slotDateKeys.insert(slotDateKey).inserted else {
                    throw BackupValidationError.invalidValue(
                        "Duplicate attendanceRecord for slotId=\(slotId), dateEpochDay=\(dto.dateEpochDay)"
                    )
                }
            }
            guard let component = IOSComponentType(rawValue: dto.componentType) else {
                throw BackupValidationError.invalidValue(
                    "Invalid value '\(dto.componentType)' for attendanceRecord \(dto.id) componentType."
                )
            }
            guard let status = IOSAttendanceStatus(rawValue: dto.status) else {
                throw BackupValidationError.invalidValue(
                    "Invalid value '\(dto.status)' for attendanceRecord \(dto.id) status."
                )
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "attendanceRecord \(dto.id)")
            guard dto.unitsSnapshot >= 1, Int32(exactly: dto.unitsSnapshot) != nil else {
                throw BackupValidationError.invalidValue(
                    "Invalid attendanceRecord \(dto.id): unitsSnapshot must be in 1...\(Int32.max)"
                )
            }
            records.append(
                IOSAttendanceRecord(
                    id: dto.id,
                    subjectId: dto.subjectId,
                    componentType: component,
                    slotId: dto.slotId,
                    dateEpochDay: dto.dateEpochDay,
                    status: status,
                    unitsSnapshot: dto.unitsSnapshot,
                    note: dto.note,
                    updatedAt: dto.updatedAt
                )
            )
        }

        // Holidays
        var holidayIds = Set<String>()
        var holidays: [IOSHoliday] = []
        holidays.reserveCapacity(payload.holidays.count)

        for dto in payload.holidays {
            try requireNonBlank(dto.id, label: "holiday id")
            guard holidayIds.insert(dto.id).inserted else {
                throw BackupValidationError.invalidValue("Duplicate holiday id: \(dto.id)")
            }
            guard semesterIds.contains(dto.semesterId) else {
                throw BackupValidationError.invalidValue(
                    "Holiday \(dto.id) references missing semesterId: \(dto.semesterId)"
                )
            }
            if dto.label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                throw BackupValidationError.invalidValue("Holiday \(dto.id) has a blank label.")
            }
            try requireNonNegativeTimestamp(dto.updatedAt, label: "holiday \(dto.id)")
            guard dto.endDateEpochDay >= dto.startDateEpochDay else {
                throw BackupValidationError.invalidValue(
                    "Invalid holiday \(dto.id): endDateEpochDay must be >= startDateEpochDay"
                )
            }
            holidays.append(
                IOSHoliday(
                    id: dto.id,
                    semesterId: dto.semesterId,
                    startDateEpochDay: dto.startDateEpochDay,
                    endDateEpochDay: dto.endDateEpochDay,
                    label: dto.label,
                    updatedAt: dto.updatedAt
                )
            )
        }

        // Preferences
        if let prefs = payload.preferences, !(1...2).contains(prefs.defaultLabUnits) {
            throw BackupValidationError.invalidValue(
                "Invalid preferences.defaultLabUnits: \(prefs.defaultLabUnits) (expected 1 or 2)."
            )
        }

        let summary = BackupSummary(
            schemaVersion: payload.schemaVersion,
            exportedAtMillis: payload.exportedAtMillis,
            semesterCount: semesters.count,
            subjectCount: subjects.count,
            baselineCount: baselines.count,
            timetableSlotCount: slots.count,
            attendanceRecordCount: records.count,
            holidayCount: holidays.count
        )

        return ValidatedBackup(
            semesters: semesters,
            subjects: subjects,
            baselines: baselines,
            timetableSlots: slots,
            attendanceRecords: records,
            holidays: holidays,
            preferences: payload.preferences,
            summary: summary
        )
    }

    private static func requireNonBlank(_ value: String, label: String) throws {
        if value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw BackupValidationError.invalidValue("Found blank \(label).")
        }
    }

    private static func requireNonNegativeTimestamp(_ value: Int64, label: String) throws {
        if value < 0 {
            throw BackupValidationError.invalidValue("Invalid updatedAt (\(value)) on \(label).")
        }
    }
}
