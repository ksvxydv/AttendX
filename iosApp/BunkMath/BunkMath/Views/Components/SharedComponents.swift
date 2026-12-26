import SwiftUI

struct SharedStatusPill: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let title: String
    let isOnTrack: Bool
    var compact: Bool = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let foreground: Color = isOnTrack
            ? (palette.isDark ? palette.status.onPresentSoft : palette.textPrimary)
            : palette.status.onAbsentSoft
        let background: Color = isOnTrack
            ? (palette.isDark ? palette.status.presentSoftBackground : palette.subtleSurface)
            : palette.status.absentSoftBackground
        let border: Color = isOnTrack
            ? (palette.isDark ? palette.status.presentAccent.opacity(0.35) : palette.border)
            : palette.status.absentAccent.opacity(0.35)

        Text(title)
            .font((compact ? Font.caption2 : Font.caption).weight(.medium))
            .foregroundStyle(foreground)
            .padding(.horizontal, compact ? 7 : 10)
            .padding(.vertical, compact ? 2.5 : 4)
            .background(Capsule().fill(background))
            .overlay(Capsule().strokeBorder(border, lineWidth: 1))
    }
}

struct SharedMetricChip: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let label: String
    let value: String
    var subtitle: String? = nil
    var fillHeight: Bool = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption2.weight(.medium))
                .foregroundStyle(palette.textMuted)
                .textCase(.uppercase)
            Text(value)
                .font(.subheadline.weight(.medium).monospacedDigit())
                .foregroundStyle(palette.textPrimary)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            if let subtitle {
                Text(subtitle)
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(palette.textMuted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
        }
        .frame(
            maxWidth: .infinity,
            maxHeight: fillHeight ? .infinity : nil,
            alignment: fillHeight ? .topLeading : .leading
        )
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .obsidianGlass(level: .subtle, cornerRadius: 8)
    }
}

struct SharedPlaceholderCard: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let icon: String
    let title: String
    let message: String

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        BunkMathCard(padding: 20) {
            VStack(alignment: .leading, spacing: 10) {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundStyle(palette.textPrimary)
                Text(title)
                    .font(.headline.weight(.medium))
                    .foregroundStyle(palette.textPrimary)
                Text(message)
                    .font(.subheadline)
                    .foregroundStyle(palette.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

struct ComponentBadge: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let type: IOSComponentType

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        Text(type.shortBadge)
            .font(.caption2.weight(.semibold))
            .foregroundStyle(palette.textPrimary)
            .frame(minWidth: 20)
            .padding(.horizontal, 5)
            .padding(.vertical, 2)
            .obsidianGlass(level: .subtle, cornerRadius: 5)
    }
}

struct UnitsBadge: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let units: Int

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        Text("\(units)x")
            .font(.caption2.weight(.semibold).monospacedDigit())
            .foregroundStyle(palette.textMuted)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .obsidianGlass(level: .subtle, cornerRadius: 5)
    }
}

struct AttendanceActionPill: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let status: IOSAttendanceStatus
    let isSelected: Bool
    var compact: Bool = false
    let action: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let activeFill: Color = switch status {
        case .present: palette.status.presentFill
        case .absent: palette.status.absentFill
        case .cancelled: palette.status.cancelledFill
        case .excused: palette.status.excusedFill
        }

        Button(action: {
            BunkMathHaptics.selection()
            action()
        }) {
            Text(compact ? status.shortLabel : status.displayName)
                .font((compact ? Font.caption.weight(.semibold) : Font.caption.weight(.medium)))
                .lineLimit(1)
                .minimumScaleFactor(0.85)
                .frame(minWidth: compact ? 32 : nil)
                .padding(.horizontal, compact ? 8 : 11)
                .padding(.vertical, 6)
                .background(
                    Capsule().fill(isSelected ? activeFill : palette.subtleSurface)
                )
                .overlay(
                    Capsule().strokeBorder(isSelected ? activeFill : palette.border, lineWidth: 1)
                )
                .foregroundStyle(isSelected ? Color.white : palette.textPrimary)
        }
        .buttonStyle(.plain)
        .magneticPressFeedback()
        .accessibilityLabel(status.displayName)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
    }
}

struct SectionHeaderLabel: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let title: String
    var trailing: String? = nil

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        HStack(alignment: .firstTextBaseline) {
            Text(title.uppercased())
                .font(.caption2.weight(.semibold))
                .tracking(0.9)
                .foregroundStyle(palette.textMuted)
            Spacer()
            if let trailing {
                Text(trailing)
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(palette.textMuted)
            }
        }
    }
}

struct UndoToastBanner: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let message: String
    let onUndo: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        HStack(spacing: 12) {
            Text(message)
                .font(.caption.weight(.medium))
                .foregroundStyle(palette.isDark ? Color.black : Color.white)
                .lineLimit(2)

            Spacer(minLength: 8)

            Button("Undo", action: onUndo)
                .font(.caption.weight(.bold))
                .foregroundStyle(palette.isDark ? Color.black : Color.white)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(
                    Capsule().fill(palette.isDark ? Color.black.opacity(0.14) : Color.white.opacity(0.20))
                )

            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(palette.isDark ? Color.black.opacity(0.6) : Color.white.opacity(0.75))
            }
            .accessibilityLabel("Dismiss")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(palette.textPrimary)
        )
        .shadow(color: Color.black.opacity(0.18), radius: 10, x: 0, y: 4)
        .padding(.horizontal, 16)
    }
}
