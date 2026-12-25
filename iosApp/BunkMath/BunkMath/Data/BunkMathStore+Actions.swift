import BunkMathShared
import Combine
import Foundation

/// A past date inside the active semester containing one or more unmarked scheduled slots.
struct UnmarkedDayGroup: Identifiable, Equatable {
    let epochDay: Int64
    let unmarkedOccurrences: [IOSScheduledOccurrence]
    let totalScheduledCount: Int

    var id: Int64 { epochDay }
    var unmarkedCount: Int { unmarkedOccurrences.count }
}

/// Undo banner state surfaced after bulk catch-up mutations on unmarked past days.
struct BulkUndoBanner: Equatable, Identifiable {
    let id = UUID()
    let snapshot: CancelledDaySnapshot
    let appliedStatus: IOSAttendanceStatus

    var message: String {
        let count = snapshot.updatedCount
        let label = count == 1 ? "class" : "classes"
        return "Marked \(count) \(label) \(appliedStatus.displayName) · \(BunkMathDate.formatDayMonth(snapshot.dateEpochDay))"
    }
}

extension BunkMathStore {
    // MARK: - Factory Constructors

    /// Production store backed by SQLite in Application Support + `UserDefaults` + safety snapshot.
    static func makeProduction() -> BunkMathStore {
        let preferencesStore = IOSPreferencesStore()
        do {
            let database = try BunkMathDatabase()
            let safetyStore = try AppSupportSafetySnapshotStore()
            let repository = BunkMathRepository(database: database)
            let backupManager = IOSBackupManager(
                database: database,
                preferencesStore: preferencesStore,
                safetySnapshotStore: safetyStore
            )
            let store = BunkMathStore(
                repository: repository,
                preferencesStore: preferencesStore,
                backupManager: backupManager,
                widgetSnapshotStore: WidgetSnapshotStore.shared
            )
            store.onScheduleDidChange = { [weak store] in
                store?.rescheduleNotifications()
            }
            return store
        } catch {
            // Fall back to in-memory store rather than crashing launch if storage is unavailable.
            let fallback = (try? BunkMathDatabase.inMemory())!
            let repository = BunkMathRepository(database: fallback)
            let safetyStore = MemorySafetySnapshotStore()
            let backupManager = IOSBackupManager(
                database: fallback,
                preferencesStore: preferencesStore,
                safetySnapshotStore: safetyStore
            )
            let store = BunkMathStore(
                repository: repository,
                preferencesStore: preferencesStore,
                backupManager: backupManager,
                widgetSnapshotStore: WidgetSnapshotStore.shared
            )
            store.recordError("Storage init fallback: \(error.localizedDescription)")
            return store
        }
    }

    /// Isolated in-memory store for SwiftUI Previews and deterministic `XCTest`s.
    static func makeInMemory(
        defaults: UserDefaults? = nil,
        clock: EpochClock = SystemEpochClock(),
        safetySnapshotStore: SafetySnapshotStoring? = nil,
        widgetSnapshotStore: WidgetSnapshotStoring = NoopWidgetSnapshotStore()
    ) throws -> BunkMathStore {
        let database = try BunkMathDatabase.inMemory()
        let resolvedDefaults = defaults ?? UserDefaults(suiteName: "io.github.ksvxydv.bunkmath.mem.\(UUID().uuidString)")!
        let preferencesStore = IOSPreferencesStore(defaults: resolvedDefaults)
        let repository = BunkMathRepository(database: database, clock: clock)
        let safetyStore = safetySnapshotStore ?? MemorySafetySnapshotStore()
        let backupManager = IOSBackupManager(
            database: database,
            preferencesStore: preferencesStore,
            safetySnapshotStore: safetyStore,
            clock: clock
        )
        return BunkMathStore(
            repository: repository,
            preferencesStore: preferencesStore,
            backupManager: backupManager,
            widgetSnapshotStore: widgetSnapshotStore,
            widgetClock: clock
        )
    }

    // MARK: - Derived Collections

    var activeSubjects: [IOSSubject] {
        subjects.filter { !$0.isArchived }
    }

    var archivedSubjects: [IOSSubject] {
        subjects.filter(\.isArchived)
    }

    var hasSafetySnapshot: Bool {
        backupManager.hasSafetyBackup()
    }

    func subject(byId id: String) -> IOSSubject? {
        subjects.first(where: { $0.id == id })
    }

    func baselines(forSubjectId subjectId: String) -> [IOSSubjectBaseline] {
        baselines.filter { $0.subjectId == subjectId }
    }

    func baseline(subjectId: String, component: IOSComponentType) -> IOSSubjectBaseline? {
        baselines.first { $0.subjectId == subjectId && $0.componentType == component }
    }

    // MARK: - Shared Domain Queries (100% delegated to BunkMathShared)

    func overallSummary() -> AttendanceSnapshot? {
        guard let semester = activeSemester else { return nil }
        return SharedDomainBridge.calculateOverall(
            semester: semester,
            subjects: activeSubjects,
            baselines: baselines,
            records: records
        )
    }

    func subjectSummary(for subject: IOSSubject) -> AttendanceSnapshot? {
        guard let semester = activeSemester else { return nil }
        return SharedDomainBridge.calculateForSubject(
            subject: subject,
            semester: semester,
            baselines: baselines,
            records: records
        )
    }

    func scheduledOccurrences(for epochDay: Int64) -> [IOSScheduledOccurrence] {
        guard let semester = activeSemester, semester.containsEpochDay(epochDay) else { return [] }
        return TimetableExpander.shared.expand(
            slots: activeSlots.map(\.toKotlin),
            holidays: holidays.map(\.toKotlin),
            fromEpochDay: epochDay,
            toEpochDay: epochDay
        ).map(IOSScheduledOccurrence.init(kotlin:))
    }

    func extraClassRecords(for epochDay: Int64) -> [IOSAttendanceRecord] {
        let activeIds = Set(activeSubjects.map(\.id))
        guard !activeIds.isEmpty else { return [] }
        let scheduledSlotIds = Set(scheduledOccurrences(for: epochDay).map(\.slot.id))
        return records.filter { record in
            guard record.dateEpochDay == epochDay, activeIds.contains(record.subjectId) else {
                return false
            }
            guard let slotId = record.slotId else { return true }
            return !scheduledSlotIds.contains(slotId)
        }
        .sorted { $0.updatedAt < $1.updatedAt }
    }

    func record(forSlotId slotId: String, dateEpochDay: Int64) -> IOSAttendanceRecord? {
        records.first { $0.slotId == slotId && $0.dateEpochDay == dateEpochDay }
    }

    func holiday(for epochDay: Int64) -> IOSHoliday? {
        holidays.first { $0.contains(epochDay: epochDay) }
    }

    func isHoliday(_ epochDay: Int64) -> Bool {
        TimetableExpander.shared.isHoliday(
            epochDay: epochDay,
            holidays: holidays.map(\.toKotlin)
        )
    }

    func dayTone(for epochDay: Int64) -> CalendarDayTone {
        guard let semester = activeSemester else { return .none }
        let activeIds = Set(activeSubjects.map(\.id))
        let dayRecords = records.filter { $0.dateEpochDay == epochDay }
        let isHolidayDay = isHoliday(epochDay)
        let scheduledCount = semester.containsEpochDay(epochDay)
            ? scheduledOccurrences(for: epochDay).count
            : 0
        return SharedDomainBridge.computeDayTone(
            activeSubjectIds: activeIds,
            dayRecords: dayRecords,
            excusedPolicy: semester.excusedPolicy,
            isHoliday: isHolidayDay,
            scheduledCount: scheduledCount
        )
    }

    /// Returns past dates inside `[semester.startDateEpochDay, min(todayEpochDay - 1, semester.endDateEpochDay)]`
    /// that still have unmarked scheduled slots (newest first).
    func unmarkedPastDayGroups(before todayEpochDay: Int64 = BunkMathDate.todayEpochDay()) -> [UnmarkedDayGroup] {
        guard let semester = activeSemester else { return [] }
        let upperBound = min(todayEpochDay - 1, semester.endDateEpochDay)
        guard upperBound >= semester.startDateEpochDay else { return [] }

        let allOccurrences = TimetableExpander.shared.expand(
            slots: activeSlots.map(\.toKotlin),
            holidays: holidays.map(\.toKotlin),
            fromEpochDay: semester.startDateEpochDay,
            toEpochDay: upperBound
        ).map(IOSScheduledOccurrence.init(kotlin:))

        let markedKeys = Set(
            records.compactMap { record -> String? in
                guard let slotId = record.slotId else { return nil }
                return "\(slotId)\u{0}\(record.dateEpochDay)"
            }
        )

        let groupedByDay = Dictionary(grouping: allOccurrences, by: \.epochDay)
        return groupedByDay.compactMap { day, occurrences -> UnmarkedDayGroup? in
            let unmarked = occurrences.filter { occ in
                !markedKeys.contains("\(occ.slot.id)\u{0}\(day)")
            }
            guard !unmarked.isEmpty else { return nil }
            return UnmarkedDayGroup(
                epochDay: day,
                unmarkedOccurrences: unmarked,
                totalScheduledCount: occurrences.count
            )
        }
        .sorted { $0.epochDay > $1.epochDay }
    }

    func simulateWhatIf(
        subjectId: String?,
        attendClasses: Int,
        skipClasses: Int,
        unitsPerClass: Int = 1
    ) -> SimulationSnapshot? {
        let baseSummary: AttendanceSnapshot?
        if let subjectId, let targetSubject = subject(byId: subjectId) {
            baseSummary = subjectSummary(for: targetSubject)
        } else {
            baseSummary = overallSummary()
        }
        guard let baseSummary else { return nil }
        return SharedDomainBridge.simulate(
            presentUnits: baseSummary.presentUnits,
            absentUnits: baseSummary.absentUnits,
            excusedUnits: baseSummary.excusedUnits,
            cancelledUnits: baseSummary.cancelledUnits,
            targetPercent: baseSummary.targetPercent,
            attendClasses: max(0, attendClasses),
            skipClasses: max(0, skipClasses),
            unitsPerClass: max(1, unitsPerClass)
        )
    }

    func planLeave(fromEpochDay: Int64, toEpochDay: Int64) -> LeavePlanResult? {
        guard let semester = activeSemester else { return nil }
        return SharedDomainBridge.planLeave(
            semester: semester,
            subjects: subjects,
            baselines: baselines,
            records: records,
            slots: activeSlots,
            holidays: holidays,
            fromEpochDay: fromEpochDay,
            toEpochDay: toEpochDay
        )
    }

    func generateReportData(generatedEpochDay: Int64 = BunkMathDate.todayEpochDay()) -> AttendanceReportData {
        SharedDomainBridge.formatReport(
            semester: activeSemester,
            subjects: subjects,
            baselines: baselines,
            records: records,
            generatedEpochDay: generatedEpochDay
        )
    }

    func trendPoints(
        for subject: IOSSubject,
        granularity: TrendGranularity = .weekly
    ) -> [AttendanceTrendPoint] {
        guard let semester = activeSemester else { return [] }
        return AttendanceTrendCalculator.shared.buildForSubject(
            subject: subject.toKotlin,
            semester: semester.toKotlin,
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin),
            granularity: granularity
        )
    }

    func slotsForDayOfWeek(_ dayOfWeek: Int) -> [IOSTimetableSlot] {
        let activeIds = Set(activeSubjects.map(\.id))
        return activeSlots
            .filter { activeIds.contains($0.subjectId) && $0.dayOfWeek == dayOfWeek }
            .sorted {
                if $0.startTimeMinutes != $1.startTimeMinutes {
                    return $0.startTimeMinutes < $1.startTimeMinutes
                }
                if $0.endTimeMinutes != $1.endTimeMinutes {
                    return $0.endTimeMinutes < $1.endTimeMinutes
                }
                return $0.id < $1.id
            }
    }

    /// Returns currently active slots (not closed before `todayEpochDay`) for the Timetable view.
    func visibleSlots(forDayOfWeek dayOfWeek: Int, asOfEpochDay todayEpochDay: Int64 = BunkMathDate.todayEpochDay()) -> [IOSTimetableSlot] {
        slotsForDayOfWeek(dayOfWeek).filter { slot in
            guard let effectiveTo = slot.effectiveToEpochDay else { return true }
            return effectiveTo >= todayEpochDay
        }
    }

    // MARK: - Mutations (Synchronous Refresh for Deterministic UI & Tests)

    @discardableResult
    func createSemester(
        name: String,
        startDateEpochDay: Int64,
        endDateEpochDay: Int64,
        defaultTargetPercent: Int = 75,
        excusedPolicy: IOSExcusedPolicy? = nil,
        makeActive: Bool = true
    ) -> IOSSemester? {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            recordError("Semester name cannot be empty.")
            return nil
        }
        let semester = IOSSemester(
            name: trimmed,
            startDateEpochDay: startDateEpochDay,
            endDateEpochDay: endDateEpochDay,
            defaultTargetPercent: min(max(defaultTargetPercent, 1), 100),
            excusedPolicy: excusedPolicy ?? preferences.excusedPolicy,
            isActive: makeActive
        )
        do {
            try repository.upsertSemester(semester)
            preferencesStore.targetPercent = semester.defaultTargetPercent
            preferencesStore.excusedPolicy = semester.excusedPolicy
            refresh()
            onScheduleDidChange?()
            return semester
        } catch {
            recordError(error.localizedDescription)
            return nil
        }
    }

    @discardableResult
    func updateSemester(_ semester: IOSSemester) -> Bool {
        do {
            try repository.upsertSemester(semester)
            if semester.isActive {
                preferencesStore.targetPercent = semester.defaultTargetPercent
                preferencesStore.excusedPolicy = semester.excusedPolicy
            }
            refresh()
            onScheduleDidChange?()
            return true
        } catch {
            recordError(error.localizedDescription)
            return false
        }
    }

    func switchActiveSemester(_ semesterId: String) {
        do {
            try repository.setActiveSemester(semesterId)
            refresh()
            onScheduleDidChange?()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func deleteSemester(_ semesterId: String) {
        do {
            _ = try repository.deleteSemester(semesterId)
            refresh()
            onScheduleDidChange?()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    @discardableResult
    func saveSubject(_ subject: IOSSubject, baselines: [IOSSubjectBaseline] = []) -> Bool {
        do {
            try repository.saveSubjectWithBaselines(subject, baselines: baselines)
            refresh()
            return true
        } catch {
            recordError(error.localizedDescription)
            return false
        }
    }

    func saveBaseline(_ baseline: IOSSubjectBaseline) {
        do {
            try repository.upsertBaseline(baseline)
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func setSubjectArchived(_ subjectId: String, isArchived: Bool) {
        do {
            try repository.setSubjectArchived(subjectId, isArchived: isArchived)
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func deleteSubject(_ subjectId: String) {
        do {
            _ = try repository.deleteSubject(subjectId)
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func toggleFavoriteSubject(_ subjectId: String) {
        preferencesStore.toggleFavoriteSubject(subjectId)
        refresh()
    }

    @discardableResult
    func saveSlot(_ slot: IOSTimetableSlot, replacingOldSlotId: String? = nil) -> Bool {
        var sanitized = slot
        sanitized.roomNumber = BunkMathDate.cleanRoomLabel(slot.roomNumber)
        do {
            if let oldId = replacingOldSlotId, oldId != sanitized.id {
                try repository.replaceSlot(oldSlotId: oldId, newSlot: sanitized)
            } else {
                try repository.upsertSlot(sanitized)
            }
            refresh()
            onScheduleDidChange?()
            return true
        } catch {
            recordError(error.localizedDescription)
            return false
        }
    }

    func deleteOrCloseSlot(_ slot: IOSTimetableSlot, todayEpochDay: Int64 = BunkMathDate.todayEpochDay()) {
        do {
            try repository.removeOrCloseSlot(slot, todayEpochDay: todayEpochDay)
            refresh()
            onScheduleDidChange?()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func markSlot(
        _ slot: IOSTimetableSlot,
        dateEpochDay: Int64,
        status: IOSAttendanceStatus,
        note: String? = nil
    ) {
        do {
            // Tapping the already-selected status toggles it off (unmarks) for easy correction.
            if let existing = record(forSlotId: slot.id, dateEpochDay: dateEpochDay),
               existing.status == status {
                _ = try repository.unmark(slotId: slot.id, dateEpochDay: dateEpochDay)
            } else {
                _ = try repository.mark(
                    subjectId: slot.subjectId,
                    componentType: slot.componentType,
                    slotId: slot.id,
                    dateEpochDay: dateEpochDay,
                    status: status,
                    unitsSnapshot: slot.units,
                    note: note
                )
            }
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func addExtraClass(
        subject: IOSSubject,
        componentType: IOSComponentType,
        units: Int,
        status: IOSAttendanceStatus,
        dateEpochDay: Int64,
        note: String? = nil
    ) {
        let trimmedNote = note?.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            _ = try repository.mark(
                subjectId: subject.id,
                componentType: componentType,
                slotId: nil,
                dateEpochDay: dateEpochDay,
                status: status,
                unitsSnapshot: units,
                note: trimmedNote?.isEmpty == true ? nil : trimmedNote
            )
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func updateRecordStatus(_ record: IOSAttendanceRecord, status: IOSAttendanceStatus) {
        do {
            if record.status == status {
                _ = try repository.unmarkById(record.id)
            } else {
                _ = try repository.mark(
                    subjectId: record.subjectId,
                    componentType: record.componentType,
                    slotId: record.slotId,
                    dateEpochDay: record.dateEpochDay,
                    status: status,
                    unitsSnapshot: record.unitsSnapshot,
                    note: record.note,
                    recordId: record.id
                )
            }
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func deleteRecord(_ recordId: String) {
        do {
            _ = try repository.unmarkById(recordId)
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    @discardableResult
    func markDayGroup(
        dateEpochDay: Int64,
        status: IOSAttendanceStatus,
        overwriteExisting: Bool = false
    ) -> CancelledDaySnapshot? {
        guard let semesterId = activeSemester?.id else { return nil }
        do {
            let snapshot = try repository.markDayGroupStatus(
                semesterId: semesterId,
                dateEpochDay: dateEpochDay,
                status: status,
                overwriteExisting: overwriteExisting
            )
            refresh()
            return snapshot
        } catch {
            recordError(error.localizedDescription)
            return nil
        }
    }

    func undoBulkSnapshot(_ snapshot: CancelledDaySnapshot) {
        do {
            try repository.restoreDaySnapshot(snapshot)
            refresh()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    func toggleHoliday(for epochDay: Int64, label: String = "Holiday") {
        guard let semesterId = activeSemester?.id else { return }
        do {
            if let existing = holiday(for: epochDay) {
                if existing.startDateEpochDay == existing.endDateEpochDay {
                    _ = try repository.deleteHoliday(existing.id)
                } else if existing.startDateEpochDay == epochDay {
                    var updated = existing
                    updated.startDateEpochDay = epochDay + 1
                    try repository.upsertHoliday(updated)
                } else if existing.endDateEpochDay == epochDay {
                    var updated = existing
                    updated.endDateEpochDay = epochDay - 1
                    try repository.upsertHoliday(updated)
                } else {
                    // Split a multi-day holiday around the toggled day.
                    var first = existing
                    first.endDateEpochDay = epochDay - 1
                    let second = IOSHoliday(
                        semesterId: existing.semesterId,
                        startDateEpochDay: epochDay + 1,
                        endDateEpochDay: existing.endDateEpochDay,
                        label: existing.label
                    )
                    try repository.upsertHoliday(first)
                    try repository.upsertHoliday(second)
                }
            } else {
                let cleanLabel = label.trimmingCharacters(in: .whitespacesAndNewlines)
                try repository.upsertHoliday(
                    IOSHoliday(
                        semesterId: semesterId,
                        startDateEpochDay: epochDay,
                        endDateEpochDay: epochDay,
                        label: cleanLabel.isEmpty ? "Holiday" : cleanLabel
                    )
                )
            }
            refresh()
            onScheduleDidChange?()
        } catch {
            recordError(error.localizedDescription)
        }
    }

    // MARK: - Preferences

    func updateDefaultTargetPercent(_ percent: Int) {
        let clamped = min(max(percent, 1), 100)
        preferencesStore.targetPercent = clamped
        if var semester = activeSemester {
            semester.defaultTargetPercent = clamped
            _ = updateSemester(semester)
        } else {
            refresh()
        }
    }

    func updateExcusedPolicy(_ policy: IOSExcusedPolicy) {
        preferencesStore.excusedPolicy = policy
        if var semester = activeSemester {
            semester.excusedPolicy = policy
            _ = updateSemester(semester)
        } else {
            refresh()
        }
    }

    func updateDefaultLabWeight(_ units: Int) {
        preferencesStore.defaultLabWeight = units
        refresh()
    }

    func updateAppearanceMode(_ mode: AppearanceMode) {
        preferencesStore.themeMode = IOSThemeMode(appearanceMode: mode)
        refresh()
    }

    func setRemindersEnabled(_ enabled: Bool) {
        preferencesStore.remindersEnabled = enabled
        refresh()
        rescheduleNotifications()
    }

    /// Reschedules upcoming 7-day class-end notifications when reminders are enabled.
    func rescheduleNotifications() {
        IOSNotificationManager.shared.reschedule(
            enabled: preferences.remindersEnabled,
            semester: activeSemester,
            subjects: subjects,
            slots: activeSlots,
            holidays: holidays
        )
    }

    /// Transactionally commits a reviewed timetable import into the active semester.
    @discardableResult
    func commitTimetableImport(
        subjects draftSubjects: [ImportedSubjectDraft],
        slots draftSlots: [ImportedSlotDraft]
    ) -> IOSTimetableImportSummary? {
        guard let semester = activeSemester else {
            recordError("No active semester selected.")
            return nil
        }
        do {
            let summary = try repository.commitTimetableImport(
                semesterId: semester.id,
                effectiveFromEpochDay: semester.startDateEpochDay,
                subjects: draftSubjects,
                slots: draftSlots,
                defaultLabUnits: preferences.defaultLabUnits
            )
            refresh()
            rescheduleNotifications()
            return summary
        } catch {
            recordError(error.localizedDescription)
            return nil
        }
    }

    // MARK: - Backup & Restore

    func exportBackupJson() throws -> BackupExportResult {
        try backupManager.exportJson()
    }

    func inspectBackupJson(_ rawJson: String) throws -> BackupSummary {
        try backupManager.inspectJson(rawJson)
    }

    @discardableResult
    func importBackupJson(_ rawJson: String) throws -> BackupSummary {
        let summary = try backupManager.importJson(rawJson)
        refresh()
        onScheduleDidChange?()
        return summary
    }

    @discardableResult
    func undoLastRestore() throws -> BackupSummary {
        let summary = try backupManager.undoLastRestore()
        refresh()
        onScheduleDidChange?()
        return summary
    }
}

// MARK: - Internal In-Memory Safety Snapshot Store

nonisolated final class MemorySafetySnapshotStore: SafetySnapshotStoring {
    private var snapshot: String?

    func writeSafetySnapshot(_ json: String) throws {
        snapshot = json
    }

    func hasSafetySnapshot() -> Bool {
        guard let snapshot else { return false }
        return !snapshot.isEmpty
    }

    func readSafetySnapshot() -> String? {
        snapshot
    }

    func clearSafetySnapshot() {
        snapshot = nil
    }
}
