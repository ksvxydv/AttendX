import Foundation

/// Lightweight, JSON-serializable snapshot shared between the `BunkMath` app target
/// and `BunkMathWidgetExtension` without linking `BunkMathShared` into the widget extension.
nonisolated struct WidgetSnapshot: Codable, Equatable, Sendable {
    var semesterName: String
    var overallPercentText: String
    var overallPercentValue: Double
    var attendedUnits: Int
    var heldUnits: Int
    var statusText: String
    var remainingClassesToday: Int
    var nextClassTitle: String?
    var nextClassTime: String?
    var updatedEpochDay: Int64

    // Additional metadata for monochrome progress bar, holiday banners, theme sync, and smart refresh scheduling.
    var hasActiveSemester: Bool
    var isOnTrack: Bool
    var targetPercent: Int
    var nextClassEndEpochSeconds: Double?
    var todayHolidayLabel: String?
    /// Persisted appearance mode (`"system"`, `"light"`, `"dark"`) so the widget mirrors the app theme immediately.
    var themeMode: String

    init(
        semesterName: String,
        overallPercentText: String,
        overallPercentValue: Double,
        attendedUnits: Int,
        heldUnits: Int,
        statusText: String,
        remainingClassesToday: Int,
        nextClassTitle: String?,
        nextClassTime: String?,
        updatedEpochDay: Int64,
        hasActiveSemester: Bool = true,
        isOnTrack: Bool = true,
        targetPercent: Int = 75,
        nextClassEndEpochSeconds: Double? = nil,
        todayHolidayLabel: String? = nil,
        themeMode: String = "system"
    ) {
        self.semesterName = semesterName
        self.overallPercentText = overallPercentText
        self.overallPercentValue = overallPercentValue
        self.attendedUnits = attendedUnits
        self.heldUnits = heldUnits
        self.statusText = statusText
        self.remainingClassesToday = remainingClassesToday
        self.nextClassTitle = nextClassTitle
        self.nextClassTime = nextClassTime
        self.updatedEpochDay = updatedEpochDay
        self.hasActiveSemester = hasActiveSemester
        self.isOnTrack = isOnTrack
        self.targetPercent = min(max(targetPercent, 1), 100)
        self.nextClassEndEpochSeconds = nextClassEndEpochSeconds
        self.todayHolidayLabel = todayHolidayLabel
        self.themeMode = themeMode
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.semesterName = try container.decode(String.self, forKey: .semesterName)
        self.overallPercentText = try container.decode(String.self, forKey: .overallPercentText)
        self.overallPercentValue = try container.decode(Double.self, forKey: .overallPercentValue)
        self.attendedUnits = try container.decode(Int.self, forKey: .attendedUnits)
        self.heldUnits = try container.decode(Int.self, forKey: .heldUnits)
        self.statusText = try container.decode(String.self, forKey: .statusText)
        self.remainingClassesToday = try container.decode(Int.self, forKey: .remainingClassesToday)
        self.nextClassTitle = try container.decodeIfPresent(String.self, forKey: .nextClassTitle)
        self.nextClassTime = try container.decodeIfPresent(String.self, forKey: .nextClassTime)
        self.updatedEpochDay = try container.decode(Int64.self, forKey: .updatedEpochDay)
        self.hasActiveSemester = try container.decodeIfPresent(Bool.self, forKey: .hasActiveSemester) ?? true
        self.isOnTrack = try container.decodeIfPresent(Bool.self, forKey: .isOnTrack) ?? true
        let decodedTarget = try container.decodeIfPresent(Int.self, forKey: .targetPercent) ?? 75
        self.targetPercent = min(max(decodedTarget, 1), 100)
        self.nextClassEndEpochSeconds = try container.decodeIfPresent(Double.self, forKey: .nextClassEndEpochSeconds)
        self.todayHolidayLabel = try container.decodeIfPresent(String.self, forKey: .todayHolidayLabel)
        self.themeMode = try container.decodeIfPresent(String.self, forKey: .themeMode) ?? "system"
    }

    /// Clamped progress fraction (`0.0...1.0`) for monochrome progress bars.
    var progressFraction: Double {
        guard hasActiveSemester, heldUnits > 0 else { return 0 }
        return min(max(overallPercentValue / 100.0, 0), 1)
    }

    /// Formatted units label matching BunkMath's compact style (e.g., `"24/30"`).
    var unitsFractionText: String {
        "\(attendedUnits)/\(heldUnits)"
    }

    /// Exact next-class-end refresh date if still in the future relative to `now`.
    func nextClassEndDate(after now: Date) -> Date? {
        guard let seconds = nextClassEndEpochSeconds else { return nil }
        let date = Date(timeIntervalSince1970: seconds)
        return date > now ? date : nil
    }

    /// Clean empty state when no semester has been configured yet.
    static func noActiveSemester(updatedEpochDay: Int64 = WidgetSnapshot.currentEpochDay()) -> WidgetSnapshot {
        WidgetSnapshot(
            semesterName: "BunkMath",
            overallPercentText: "--%",
            overallPercentValue: 0,
            attendedUnits: 0,
            heldUnits: 0,
            statusText: "No active semester",
            remainingClassesToday: 0,
            nextClassTitle: nil,
            nextClassTime: nil,
            updatedEpochDay: updatedEpochDay,
            hasActiveSemester: false,
            isOnTrack: true,
            targetPercent: 75,
            nextClassEndEpochSeconds: nil,
            todayHolidayLabel: nil
        )
    }

    /// Representative sample snapshot shown in the WidgetKit gallery placeholder and previews.
    static let placeholder = WidgetSnapshot(
        semesterName: "Fall 2026",
        overallPercentText: "82.5%",
        overallPercentValue: 82.5,
        attendedUnits: 33,
        heldUnits: 40,
        statusText: "On track · Can skip 4",
        remainingClassesToday: 2,
        nextClassTitle: "Algorithms (L)",
        nextClassTime: "14:00 – 15:00",
        updatedEpochDay: WidgetSnapshot.currentEpochDay(),
        hasActiveSemester: true,
        isOnTrack: true,
        targetPercent: 75,
        nextClassEndEpochSeconds: nil,
        todayHolidayLabel: nil
    )

    static func currentEpochDay(date: Date = .now, calendar: Calendar = .current) -> Int64 {
        let components = calendar.dateComponents([.year, .month, .day], from: date)
        let year = Int64(components.year ?? 2026)
        let month = Int64(components.month ?? 1)
        let day = Int64(components.day ?? 1)
        // Howard Hinnant's civil_from_days inverse (days since 1970-01-01) — pure Swift, no :shared dependency.
        let adjustedYear = year - (month <= 2 ? 1 : 0)
        let era = (adjustedYear >= 0 ? adjustedYear : adjustedYear - 399) / 400
        let yearOfEra = adjustedYear - era * 400
        let adjustedMonth = month + (month > 2 ? -3 : 9)
        let dayOfYear = (153 * adjustedMonth + 2) / 5 + day - 1
        let dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097 + dayOfEra - 719_468
    }
}
