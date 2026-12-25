import Combine
import SwiftUI

/// User-selectable appearance mode persisted in `UserDefaults`.
enum AppearanceMode: String, CaseIterable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .system: "System"
        case .light: "Light"
        case .dark: "Dark"
        }
    }

    var systemImage: String {
        switch self {
        case .system: "circle.lefthalf.filled"
        case .light: "sun.max"
        case .dark: "moon"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

/// Manages and persists the active `AppearanceMode` in `UserDefaults`.
@MainActor
final class ThemeManager: ObservableObject {
    static let storageKey = "bunkmath.appearanceMode"

    @Published var mode: AppearanceMode {
        didSet {
            defaults.set(mode.rawValue, forKey: Self.storageKey)
        }
    }

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let stored = defaults.string(forKey: Self.storageKey)
        self.mode = stored.flatMap(AppearanceMode.init(rawValue:)) ?? .system
    }

    var preferredColorScheme: ColorScheme? {
        mode.colorScheme
    }
}

/// Exact hex color helper matching Android `Color.kt` tokens.
extension Color {
    init(hex: UInt32, opacity: Double = 1.0) {
        let red = Double((hex >> 16) & 0xFF) / 255.0
        let green = Double((hex >> 8) & 0xFF) / 255.0
        let blue = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: red, green: green, blue: blue, opacity: opacity)
    }
}

/// High-contrast semantic attendance status colors independent of brand chrome tinting.
struct BunkMathStatusColors {
    let presentFill: Color
    let presentAccent: Color
    let presentSoftBackground: Color
    let onPresentSoft: Color
    let absentFill: Color
    let absentAccent: Color
    let absentSoftBackground: Color
    let onAbsentSoft: Color
    let cancelledFill: Color
    let cancelledDot: Color
    let excusedFill: Color
    let excusedAccent: Color
    let unmarkedText: Color

    static let light = BunkMathStatusColors(
        presentFill: Color(hex: 0x2E7D32),
        presentAccent: Color(hex: 0x388E3C),
        presentSoftBackground: Color(hex: 0xE8F5E9),
        onPresentSoft: Color(hex: 0x2E7D32),
        absentFill: Color(hex: 0xC62828),
        absentAccent: Color(hex: 0xEE3028),
        absentSoftBackground: Color(hex: 0xFDECEC),
        onAbsentSoft: Color(hex: 0xC62828),
        cancelledFill: Color(hex: 0x0288D1),
        cancelledDot: Color(hex: 0x29B6F6),
        excusedFill: Color(hex: 0x6366F1),
        excusedAccent: Color(hex: 0xA5B4FC),
        unmarkedText: Color(hex: 0x757575)
    )

    static let dark = BunkMathStatusColors(
        presentFill: Color(hex: 0x388E3C),
        presentAccent: Color(hex: 0x34D399),
        presentSoftBackground: Color(hex: 0x10B981, opacity: 0.25),
        onPresentSoft: Color(hex: 0x6EE7B7),
        absentFill: Color(hex: 0xC62828),
        absentAccent: Color(hex: 0xEE3028),
        absentSoftBackground: Color(hex: 0xEE3028, opacity: 0.25),
        onAbsentSoft: Color(hex: 0xFF8A80),
        cancelledFill: Color(hex: 0x0288D1),
        cancelledDot: Color(hex: 0x38BDF8),
        excusedFill: Color(hex: 0x6366F1),
        excusedAccent: Color(hex: 0x8B7BFF),
        unmarkedText: Color(hex: 0x989CA6)
    )
}

/// Complete BunkMath visual palette ported from Android `Color.kt` / `Theme.kt`.
///
/// - **Obsidian Dark:** true-black `#000000` canvas, elevated `#0B0C0E` / `#111215` surfaces,
///   crisp `#F5F5F7` ink, subtle white borders, emerald→cyan on-track bar.
/// - **Monochrome Light:** `#F5F5F5` neutral canvas, pure white cards, `#111215` primary ink,
///   zero blue/cyan tint on neutral surfaces, chrome, or hero progress bar.
struct BunkMathPalette {
    let isDark: Bool
    let canvas: Color
    let canvasDeep: Color
    let cardBackground: Color
    let subtleSurface: Color
    let heroTop: Color
    let heroBottom: Color
    let heroBorder: Color
    let textPrimary: Color
    let textMuted: Color
    let border: Color
    let borderHighlight: Color
    let trackNeutral: Color
    let navPill: Color
    let signalRed: Color
    let accentChrome: Color
    let status: BunkMathStatusColors

    static let light = BunkMathPalette(
        isDark: false,
        canvas: Color(hex: 0xF5F5F5),
        canvasDeep: Color(hex: 0xECECEE),
        cardBackground: Color(hex: 0xFFFFFF),
        subtleSurface: Color(hex: 0xF7F7F8),
        heroTop: Color(hex: 0xFFFFFF),
        heroBottom: Color(hex: 0xF7F7F8),
        heroBorder: Color(hex: 0xE5E5E7),
        textPrimary: Color(hex: 0x111215),
        textMuted: Color(hex: 0x636366),
        border: Color(hex: 0xDDDDDD),
        borderHighlight: Color(hex: 0x111215, opacity: 0.12),
        trackNeutral: Color(hex: 0xE5E5E7),
        navPill: Color(hex: 0xEFEFF1),
        signalRed: Color(hex: 0xEE3028),
        accentChrome: Color(hex: 0x111215),
        status: .light
    )

    static let dark = BunkMathPalette(
        isDark: true,
        canvas: Color(hex: 0x000000),
        canvasDeep: Color(hex: 0x060608),
        cardBackground: Color(hex: 0x0B0C0E, opacity: 0.80),
        subtleSurface: Color(hex: 0x111215, opacity: 0.90),
        heroTop: Color(hex: 0x08090B, opacity: 0.94),
        heroBottom: Color(hex: 0x060608, opacity: 0.96),
        heroBorder: Color.white.opacity(0.16),
        textPrimary: Color(hex: 0xF5F5F7),
        textMuted: Color(hex: 0x989CA6),
        border: Color.white.opacity(0.12),
        borderHighlight: Color.white.opacity(0.16),
        trackNeutral: Color.white.opacity(0.11),
        navPill: Color.white.opacity(0.10),
        signalRed: Color(hex: 0xEE3028),
        accentChrome: Color(hex: 0xF5F5F7),
        status: .dark
    )

    static func current(for colorScheme: ColorScheme) -> BunkMathPalette {
        colorScheme == .dark ? .dark : .light
    }

    /// Progress bar colors matching Android `heroProgressBarColors`:
    /// Monochrome `#111215` when on track in Light Mode (zero blue/cyan tint).
    func heroProgressGradient(isOnTrack: Bool) -> [Color] {
        if !isOnTrack {
            return [signalRed, status.absentAccent]
        }
        if isDark {
            return [status.presentAccent, Color(hex: 0x38BDF8)]
        }
        return [textPrimary, textPrimary]
    }
}

/// Atmospheric background matching Android `CosmicBackdrop`:
/// true-black depth gradient + subtle monochrome starlight dust in Dark Mode;
/// pure neutral `#F5F5F5` in Light Mode.
struct BunkMathBackdrop: View {
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let palette = BunkMathPalette.current(for: colorScheme)

        ZStack {
            if palette.isDark {
                LinearGradient(
                    colors: [palette.canvas, palette.canvasDeep, palette.canvas],
                    startPoint: .top,
                    endPoint: .bottom
                )

                RadialGradient(
                    colors: [Color.white.opacity(0.028), .clear],
                    center: UnitPoint(x: 0.5, y: 0.16),
                    startRadius: 0,
                    endRadius: 340
                )

                Canvas { context, size in
                    for index in 0..<32 {
                        let x = (Double(index) * 0.61803398875).truncatingRemainder(dividingBy: 1.0)
                        let y = ((Double(index) * 0.38196601125) + 0.07 * Double(index % 5))
                            .truncatingRemainder(dividingBy: 1.0)
                        let radius: CGFloat = index.isMultiple(of: 4) ? 1.15 : (index % 4 == 1 ? 0.9 : 0.65)
                        let alpha = 0.045 + Double(index % 5) * 0.022
                        let rect = CGRect(
                            x: size.width * x - radius,
                            y: size.height * y - radius,
                            width: radius * 2,
                            height: radius * 2
                        )
                        context.fill(Path(ellipseIn: rect), with: .color(.white.opacity(alpha)))
                    }
                }
            } else {
                palette.canvas
            }
        }
        .ignoresSafeArea()
    }
}

/// Standard BunkMath card surface matching Android `StripeCard` (`12pt` radius + hairline border).
struct BunkMathCard<Content: View>: View {
    @Environment(\.colorScheme) private var colorScheme
    var padding: CGFloat = 16
    @ViewBuilder var content: () -> Content

    var body: some View {
        let palette = BunkMathPalette.current(for: colorScheme)

        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(palette.cardBackground)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(palette.border, lineWidth: 1)
            )
    }
}

/// Hero panel matching Android `CosmicHeroPanel` (`20pt` radius + neutral top highlight).
struct BunkMathHeroPanel<Content: View>: View {
    @Environment(\.colorScheme) private var colorScheme
    var padding: CGFloat = 20
    @ViewBuilder var content: () -> Content

    var body: some View {
        let palette = BunkMathPalette.current(for: colorScheme)
        let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)

        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .background(
                ZStack {
                    shape.fill(
                        LinearGradient(
                            colors: [palette.heroTop, palette.heroBottom],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    if palette.isDark {
                        shape.fill(
                            RadialGradient(
                                colors: [Color.white.opacity(0.032), .clear],
                                center: UnitPoint(x: 0.18, y: 0.22),
                                startRadius: 0,
                                endRadius: 260
                            )
                        )
                    }
                }
            )
            .overlay(
                shape.strokeBorder(
                    palette.isDark
                        ? AnyShapeStyle(
                            LinearGradient(
                                colors: [Color.white.opacity(0.16), Color.white.opacity(0.08)],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                        : AnyShapeStyle(palette.heroBorder),
                    lineWidth: 1
                )
            )
            .shadow(color: palette.isDark ? .clear : Color.black.opacity(0.04), radius: 6, x: 0, y: 2)
    }
}

/// Animated linear attendance eligibility bar with target threshold tick mark.
/// Uses solid `#111215` in Light Mode when on track (zero blue/cyan tint).
struct BunkMathEligibilityBar: View {
    @Environment(\.colorScheme) private var colorScheme
    let progressFraction: Double
    let targetPercent: Int
    let isOnTrack: Bool

    var body: some View {
        let palette = BunkMathPalette.current(for: colorScheme)
        let clampedProgress = min(max(progressFraction, 0), 1)
        let clampedTarget = Double(min(max(targetPercent, 1), 100)) / 100.0

        GeometryReader { geometry in
            let width = geometry.size.width
            let barHeight: CGFloat = 5
            let fillWidth = max(clampedProgress > 0 ? barHeight : 0, width * clampedProgress)
            let tickX = min(max(width * clampedTarget, 2), max(2, width - 2))

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(palette.trackNeutral)
                    .frame(height: barHeight)

                if clampedProgress > 0 {
                    Capsule()
                        .fill(
                            LinearGradient(
                                colors: palette.heroProgressGradient(isOnTrack: isOnTrack),
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                        )
                        .frame(width: fillWidth, height: barHeight)
                        .animation(.easeInOut(duration: 0.35), value: clampedProgress)
                }

                Capsule()
                    .fill(palette.isDark ? Color.white.opacity(0.70) : palette.textPrimary.opacity(0.55))
                    .frame(width: 2, height: 10)
                    .offset(x: tickX - 1)
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: 10)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Attendance progress")
        .accessibilityValue("\(Int((clampedProgress * 100).rounded())) percent, target \(targetPercent) percent")
    }
}

// MARK: - Typography Parity (Android Type.kt)

/// Typography token matching Android `Type.kt` (Cosmos Studio editorial scale).
///
/// Android uses system Sans-Serif and Monospace families with compressed negative tracking,
/// medium display weights, regular body/label weights, and tabular numerals (`tnum`).
struct BunkMathTextStyle: Sendable {
    let font: Font
    let tracking: CGFloat
    let lineSpacing: CGFloat

    init(
        size: CGFloat,
        weight: Font.Weight,
        design: Font.Design = .default,
        lineHeight: CGFloat,
        tracking: CGFloat,
        monospacedDigits: Bool = false
    ) {
        let baseFont = Font.system(size: size, weight: weight, design: design)
        self.font = monospacedDigits ? baseFont.monospacedDigit() : baseFont
        self.tracking = tracking
        self.lineSpacing = max(0, lineHeight - size)
    }
}

extension View {
    /// Applies an `BunkMathTextStyle` with exact font size, weight, tracking, and line spacing.
    func bunkMathTextStyle(_ style: BunkMathTextStyle) -> some View {
        self
            .font(style.font)
            .tracking(style.tracking)
            .lineSpacing(style.lineSpacing)
    }
}

/// Editorial sans-serif scale mirroring Android `BunkMathTypography` in `Type.kt`.
enum BunkMathTypography {
    static let displayLarge = BunkMathTextStyle(size: 56, weight: .medium, lineHeight: 58, tracking: -1.4, monospacedDigits: true)
    static let displayMedium = BunkMathTextStyle(size: 44, weight: .medium, lineHeight: 46.2, tracking: -0.88, monospacedDigits: true)
    static let headlineLarge = BunkMathTextStyle(size: 34, weight: .medium, lineHeight: 38, tracking: -0.68)
    static let headlineMedium = BunkMathTextStyle(size: 20, weight: .regular, lineHeight: 22, tracking: -0.40)
    static let headlineSmall = BunkMathTextStyle(size: 18, weight: .regular, lineHeight: 22, tracking: -0.36)
    static let titleLarge = BunkMathTextStyle(size: 20, weight: .medium, lineHeight: 24, tracking: -0.40)
    static let titleMedium = BunkMathTextStyle(size: 17, weight: .medium, lineHeight: 22, tracking: -0.24)
    static let titleSmall = BunkMathTextStyle(size: 15, weight: .medium, lineHeight: 20, tracking: -0.15)
    static let bodyLarge = BunkMathTextStyle(size: 18, weight: .regular, lineHeight: 26, tracking: -0.18)
    static let bodyMedium = BunkMathTextStyle(size: 15, weight: .regular, lineHeight: 21, tracking: -0.15)
    static let bodySmall = BunkMathTextStyle(size: 13, weight: .regular, lineHeight: 19, tracking: -0.12)
    static let labelLarge = BunkMathTextStyle(size: 15, weight: .medium, lineHeight: 21, tracking: -0.15)
    static let labelMedium = BunkMathTextStyle(size: 14, weight: .medium, lineHeight: 18, tracking: -0.14)
    static let labelSmall = BunkMathTextStyle(size: 12, weight: .medium, lineHeight: 16, tracking: 0.24)
}

/// Monospace tabular-numeral metric styles mirroring Android `BunkMathMetricText` in `Type.kt`.
enum BunkMathMetricText {
    static let digitalDisplay = BunkMathTextStyle(size: 36, weight: .regular, design: .monospaced, lineHeight: 40, tracking: -0.72, monospacedDigits: true)
    static let display = BunkMathTextStyle(size: 26, weight: .medium, design: .monospaced, lineHeight: 30, tracking: -0.52, monospacedDigits: true)
    static let title = BunkMathTextStyle(size: 18, weight: .regular, design: .monospaced, lineHeight: 22, tracking: -0.36, monospacedDigits: true)
    static let body = BunkMathTextStyle(size: 14, weight: .regular, design: .monospaced, lineHeight: 18, tracking: 0.14, monospacedDigits: true)
    static let code = BunkMathTextStyle(size: 12, weight: .medium, design: .monospaced, lineHeight: 16, tracking: 0.24, monospacedDigits: true)
}
