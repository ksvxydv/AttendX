import BunkMathShared
import Foundation

/// Summary returned after transactionally committing a reviewed timetable scan.
nonisolated struct IOSTimetableImportSummary: Equatable, Sendable {
    let subjectsCreated: Int
    let subjectsReused: Int
    let slotsCreated: Int
}

extension BunkMathRepository {
    /// Atomically imports reviewed subjects and weekly timetable slots inside a single SQLite
    /// transaction, honoring `defaultLabUnits` and the active semester bounds.
    @discardableResult
    func commitTimetableImport(
        semesterId: String,
        effectiveFromEpochDay: Int64,
        subjects: [ImportedSubjectDraft],
        slots: [ImportedSlotDraft],
        defaultLabUnits: Int
    ) throws -> IOSTimetableImportSummary {
        let now = SystemEpochClock().nowMillis()
        let safeLabUnits = defaultLabUnits == 2 ? 2 : 1

        let summary = try database.inTransaction { conn -> IOSTimetableImportSummary in
            var draftToSubjectId: [String: String] = [:]
            var createdSubjects = 0
            var reusedSubjects = 0

            for subject in subjects where subject.isIncluded {
                if let matched = subject.matchStatus as? SubjectMatchStatusMatchedExisting {
                    draftToSubjectId[subject.draftId] = matched.existingId
                    reusedSubjects += 1
                } else {
                    let cleanName = subject.name.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !cleanName.isEmpty else { continue }
                    let newId = UUID().uuidString
                    let cleanCode = subject.code?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let cleanInstructor = subject.instructorName?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let entity = IOSSubject(
                        id: newId,
                        semesterId: semesterId,
                        name: cleanName,
                        code: (cleanCode?.isEmpty == false) ? cleanCode : nil,
                        colorArgb: subject.colorArgb,
                        instructorName: (cleanInstructor?.isEmpty == false) ? cleanInstructor : nil,
                        isArchived: false,
                        updatedAt: now
                    )
                    try Self.upsertSubject(conn, entity)
                    draftToSubjectId[subject.draftId] = newId
                    createdSubjects += 1
                }
            }

            var createdSlots = 0
            for slot in slots where slot.isIncluded {
                guard let subjectId = draftToSubjectId[slot.subjectDraftId],
                      let kotlinType = slot.componentType,
                      (1...7).contains(Int(slot.dayOfWeek)),
                      slot.endTimeMinutes > slot.startTimeMinutes else {
                    continue
                }

                let component = IOSComponentType(kotlin: kotlinType)
                let resolvedUnits: Int
                if slot.hasExplicitUnitsOverride {
                    resolvedUnits = min(max(Int(slot.units), 1), 3)
                } else {
                    resolvedUnits = component == .lab ? safeLabUnits : 1
                }

                let cleanedRoom = RoomNameSanitizer.shared.sanitize(raw: slot.roomNumber)
                let entity = IOSTimetableSlot(
                    id: UUID().uuidString,
                    subjectId: subjectId,
                    componentType: component,
                    units: resolvedUnits,
                    dayOfWeek: Int(slot.dayOfWeek),
                    startTimeMinutes: Int(slot.startTimeMinutes),
                    endTimeMinutes: Int(slot.endTimeMinutes),
                    roomNumber: cleanedRoom,
                    effectiveFromEpochDay: effectiveFromEpochDay,
                    effectiveToEpochDay: nil,
                    updatedAt: now
                )
                try Self.upsertSlot(conn, entity)
                createdSlots += 1
            }

            return IOSTimetableImportSummary(
                subjectsCreated: createdSubjects,
                subjectsReused: reusedSubjects,
                slotsCreated: createdSlots
            )
        }

        onDidMutate?()
        return summary
    }
}
