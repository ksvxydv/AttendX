import BunkMathShared
import Foundation

extension BunkMathStore {
    /// Builds a fresh `WidgetSnapshot` from current published state using `:shared`'s
    /// `OverallSummaryUseCase`, `PercentFormatter`, and `TimetableExpander`.
    func makeWidgetSnapshot(
        now: Date? = nil,
        calendar: Calendar = .current
    ) -> WidgetSnapshot {
        let resolvedNow = now ?? Date(timeIntervalSince1970: Double(widgetClock.nowMillis()) / 1_000.0)
        let todayEpochDay = BunkMathDate.epochDay(from: resolvedNow, calendar: calendar)

        guard let semester = activeSemester else {
            return WidgetSnapshot.noActiveSemester(updatedEpochDay: todayEpochDay)
        }

        let summary = OverallSummaryUseCase.shared.calculate(
            semester: semester.toKotlin,
            subjects: activeSubjects.map(\.toKotlin),
            baselines: baselines.map(\.toKotlin),
            records: records.map(\.toKotlin)
        )

        let percentText = PercentFormatter.shared.format(
            hundredths: summary.percentageHundredths,
            placeholder: "--%"
        )
        let percentValue = summary.percentageHundredths.map { Double($0.intValue) / 100.0 } ?? 0.0

        let standing = StandingSnapshot(kotlinStanding: summary.standing)
        let statusText: String
        switch standing {
        case .noClasses:
            statusText = "No classes logged yet"
        case .safe(let canSkipUnits):
            statusText = canSkipUnits > 0
                ? "On track · Can skip \(canSkipUnits)"
                : "On track · On target"
        case .mustAttend(let mustAttendUnits):
            statusText = "Attend next \(mustAttendUnits)"
        case .impossibleToRecover:
            statusText = "Target \(summary.targetPercent)% unreachable"
        }

        let todayHoliday = holiday(for: todayEpochDay)
        let nowMinutes = BunkMathDate.minutesFromMidnight(from: resolvedNow, calendar: calendar)
        let activeSubjectsById = Dictionary(uniqueKeysWithValues: activeSubjects.map { ($0.id, $0) })
        let recordedSlotIdsToday = Set(
            records.compactMap { record -> String? in
                guard record.dateEpochDay == todayEpochDay else { return nil }
                return record.slotId
            }
        )

        let remainingOccurrences: [IOSScheduledOccurrence]
        if !semester.containsEpochDay(todayEpochDay) || todayHoliday != nil {
            remainingOccurrences = []
        } else {
            remainingOccurrences = scheduledOccurrences(for: todayEpochDay)
                .filter { occurrence in
                    guard activeSubjectsById[occurrence.slot.subjectId] != nil else { return false }
                    guard !recordedSlotIdsToday.contains(occurrence.slot.id) else { return false }
                    return occurrence.slot.endTimeMinutes > nowMinutes
                }
                .sorted { lhs, rhs in
                    if lhs.slot.startTimeMinutes != rhs.slot.startTimeMinutes {
                        return lhs.slot.startTimeMinutes < rhs.slot.startTimeMinutes
                    }
                    if lhs.slot.endTimeMinutes != rhs.slot.endTimeMinutes {
                        return lhs.slot.endTimeMinutes < rhs.slot.endTimeMinutes
                    }
                    return lhs.slot.id < rhs.slot.id
                }
        }

        var nextClassTitle: String?
        var nextClassTime: String?
        var nextClassEndEpochSeconds: Double?

        if let nextOccurrence = remainingOccurrences.first,
           let nextSubject = activeSubjectsById[nextOccurrence.slot.subjectId] {
            nextClassTitle = "\(nextSubject.name) (\(nextOccurrence.slot.componentType.shortBadge))"
            nextClassTime = BunkMathDate.formatTimeRange(
                startMinutes: nextOccurrence.slot.startTimeMinutes,
                endMinutes: nextOccurrence.slot.endTimeMinutes
            )

            let endDate: Date?
            if nextOccurrence.slot.endTimeMinutes >= 1_440 {
                let startOfToday = calendar.startOfDay(for: resolvedNow)
                endDate = calendar.date(byAdding: .day, value: 1, to: startOfToday)
            } else {
                let civil = EpochDayCalendar.shared.fromEpochDay(epochDay: todayEpochDay)
                let clampedEnd = max(nextOccurrence.slot.endTimeMinutes, 0)
                var components = DateComponents()
                components.year = Int(civil.year)
                components.month = Int(civil.month)
                components.day = Int(civil.day)
                components.hour = clampedEnd / 60
                components.minute = clampedEnd % 60
                components.second = 0
                endDate = calendar.date(from: components)
            }
            if let endDate, endDate > resolvedNow {
                nextClassEndEpochSeconds = endDate.timeIntervalSince1970
            }
        }

        return WidgetSnapshot(
            semesterName: semester.name,
            overallPercentText: percentText,
            overallPercentValue: percentValue,
            attendedUnits: Int(summary.presentUnits),
            heldUnits: Int(summary.totalCountedUnits),
            statusText: statusText,
            remainingClassesToday: remainingOccurrences.count,
            nextClassTitle: nextClassTitle,
            nextClassTime: nextClassTime,
            updatedEpochDay: todayEpochDay,
            hasActiveSemester: true,
            isOnTrack: summary.isOnTrack,
            targetPercent: Int(summary.targetPercent),
            nextClassEndEpochSeconds: nextClassEndEpochSeconds,
            todayHolidayLabel: todayHoliday?.label,
            themeMode: preferences.themeMode.appearanceMode.rawValue
        )
    }

    /// Writes the latest `WidgetSnapshot` atomically and requests a WidgetKit timeline reload.
    func syncWidgetSnapshot(
        now: Date? = nil,
        calendar: Calendar = .current
    ) {
        let snapshot = makeWidgetSnapshot(now: now, calendar: calendar)
        widgetSnapshotStore.save(snapshot)
    }
}
