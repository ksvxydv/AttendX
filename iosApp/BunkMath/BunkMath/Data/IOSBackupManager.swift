import Foundation

/// Errors thrown by `IOSBackupManager` during restore / undo flows.
nonisolated enum IOSBackupManagerError: Error, LocalizedError, Equatable {
    case noSafetySnapshotAvailable

    var errorDescription: String? {
        switch self {
        case .noSafetySnapshotAvailable:
            "No pre-restore snapshot is available."
        }
    }
}

/// Persistence abstraction for the pre-restore safety snapshot (`last_restore_safety.json`).
nonisolated protocol SafetySnapshotStoring: AnyObject {
    func writeSafetySnapshot(_ json: String) throws
    func hasSafetySnapshot() -> Bool
    func readSafetySnapshot() -> String?
    func clearSafetySnapshot()
}

/// Production `SafetySnapshotStoring` writing atomically to Application Support.
nonisolated final class AppSupportSafetySnapshotStore: SafetySnapshotStoring {
    static let filename = "last_restore_safety.json"

    let fileURL: URL
    private let fileManager: FileManager

    init(fileURL: URL? = nil, fileManager: FileManager = .default) throws {
        self.fileManager = fileManager
        if let fileURL {
            self.fileURL = fileURL
        } else {
            let appSupport = try fileManager.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            let dir = appSupport.appendingPathComponent("BunkMath", isDirectory: true)
            try fileManager.createDirectory(at: dir, withIntermediateDirectories: true)
            self.fileURL = dir.appendingPathComponent(Self.filename, isDirectory: false)
        }
    }

    func writeSafetySnapshot(_ json: String) throws {
        let parent = fileURL.deletingLastPathComponent()
        try fileManager.createDirectory(at: parent, withIntermediateDirectories: true)
        guard let data = json.data(using: .utf8) else {
            throw BackupValidationError.invalidValue("Failed to encode safety snapshot as UTF-8.")
        }
        try data.write(to: fileURL, options: .atomic)
    }

    func hasSafetySnapshot() -> Bool {
        guard fileManager.fileExists(atPath: fileURL.path),
              let attributes = try? fileManager.attributesOfItem(atPath: fileURL.path),
              let size = attributes[.size] as? NSNumber else {
            return false
        }
        return size.int64Value > 0
    }

    func readSafetySnapshot() -> String? {
        guard hasSafetySnapshot(),
              let data = try? Data(contentsOf: fileURL),
              let text = String(data: data, encoding: .utf8) else {
            return nil
        }
        return text
    }

    func clearSafetySnapshot() {
        try? fileManager.removeItem(at: fileURL)
    }
}

/// Coordinates cross-platform `schemaVersion = 1` JSON backup export and fault-tolerant atomic restore.
///
/// Restore order (matching Android `BackupManager.kt` exactly):
/// 1. Validate the entire JSON payload before mutating anything.
/// 2. Snapshot current preferences and database, writing `last_restore_safety.json` atomically.
/// 3. Replace all SQLite rows inside one atomic `BEGIN IMMEDIATE` transaction.
/// 4. Apply preferences **only after** the SQLite transaction commits. If preference restore fails
///    after commit, return partial success with `preferencesRestoreWarning` set.
nonisolated final class IOSBackupManager {
    private let database: BunkMathDatabase
    private let preferencesStore: BackupPreferencesStoring
    private let safetySnapshotStore: SafetySnapshotStoring
    private let clock: EpochClock
    private let onDidRestore: RepositoryMutationHandler?

    /// Optional test seam invoked inside the restore transaction right after inserting rows to
    /// verify that a database rollback leaves preferences untouched.
    var beforeRestoreCommitHook: (() throws -> Void)?

    init(
        database: BunkMathDatabase,
        preferencesStore: BackupPreferencesStoring,
        safetySnapshotStore: SafetySnapshotStoring,
        clock: EpochClock = SystemEpochClock(),
        onDidRestore: RepositoryMutationHandler? = nil
    ) {
        self.database = database
        self.preferencesStore = preferencesStore
        self.safetySnapshotStore = safetySnapshotStore
        self.clock = clock
        self.onDidRestore = onDidRestore
    }

    /// Exports a transactionally consistent `schemaVersion = 1` JSON backup.
    func exportJson() throws -> BackupExportResult {
        let now = clock.nowMillis()
        let prefsSnapshot = preferencesStore.snapshot()

        let payload = try database.inTransaction { conn -> BunkMathBackupPayload in
            let semesters = try BunkMathRepository.fetchAllSemesters(conn)
            let subjects = try BunkMathRepository.fetchAllSubjects(conn)
            let baselines = try BunkMathRepository.fetchAllBaselines(conn, forBackup: true)
            let slots = try BunkMathRepository.fetchAllSlots(conn, forBackup: true)
            let records = try BunkMathRepository.fetchAllRecords(conn, forBackup: true)
            let holidays = try BunkMathRepository.fetchAllHolidays(conn)

            return BunkMathBackupPayload(
                schemaVersion: BunkMathBackupPayload.currentSchemaVersion,
                exportedAtMillis: now,
                semesters: semesters.map {
                    BackupSemester(
                        id: $0.id,
                        name: $0.name,
                        startDateEpochDay: $0.startDateEpochDay,
                        endDateEpochDay: $0.endDateEpochDay,
                        defaultTargetPercent: $0.defaultTargetPercent,
                        excusedPolicy: $0.excusedPolicy.rawValue,
                        isActive: $0.isActive,
                        updatedAt: $0.updatedAt
                    )
                },
                subjects: subjects.map {
                    BackupSubject(
                        id: $0.id,
                        semesterId: $0.semesterId,
                        name: $0.name,
                        code: $0.code,
                        colorArgb: $0.colorArgb,
                        targetPercentOverride: $0.targetPercentOverride,
                        instructorName: $0.instructorName,
                        meetingUrl: $0.meetingUrl,
                        isArchived: $0.isArchived,
                        updatedAt: $0.updatedAt
                    )
                },
                baselines: baselines.map {
                    BackupSubjectBaseline(
                        subjectId: $0.subjectId,
                        componentType: $0.componentType.rawValue,
                        attendedUnits: $0.attendedUnits,
                        totalUnits: $0.totalUnits,
                        updatedAt: $0.updatedAt
                    )
                },
                timetableSlots: slots.map {
                    BackupTimetableSlot(
                        id: $0.id,
                        subjectId: $0.subjectId,
                        componentType: $0.componentType.rawValue,
                        units: $0.units,
                        dayOfWeek: $0.dayOfWeek,
                        startTimeMinutes: $0.startTimeMinutes,
                        endTimeMinutes: $0.endTimeMinutes,
                        roomNumber: $0.roomNumber,
                        effectiveFromEpochDay: $0.effectiveFromEpochDay,
                        effectiveToEpochDay: $0.effectiveToEpochDay,
                        updatedAt: $0.updatedAt
                    )
                },
                attendanceRecords: records.map {
                    BackupAttendanceRecord(
                        id: $0.id,
                        subjectId: $0.subjectId,
                        componentType: $0.componentType.rawValue,
                        slotId: $0.slotId,
                        dateEpochDay: $0.dateEpochDay,
                        status: $0.status.rawValue,
                        unitsSnapshot: $0.unitsSnapshot,
                        note: $0.note,
                        updatedAt: $0.updatedAt
                    )
                },
                holidays: holidays.map {
                    BackupHoliday(
                        id: $0.id,
                        semesterId: $0.semesterId,
                        startDateEpochDay: $0.startDateEpochDay,
                        endDateEpochDay: $0.endDateEpochDay,
                        label: $0.label,
                        updatedAt: $0.updatedAt
                    )
                },
                preferences: prefsSnapshot
            )
        }

        let json = try BunkMathBackupCodec.encode(payload)
        let summary = BackupSummary(
            schemaVersion: payload.schemaVersion,
            exportedAtMillis: payload.exportedAtMillis,
            semesterCount: payload.semesters.count,
            subjectCount: payload.subjects.count,
            baselineCount: payload.baselines.count,
            timetableSlotCount: payload.timetableSlots.count,
            attendanceRecordCount: payload.attendanceRecords.count,
            holidayCount: payload.holidays.count
        )
        return BackupExportResult(json: json, summary: summary)
    }

    /// Exports the current backup atomically to `destinationURL`.
    @discardableResult
    func exportToFile(at destinationURL: URL) throws -> BackupExportResult {
        let result = try exportJson()
        let parent = destinationURL.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: parent, withIntermediateDirectories: true)
        guard let data = result.json.data(using: .utf8) else {
            throw BackupValidationError.invalidValue("Failed to encode backup export as UTF-8.")
        }
        try data.write(to: destinationURL, options: .atomic)
        return result
    }

    /// Validates `rawJson` without mutating the database or preferences.
    func inspectJson(_ rawJson: String) throws -> BackupSummary {
        try BunkMathBackupCodec.decodeAndValidate(rawJson).summary
    }

    func hasSafetyBackup() -> Bool {
        safetySnapshotStore.hasSafetySnapshot()
    }

    func inspectSafetyBackup() -> BackupSummary? {
        guard let raw = safetySnapshotStore.readSafetySnapshot() else { return nil }
        return try? BunkMathBackupCodec.decodeAndValidate(raw).summary
    }

    /// Validates `rawJson`, writes a pre-restore safety snapshot, replaces SQLite atomically,
    /// and applies preferences only after the SQLite transaction commits.
    @discardableResult
    func importJson(_ rawJson: String) throws -> BackupSummary {
        let validated = try BunkMathBackupCodec.decodeAndValidate(rawJson)

        let safetyBackup = try exportJson()
        try safetySnapshotStore.writeSafetySnapshot(safetyBackup.json)

        return try restoreValidatedPayload(validated)
    }

    /// Restores `fileURL` using the same strict validation and atomic restore path.
    @discardableResult
    func importFromFile(at fileURL: URL) throws -> BackupSummary {
        let data = try Data(contentsOf: fileURL)
        guard let raw = String(data: data, encoding: .utf8) else {
            throw BackupValidationError.invalidValue("Backup file is not valid UTF-8.")
        }
        return try importJson(raw)
    }

    /// Restores the previously captured pre-restore safety snapshot through the exact same
    /// transactional SQLite restore path and clears it once committed.
    @discardableResult
    func undoLastRestore() throws -> BackupSummary {
        guard let rawSafetyJson = safetySnapshotStore.readSafetySnapshot() else {
            throw IOSBackupManagerError.noSafetySnapshotAvailable
        }
        let validated = try BunkMathBackupCodec.decodeAndValidate(rawSafetyJson)
        let summary = try restoreValidatedPayload(validated)
        safetySnapshotStore.clearSafetySnapshot()
        return summary
    }

    private func restoreValidatedPayload(_ validated: ValidatedBackup) throws -> BackupSummary {
        try database.inTransaction { conn in
            try conn.execute("DELETE FROM attendance_records;")
            try conn.execute("DELETE FROM timetable_slots;")
            try conn.execute("DELETE FROM subject_baselines;")
            try conn.execute("DELETE FROM holidays;")
            try conn.execute("DELETE FROM subjects;")
            try conn.execute("DELETE FROM semesters;")

            for semester in validated.semesters {
                try BunkMathRepository.upsertSemester(conn, semester)
            }
            for subject in validated.subjects {
                try BunkMathRepository.upsertSubject(conn, subject)
            }
            for baseline in validated.baselines {
                try BunkMathRepository.upsertBaseline(conn, baseline)
            }
            for slot in validated.timetableSlots {
                try BunkMathRepository.upsertSlot(conn, slot)
            }
            for holiday in validated.holidays {
                try BunkMathRepository.upsertHoliday(conn, holiday)
            }
            for record in validated.attendanceRecords {
                try BunkMathRepository.upsertRecord(conn, record)
            }

            if let hook = beforeRestoreCommitHook {
                try hook()
            }
        }

        // Apply preferences ONLY after SQLite commits. Report partial success on pref error.
        var warning: String?
        if let targetPrefs = validated.preferences {
            do {
                try preferencesStore.restore(targetPrefs)
            } catch {
                let message = error.localizedDescription.trimmingCharacters(in: .whitespacesAndNewlines)
                warning = message.isEmpty ? "Settings could not be restored." : message
            }
        }

        onDidRestore?()
        return validated.summary.withPreferencesWarning(warning)
    }
}
