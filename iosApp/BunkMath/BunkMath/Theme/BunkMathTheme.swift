import Combine
import SwiftUI
import UIKit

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

// MARK: - Live Theme Progress Environment

private struct BunkMathThemeProgressKey: EnvironmentKey {
    static let defaultValue: Double? = nil
}

extension EnvironmentValues {
    /// Continuous theme progress (`0.0` = Light, `1.0` = Dark) broadcast from `ThemeManager`.
    /// When `nil`, views fall back to `@Environment(\.colorScheme)`.
    var bunkMathThemeProgress: Double? {
        get { self[BunkMathThemeProgressKey.self] }
        set { self[BunkMathThemeProgressKey.self] = newValue }
    }
}

/// Manages and persists the active `AppearanceMode` in `UserDefaults` and mirrors it
/// to the App Group container (`group.io.github.ksvxydv.bunkmath`) so `BunkMathWidget`
/// stays visually synchronized immediately after theme changes.
///
/// Also exposes a live, non-persisted `visualProgress` (`0.0` = Light, `1.0` = Dark) that
/// drives real-time theme interpolation across every view and modal sheet without writing
/// `UserDefaults` or reloading widgets mid-gesture.
@MainActor
final class ThemeManager: ObservableObject {
    static let storageKey = "bunkmath.appearanceMode"

    @Published var mode: AppearanceMode {
        didSet {
            defaults.set(mode.rawValue, forKey: Self.storageKey)
            if mode != oldValue {
                WidgetSnapshotStore.shared.saveAppearanceMode(mode.rawValue)
            }
            if !suppressProgressSync {
                let targetDark = resolveIsDark(for: mode, systemColorScheme: systemColorScheme)
                let targetProgress = targetDark ? 1.0 : 0.0
                if abs(visualProgress - targetProgress) > 0.0001 {
                    visualProgress = targetProgress
                }
            }
        }
    }

    /// Continuous visual appearance progress (`0.0` = Light, `0.5` = Eclipse Totality, `1.0` = Obsidian Dark).
    @Published var visualProgress: Double

    /// Last resolved OS system appearance (unaffected by window-level `.preferredColorScheme` overrides).
    @Published private(set) var systemColorScheme: ColorScheme

    private let defaults: UserDefaults
    private var suppressProgressSync = false

    init(defaults: UserDefaults = .standard, systemColorScheme: ColorScheme? = nil) {
        self.defaults = defaults
        let resolvedSystem = systemColorScheme ?? Self.currentSystemColorScheme() ?? .light
        self.systemColorScheme = resolvedSystem
        let stored = defaults.string(forKey: Self.storageKey)
        let resolved = stored.flatMap(AppearanceMode.init(rawValue:)) ?? .system
        self.mode = resolved
        let isDark: Bool = switch resolved {
        case .system: resolvedSystem == .dark
        case .light: false
        case .dark: true
        }
        self.visualProgress = isDark ? 1.0 : 0.0
        // Keep the App Group theme preference aligned on launch without triggering extra reloads.
        WidgetSnapshotStore.shared.saveAppearanceMode(resolved.rawValue, reload: false)
    }

    /// Persisted scheme preference (`nil` for `.system`).
    var preferredColorScheme: ColorScheme? {
        mode.colorScheme
    }

    /// Live scheme derived from `visualProgress`, flipping cleanly at totality (`0.5`)
    /// so status bar items and native UIKit/SwiftUI controls switch without snapping early.
    var effectiveColorScheme: ColorScheme {
        visualProgress >= 0.5 ? .dark : .light
    }

    /// Totality factor peaking at `1.0` when `visualProgress == 0.5` and `0.0` at endpoints.
    var totality: Double {
        BunkMathPalette.totalityFactor(for: visualProgress)
    }

    func resolveIsDark(for targetMode: AppearanceMode, systemColorScheme: ColorScheme? = nil) -> Bool {
        let sys = systemColorScheme ?? Self.currentSystemColorScheme() ?? self.systemColorScheme
        switch targetMode {
        case .system: return sys == .dark
        case .light: return false
        case .dark: return true
        }
    }

    /// Refreshes the cached OS system appearance from the active window scene's screen trait collection
    /// (which ignores window-level `overrideUserInterfaceStyle`).
    @discardableResult
    func refreshSystemColorScheme(fallback: ColorScheme? = nil) -> ColorScheme {
        let detected = Self.currentSystemColorScheme() ?? fallback ?? systemColorScheme
        if detected != systemColorScheme {
            systemColorScheme = detected
        }
        return detected
    }

    /// Snaps `visualProgress` to match the resolved `mode` (and current OS appearance when `.system`).
    func syncVisualProgressWithMode(systemColorScheme: ColorScheme? = nil) {
        let sys = systemColorScheme ?? refreshSystemColorScheme()
        let targetProgress = resolveIsDark(for: mode, systemColorScheme: sys) ? 1.0 : 0.0
        if abs(visualProgress - targetProgress) > 0.0001 {
            visualProgress = targetProgress
        }
    }

    /// Commits a settled `AppearanceMode` once (persisting to `UserDefaults` and reloading widgets)
    /// while preserving an already-settled `visualProgress`.
    func commitMode(_ newMode: AppearanceMode, settledProgress: Double? = nil) {
        if let settledProgress {
            visualProgress = min(max(settledProgress, 0.0), 1.0)
        }
        suppressProgressSync = true
        mode = newMode
        suppressProgressSync = false
    }

    /// Reads the OS system interface style from `UIWindowScene.screen.traitCollection`,
    /// which is not affected by SwiftUI `.preferredColorScheme` on the window.
    static func currentSystemColorScheme() -> ColorScheme? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let preferredScene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
        guard let style = preferredScene?.screen.traitCollection.userInterfaceStyle else {
            return nil
        }
        switch style {
        case .dark: return .dark
        case .light: return .light
        default: return nil
        }
    }
}

/// Pure sRGB color value used for fast, deterministic, allocation-free palette interpolation
/// and WCAG relative luminance verification.
nonisolated struct BunkMathRGBAColor: Equatable, Sendable {
    let r: Double
    let g: Double
    let b: Double
    let a: Double

    init(r: Double, g: Double, b: Double, a: Double = 1.0) {
        self.r = min(max(r, 0.0), 1.0)
        self.g = min(max(g, 0.0), 1.0)
        self.b = min(max(b, 0.0), 1.0)
        self.a = min(max(a, 0.0), 1.0)
    }

    init(hex: UInt32, opacity: Double = 1.0) {
        self.init(
            r: Double((hex >> 16) & 0xFF) / 255.0,
            g: Double((hex >> 8) & 0xFF) / 255.0,
            b: Double(hex & 0xFF) / 255.0,
            a: opacity
        )
    }

    var color: Color {
        Color(.sRGB, red: r, green: g, blue: b, opacity: a)
    }

    func lerp(to other: BunkMathRGBAColor, t: Double) -> BunkMathRGBAColor {
        let u = min(max(t, 0.0), 1.0)
        return BunkMathRGBAColor(
            r: r + (other.r - r) * u,
            g: g + (other.g - g) * u,
            b: b + (other.b - b) * u,
            a: a + (other.a - a) * u
        )
    }

    func shifted(r dr: Double = 0, g dg: Double = 0, b db: Double = 0, a da: Double = 0) -> BunkMathRGBAColor {
        BunkMathRGBAColor(r: r + dr, g: g + dg, b: b + db, a: a + da)
    }

    /// WCAG 2.1 relative luminance for sRGB channels.
    var relativeLuminance: Double {
        func linearize(_ c: Double) -> Double {
            c <= 0.04045 ? (c / 12.92) : pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)
    }

    /// WCAG 2.1 contrast ratio (`1.0...21.0`).
    func contrastRatio(with other: BunkMathRGBAColor) -> Double {
        let l1 = relativeLuminance
        let l2 = other.relativeLuminance
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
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
        presentFill: BunkMathStatusTokens.lightPresentFill.color,
        presentAccent: BunkMathStatusTokens.lightPresentAccent.color,
        presentSoftBackground: BunkMathStatusTokens.lightPresentSoft.color,
        onPresentSoft: BunkMathStatusTokens.lightOnPresentSoft.color,
        absentFill: BunkMathStatusTokens.lightAbsentFill.color,
        absentAccent: BunkMathStatusTokens.lightAbsentAccent.color,
        absentSoftBackground: BunkMathStatusTokens.lightAbsentSoft.color,
        onAbsentSoft: BunkMathStatusTokens.lightOnAbsentSoft.color,
        cancelledFill: BunkMathStatusTokens.lightCancelledFill.color,
        cancelledDot: BunkMathStatusTokens.lightCancelledDot.color,
        excusedFill: BunkMathStatusTokens.lightExcusedFill.color,
        excusedAccent: BunkMathStatusTokens.lightExcusedAccent.color,
        unmarkedText: BunkMathStatusTokens.lightUnmarkedText.color
    )

    static let dark = BunkMathStatusColors(
        presentFill: BunkMathStatusTokens.darkPresentFill.color,
        presentAccent: BunkMathStatusTokens.darkPresentAccent.color,
        presentSoftBackground: BunkMathStatusTokens.darkPresentSoft.color,
        onPresentSoft: BunkMathStatusTokens.darkOnPresentSoft.color,
        absentFill: BunkMathStatusTokens.darkAbsentFill.color,
        absentAccent: BunkMathStatusTokens.darkAbsentAccent.color,
        absentSoftBackground: BunkMathStatusTokens.darkAbsentSoft.color,
        onAbsentSoft: BunkMathStatusTokens.darkOnAbsentSoft.color,
        cancelledFill: BunkMathStatusTokens.darkCancelledFill.color,
        cancelledDot: BunkMathStatusTokens.darkCancelledDot.color,
        excusedFill: BunkMathStatusTokens.darkExcusedFill.color,
        excusedAccent: BunkMathStatusTokens.darkExcusedAccent.color,
        unmarkedText: BunkMathStatusTokens.darkUnmarkedText.color
    )

    static func interpolated(surfaceMix: Double, inkMix: Double) -> BunkMathStatusColors {
        BunkMathStatusColors(
            presentFill: BunkMathStatusTokens.lightPresentFill.lerp(to: BunkMathStatusTokens.darkPresentFill, t: surfaceMix).color,
            presentAccent: BunkMathStatusTokens.lightPresentAccent.lerp(to: BunkMathStatusTokens.darkPresentAccent, t: inkMix).color,
            presentSoftBackground: BunkMathStatusTokens.lightPresentSoft.lerp(to: BunkMathStatusTokens.darkPresentSoft, t: surfaceMix).color,
            onPresentSoft: BunkMathStatusTokens.lightOnPresentSoft.lerp(to: BunkMathStatusTokens.darkOnPresentSoft, t: inkMix).color,
            absentFill: BunkMathStatusTokens.lightAbsentFill.lerp(to: BunkMathStatusTokens.darkAbsentFill, t: surfaceMix).color,
            absentAccent: BunkMathStatusTokens.lightAbsentAccent.lerp(to: BunkMathStatusTokens.darkAbsentAccent, t: inkMix).color,
            absentSoftBackground: BunkMathStatusTokens.lightAbsentSoft.lerp(to: BunkMathStatusTokens.darkAbsentSoft, t: surfaceMix).color,
            onAbsentSoft: BunkMathStatusTokens.lightOnAbsentSoft.lerp(to: BunkMathStatusTokens.darkOnAbsentSoft, t: inkMix).color,
            cancelledFill: BunkMathStatusTokens.lightCancelledFill.lerp(to: BunkMathStatusTokens.darkCancelledFill, t: surfaceMix).color,
            cancelledDot: BunkMathStatusTokens.lightCancelledDot.lerp(to: BunkMathStatusTokens.darkCancelledDot, t: inkMix).color,
            excusedFill: BunkMathStatusTokens.lightExcusedFill.lerp(to: BunkMathStatusTokens.darkExcusedFill, t: surfaceMix).color,
            excusedAccent: BunkMathStatusTokens.lightExcusedAccent.lerp(to: BunkMathStatusTokens.darkExcusedAccent, t: inkMix).color,
            unmarkedText: BunkMathStatusTokens.lightUnmarkedText.lerp(to: BunkMathStatusTokens.darkUnmarkedText, t: inkMix).color
        )
    }
}

private nonisolated enum BunkMathStatusTokens {
    static let lightPresentFill = BunkMathRGBAColor(hex: 0x2E7D32)
    static let lightPresentAccent = BunkMathRGBAColor(hex: 0x388E3C)
    static let lightPresentSoft = BunkMathRGBAColor(hex: 0xE8F5E9)
    static let lightOnPresentSoft = BunkMathRGBAColor(hex: 0x2E7D32)
    static let lightAbsentFill = BunkMathRGBAColor(hex: 0xC62828)
    static let lightAbsentAccent = BunkMathRGBAColor(hex: 0xEE3028)
    static let lightAbsentSoft = BunkMathRGBAColor(hex: 0xFDECEC)
    static let lightOnAbsentSoft = BunkMathRGBAColor(hex: 0xC62828)
    static let lightCancelledFill = BunkMathRGBAColor(hex: 0x0288D1)
    static let lightCancelledDot = BunkMathRGBAColor(hex: 0x29B6F6)
    static let lightExcusedFill = BunkMathRGBAColor(hex: 0x6366F1)
    static let lightExcusedAccent = BunkMathRGBAColor(hex: 0xA5B4FC)
    static let lightUnmarkedText = BunkMathRGBAColor(hex: 0x757575)

    static let darkPresentFill = BunkMathRGBAColor(hex: 0x388E3C)
    static let darkPresentAccent = BunkMathRGBAColor(hex: 0x34D399)
    static let darkPresentSoft = BunkMathRGBAColor(hex: 0x10B981, opacity: 0.25)
    static let darkOnPresentSoft = BunkMathRGBAColor(hex: 0x6EE7B7)
    static let darkAbsentFill = BunkMathRGBAColor(hex: 0xC62828)
    static let darkAbsentAccent = BunkMathRGBAColor(hex: 0xEE3028)
    static let darkAbsentSoft = BunkMathRGBAColor(hex: 0xEE3028, opacity: 0.25)
    static let darkOnAbsentSoft = BunkMathRGBAColor(hex: 0xFF8A80)
    static let darkCancelledFill = BunkMathRGBAColor(hex: 0x0288D1)
    static let darkCancelledDot = BunkMathRGBAColor(hex: 0x38BDF8)
    static let darkExcusedFill = BunkMathRGBAColor(hex: 0x6366F1)
    static let darkExcusedAccent = BunkMathRGBAColor(hex: 0x8B7BFF)
    static let darkUnmarkedText = BunkMathRGBAColor(hex: 0x989CA6)
}

private nonisolated enum BunkMathPaletteTokens {
    static let lightCanvas = BunkMathRGBAColor(hex: 0xF5F5F5)
    static let lightCanvasDeep = BunkMathRGBAColor(hex: 0xECECEE)
    static let lightCardBackground = BunkMathRGBAColor(hex: 0xFFFFFF)
    static let lightSubtleSurface = BunkMathRGBAColor(hex: 0xF7F7F8)
    static let lightHeroTop = BunkMathRGBAColor(hex: 0xFFFFFF)
    static let lightHeroBottom = BunkMathRGBAColor(hex: 0xF7F7F8)
    static let lightHeroBorder = BunkMathRGBAColor(hex: 0xE5E5E7)
    static let lightTextPrimary = BunkMathRGBAColor(hex: 0x111215)
    static let lightTextMuted = BunkMathRGBAColor(hex: 0x636366)
    static let lightBorder = BunkMathRGBAColor(hex: 0xDDDDDD)
    static let lightBorderHighlight = BunkMathRGBAColor(hex: 0x111215, opacity: 0.12)
    static let lightTrackNeutral = BunkMathRGBAColor(hex: 0xE5E5E7)
    static let lightNavPill = BunkMathRGBAColor(hex: 0xEFEFF1)
    static let lightSignalRed = BunkMathRGBAColor(hex: 0xEE3028)
    static let lightAccentChrome = BunkMathRGBAColor(hex: 0x111215)

    static let darkCanvas = BunkMathRGBAColor(hex: 0x000000)
    static let darkCanvasDeep = BunkMathRGBAColor(hex: 0x060608)
    static let darkCardBackground = BunkMathRGBAColor(hex: 0x0B0C0E, opacity: 0.80)
    static let darkSubtleSurface = BunkMathRGBAColor(hex: 0x111215, opacity: 0.90)
    static let darkHeroTop = BunkMathRGBAColor(hex: 0x08090B, opacity: 0.94)
    static let darkHeroBottom = BunkMathRGBAColor(hex: 0x060608, opacity: 0.96)
    static let darkHeroBorder = BunkMathRGBAColor(hex: 0xFFFFFF, opacity: 0.16)
    static let darkTextPrimary = BunkMathRGBAColor(hex: 0xF5F5F7)
    static let darkTextMuted = BunkMathRGBAColor(hex: 0x989CA6)
    static let darkBorder = BunkMathRGBAColor(hex: 0xFFFFFF, opacity: 0.12)
    static let darkBorderHighlight = BunkMathRGBAColor(hex: 0xFFFFFF, opacity: 0.16)
    static let darkTrackNeutral = BunkMathRGBAColor(hex: 0xFFFFFF, opacity: 0.11)
    static let darkNavPill = BunkMathRGBAColor(hex: 0xFFFFFF, opacity: 0.10)
    static let darkSignalRed = BunkMathRGBAColor(hex: 0xEE3028)
    static let darkAccentChrome = BunkMathRGBAColor(hex: 0xF5F5F7)
    static let pureWhite = BunkMathRGBAColor(hex: 0xFFFFFF)
}

/// Complete BunkMath visual palette ported from Android `Color.kt` / `Theme.kt`.
///
/// - **Obsidian Dark (`progress = 1.0`):** true-black `#000000` canvas, elevated `#0B0C0E` / `#111215` surfaces,
///   crisp `#F5F5F7` ink, subtle white borders, emerald→cyan on-track bar.
/// - **Eclipse Totality (`progress = 0.5`):** deep cool graphite `#1E2026` canvas, high-contrast `#F5F5F7` ink,
///   strictly monochrome silver-white corona rim boost (zero blue/cyan/orange tint).
/// - **Monochrome Light (`progress = 0.0`):** `#F5F5F5` neutral canvas, pure white cards, `#111215` primary ink,
///   zero blue/cyan tint on neutral surfaces, chrome, or hero progress bar.
struct BunkMathPalette {
    let progress: Double
    let totality: Double
    let surfaceMix: Double
    let inkMix: Double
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

    // Pure sRGB values exposed for unit testing & deterministic math.
    let canvasRGBA: BunkMathRGBAColor
    let cardBackgroundRGBA: BunkMathRGBAColor
    let textPrimaryRGBA: BunkMathRGBAColor
    let textMutedRGBA: BunkMathRGBAColor
    let borderHighlightRGBA: BunkMathRGBAColor
    let heroBorderRGBA: BunkMathRGBAColor

    static let light = BunkMathPalette(
        progress: 0.0,
        totality: 0.0,
        surfaceMix: 0.0,
        inkMix: 0.0,
        isDark: false,
        canvas: BunkMathPaletteTokens.lightCanvas.color,
        canvasDeep: BunkMathPaletteTokens.lightCanvasDeep.color,
        cardBackground: BunkMathPaletteTokens.lightCardBackground.color,
        subtleSurface: BunkMathPaletteTokens.lightSubtleSurface.color,
        heroTop: BunkMathPaletteTokens.lightHeroTop.color,
        heroBottom: BunkMathPaletteTokens.lightHeroBottom.color,
        heroBorder: BunkMathPaletteTokens.lightHeroBorder.color,
        textPrimary: BunkMathPaletteTokens.lightTextPrimary.color,
        textMuted: BunkMathPaletteTokens.lightTextMuted.color,
        border: BunkMathPaletteTokens.lightBorder.color,
        borderHighlight: BunkMathPaletteTokens.lightBorderHighlight.color,
        trackNeutral: BunkMathPaletteTokens.lightTrackNeutral.color,
        navPill: BunkMathPaletteTokens.lightNavPill.color,
        signalRed: BunkMathPaletteTokens.lightSignalRed.color,
        accentChrome: BunkMathPaletteTokens.lightAccentChrome.color,
        status: .light,
        canvasRGBA: BunkMathPaletteTokens.lightCanvas,
        cardBackgroundRGBA: BunkMathPaletteTokens.lightCardBackground,
        textPrimaryRGBA: BunkMathPaletteTokens.lightTextPrimary,
        textMutedRGBA: BunkMathPaletteTokens.lightTextMuted,
        borderHighlightRGBA: BunkMathPaletteTokens.lightBorderHighlight,
        heroBorderRGBA: BunkMathPaletteTokens.lightHeroBorder
    )

    static let dark = BunkMathPalette(
        progress: 1.0,
        totality: 0.0,
        surfaceMix: 1.0,
        inkMix: 1.0,
        isDark: true,
        canvas: BunkMathPaletteTokens.darkCanvas.color,
        canvasDeep: BunkMathPaletteTokens.darkCanvasDeep.color,
        cardBackground: BunkMathPaletteTokens.darkCardBackground.color,
        subtleSurface: BunkMathPaletteTokens.darkSubtleSurface.color,
        heroTop: BunkMathPaletteTokens.darkHeroTop.color,
        heroBottom: BunkMathPaletteTokens.darkHeroBottom.color,
        heroBorder: BunkMathPaletteTokens.darkHeroBorder.color,
        textPrimary: BunkMathPaletteTokens.darkTextPrimary.color,
        textMuted: BunkMathPaletteTokens.darkTextMuted.color,
        border: BunkMathPaletteTokens.darkBorder.color,
        borderHighlight: BunkMathPaletteTokens.darkBorderHighlight.color,
        trackNeutral: BunkMathPaletteTokens.darkTrackNeutral.color,
        navPill: BunkMathPaletteTokens.darkNavPill.color,
        signalRed: BunkMathPaletteTokens.darkSignalRed.color,
        accentChrome: BunkMathPaletteTokens.darkAccentChrome.color,
        status: .dark,
        canvasRGBA: BunkMathPaletteTokens.darkCanvas,
        cardBackgroundRGBA: BunkMathPaletteTokens.darkCardBackground,
        textPrimaryRGBA: BunkMathPaletteTokens.darkTextPrimary,
        textMutedRGBA: BunkMathPaletteTokens.darkTextMuted,
        borderHighlightRGBA: BunkMathPaletteTokens.darkBorderHighlight,
        heroBorderRGBA: BunkMathPaletteTokens.darkHeroBorder
    )

    static func totalityFactor(for progress: Double) -> Double {
        let p = min(max(progress, 0.0), 1.0)
        return sin(.pi * p)
    }

    /// Zero-mud surface interpolation curve: smooth across endpoints, passes through
    /// cool graphite (`#1E2026` canvas) at totality (`p = 0.5`) so white text hits ~15:1 contrast.
    static func surfaceCurve(_ progress: Double) -> Double {
        let p = clamp01(progress)
        let pre = p < 0.36 ? smoothstep(p / 0.36) : 1.0
        let core = smoothstep((p - 0.34) / 0.16)
        let post = smoothstep((p - 0.50) / 0.50)
        return clamp01(0.10 * pre + 0.775 * core + 0.125 * post)
    }

    /// Steeper text/icon luminance S-curve concentrated across `0.36...0.48` so contrast stays
    /// crisp before and after the eclipse midpoint with minimal mid-grey exposure.
    static func inkCurve(_ progress: Double) -> Double {
        let u = clamp01((progress - 0.36) / 0.12)
        return smoothstep(smoothstep(smoothstep(u)))
    }

    static func interpolated(progress: Double) -> BunkMathPalette {
        let p = clamp01(progress)
        if p <= 0.0001 { return .light }
        if p >= 0.9999 { return .dark }

        let s = surfaceCurve(p)
        let k = inkCurve(p)
        let tot = totalityFactor(for: p)

        // Subtle cool graphite pull peaking at p = 0.5 so canvas hits #1E2026 right at totality.
        let canvasRGBA = BunkMathPaletteTokens.lightCanvas
            .lerp(to: BunkMathPaletteTokens.darkCanvas, t: s)
            .shifted(r: -0.002 * tot, g: 0.005 * tot, b: 0.029 * tot)
        let canvasDeepRGBA = BunkMathPaletteTokens.lightCanvasDeep
            .lerp(to: BunkMathPaletteTokens.darkCanvasDeep, t: s)
            .shifted(r: -0.002 * tot, g: 0.004 * tot, b: 0.024 * tot)
        let cardRGBA = BunkMathPaletteTokens.lightCardBackground
            .lerp(to: BunkMathPaletteTokens.darkCardBackground, t: s)
            .shifted(r: 0.006 * tot, g: 0.008 * tot, b: 0.020 * tot, a: 0.08 * tot)
        let subtleRGBA = BunkMathPaletteTokens.lightSubtleSurface
            .lerp(to: BunkMathPaletteTokens.darkSubtleSurface, t: s)
            .shifted(r: 0.006 * tot, g: 0.008 * tot, b: 0.018 * tot)
        let heroTopRGBA = BunkMathPaletteTokens.lightHeroTop
            .lerp(to: BunkMathPaletteTokens.darkHeroTop, t: s)
            .shifted(r: 0.004 * tot, g: 0.006 * tot, b: 0.018 * tot)
        let heroBottomRGBA = BunkMathPaletteTokens.lightHeroBottom
            .lerp(to: BunkMathPaletteTokens.darkHeroBottom, t: s)
            .shifted(r: 0.004 * tot, g: 0.006 * tot, b: 0.018 * tot)

        let textPrimaryRGBA = BunkMathPaletteTokens.lightTextPrimary
            .lerp(to: BunkMathPaletteTokens.darkTextPrimary, t: k)
        let textMutedRGBA = BunkMathPaletteTokens.lightTextMuted
            .lerp(to: BunkMathPaletteTokens.darkTextMuted, t: k)

        // Monochrome silver-white corona rim boost peaking at totality (strictly neutral grey/white).
        let baseBorderHighlight = BunkMathPaletteTokens.lightBorderHighlight
            .lerp(to: BunkMathPaletteTokens.darkBorderHighlight, t: k)
        let borderHighlightRGBA = baseBorderHighlight
            .lerp(to: BunkMathPaletteTokens.pureWhite, t: 0.45 * tot)
            .shifted(a: 0.22 * tot)

        let baseHeroBorder = BunkMathPaletteTokens.lightHeroBorder
            .lerp(to: BunkMathPaletteTokens.darkHeroBorder, t: k)
        let heroBorderRGBA = baseHeroBorder
            .lerp(to: BunkMathPaletteTokens.pureWhite, t: 0.35 * tot)
            .shifted(a: 0.14 * tot)

        let borderRGBA = BunkMathPaletteTokens.lightBorder
            .lerp(to: BunkMathPaletteTokens.darkBorder, t: k)
            .shifted(a: 0.05 * tot)

        let trackNeutralRGBA = BunkMathPaletteTokens.lightTrackNeutral
            .lerp(to: BunkMathPaletteTokens.darkTrackNeutral, t: s)
        let navPillRGBA = BunkMathPaletteTokens.lightNavPill
            .lerp(to: BunkMathPaletteTokens.darkNavPill, t: s)
        let signalRedRGBA = BunkMathPaletteTokens.lightSignalRed
            .lerp(to: BunkMathPaletteTokens.darkSignalRed, t: k)
        let accentChromeRGBA = BunkMathPaletteTokens.lightAccentChrome
            .lerp(to: BunkMathPaletteTokens.darkAccentChrome, t: k)

        return BunkMathPalette(
            progress: p,
            totality: tot,
            surfaceMix: s,
            inkMix: k,
            isDark: p >= 0.5,
            canvas: canvasRGBA.color,
            canvasDeep: canvasDeepRGBA.color,
            cardBackground: cardRGBA.color,
            subtleSurface: subtleRGBA.color,
            heroTop: heroTopRGBA.color,
            heroBottom: heroBottomRGBA.color,
            heroBorder: heroBorderRGBA.color,
            textPrimary: textPrimaryRGBA.color,
            textMuted: textMutedRGBA.color,
            border: borderRGBA.color,
            borderHighlight: borderHighlightRGBA.color,
            trackNeutral: trackNeutralRGBA.color,
            navPill: navPillRGBA.color,
            signalRed: signalRedRGBA.color,
            accentChrome: accentChromeRGBA.color,
            status: .interpolated(surfaceMix: s, inkMix: k),
            canvasRGBA: canvasRGBA,
            cardBackgroundRGBA: cardRGBA,
            textPrimaryRGBA: textPrimaryRGBA,
            textMutedRGBA: textMutedRGBA,
            borderHighlightRGBA: borderHighlightRGBA,
            heroBorderRGBA: heroBorderRGBA
        )
    }

    static func current(for colorScheme: ColorScheme) -> BunkMathPalette {
        colorScheme == .dark ? .dark : .light
    }

    /// Resolves the palette from live continuous `progress` when available, falling back
    /// to the discrete `colorScheme`.
    static func resolve(colorScheme: ColorScheme, progress: Double? = nil) -> BunkMathPalette {
        if let progress {
            return .interpolated(progress: progress)
        }
        return .current(for: colorScheme)
    }

    /// Progress bar colors matching Android `heroProgressBarColors`:
    /// Monochrome `#111215` → `#F5F5F7` through Light and Totality (zero blue/cyan tint),
    /// blending smoothly into emerald → cyan only past totality (`0.55...1.0`).
    func heroProgressGradient(isOnTrack: Bool) -> [Color] {
        if !isOnTrack {
            return [signalRed, status.absentAccent]
        }
        let colorMix = Self.smoothstep(Self.clamp01((progress - 0.55) / 0.45))
        if colorMix <= 0.001 {
            return [textPrimary, textPrimary]
        }
        let start = ObsidianGlassTokens.lerpColor(textPrimary, status.presentAccent, colorMix)
        let end = ObsidianGlassTokens.lerpColor(textPrimary, Color(hex: 0x38BDF8), colorMix)
        return [start, end]
    }

    private static func clamp01(_ value: Double) -> Double {
        min(max(value, 0.0), 1.0)
    }

    private static func smoothstep(_ value: Double) -> Double {
        let x = clamp01(value)
        return x * x * (3.0 - 2.0 * x)
    }
}

// MARK: - Obsidian Liquid Glass System (Android ObsidianGlass.kt Parity)

/// Tiered Apple Liquid Glass elevation levels derived from the monochrome palette shared
/// across `EclipseThemeToggle`, cards, sheets, popovers, and widget chrome.
enum ObsidianGlassLevel: Sendable {
    /// High-opacity modal bottom sheets and popup menus that cleanly block underlying text.
    case modalSheet
    /// Floating chrome surfaces — stronger translucency, crisp directional rim, sheen, shadow.
    case floatingChrome
    /// Buttons, pills, switches, segmented controls — raised glass thumb aesthetic.
    case control
    /// Hero summary cards & Settings containers — calmer smoked obsidian or milky light glass.
    case card
    /// Secondary chips & badges — ultra-light hairline rim and faint fill.
    case subtle
}

/// Resolved monochrome glass rendering tokens for a given level and appearance.
struct ObsidianGlassStyle: Sendable {
    let fillTop: Color
    let fillMid: Color
    let fillBottom: Color
    let sheenColor: Color
    let bottomGlowColor: Color
    let rimTopLeft: Color
    let rimMid: Color
    let rimBottomRight: Color
    let rimWidth: CGFloat
    let shadowKeyOpacity: Double
    let shadowAmbientOpacity: Double
    let shadowKeyOffsetY: CGFloat
    let shadowAmbientOffsetY: CGFloat
}

/// Resolved recessed glass track tokens matching Android `EclipseThemeToggle`.
struct ObsidianGlassTrackStyle: Sendable {
    let fillTop: Color
    let fillMid: Color
    let fillBottom: Color
    let innerTopShade: Color
    let innerBottomGlow: Color
    let rimTop: Color
    let rimMid: Color
    let rimBottom: Color
    let rimWidth: CGFloat
    let shadowKeyOpacity: Double
    let shadowAmbientOpacity: Double
    let shadowKeyOffsetY: CGFloat
    let shadowAmbientOffsetY: CGFloat
}

/// Single source of truth for monochrome Liquid Glass fills, specular rims, sheens, and shadows.
enum ObsidianGlassTokens {
    static let lightThumbTop = Color(hex: 0xFFFFFF)
    static let lightThumbMid = Color(hex: 0xF6F6F8)
    static let lightThumbBottom = Color(hex: 0xEBEBEE)

    static let lightTrackTop = Color(hex: 0xE7E7EA)
    static let lightTrackMid = Color(hex: 0xF3F3F5)
    static let lightTrackBottom = Color(hex: 0xE4E4E7)

    static let darkThumbTop = Color(hex: 0x282A2F)
    static let darkThumbMid = Color(hex: 0x17181C)
    static let darkThumbBottom = Color(hex: 0x101114)

    static let darkTrackTop = Color(hex: 0x0A0B0D)
    static let darkTrackMid = Color(hex: 0x141518)
    static let darkTrackBottom = Color(hex: 0x0B0C0E)

    static let lightModalTop = Color(hex: 0xF8F8FA)
    static let lightModalMid = Color(hex: 0xF5F5F7)
    static let lightModalBottom = Color(hex: 0xF1F1F4)

    static let darkModalTop = Color(hex: 0x0E1014)
    static let darkModalMid = Color(hex: 0x0B0C0F)
    static let darkModalBottom = Color(hex: 0x08090B)

    static func lerp(_ a: Double, _ b: Double, _ t: Double) -> Double {
        a + (b - a) * min(max(t, 0), 1)
    }

    static func lerpColor(_ light: Color, _ dark: Color, _ mix: Double) -> Color {
        let t = min(max(mix, 0), 1)
        let l = UIColor(light)
        let d = UIColor(dark)
        var lr: CGFloat = 0, lg: CGFloat = 0, lb: CGFloat = 0, la: CGFloat = 0
        var dr: CGFloat = 0, dg: CGFloat = 0, db: CGFloat = 0, da: CGFloat = 0
        l.getRed(&lr, green: &lg, blue: &lb, alpha: &la)
        d.getRed(&dr, green: &dg, blue: &db, alpha: &da)
        return Color(
            .sRGB,
            red: Double(lr) + (Double(dr) - Double(lr)) * t,
            green: Double(lg) + (Double(dg) - Double(lg)) * t,
            blue: Double(lb) + (Double(db) - Double(lb)) * t,
            opacity: Double(la) + (Double(da) - Double(la)) * t
        )
    }

    static func resolve(
        level: ObsidianGlassLevel,
        darkMix: Double,
        pressed: Bool = false,
        totality: Double = 0.0
    ) -> ObsidianGlassStyle {
        let g = min(max(darkMix, 0), 1)
        let p = pressed ? 1.0 : 0.0
        let tot = min(max(totality, 0), 1)
        let coronaRimBoost = 0.16 * tot

        switch level {
        case .modalSheet:
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightModalTop.opacity(0.975), darkModalTop.opacity(0.97), g),
                fillMid: lerpColor(lightModalMid.opacity(0.985), darkModalMid.opacity(0.98), g),
                fillBottom: lerpColor(lightModalBottom.opacity(0.99), darkModalBottom.opacity(0.985), g),
                sheenColor: Color.white.opacity(lerp(0.36, 0.11, g) + lerp(0.10, 0.09, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.24, 0.04, g)),
                rimTopLeft: Color.white.opacity(min(1.0, lerp(0.90, 0.36, g) + lerp(0.08, 0.18, g) * p + coronaRimBoost)),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.09 + 0.08 * tot), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.12), Color.white.opacity(0.18 + 0.10 * tot), g),
                rimWidth: 1.0,
                shadowKeyOpacity: lerp(0.14, 0.48, g),
                shadowAmbientOpacity: lerp(0.08, 0.28, g),
                shadowKeyOffsetY: 1.5,
                shadowAmbientOffsetY: 4.0
            )
        case .floatingChrome:
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightThumbTop.opacity(0.84), darkThumbTop.opacity(0.72), g),
                fillMid: lerpColor(lightThumbMid.opacity(0.78), darkThumbMid.opacity(0.78), g),
                fillBottom: lerpColor(lightThumbBottom.opacity(0.80), darkThumbBottom.opacity(0.84), g),
                sheenColor: Color.white.opacity(lerp(0.72, 0.20, g) + lerp(0.18, 0.16, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.48, 0.08, g)),
                rimTopLeft: Color.white.opacity(min(1.0, lerp(0.94, 0.42, g) + lerp(0.06, 0.20, g) * p + coronaRimBoost)),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.10 + 0.10 * tot), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.14), Color.white.opacity(0.24 + 0.12 * tot), g),
                rimWidth: 1.0,
                shadowKeyOpacity: lerp(0.12, 0.44, g),
                shadowAmbientOpacity: lerp(0.065, 0.24, g),
                shadowKeyOffsetY: 1.5,
                shadowAmbientOffsetY: 4.0
            )
        case .control:
            let keyAlpha = lerp(0.10, 0.42, g)
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightThumbTop, darkThumbTop, g),
                fillMid: lerpColor(lightThumbMid, darkThumbMid, g),
                fillBottom: lerpColor(lightThumbBottom, darkThumbBottom, g),
                sheenColor: Color.white.opacity(lerp(0.85, 0.16, g) + lerp(0.13, 0.14, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.55, 0.07, g)),
                rimTopLeft: Color.white.opacity(min(1.0, lerp(0.96, 0.40, g) + lerp(0.04, 0.18, g) * p + coronaRimBoost)),
                rimMid: lerpColor(Color.black.opacity(0.07), Color.white.opacity(0.09 + 0.10 * tot), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.12), Color.white.opacity(0.22 + 0.12 * tot), g),
                rimWidth: 1.0,
                shadowKeyOpacity: keyAlpha,
                shadowAmbientOpacity: keyAlpha * 0.55,
                shadowKeyOffsetY: 1.1,
                shadowAmbientOffsetY: 2.8
            )
        case .card:
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightThumbTop.opacity(0.95), darkTrackMid.opacity(0.88), g),
                fillMid: lerpColor(lightThumbMid.opacity(0.93), darkTrackBottom.opacity(0.86), g),
                fillBottom: lerpColor(lightThumbBottom.opacity(0.91), darkTrackTop.opacity(0.88), g),
                sheenColor: Color.white.opacity(lerp(0.32, 0.07, g) + lerp(0.10, 0.08, g) * p + 0.05 * tot),
                bottomGlowColor: Color.white.opacity(lerp(0.18, 0.03, g)),
                rimTopLeft: Color.white.opacity(min(1.0, lerp(0.82, 0.22, g) + lerp(0.12, 0.14, g) * p + coronaRimBoost)),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.07 + 0.12 * tot), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.10), Color.white.opacity(0.13 + 0.12 * tot), g),
                rimWidth: 0.9,
                shadowKeyOpacity: lerp(0.055, 0.24, g),
                shadowAmbientOpacity: lerp(0.025, 0.12, g),
                shadowKeyOffsetY: 1.0,
                shadowAmbientOffsetY: 2.2
            )
        case .subtle:
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightThumbTop.opacity(0.68), Color.white.opacity(0.11), g),
                fillMid: lerpColor(lightTrackMid.opacity(0.55), Color.white.opacity(0.07), g),
                fillBottom: lerpColor(lightTrackTop.opacity(0.48), Color.white.opacity(0.05), g),
                sheenColor: Color.white.opacity(lerp(0.20, 0.06, g) + lerp(0.10, 0.08, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.12, 0.02, g)),
                rimTopLeft: Color.white.opacity(min(1.0, lerp(0.68, 0.22, g) + lerp(0.15, 0.14, g) * p + 0.12 * tot)),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.08 + 0.08 * tot), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.09), Color.white.opacity(0.12 + 0.08 * tot), g),
                rimWidth: 0.75,
                shadowKeyOpacity: 0,
                shadowAmbientOpacity: 0,
                shadowKeyOffsetY: 0,
                shadowAmbientOffsetY: 0
            )
        }
    }

    static func resolveTrack(darkMix: Double) -> ObsidianGlassTrackStyle {
        let g = min(max(darkMix, 0), 1)
        let keyAlpha = lerp(0.075, 0.28, g)
        return ObsidianGlassTrackStyle(
            fillTop: lerpColor(lightTrackTop, darkTrackTop, g),
            fillMid: lerpColor(lightTrackMid, darkTrackMid, g),
            fillBottom: lerpColor(lightTrackBottom, darkTrackBottom, g),
            innerTopShade: lerpColor(Color.black.opacity(0.085), Color.white.opacity(0.06), g),
            innerBottomGlow: lerpColor(Color.white.opacity(0.65), Color.white.opacity(0.05), g),
            rimTop: lerpColor(Color.black.opacity(0.11), Color.white.opacity(0.24), g),
            rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.08), g),
            rimBottom: lerpColor(Color.white.opacity(0.72), Color.white.opacity(0.15), g),
            rimWidth: 0.9,
            shadowKeyOpacity: keyAlpha,
            shadowAmbientOpacity: keyAlpha * 0.55,
            shadowKeyOffsetY: 1.0,
            shadowAmbientOffsetY: 2.5
        )
    }
}

/// Reusable Obsidian Liquid Glass surface modifier using directional specular rims,
/// subtle internal radial sheen, lower bounce glow, and grounded monochrome shadows.
struct ObsidianGlassModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let level: ObsidianGlassLevel
    let cornerRadius: CGFloat
    var pressed: Bool = false

    func body(content: Content) -> some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let style = ObsidianGlassTokens.resolve(
            level: level,
            darkMix: palette.surfaceMix,
            pressed: pressed,
            totality: palette.totality
        )
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)

        content
            .background {
                ZStack {
                    shape.fill(
                        LinearGradient(
                            colors: [style.fillTop, style.fillMid, style.fillBottom],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    shape.fill(
                        RadialGradient(
                            colors: [style.sheenColor, .clear],
                            center: UnitPoint(x: 0.32, y: 0.12),
                            startRadius: 0,
                            endRadius: 240
                        )
                    )
                    LinearGradient(
                        colors: [.clear, style.bottomGlowColor],
                        startPoint: UnitPoint(x: 0.5, y: 0.74),
                        endPoint: .bottom
                    )
                    .clipShape(shape)
                }
                .shadow(
                    color: style.shadowAmbientOpacity > 0.001
                        ? Color.black.opacity(style.shadowAmbientOpacity)
                        : .clear,
                    radius: style.shadowAmbientOffsetY * 1.4,
                    x: 0,
                    y: style.shadowAmbientOffsetY
                )
                .shadow(
                    color: style.shadowKeyOpacity > 0.001
                        ? Color.black.opacity(style.shadowKeyOpacity)
                        : .clear,
                    radius: style.shadowKeyOffsetY * 1.2,
                    x: 0,
                    y: style.shadowKeyOffsetY
                )
            }
            .overlay {
                shape.strokeBorder(
                    LinearGradient(
                        colors: [style.rimTopLeft, style.rimMid, style.rimBottomRight],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    ),
                    lineWidth: style.rimWidth
                )
            }
    }
}

/// High-opacity frosted obsidian sheet / popover backing preventing content bleed-through.
struct ObsidianModalBackdropView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let style = ObsidianGlassTokens.resolve(
            level: .modalSheet,
            darkMix: palette.surfaceMix,
            totality: palette.totality
        )

        ZStack {
            Rectangle()
                .fill(.regularMaterial)
            LinearGradient(
                colors: [style.fillTop, style.fillMid, style.fillBottom],
                startPoint: .top,
                endPoint: .bottom
            )
            RadialGradient(
                colors: [style.sheenColor, .clear],
                center: UnitPoint(x: 0.35, y: 0.08),
                startRadius: 0,
                endRadius: 320
            )
        }
        .ignoresSafeArea()
    }
}

extension View {
    /// Applies BunkMath's monochrome Obsidian Liquid Glass material surface.
    func obsidianGlass(
        level: ObsidianGlassLevel = .card,
        cornerRadius: CGFloat = 12,
        pressed: Bool = false
    ) -> some View {
        modifier(ObsidianGlassModifier(level: level, cornerRadius: cornerRadius, pressed: pressed))
    }

    /// Applies an opaque/frosted Obsidian Liquid Glass backing to native sheets and popovers
    /// so underlying content never bleeds through while retaining native detents and dismissal.
    func obsidianSheetBacking() -> some View {
        presentationBackground {
            ObsidianModalBackdropView()
        }
    }
}

/// Atmospheric background matching Android `CosmicBackdrop`:
/// smoothly interpolates from pure neutral `#F5F5F5` (Light), through deep cool graphite
/// `#1E2026` at Eclipse Totality (`p = 0.5`), into true-black obsidian with ambient light
/// and monochrome starlight dust (Dark).
struct BunkMathBackdrop: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let darkMix = palette.surfaceMix
        let starMix = min(max((palette.progress - 0.45) / 0.55, 0.0), 1.0)

        ZStack {
            LinearGradient(
                colors: [palette.canvas, palette.canvasDeep, palette.canvas],
                startPoint: .top,
                endPoint: .bottom
            )

            if darkMix > 0.01 {
                // Subtle monochrome top-center ambient light (#0E1015 @ 35% -> #000000)
                // matching Android CosmicBackdrop so floating glass chrome has gentle depth.
                RadialGradient(
                    colors: [Color(hex: 0x0E1015).opacity(0.35 * darkMix), .clear],
                    center: UnitPoint(x: 0.5, y: 0.0),
                    startRadius: 0,
                    endRadius: 520
                )

                RadialGradient(
                    colors: [Color.white.opacity(0.024 * darkMix), .clear],
                    center: UnitPoint(x: 0.5, y: 0.18),
                    startRadius: 0,
                    endRadius: 360
                )
            }

            if starMix > 0.01 {
                Canvas { context, size in
                    for index in 0..<36 {
                        let x = (Double(index) * 0.61803398875).truncatingRemainder(dividingBy: 1.0)
                        let y = ((Double(index) * 0.38196601125) + 0.07 * Double(index % 5))
                            .truncatingRemainder(dividingBy: 1.0)
                        let radius: CGFloat = index.isMultiple(of: 4) ? 1.15 : (index % 4 == 1 ? 0.9 : 0.65)
                        let alpha = (0.045 + Double(index % 5) * 0.024) * starMix
                        let rect = CGRect(
                            x: size.width * x - radius,
                            y: size.height * y - radius,
                            width: radius * 2,
                            height: radius * 2
                        )
                        context.fill(Path(ellipseIn: rect), with: .color(.white.opacity(alpha)))
                    }
                }
            }
        }
        .ignoresSafeArea()
    }
}

/// Non-interactive ultra-subtle radial screen-edge vignette that breathes in during
/// eclipse totality (`progress = 0.5`) and disappears completely at `0.0` and `1.0`.
struct EclipseVignetteOverlay: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let totality: Double

    var body: some View {
        if !reduceMotion && totality > 0.01 {
            GeometryReader { geometry in
                let minSide = min(geometry.size.width, geometry.size.height)
                let maxSide = max(geometry.size.width, geometry.size.height)
                RadialGradient(
                    colors: [
                        .clear,
                        .clear,
                        Color(hex: 0x050608).opacity(min(max(totality, 0.0), 1.0) * 0.18)
                    ],
                    center: .center,
                    startRadius: minSide * 0.28,
                    endRadius: maxSide * 0.72
                )
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
    }
}

/// Standard BunkMath card surface styled with Obsidian Liquid Glass (`12pt` radius + specular rim).
struct BunkMathCard<Content: View>: View {
    var padding: CGFloat = 16
    @ViewBuilder var content: () -> Content

    var body: some View {
        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .obsidianGlass(level: .card, cornerRadius: 12)
    }
}

/// Hero panel matching Android `CosmicHeroPanel` (`20pt` radius, smoked obsidian liquid glass
/// in Dark Mode and milky frosted light glass in Light Mode).
struct BunkMathHeroPanel<Content: View>: View {
    var padding: CGFloat = 20
    @ViewBuilder var content: () -> Content

    var body: some View {
        content()
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .obsidianGlass(level: .card, cornerRadius: 20)
    }
}

/// Animated linear attendance eligibility bar with target threshold tick mark.
/// Uses solid `#111215` in Light Mode when on track (zero blue/cyan tint).
struct BunkMathEligibilityBar: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    let progressFraction: Double
    let targetPercent: Int
    let isOnTrack: Bool

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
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
