import BunkMathShared
import Foundation
import UserNotifications

/// A single upcoming class-end local notification planned for scheduling.
nonisolated struct PlannedClassNotification: Equatable, Sendable {
    let identifier: String
    let slotId: String
    let subjectId: String
    let subjectName: String
    let componentType: IOSComponentType
    let units: Int
    let roomNumber: String?
    let epochDay: Int64
    let endTimeMinutes: Int
    let fireDate: Date
    let fireDateComponents: DateComponents
}

/// Pure, testable planner computing upcoming class-end reminders for the next `horizonDays` days.
///
/// Strictly respects active semester bounds, holidays, slot effective dates, future-only timestamps,
/// and iOS's hard 64 pending local notification limit.
nonisolated enum NotificationSchedulePlanner {
    static let maxPendingNotifications = 64
    static let defaultHorizonDays = 7

    static func plan(
        semester: IOSSemester?,
        subjects: [IOSSubject],
        slots: [IOSTimetableSlot],
        holidays: [IOSHoliday],
        now: Date = .now,
        calendar: Calendar = .current,
        horizonDays: Int = defaultHorizonDays,
        maxCount: Int = maxPendingNotifications
    ) -> [PlannedClassNotification] {
        guard let semester, semester.isActive, maxCount > 0, horizonDays > 0 else {
            return []
        }

        let activeSubjectsById = Dictionary(
            uniqueKeysWithValues: subjects.filter { !$0.isArchived }.map { ($0.id, $0) }
        )
        guard !activeSubjectsById.isEmpty else { return [] }

        let todayEpoch = BunkMathDate.epochDay(from: now, calendar: calendar)
        let startEpoch = max(todayEpoch, semester.startDateEpochDay)
        let endEpoch = min(todayEpoch + Int64(horizonDays - 1), semester.endDateEpochDay)
        guard endEpoch >= startEpoch else { return [] }

        let occurrences = TimetableExpander.shared.expand(
            slots: slots.map(\.toKotlin),
            holidays: holidays.map(\.toKotlin),
            fromEpochDay: startEpoch,
            toEpochDay: endEpoch
        )

        var planned: [PlannedClassNotification] = []
        planned.reserveCapacity(min(occurrences.count, maxCount))

        for occ in occurrences {
            let slot = IOSTimetableSlot(kotlin: occ.slot)
            guard let subject = activeSubjectsById[slot.subjectId] else { continue }
            guard semester.containsEpochDay(occ.epochDay) else { continue }

            let civil = EpochDayCalendar.shared.fromEpochDay(epochDay: occ.epochDay)
            let clampedEnd = min(max(slot.endTimeMinutes, 0), 1439)
            var components = DateComponents()
            components.year = Int(civil.year)
            components.month = Int(civil.month)
            components.day = Int(civil.day)
            components.hour = clampedEnd / 60
            components.minute = clampedEnd % 60
            components.second = 0

            guard let fireDate = calendar.date(from: components), fireDate > now else {
                continue
            }

            let identifier = "bunkmath.classend.\(slot.id).\(occ.epochDay)"
            planned.append(
                PlannedClassNotification(
                    identifier: identifier,
                    slotId: slot.id,
                    subjectId: subject.id,
                    subjectName: subject.name,
                    componentType: slot.componentType,
                    units: slot.units,
                    roomNumber: RoomNameSanitizer.shared.sanitize(raw: slot.roomNumber),
                    epochDay: occ.epochDay,
                    endTimeMinutes: slot.endTimeMinutes,
                    fireDate: fireDate,
                    fireDateComponents: components
                )
            )
        }

        return Array(
            planned
                .sorted {
                    if $0.fireDate != $1.fireDate { return $0.fireDate < $1.fireDate }
                    return $0.identifier < $1.identifier
                }
                .prefix(min(maxCount, maxPendingNotifications))
        )
    }
}

/// Outcome of handling a `CLASS_END_REMINDER` notification action.
nonisolated enum NotificationActionOutcome: Equatable, Sendable {
    case saved(IOSAttendanceStatus, slotId: String, epochDay: Int64)
    case ignored
    case failed(message: String)
}

/// Native `UNUserNotificationCenter` manager & delegate handling class-end reminders with
/// `Present`, `Absent`, and `Cancelled` interactive actions.
nonisolated final class IOSNotificationManager: NSObject, UNUserNotificationCenterDelegate, @unchecked Sendable {
    static let shared = IOSNotificationManager()

    static let categoryIdentifier = "CLASS_END_REMINDER"
    static let actionMarkPresent = "MARK_PRESENT"
    static let actionMarkAbsent = "MARK_ABSENT"
    static let actionMarkCancelled = "MARK_CANCELLED"

    static let userInfoSlotId = "slotId"
    static let userInfoSubjectId = "subjectId"
    static let userInfoSubjectName = "subjectName"
    static let userInfoComponentType = "componentType"
    static let userInfoUnits = "units"
    static let userInfoEpochDay = "epochDay"
    static let retryNotificationPrefix = "bunkmath.retry."

    private let lock = NSLock()
    private var _repository: BunkMathRepository?
    private var _onDidMutate: (@Sendable () -> Void)?
    private let retryPoster: @Sendable (String, String, [AnyHashable: Any]) -> Void

    init(
        repository: BunkMathRepository? = nil,
        onDidMutate: (@Sendable () -> Void)? = nil,
        retryPoster: (@Sendable (String, String, [AnyHashable: Any]) -> Void)? = nil
    ) {
        self._repository = repository
        self._onDidMutate = onDidMutate
        self.retryPoster = retryPoster ?? { title, body, userInfo in
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            content.categoryIdentifier = IOSNotificationManager.categoryIdentifier
            content.userInfo = userInfo

            let req = UNNotificationRequest(
                identifier: "\(IOSNotificationManager.retryNotificationPrefix)\(UUID().uuidString)",
                content: content,
                trigger: nil
            )
            UNUserNotificationCenter.current().add(req) { _ in }
        }
        super.init()
    }

    /// Attaches the production `BunkMathRepository` and refresh callback at app launch.
    func configure(
        repository: BunkMathRepository,
        onDidMutate: @escaping @Sendable () -> Void
    ) {
        lock.lock()
        _repository = repository
        _onDidMutate = onDidMutate
        lock.unlock()
    }

    /// Registers `CLASS_END_REMINDER` with its 3 native actions and wires this instance as delegate.
    func registerCategoryAndDelegate() {
        let present = UNNotificationAction(
            identifier: Self.actionMarkPresent,
            title: "Present",
            options: []
        )
        let absent = UNNotificationAction(
            identifier: Self.actionMarkAbsent,
            title: "Absent",
            options: [.destructive]
        )
        let cancelled = UNNotificationAction(
            identifier: Self.actionMarkCancelled,
            title: "Cancelled",
            options: []
        )
        let category = UNNotificationCategory(
            identifier: Self.categoryIdentifier,
            actions: [present, absent, cancelled],
            intentIdentifiers: [],
            options: []
        )
        let center = UNUserNotificationCenter.current()
        center.setNotificationCategories([category])
        center.delegate = self
    }

    /// Requests alert + sound notification authorization cleanly.
    func requestAuthorization() async -> Bool {
        do {
            return try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
        } catch {
            return false
        }
    }

    /// Reads current `UNAuthorizationStatus`.
    func authorizationStatus() async -> UNAuthorizationStatus {
        await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    /// Cancels all pending BunkMath class-end reminders.
    func cancelAllReminders() {
        UNUserNotificationCenter.current().removeAllPendingNotificationRequests()
    }

    /// Rebuilds the next 7 days of class-end reminders (capped at 64 pending notifications).
    func reschedule(
        enabled: Bool,
        semester: IOSSemester?,
        subjects: [IOSSubject],
        slots: [IOSTimetableSlot],
        holidays: [IOSHoliday],
        now: Date = .now
    ) {
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()

        guard enabled else { return }

        let planned = NotificationSchedulePlanner.plan(
            semester: semester,
            subjects: subjects,
            slots: slots,
            holidays: holidays,
            now: now
        )

        for item in planned {
            let content = UNMutableNotificationContent()
            content.title = item.subjectName
            var subtitleParts: [String] = [item.componentType.displayName]
            if let room = item.roomNumber, !room.isEmpty {
                subtitleParts.append(room)
            }
            content.subtitle = subtitleParts.joined(separator: " · ")
            content.body = "Class ended — mark your attendance."
            content.sound = .default
            content.categoryIdentifier = Self.categoryIdentifier
            content.userInfo = [
                Self.userInfoSlotId: item.slotId,
                Self.userInfoSubjectId: item.subjectId,
                Self.userInfoSubjectName: item.subjectName,
                Self.userInfoComponentType: item.componentType.rawValue,
                Self.userInfoUnits: item.units,
                Self.userInfoEpochDay: item.epochDay,
            ]

            let trigger = UNCalendarNotificationTrigger(dateMatching: item.fireDateComponents, repeats: false)
            let request = UNNotificationRequest(identifier: item.identifier, content: content, trigger: trigger)
            center.add(request) { _ in }
        }
    }

    /// Processes a notification action (`MARK_PRESENT`, `MARK_ABSENT`, `MARK_CANCELLED`) against
    /// `BunkMathRepository`. Exposed directly for deterministic unit testing with `:memory:` SQLite.
    @discardableResult
    func handleAction(
        actionIdentifier: String,
        userInfo: [AnyHashable: Any]
    ) -> NotificationActionOutcome {
        let status: IOSAttendanceStatus
        switch actionIdentifier {
        case Self.actionMarkPresent: status = .present
        case Self.actionMarkAbsent: status = .absent
        case Self.actionMarkCancelled: status = .cancelled
        default: return .ignored
        }

        guard let slotId = userInfo[Self.userInfoSlotId] as? String,
              let subjectId = userInfo[Self.userInfoSubjectId] as? String,
              let componentRaw = userInfo[Self.userInfoComponentType] as? String,
              let componentType = IOSComponentType(rawValue: componentRaw),
              let epochDayNum = userInfo[Self.userInfoEpochDay] as? NSNumber else {
            postRetryNotification(userInfo: userInfo)
            return .failed(message: "Missing notification payload fields.")
        }

        let epochDay = epochDayNum.int64Value
        let units = (userInfo[Self.userInfoUnits] as? NSNumber)?.intValue ?? 1

        lock.lock()
        let repo = _repository
        let notifyMutated = _onDidMutate
        lock.unlock()

        guard let repo else {
            postRetryNotification(userInfo: userInfo)
            return .failed(message: "Repository not configured.")
        }

        do {
            _ = try repo.mark(
                subjectId: subjectId,
                componentType: componentType,
                slotId: slotId,
                dateEpochDay: epochDay,
                status: status,
                unitsSnapshot: max(1, units),
                note: nil
            )
            notifyMutated?()
            return .saved(status, slotId: slotId, epochDay: epochDay)
        } catch {
            postRetryNotification(userInfo: userInfo)
            return .failed(message: error.localizedDescription)
        }
    }

    private func postRetryNotification(userInfo: [AnyHashable: Any]) {
        let subjectName = (userInfo[Self.userInfoSubjectName] as? String) ?? "Attendance"
        retryPoster(
            subjectName,
            "Couldn't save — open BunkMath to mark",
            userInfo
        )
    }

    // MARK: - UNUserNotificationCenterDelegate

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .list])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        _ = handleAction(
            actionIdentifier: response.actionIdentifier,
            userInfo: response.notification.request.content.userInfo
        )
        completionHandler()
    }
}
