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

/// Manages and persists the active `AppearanceMode` in `UserDefaults` and mirrors it
/// to the App Group container (`group.io.github.ksvxydv.bunkmath`) so `BunkMathWidget`
/// stays visually synchronized immediately after theme changes.
@MainActor
final class ThemeManager: ObservableObject {
    static let storageKey = "bunkmath.appearanceMode"

    @Published var mode: AppearanceMode {
        didSet {
            defaults.set(mode.rawValue, forKey: Self.storageKey)
            if mode != oldValue {
                WidgetSnapshotStore.shared.saveAppearanceMode(mode.rawValue)
            }
        }
    }

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let stored = defaults.string(forKey: Self.storageKey)
        let resolved = stored.flatMap(AppearanceMode.init(rawValue:)) ?? .system
        self.mode = resolved
        // Keep the App Group theme preference aligned on launch without triggering extra reloads.
        WidgetSnapshotStore.shared.saveAppearanceMode(resolved.rawValue, reload: false)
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

    static func resolve(level: ObsidianGlassLevel, darkMix: Double, pressed: Bool = false) -> ObsidianGlassStyle {
        let g = min(max(darkMix, 0), 1)
        let p = pressed ? 1.0 : 0.0

        switch level {
        case .modalSheet:
            return ObsidianGlassStyle(
                fillTop: lerpColor(lightModalTop.opacity(0.975), darkModalTop.opacity(0.97), g),
                fillMid: lerpColor(lightModalMid.opacity(0.985), darkModalMid.opacity(0.98), g),
                fillBottom: lerpColor(lightModalBottom.opacity(0.99), darkModalBottom.opacity(0.985), g),
                sheenColor: Color.white.opacity(lerp(0.36, 0.11, g) + lerp(0.10, 0.09, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.24, 0.04, g)),
                rimTopLeft: Color.white.opacity(lerp(0.90, 0.36, g) + lerp(0.08, 0.18, g) * p),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.09), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.12), Color.white.opacity(0.18), g),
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
                rimTopLeft: Color.white.opacity(lerp(0.94, 0.42, g) + lerp(0.06, 0.20, g) * p),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.10), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.14), Color.white.opacity(0.24), g),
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
                rimTopLeft: Color.white.opacity(lerp(0.96, 0.40, g) + lerp(0.04, 0.18, g) * p),
                rimMid: lerpColor(Color.black.opacity(0.07), Color.white.opacity(0.09), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.12), Color.white.opacity(0.22), g),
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
                sheenColor: Color.white.opacity(lerp(0.32, 0.07, g) + lerp(0.10, 0.08, g) * p),
                bottomGlowColor: Color.white.opacity(lerp(0.18, 0.03, g)),
                rimTopLeft: Color.white.opacity(lerp(0.82, 0.22, g) + lerp(0.12, 0.14, g) * p),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.07), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.10), Color.white.opacity(0.13), g),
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
                rimTopLeft: Color.white.opacity(lerp(0.68, 0.22, g) + lerp(0.15, 0.14, g) * p),
                rimMid: lerpColor(Color.black.opacity(0.06), Color.white.opacity(0.08), g),
                rimBottomRight: lerpColor(Color.black.opacity(0.09), Color.white.opacity(0.12), g),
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
    let level: ObsidianGlassLevel
    let cornerRadius: CGFloat
    var pressed: Bool = false

    func body(content: Content) -> some View {
        let darkMix = colorScheme == .dark ? 1.0 : 0.0
        let style = ObsidianGlassTokens.resolve(level: level, darkMix: darkMix, pressed: pressed)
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

    var body: some View {
        let g = colorScheme == .dark ? 1.0 : 0.0
        let style = ObsidianGlassTokens.resolve(level: .modalSheet, darkMix: g)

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
/// true-black depth gradient + top-center obsidian ambient light + monochrome starlight dust
/// in Dark Mode; pure neutral `#F5F5F5` in Light Mode.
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

                // Subtle monochrome top-center ambient light (#0E1015 @ 35% -> #000000)
                // matching Android CosmicBackdrop so floating glass chrome has gentle depth.
                RadialGradient(
                    colors: [Color(hex: 0x0E1015).opacity(0.35), .clear],
                    center: UnitPoint(x: 0.5, y: 0.0),
                    startRadius: 0,
                    endRadius: 520
                )

                RadialGradient(
                    colors: [Color.white.opacity(0.024), .clear],
                    center: UnitPoint(x: 0.5, y: 0.18),
                    startRadius: 0,
                    endRadius: 360
                )

                Canvas { context, size in
                    for index in 0..<36 {
                        let x = (Double(index) * 0.61803398875).truncatingRemainder(dividingBy: 1.0)
                        let y = ((Double(index) * 0.38196601125) + 0.07 * Double(index % 5))
                            .truncatingRemainder(dividingBy: 1.0)
                        let radius: CGFloat = index.isMultiple(of: 4) ? 1.15 : (index % 4 == 1 ? 0.9 : 0.65)
                        let alpha = 0.045 + Double(index % 5) * 0.024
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
