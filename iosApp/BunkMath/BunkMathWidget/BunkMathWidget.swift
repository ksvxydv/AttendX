import SwiftUI
import WidgetKit

// MARK: - Monochrome Theme Tokens (Obsidian Liquid Glass Dark / Light — zero blue/cyan tint)

private struct BunkMathWidgetPalette {
    let isDark: Bool
    let backgroundTop: Color
    let backgroundMid: Color
    let backgroundBottom: Color
    let surfaceTop: Color
    let surfaceBottom: Color
    let pillBackground: Color
    let pillBorder: Color
    let alertPillBackground: Color
    let alertPillBorder: Color
    let textPrimary: Color
    let textMuted: Color
    let border: Color
    let track: Color
    let progressFill: Color
    let tick: Color
    let signalRed: Color

    static func resolveIsDark(themeMode: String?, systemColorScheme: ColorScheme) -> Bool {
        switch themeMode?.lowercased() {
        case "dark": true
        case "light": false
        default: systemColorScheme == .dark
        }
    }

    static func current(isDark: Bool, isOnTrack: Bool) -> BunkMathWidgetPalette {
        let signalRed = Color(red: 238.0 / 255.0, green: 48.0 / 255.0, blue: 40.0 / 255.0)
        if isDark {
            let ink = Color(red: 245.0 / 255.0, green: 245.0 / 255.0, blue: 247.0 / 255.0)
            return BunkMathWidgetPalette(
                isDark: true,
                backgroundTop: Color(red: 21.0 / 255.0, green: 23.0 / 255.0, blue: 28.0 / 255.0),
                backgroundMid: Color(red: 11.0 / 255.0, green: 12.0 / 255.0, blue: 14.0 / 255.0),
                backgroundBottom: Color(red: 7.0 / 255.0, green: 8.0 / 255.0, blue: 10.0 / 255.0),
                surfaceTop: Color(red: 24.0 / 255.0, green: 26.0 / 255.0, blue: 32.0 / 255.0),
                surfaceBottom: Color(red: 17.0 / 255.0, green: 18.0 / 255.0, blue: 22.0 / 255.0),
                pillBackground: Color.white.opacity(0.12),
                pillBorder: Color.white.opacity(0.17),
                alertPillBackground: signalRed.opacity(0.20),
                alertPillBorder: Color(red: 1.0, green: 107.0 / 255.0, blue: 99.0 / 255.0).opacity(0.42),
                textPrimary: ink,
                textMuted: Color(red: 154.0 / 255.0, green: 156.0 / 255.0, blue: 163.0 / 255.0),
                border: Color.white.opacity(0.12),
                track: Color.white.opacity(0.14),
                progressFill: isOnTrack ? ink : signalRed,
                tick: Color.white.opacity(0.68),
                signalRed: Color(red: 1.0, green: 107.0 / 255.0, blue: 99.0 / 255.0)
            )
        } else {
            let ink = Color(red: 17.0 / 255.0, green: 17.0 / 255.0, blue: 20.0 / 255.0)
            return BunkMathWidgetPalette(
                isDark: false,
                backgroundTop: .white,
                backgroundMid: Color(red: 247.0 / 255.0, green: 247.0 / 255.0, blue: 249.0 / 255.0),
                backgroundBottom: Color(red: 241.0 / 255.0, green: 241.0 / 255.0, blue: 244.0 / 255.0),
                surfaceTop: .white,
                surfaceBottom: Color(red: 250.0 / 255.0, green: 250.0 / 255.0, blue: 252.0 / 255.0),
                pillBackground: Color(red: 239.0 / 255.0, green: 239.0 / 255.0, blue: 242.0 / 255.0),
                pillBorder: Color(red: 220.0 / 255.0, green: 220.0 / 255.0, blue: 226.0 / 255.0),
                alertPillBackground: Color(red: 253.0 / 255.0, green: 236.0 / 255.0, blue: 236.0 / 255.0),
                alertPillBorder: signalRed.opacity(0.35),
                textPrimary: ink,
                textMuted: Color(red: 95.0 / 255.0, green: 99.0 / 255.0, blue: 104.0 / 255.0),
                border: Color(red: 228.0 / 255.0, green: 228.0 / 255.0, blue: 232.0 / 255.0),
                track: Color(red: 229.0 / 255.0, green: 229.0 / 255.0, blue: 231.0 / 255.0),
                progressFill: isOnTrack ? ink : signalRed,
                tick: ink.opacity(0.55),
                signalRed: Color(red: 198.0 / 255.0, green: 40.0 / 255.0, blue: 40.0 / 255.0)
            )
        }
    }
}

// MARK: - Timeline Entry & Provider

struct BunkMathWidgetEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot
    let themeMode: String
}

struct BunkMathWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> BunkMathWidgetEntry {
        BunkMathWidgetEntry(
            date: .now,
            snapshot: .placeholder,
            themeMode: WidgetSnapshotStore.shared.loadAppearanceMode() ?? "system"
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (BunkMathWidgetEntry) -> Void) {
        let mode = WidgetSnapshotStore.shared.loadAppearanceMode()
        if context.isPreview {
            completion(BunkMathWidgetEntry(date: .now, snapshot: .placeholder, themeMode: mode ?? "system"))
            return
        }
        let snapshot = WidgetSnapshotStore.load() ?? .noActiveSemester()
        completion(BunkMathWidgetEntry(date: .now, snapshot: snapshot, themeMode: mode ?? snapshot.themeMode))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<BunkMathWidgetEntry>) -> Void) {
        let now = Date()
        let calendar = Calendar.current
        let snapshot = WidgetSnapshotStore.load() ?? .noActiveSemester(
            updatedEpochDay: WidgetSnapshot.currentEpochDay(date: now, calendar: calendar)
        )
        let effectiveMode = WidgetSnapshotStore.shared.loadAppearanceMode() ?? snapshot.themeMode

        var entries: [BunkMathWidgetEntry] = [
            BunkMathWidgetEntry(date: now, snapshot: snapshot, themeMode: effectiveMode),
        ]

        // Mirror Android's MidnightWidgetWorker: schedule a clean midnight refresh entry.
        let tomorrow = calendar.date(byAdding: .day, value: 1, to: now) ?? now.addingTimeInterval(86_400)
        let midnight = calendar.startOfDay(for: tomorrow)

        // Mirror Android's ClassEndAlarmReceiver widget sync: refresh right after the next class ends.
        let nextClassEnd = snapshot.nextClassEndDate(after: now)
        if let nextClassEnd, nextClassEnd < midnight {
            entries.append(BunkMathWidgetEntry(date: nextClassEnd, snapshot: snapshot, themeMode: effectiveMode))
            entries.append(BunkMathWidgetEntry(date: midnight, snapshot: snapshot, themeMode: effectiveMode))
            let timeline = Timeline(entries: entries, policy: .after(nextClassEnd))
            completion(timeline)
        } else {
            entries.append(BunkMathWidgetEntry(date: midnight, snapshot: snapshot, themeMode: effectiveMode))
            let timeline = Timeline(entries: entries, policy: .after(midnight))
            completion(timeline)
        }
    }
}

// MARK: - Widget Views

struct BunkMathWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var systemColorScheme
    let entry: BunkMathWidgetEntry

    var body: some View {
        let isDark = BunkMathWidgetPalette.resolveIsDark(
            themeMode: entry.themeMode,
            systemColorScheme: systemColorScheme
        )
        let palette = BunkMathWidgetPalette.current(
            isDark: isDark,
            isOnTrack: entry.snapshot.isOnTrack
        )

        Group {
            switch family {
            case .systemMedium:
                MediumWidgetView(snapshot: entry.snapshot, palette: palette)
            default:
                SmallWidgetView(snapshot: entry.snapshot, palette: palette)
            }
        }
        .containerBackground(for: .widget) {
            ZStack {
                LinearGradient(
                    colors: [palette.backgroundTop, palette.backgroundMid, palette.backgroundBottom],
                    startPoint: .top,
                    endPoint: .bottom
                )
                RadialGradient(
                    colors: [
                        palette.isDark ? Color.white.opacity(0.06) : Color.white.opacity(0.45),
                        .clear
                    ],
                    center: UnitPoint(x: 0.25, y: 0.08),
                    startRadius: 0,
                    endRadius: 180
                )
            }
        }
    }
}

private struct SmallWidgetView: View {
    let snapshot: WidgetSnapshot
    let palette: BunkMathWidgetPalette

    var body: some View {
        let badgeBg = snapshot.isOnTrack || !snapshot.hasActiveSemester
            ? palette.pillBackground
            : palette.alertPillBackground
        let badgeBorder = snapshot.isOnTrack || !snapshot.hasActiveSemester
            ? palette.pillBorder
            : palette.alertPillBorder
        let badgeFg = snapshot.isOnTrack || !snapshot.hasActiveSemester
            ? palette.textPrimary
            : palette.signalRed

        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                Text(snapshot.semesterName.uppercased())
                    .font(.system(size: 9.5, weight: .semibold))
                    .tracking(0.5)
                    .foregroundStyle(palette.textPrimary)
                    .lineLimit(1)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(badgeBg))
                    .overlay(Capsule().strokeBorder(badgeBorder, lineWidth: 0.75))

                Spacer(minLength: 4)

                if snapshot.hasActiveSemester && snapshot.heldUnits > 0 {
                    Circle()
                        .fill(badgeFg)
                        .frame(width: 5.5, height: 5.5)
                }
            }

            Spacer(minLength: 6)

            Text(snapshot.overallPercentText)
                .font(.system(size: 31, weight: .medium, design: .monospaced))
                .monospacedDigit()
                .tracking(-0.8)
                .foregroundStyle(snapshot.isOnTrack || !snapshot.hasActiveSemester ? palette.textPrimary : palette.signalRed)
                .minimumScaleFactor(0.72)
                .lineLimit(1)

            Spacer(minLength: 6)

            MonochromeProgressBar(
                progressFraction: snapshot.progressFraction,
                targetPercent: snapshot.targetPercent,
                palette: palette
            )

            Spacer(minLength: 10)

            HStack(alignment: .lastTextBaseline) {
                if snapshot.hasActiveSemester {
                    Text(snapshot.unitsFractionText)
                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(palette.textPrimary)
                } else {
                    Text("Setup")
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(palette.textMuted)
                }

                Spacer(minLength: 4)

                Text(smallTrailingLabel)
                    .font(.system(size: 10.5, weight: .medium))
                    .monospacedDigit()
                    .foregroundStyle(palette.textMuted)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(accessibilitySummary)
    }

    private var smallTrailingLabel: String {
        if !snapshot.hasActiveSemester {
            return "No term"
        }
        if snapshot.todayHolidayLabel != nil {
            return "Holiday"
        }
        if snapshot.remainingClassesToday == 0 {
            return "0 left"
        }
        return "\(snapshot.remainingClassesToday) left"
    }

    private var accessibilitySummary: String {
        guard snapshot.hasActiveSemester else {
            return "BunkMath. No active semester."
        }
        return "\(snapshot.semesterName). Overall \(snapshot.overallPercentText), \(snapshot.attendedUnits) of \(snapshot.heldUnits) units. \(snapshot.statusText). \(smallTrailingLabel)."
    }
}

private struct MediumWidgetView: View {
    let snapshot: WidgetSnapshot
    let palette: BunkMathWidgetPalette

    var body: some View {
        let onTrackOrEmpty = snapshot.isOnTrack || !snapshot.hasActiveSemester

        HStack(spacing: 14) {
            // Left: Semester pill + Overall % + status + monochrome progress bar
            VStack(alignment: .leading, spacing: 0) {
                Text(snapshot.semesterName.uppercased())
                    .font(.system(size: 9.5, weight: .semibold))
                    .tracking(0.5)
                    .foregroundStyle(palette.textPrimary)
                    .lineLimit(1)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(palette.pillBackground))
                    .overlay(Capsule().strokeBorder(palette.pillBorder, lineWidth: 0.75))

                Spacer(minLength: 6)

                HStack(alignment: .lastTextBaseline, spacing: 6) {
                    Text(snapshot.overallPercentText)
                        .font(.system(size: 32, weight: .medium, design: .monospaced))
                        .monospacedDigit()
                        .tracking(-0.8)
                        .foregroundStyle(onTrackOrEmpty ? palette.textPrimary : palette.signalRed)
                        .minimumScaleFactor(0.72)
                        .lineLimit(1)

                    if snapshot.hasActiveSemester && snapshot.heldUnits > 0 {
                        Text(snapshot.unitsFractionText)
                            .font(.system(size: 11, weight: .medium, design: .monospaced))
                            .monospacedDigit()
                            .foregroundStyle(palette.textMuted)
                            .lineLimit(1)
                    }
                }

                Spacer(minLength: 6)

                MonochromeProgressBar(
                    progressFraction: snapshot.progressFraction,
                    targetPercent: snapshot.targetPercent,
                    palette: palette
                )

                Spacer(minLength: 8)

                Text(snapshot.statusText)
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(onTrackOrEmpty ? palette.textMuted : palette.signalRed)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)

            Rectangle()
                .fill(palette.border)
                .frame(width: 1)
                .padding(.vertical, 2)

            // Right: Today's remaining count + next upcoming class card
            VStack(alignment: .leading, spacing: 0) {
                Text("TODAY")
                    .font(.system(size: 9.5, weight: .semibold))
                    .tracking(0.6)
                    .foregroundStyle(palette.textMuted)

                Spacer(minLength: 6)

                if !snapshot.hasActiveSemester {
                    Text("No active semester")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(palette.textPrimary)
                        .lineLimit(2)

                    Spacer(minLength: 4)

                    Text("Open BunkMath to set up your term.")
                        .font(.system(size: 11))
                        .foregroundStyle(palette.textMuted)
                        .lineLimit(2)
                } else if let holiday = snapshot.todayHolidayLabel {
                    Text("Holiday")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(palette.textPrimary)

                    Spacer(minLength: 4)

                    Text(holiday)
                        .font(.system(size: 11))
                        .foregroundStyle(palette.textMuted)
                        .lineLimit(2)
                } else if snapshot.remainingClassesToday == 0 {
                    Text("All done for today")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(palette.textPrimary)
                        .lineLimit(2)

                    Spacer(minLength: 4)

                    Text("No remaining classes scheduled.")
                        .font(.system(size: 11))
                        .foregroundStyle(palette.textMuted)
                        .lineLimit(2)
                } else {
                    Text(remainingCountLabel)
                        .font(.system(size: 13.5, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(palette.textPrimary)
                        .lineLimit(1)

                    Spacer(minLength: 8)

                    VStack(alignment: .leading, spacing: 2) {
                        Text("UP NEXT")
                            .font(.system(size: 8.5, weight: .semibold))
                            .tracking(0.5)
                            .foregroundStyle(palette.textMuted)

                        Text(snapshot.nextClassTitle ?? "Upcoming class")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(palette.textPrimary)
                            .lineLimit(1)

                        if let nextTime = snapshot.nextClassTime {
                            Text(nextTime)
                                .font(.system(size: 10.5, design: .monospaced))
                                .monospacedDigit()
                                .foregroundStyle(palette.textMuted)
                                .lineLimit(1)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 7)
                    .background(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [palette.surfaceTop, palette.surfaceBottom],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .strokeBorder(palette.border, lineWidth: 0.9)
                    )
                }

                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    private var remainingCountLabel: String {
        snapshot.remainingClassesToday == 1
            ? "1 class left"
            : "\(snapshot.remainingClassesToday) classes left"
    }
}

private struct MonochromeProgressBar: View {
    let progressFraction: Double
    let targetPercent: Int
    let palette: BunkMathWidgetPalette

    var body: some View {
        let clampedProgress = min(max(progressFraction, 0), 1)
        let clampedTarget = Double(min(max(targetPercent, 1), 100)) / 100.0

        GeometryReader { geometry in
            let width = geometry.size.width
            let barHeight: CGFloat = 5
            let fillWidth = clampedProgress > 0 ? max(barHeight, width * clampedProgress) : 0
            let tickX = min(max(width * clampedTarget, 1), max(1, width - 1))

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(palette.track)
                    .frame(height: barHeight)

                if fillWidth > 0 {
                    Capsule()
                        .fill(palette.progressFill)
                        .frame(width: fillWidth, height: barHeight)
                }

                Capsule()
                    .fill(palette.tick)
                    .frame(width: 2, height: 9)
                    .offset(x: tickX - 1)
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: 9)
    }
}

// MARK: - Widget Configuration

struct BunkMathWidget: Widget {
    let kind: String = "BunkMathWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: BunkMathWidgetProvider()) { entry in
            BunkMathWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("BunkMath")
        .description("Track overall attendance and remaining classes today.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

#Preview("Small Dark", as: .systemSmall) {
    BunkMathWidget()
} timeline: {
    BunkMathWidgetEntry(date: .now, snapshot: .placeholder, themeMode: "dark")
    BunkMathWidgetEntry(date: .now, snapshot: .noActiveSemester(), themeMode: "dark")
}

#Preview("Medium Light", as: .systemMedium) {
    BunkMathWidget()
} timeline: {
    BunkMathWidgetEntry(date: .now, snapshot: .placeholder, themeMode: "light")
    BunkMathWidgetEntry(
        date: .now,
        snapshot: WidgetSnapshot(
            semesterName: "Fall 2026",
            overallPercentText: "68.0%",
            overallPercentValue: 68.0,
            attendedUnits: 17,
            heldUnits: 25,
            statusText: "Attend next 7",
            remainingClassesToday: 0,
            nextClassTitle: nil,
            nextClassTime: nil,
            updatedEpochDay: WidgetSnapshot.currentEpochDay(),
            hasActiveSemester: true,
            isOnTrack: false,
            targetPercent: 75,
            themeMode: "light"
        ),
        themeMode: "light"
    )
}
