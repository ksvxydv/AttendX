import BunkMathShared
import Foundation
import SwiftUI
import UniformTypeIdentifiers

// MARK: - Civil Date <-> Epoch Day Helpers

/// Converts between local calendar `Date` values and Unix epoch days using `:shared`'s
/// `EpochDayCalendar` so civil dates never drift across UTC / local timezones.
nonisolated enum BunkMathDate {
    /// Returns today's local civil epoch day (`1970-01-01 = 0`).
    static func todayEpochDay(calendar: Calendar = .current, now: Date = .now) -> Int64 {
        epochDay(from: now, calendar: calendar)
    }

    /// Converts a `Date` to its local civil epoch day via `EpochDayCalendar`.
    static func epochDay(from date: Date, calendar: Calendar = .current) -> Int64 {
        let components = calendar.dateComponents([.year, .month, .day], from: date)
        let year = Int32(components.year ?? 2026)
        let month = Int32(components.month ?? 1)
        let day = Int32(components.day ?? 1)
        return EpochDayCalendar.shared.toEpochDay(year: year, month: month, day: day)
    }

    /// Converts a civil epoch day to a local start-of-day `Date` via `EpochDayCalendar`.
    static func date(fromEpochDay epochDay: Int64, calendar: Calendar = .current) -> Date {
        let civil = EpochDayCalendar.shared.fromEpochDay(epochDay: epochDay)
        var components = DateComponents()
        components.year = Int(civil.year)
        components.month = Int(civil.month)
        components.day = Int(civil.day)
        components.hour = 12
        return calendar.date(from: components) ?? Date(timeIntervalSince1970: Double(epochDay) * 86_400.0)
    }

    /// Converts a `Date` time-of-day into minutes from midnight (`0...1439`).
    static func minutesFromMidnight(from date: Date, calendar: Calendar = .current) -> Int {
        let components = calendar.dateComponents([.hour, .minute], from: date)
        let hour = min(max(components.hour ?? 0, 0), 23)
        let minute = min(max(components.minute ?? 0, 0), 59)
        return hour * 60 + minute
    }

    /// Converts minutes from midnight (`0...1440`) into a `Date` on a reference day.
    static func timeDate(minutesFromMidnight minutes: Int, calendar: Calendar = .current) -> Date {
        let clamped = min(max(minutes, 0), 1440)
        var components = calendar.dateComponents([.year, .month, .day], from: .now)
        components.hour = min(clamped / 60, 23)
        components.minute = clamped == 1440 ? 59 : (clamped % 60)
        components.second = 0
        return calendar.date(from: components) ?? .now
    }

    /// Formats minutes from midnight as `"HH:mm"` via `EpochDayCalendar`.
    static func formatTime(minutes: Int) -> String {
        let clamped = min(max(minutes, 0), 1440)
        let hour = Int32(clamped / 60)
        let minute = Int32(clamped % 60)
        return EpochDayCalendar.shared.formatTwoDigitTime(hour: hour, minute: minute)
    }

    /// Formats a slot time range as `"HH:mm – HH:mm"`.
    static func formatTimeRange(startMinutes: Int, endMinutes: Int) -> String {
        "\(formatTime(minutes: startMinutes)) – \(formatTime(minutes: endMinutes))"
    }

    /// Formats `epochDay` as `"d MMM yyyy"` via `EpochDayCalendar`.
    static func formatDayMonthYear(_ epochDay: Int64) -> String {
        EpochDayCalendar.shared.formatDayMonthYear(epochDay: epochDay)
    }

    /// Formats `epochDay` as `"d MMM"` via `EpochDayCalendar`.
    static func formatDayMonth(_ epochDay: Int64) -> String {
        EpochDayCalendar.shared.formatDayMonth(epochDay: epochDay)
    }

    /// Formats `epochDay` as `"EEE, d MMM"` (e.g., `"Mon, 22 Dec"`).
    static func formatWeekdayDayMonth(_ epochDay: Int64) -> String {
        let weekday = shortWeekdayName(dayOfWeek(epochDay))
        return "\(weekday), \(formatDayMonth(epochDay))"
    }

    /// Returns ISO day-of-week `1..7` (`Monday = 1 .. Sunday = 7`) via `EpochDayCalendar`.
    static func dayOfWeek(_ epochDay: Int64) -> Int {
        Int(EpochDayCalendar.shared.dayOfWeek(epochDay: epochDay))
    }

    /// Returns English 3-letter weekday abbreviation (`"Mon"`..`"Sun"`).
    static func shortWeekdayName(_ isoDayOfWeek: Int) -> String {
        EpochDayCalendar.shared.shortWeekdayName(isoDayOfWeek: Int32(isoDayOfWeek))
    }

    /// Returns full English month name + year (e.g. `"December 2026"`).
    static func formatMonthTitle(year: Int, month: Int) -> String {
        let names = [
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        ]
        let clamped = min(max(month, 1), 12)
        return "\(names[clamped - 1]) \(year)"
    }

    /// Returns sanitized room label using `:shared`'s `RoomNameSanitizer` (never `"Room "` prefixed).
    static func cleanRoomLabel(_ raw: String?) -> String? {
        RoomNameSanitizer.shared.sanitize(raw: raw)
    }

    /// Validates and normalizes a meeting URL using `:shared`'s `MeetingUrlParser`.
    static func parseMeetingURL(_ raw: String?) -> URL? {
        guard let normalized = MeetingUrlParser.shared.parse(rawUrl: raw) else {
            return nil
        }
        return URL(string: normalized)
    }
}

// MARK: - Domain Display Metadata

extension IOSComponentType {
    nonisolated var shortBadge: String {
        switch self {
        case .lecture: "L"
        case .tutorial: "T"
        case .lab: "P"
        }
    }

    nonisolated var displayName: String {
        switch self {
        case .lecture: "Lecture"
        case .tutorial: "Tutorial"
        case .lab: "Lab"
        }
    }
}

extension IOSAttendanceStatus {
    nonisolated var shortLabel: String {
        switch self {
        case .present: "P"
        case .absent: "A"
        case .cancelled: "C"
        case .excused: "E"
        }
    }

    nonisolated var displayName: String {
        switch self {
        case .present: "Present"
        case .absent: "Absent"
        case .cancelled: "Cancelled"
        case .excused: "Excused"
        }
    }
}

extension IOSExcusedPolicy {
    nonisolated var displayName: String {
        switch self {
        case .exclude: "Exclude"
        case .countAsPresent: "Count as Present"
        case .countAsAbsent: "Count as Absent"
        }
    }

    nonisolated var descriptionText: String {
        switch self {
        case .exclude: "Excused classes are omitted from numerator and denominator."
        case .countAsPresent: "Excused classes count toward attended classes."
        case .countAsAbsent: "Excused classes count as missed classes."
        }
    }
}

extension IOSThemeMode {
    nonisolated var displayName: String {
        switch self {
        case .system: "System"
        case .light: "Light"
        case .dark: "Dark"
        }
    }
}

extension IOSSubject {
    /// Converts stored Android ARGB `Int64` color into a SwiftUI `Color`.
    var swiftUIColor: Color {
        let argb = UInt32(truncatingIfNeeded: colorArgb)
        return Color(hex: argb & 0x00FF_FFFF)
    }
}

/// Curated neutral-friendly subject dot palette matching BunkMath's restrained aesthetic.
enum BunkMathSubjectColors {
    static let palette: [Int64] = [
        0xFF52525B, // Zinc Slate
        0xFF2E7D32, // Forest Green
        0xFF0288D1, // Sky Slate
        0xFF6366F1, // Indigo
        0xFFD97706, // Amber
        0xFFBE185D, // Rose
        0xFF0F766E, // Teal
        0xFF7C3AED, // Violet
    ]

    static func defaultColor(forIndex index: Int) -> Int64 {
        palette[abs(index) % palette.count]
    }
}

// MARK: - Native FileDocument for Backup Export

struct JSONBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var text: String

    init(text: String) {
        self.text = text
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents,
              let decoded = String(data: data, encoding: .utf8) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        self.text = decoded
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}
