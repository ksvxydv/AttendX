import SwiftUI

// MARK: - Today Contextual Illustration State (Android TodayEmptyIllustrations.kt Parity)

/// Contextual Today Dashboard illustration states driven by today's scheduled & marked classes.
///
/// Mirrors Android `TodayIllustrationState` in `TodayEmptyIllustrations.kt` and the exact
/// classification precedence in `TodayScreen.kt`.
nonisolated enum TodayIllustrationState: String, CaseIterable, Equatable, Sendable, Identifiable {
    case noClasses
    case allAttended
    case allMissed
    case allCancelled

    var id: String { rawValue }

    var title: String {
        switch self {
        case .noClasses:
            "No classes scheduled today"
        case .allAttended:
            "Perfect day! 100% attended"
        case .allMissed:
            "Zero classes attended today"
        case .allCancelled:
            "All classes were cancelled today"
        }
    }

    var subtitle: String {
        switch self {
        case .noClasses:
            "Enjoy your free day!"
        case .allAttended:
            "Keep the streak going!"
        case .allMissed:
            "Reset and recover tomorrow"
        case .allCancelled:
            "Unscheduled free day!"
        }
    }

    /// Context-aware subtitle override matching Android `TodayScreen.kt`.
    func subtitle(hasSubjects: Bool, isHoliday: Bool) -> String {
        guard self == .noClasses else { return subtitle }
        if !hasSubjects {
            return "Add subjects and timetable slots to see your daily classes."
        }
        if isHoliday {
            return "Enjoy your holiday! Use Extra Class for makeup sessions."
        }
        return subtitle
    }

    /// Pure classifier matching Android `TodayScreen.kt` condition precedence:
    /// 1. No scheduled slots and no extra classes → `.noClasses`
    /// 2. All scheduled slots marked, at least one status, all `.cancelled` → `.allCancelled`
    /// 3. All scheduled slots marked, at least one status, no `.absent`, any `.present`/`.excused` → `.allAttended`
    /// 4. All scheduled slots marked, at least one status, no `.present`/`.excused`, any `.absent` → `.allMissed`
    /// 5. Otherwise (unmarked slots remain or mixed present/absent) → `nil`
    static func resolve(
        scheduledStatuses: [IOSAttendanceStatus?],
        extraStatuses: [IOSAttendanceStatus]
    ) -> TodayIllustrationState? {
        let hasClassesToday = !scheduledStatuses.isEmpty || !extraStatuses.isEmpty
        guard hasClassesToday else { return .noClasses }

        let allScheduledMarked = scheduledStatuses.allSatisfy { $0 != nil }
        guard allScheduledMarked else { return nil }

        let todayStatuses = scheduledStatuses.compactMap { $0 } + extraStatuses
        guard !todayStatuses.isEmpty else { return nil }

        if todayStatuses.allSatisfy({ $0 == .cancelled }) {
            return .allCancelled
        }

        let hasAbsent = todayStatuses.contains(.absent)
        let hasPositive = todayStatuses.contains { $0 == .present || $0 == .excused }

        if !hasAbsent && hasPositive {
            return .allAttended
        }

        if !hasPositive && hasAbsent {
            return .allMissed
        }

        return nil
    }
}

// MARK: - Animation Phase Helpers

/// Deterministic phase math mirroring Android `rememberInfiniteTransition` specs in
/// `TodayEmptyIllustrations.kt` and `CosmicComponents.kt`.
nonisolated enum TodayAnimationMath {
    /// Linear `0 -> 1` orbital loop (`12_000ms` period, `RepeatMode.Restart`).
    static func orbitalPhase(elapsed: TimeInterval, period: TimeInterval = 12.0) -> Double {
        guard period > 0 else { return 0 }
        let mod = elapsed.truncatingRemainder(dividingBy: period)
        return mod < 0 ? (mod / period) + 1.0 : (mod / period)
    }

    /// Smooth reversing `0 -> 1 -> 0` breathing curve (`3_200ms` half-cycle, `RepeatMode.Reverse`).
    /// Uses a smooth cosine ease matching Compose's `FastOutSlowInEasing` reverse feel.
    static func breathPhase(elapsed: TimeInterval, halfCycle: TimeInterval = 3.2) -> Double {
        guard halfCycle > 0 else { return 0.5 }
        return 0.5 - 0.5 * cos(elapsed * .pi / halfCycle)
    }

    /// Soft orbital ring glow pulse (`0.7 -> 1.0 -> 0.7`, `2_800ms` half-cycle).
    static func orbitalGlowPulse(elapsed: TimeInterval, halfCycle: TimeInterval = 2.8) -> Double {
        0.7 + 0.3 * breathPhase(elapsed: elapsed, halfCycle: halfCycle)
    }
}

// MARK: - Today Contextual Illustration Card

/// Dedicated minimalist animated `Canvas` visual card for Today Dashboard contextual states.
/// Mirrors Android `TodayContextualIllustrationCard` (`TodayEmptyIllustrations.kt`).
struct TodayContextualIllustrationCard: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let state: TodayIllustrationState
    var subtitleOverride: String? = nil

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let accentBorder: Color = switch state {
        case .noClasses: palette.border
        case .allAttended: palette.status.presentAccent.opacity(0.34)
        case .allMissed: palette.status.absentAccent.opacity(0.30)
        case .allCancelled: palette.status.cancelledDot.opacity(0.34)
        }

        VStack(spacing: 6) {
            TodayAnimatedIllustration(state: state)
                .frame(width: 200, height: 104)
                .accessibilityHidden(true)

            Text(state.title)
                .bunkMathTextStyle(BunkMathTypography.titleMedium)
                .foregroundStyle(palette.textPrimary)
                .multilineTextAlignment(.center)
                .contentTransition(.opacity)

            Text(subtitleOverride ?? state.subtitle)
                .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                .foregroundStyle(palette.textMuted)
                .multilineTextAlignment(.center)
                .contentTransition(.opacity)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(palette.cardBackground)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(accentBorder, lineWidth: 1)
        )
        .animation(
            reduceMotion ? BunkMathMotion.reduceMotionFade : BunkMathMotion.settleSpring,
            value: state
        )
        .accessibilityElement(children: .combine)
    }
}

/// Renders one of the 4 generative Canvas illustrations (`ALL_ATTENDED`, `ALL_MISSED`,
/// `NO_CLASSES`, `ALL_CANCELLED`). Renders a calm static frame when Reduce Motion is enabled.
struct TodayAnimatedIllustration: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let state: TodayIllustrationState

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)

        if reduceMotion {
            illustrationCanvas(
                orbitalPhase: 0.0,
                breathPhase: 0.5,
                palette: palette
            )
        } else {
            TimelineView(.animation) { timeline in
                let elapsed = timeline.date.timeIntervalSinceReferenceDate
                illustrationCanvas(
                    orbitalPhase: TodayAnimationMath.orbitalPhase(elapsed: elapsed, period: 12.0),
                    breathPhase: TodayAnimationMath.breathPhase(elapsed: elapsed, halfCycle: 3.2),
                    palette: palette
                )
            }
        }
    }

    private func illustrationCanvas(
        orbitalPhase: Double,
        breathPhase: Double,
        palette: BunkMathPalette
    ) -> some View {
        let isDark = palette.isDark
        let silver = isDark ? Color(hex: 0xE2E4E9) : Color(hex: 0x1F2329)
        let emerald = isDark ? Color(hex: 0x34D399) : palette.status.presentAccent
        let iceBlue = isDark ? Color(hex: 0x38BDF8) : palette.status.cancelledFill
        let crimson = isDark ? Color(hex: 0xEE3028) : palette.status.absentFill

        return Canvas { context, size in
            switch state {
            case .allAttended:
                drawHarmonicOrbitalAlignment(
                    in: &context,
                    size: size,
                    orbitalPhase: orbitalPhase,
                    breathPhase: breathPhase,
                    isDark: isDark,
                    silver: silver,
                    emerald: emerald
                )
            case .allMissed:
                drawSolarEclipseReset(
                    in: &context,
                    size: size,
                    orbitalPhase: orbitalPhase,
                    breathPhase: breathPhase,
                    isDark: isDark,
                    silver: silver,
                    crimson: crimson
                )
            case .noClasses:
                drawWireframeAstrolabe(
                    in: &context,
                    size: size,
                    orbitalPhase: orbitalPhase,
                    breathPhase: breathPhase,
                    silver: silver,
                    muted: palette.textMuted
                )
            case .allCancelled:
                drawSuspendedRipples(
                    in: &context,
                    size: size,
                    orbitalPhase: orbitalPhase,
                    isDark: isDark,
                    iceBlue: iceBlue,
                    silver: silver
                )
            }
        }
    }

    // MARK: Case A — Harmonic Orbital Alignment (All Present)

    private func drawHarmonicOrbitalAlignment(
        in context: inout GraphicsContext,
        size: CGSize,
        orbitalPhase: Double,
        breathPhase: Double,
        isDark: Bool,
        silver: Color,
        emerald: Color
    ) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let coreRadius = min(size.width, size.height) * 0.19
        let rInner = coreRadius * 1.38
        let rMid = coreRadius * 1.78
        let rOuter = coreRadius * 2.18

        // Subtle radial emerald aura pulse
        let auraRadius = coreRadius * (2.2 + 0.25 * breathPhase)
        let auraCenterAlpha = isDark ? (0.22 + 0.10 * breathPhase) : (0.14 + 0.06 * breathPhase)
        let auraRect = CGRect(
            x: center.x - auraRadius,
            y: center.y - auraRadius,
            width: auraRadius * 2,
            height: auraRadius * 2
        )
        context.fill(
            Path(ellipseIn: auraRect),
            with: .radialGradient(
                Gradient(colors: [
                    emerald.opacity(auraCenterAlpha),
                    emerald.opacity(0.05),
                    .clear
                ]),
                center: center,
                startRadius: 0,
                endRadius: auraRadius
            )
        )

        // Outer silver telemetry ring (clockwise)
        let outerBaseAngle = orbitalPhase * 360.0
        for i in 0...2 {
            let start = outerBaseAngle + Double(i) * 120.0 + 8.0
            context.stroke(
                arcPath(center: center, radius: rOuter, startDegrees: start, sweepDegrees: 92.0),
                with: .color(silver.opacity(isDark ? 0.26 : 0.22)),
                style: StrokeStyle(lineWidth: 0.9, lineCap: .round)
            )
        }

        // Middle emerald/silver telemetry ring (counter-clockwise)
        let midBaseAngle = -orbitalPhase * 360.0
        context.stroke(
            arcPath(center: center, radius: rMid, startDegrees: midBaseAngle + 15.0, sweepDegrees: 130.0),
            with: .color(emerald.opacity(0.65)),
            style: StrokeStyle(lineWidth: 1.15, lineCap: .round)
        )
        context.stroke(
            arcPath(center: center, radius: rMid, startDegrees: midBaseAngle + 195.0, sweepDegrees: 120.0),
            with: .color(silver.opacity(0.36)),
            style: StrokeStyle(lineWidth: 0.95, lineCap: .round)
        )

        // Inner rapid telemetry hairline ring (clockwise 2x)
        let innerBaseAngle = orbitalPhase * 720.0
        for i in 0...3 {
            let start = innerBaseAngle + Double(i) * 90.0 + 12.0
            context.stroke(
                arcPath(center: center, radius: rInner, startDegrees: start, sweepDegrees: 52.0),
                with: .color(emerald.opacity(0.42)),
                style: StrokeStyle(lineWidth: 0.85, lineCap: .round)
            )
        }

        // Fine orbiting light particles
        let particleSpecs: [(CGFloat, Double, Color)] = [
            (rOuter, 1.0, emerald),
            (rOuter, 1.0, silver),
            (rMid, -1.0, emerald),
            (rMid, -1.0, silver)
        ]
        for (idx, spec) in particleSpecs.enumerated() {
            let angle = (orbitalPhase * spec.1 * 2.0 * .pi) + Double(idx) * (.pi / 2.0)
            let pos = CGPoint(
                x: center.x + cos(angle) * spec.0,
                y: center.y + sin(angle) * spec.0
            )
            fillCircle(in: &context, center: pos, radius: 3.5, color: spec.2.opacity(0.28))
            fillCircle(in: &context, center: pos, radius: 1.4, color: spec.2.opacity(0.95))
        }

        // Minimal glass ring at center containing precision checkmark
        let glassBg = isDark ? Color(hex: 0x0A0D0C, opacity: 0.85) : Color.white.opacity(0.95)
        let coreRect = CGRect(
            x: center.x - coreRadius,
            y: center.y - coreRadius,
            width: coreRadius * 2,
            height: coreRadius * 2
        )
        context.fill(Path(ellipseIn: coreRect), with: .color(glassBg))
        context.stroke(
            Path(ellipseIn: coreRect),
            with: .linearGradient(
                Gradient(colors: [emerald.opacity(0.78), silver.opacity(0.25)]),
                startPoint: CGPoint(x: center.x, y: coreRect.minY),
                endPoint: CGPoint(x: center.x, y: coreRect.maxY)
            ),
            lineWidth: 1.25
        )

        var checkPath = Path()
        checkPath.move(to: CGPoint(x: center.x - coreRadius * 0.38, y: center.y + coreRadius * 0.03))
        checkPath.addLine(to: CGPoint(x: center.x - coreRadius * 0.10, y: center.y + coreRadius * 0.30))
        checkPath.addLine(to: CGPoint(x: center.x + coreRadius * 0.40, y: center.y - coreRadius * 0.26))
        context.stroke(
            checkPath,
            with: .color(isDark ? .white : emerald),
            style: StrokeStyle(lineWidth: 1.9, lineCap: .round, lineJoin: .round)
        )
    }

    // MARK: Case B — Solar Eclipse / Reset (All Absent)

    private func drawSolarEclipseReset(
        in context: inout GraphicsContext,
        size: CGSize,
        orbitalPhase: Double,
        breathPhase: Double,
        isDark: Bool,
        silver: Color,
        crimson: Color
    ) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let sphereRadius = min(size.width, size.height) * 0.24
        let amber = Color(hex: 0xF59E0B)
        let coronaOffset = CGPoint(x: center.x + 2.2, y: center.y - 2.2)

        // Soft breathing crimson-amber corona
        let coronaOuterR = sphereRadius * (2.25 + 0.18 * breathPhase)
        let coronaRect = CGRect(
            x: coronaOffset.x - coronaOuterR,
            y: coronaOffset.y - coronaOuterR,
            width: coronaOuterR * 2,
            height: coronaOuterR * 2
        )
        context.fill(
            Path(ellipseIn: coronaRect),
            with: .radialGradient(
                Gradient(colors: [
                    amber.opacity(0.28 + 0.12 * breathPhase),
                    crimson.opacity(0.20 + 0.08 * breathPhase),
                    crimson.opacity(0.04),
                    .clear
                ]),
                center: coronaOffset,
                startRadius: 0,
                endRadius: coronaOuterR
            )
        )

        // Concentrated eclipse rim flare
        let flareR = sphereRadius * 1.03
        context.stroke(
            Path(ellipseIn: CGRect(
                x: coronaOffset.x - flareR,
                y: coronaOffset.y - flareR,
                width: flareR * 2,
                height: flareR * 2
            )),
            with: .color(amber.opacity(0.55 + 0.20 * breathPhase)),
            lineWidth: 1.6
        )

        // Minimal hairline ecliptic arcs around the eclipse
        let arcR = sphereRadius * 1.62
        context.stroke(
            arcPath(center: center, radius: arcR, startDegrees: 205.0, sweepDegrees: 155.0),
            with: .color(silver.opacity(0.18)),
            style: StrokeStyle(lineWidth: 0.85, lineCap: .round)
        )
        context.stroke(
            arcPath(center: center, radius: arcR, startDegrees: 25.0, sweepDegrees: 95.0),
            with: .color(crimson.opacity(0.30)),
            style: StrokeStyle(lineWidth: 0.85, lineCap: .round)
        )

        // Faint drifting dust motes
        let moteSpecs: [(CGFloat, CGFloat, Double)] = [
            (0.20, 0.78, 0.00),
            (0.31, 0.26, 0.22),
            (0.72, 0.24, 0.45),
            (0.81, 0.68, 0.68),
            (0.25, 0.52, 0.84),
            (0.77, 0.44, 0.35)
        ]
        for (idx, spec) in moteSpecs.enumerated() {
            let p = (orbitalPhase + spec.2).truncatingRemainder(dividingBy: 1.0)
            let alpha = min(max(sin(p * .pi), 0), 1) * 0.55
            let x = size.width * spec.0 + sin(p * 2.0 * .pi + Double(idx)) * 4.0
            let y = size.height * spec.1 - p * 14.0
            let color = (idx.isMultiple(of: 2) ? amber : silver).opacity(alpha)
            let r: CGFloat = idx.isMultiple(of: 3) ? 1.35 : 0.95
            fillCircle(in: &context, center: CGPoint(x: x, y: y), radius: r, color: color)
        }

        // Matte pitch-black occulting sphere
        let eclipseBody = isDark ? Color(hex: 0x020203) : Color(hex: 0x0F1012)
        let sphereRect = CGRect(
            x: center.x - sphereRadius,
            y: center.y - sphereRadius,
            width: sphereRadius * 2,
            height: sphereRadius * 2
        )
        context.fill(Path(ellipseIn: sphereRect), with: .color(eclipseBody))
        context.stroke(
            Path(ellipseIn: sphereRect),
            with: .linearGradient(
                Gradient(colors: [Color.white.opacity(0.14), crimson.opacity(0.25)]),
                startPoint: CGPoint(x: center.x - sphereRadius, y: center.y + sphereRadius),
                endPoint: CGPoint(x: center.x + sphereRadius, y: center.y - sphereRadius)
            ),
            lineWidth: 0.9
        )
    }

    // MARK: Case C — Wireframe Astrolabe (No Classes Today)

    private func drawWireframeAstrolabe(
        in context: inout GraphicsContext,
        size: CGSize,
        orbitalPhase: Double,
        breathPhase: Double,
        silver: Color,
        muted: Color
    ) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let radius = min(size.width, size.height) * 0.34

        // Faint ambient radial depth
        let depthR = radius * 1.45
        context.fill(
            Path(ellipseIn: CGRect(
                x: center.x - depthR,
                y: center.y - depthR,
                width: depthR * 2,
                height: depthR * 2
            )),
            with: .radialGradient(
                Gradient(colors: [silver.opacity(0.05), .clear]),
                center: center,
                startRadius: 0,
                endRadius: depthR
            )
        )

        var tilted = context
        tilted.translateBy(x: center.x, y: center.y)
        tilted.rotate(by: .degrees(-16))

        // Outer celestial sphere boundary
        tilted.stroke(
            Path(ellipseIn: CGRect(x: -radius, y: -radius, width: radius * 2, height: radius * 2)),
            with: .color(silver.opacity(0.45)),
            lineWidth: 1.05
        )

        // 3D-projected latitude ellipses
        for factor in [-0.52, 0.0, 0.52] as [CGFloat] {
            let y = radius * factor
            let chordSq = max(radius * radius - y * y, 0)
            let halfChord = sqrt(chordSq)
            let perspectiveHeight = max(halfChord * 0.24, 0.5)
            tilted.stroke(
                Path(ellipseIn: CGRect(
                    x: -halfChord,
                    y: y - perspectiveHeight,
                    width: halfChord * 2,
                    height: perspectiveHeight * 2
                )),
                with: .color(silver.opacity(factor == 0 ? 0.48 : 0.24)),
                lineWidth: 0.85
            )
        }

        // Slowly precessing meridian ellipses
        for i in 0...2 {
            let angle = (orbitalPhase + Double(i) / 3.0) * .pi
            let rx = max(abs(cos(angle)) * radius, 1.5)
            let depthAlpha = 0.18 + 0.36 * abs(sin(angle))
            tilted.stroke(
                Path(ellipseIn: CGRect(x: -rx, y: -radius, width: rx * 2, height: radius * 2)),
                with: .color(silver.opacity(depthAlpha)),
                lineWidth: 0.9
            )
        }

        // Outer gimbal astrolabe ring
        let gimbalRx = radius * 1.38
        let gimbalRy = radius * 0.34
        tilted.stroke(
            Path(ellipseIn: CGRect(
                x: -gimbalRx,
                y: -gimbalRy,
                width: gimbalRx * 2,
                height: gimbalRy * 2
            )),
            with: .color(muted.opacity(0.45)),
            lineWidth: 0.85
        )

        // 4 tiny pinpoint star nodes
        let starNodes: [CGPoint] = [
            CGPoint(x: center.x - radius * 1.48, y: center.y - radius * 0.70),
            CGPoint(x: center.x + radius * 1.44, y: center.y - radius * 0.54),
            CGPoint(x: center.x + radius * 1.24, y: center.y + radius * 0.84),
            CGPoint(x: center.x - radius * 1.32, y: center.y + radius * 0.72)
        ]
        for (idx, pos) in starNodes.enumerated() {
            let twinkle = 0.45 + 0.55 * abs(sin(breathPhase * .pi + Double(idx) * 0.85))
            fillCircle(in: &context, center: pos, radius: 3.5, color: silver.opacity(0.18 * twinkle))
            fillCircle(in: &context, center: pos, radius: 1.3, color: silver.opacity(0.90 * twinkle))
        }
    }

    // MARK: Case D — Suspended Ripples (All Cancelled)

    private func drawSuspendedRipples(
        in context: inout GraphicsContext,
        size: CGSize,
        orbitalPhase: Double,
        isDark: Bool,
        iceBlue: Color,
        silver: Color
    ) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let maxRadius = min(size.width, size.height) * 0.46

        // Faint ice-blue radial center mist
        let mistR = maxRadius * 0.85
        context.fill(
            Path(ellipseIn: CGRect(
                x: center.x - mistR,
                y: center.y - mistR,
                width: mistR * 2,
                height: mistR * 2
            )),
            with: .radialGradient(
                Gradient(colors: [iceBlue.opacity(isDark ? 0.14 : 0.08), .clear]),
                center: center,
                startRadius: 0,
                endRadius: mistR
            )
        )

        // 4 expanding hairline concentric wave rings
        for i in 0...3 {
            let p = (orbitalPhase + Double(i) * 0.25).truncatingRemainder(dividingBy: 1.0)
            let r = 5.0 + (maxRadius - 5.0) * p
            let waveAlpha = min(max(sin(p * .pi), 0), 1) * 0.58
            let strokeWidth = max(1.35 - 0.55 * p, 0.5)
            context.stroke(
                Path(ellipseIn: CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)),
                with: .color(iceBlue.opacity(waveAlpha)),
                lineWidth: strokeWidth
            )
        }

        // Center stillness ring & pinpoint core
        context.stroke(
            Path(ellipseIn: CGRect(x: center.x - 5, y: center.y - 5, width: 10, height: 10)),
            with: .color(iceBlue.opacity(0.65)),
            lineWidth: 1.0
        )
        fillCircle(in: &context, center: center, radius: 1.8, color: isDark ? .white : iceBlue)

        // Faint floating light motes
        let motes: [(CGFloat, CGFloat, Double)] = [
            (0.18, 0.28, 0.10),
            (0.82, 0.26, 0.35),
            (0.15, 0.72, 0.60),
            (0.84, 0.74, 0.85),
            (0.50, 0.14, 0.50)
        ]
        for (idx, spec) in motes.enumerated() {
            let p = (orbitalPhase + spec.2).truncatingRemainder(dividingBy: 1.0)
            let bobY = sin(p * 2.0 * .pi + Double(idx)) * 3.5
            let alpha = min(max(0.35 + 0.45 * sin(p * .pi), 0), 0.8)
            let pos = CGPoint(x: size.width * spec.0, y: size.height * spec.1 + bobY)
            fillCircle(
                in: &context,
                center: pos,
                radius: 1.2,
                color: (idx.isMultiple(of: 2) ? iceBlue : silver).opacity(alpha)
            )
        }
    }

    // MARK: Drawing Primitives

    private func arcPath(
        center: CGPoint,
        radius: CGFloat,
        startDegrees: Double,
        sweepDegrees: Double
    ) -> Path {
        var path = Path()
        path.addArc(
            center: center,
            radius: radius,
            startAngle: .degrees(startDegrees),
            endAngle: .degrees(startDegrees + sweepDegrees),
            clockwise: false
        )
        return path
    }

    private func fillCircle(
        in context: inout GraphicsContext,
        center: CGPoint,
        radius: CGFloat,
        color: Color
    ) {
        let rect = CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)
        context.fill(Path(ellipseIn: rect), with: .color(color))
    }
}

// MARK: - Cosmic Orbital Ring (Android CosmicComponents.kt Parity)

/// Animated cosmic orbital attendance ring with target threshold marker and gentle arc glow.
/// Mirrors Android `CosmicOrbitalRing` used in `OverallSummaryHeroCard`.
struct CosmicOrbitalRing: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let percentageText: String
    let progressFraction: Double
    let isOnTrack: Bool
    let targetPercent: Int
    var ringSize: CGFloat = 112

    @State private var animatedProgress: Double = 0

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let targetProgress = min(max(progressFraction, 0), 1)
        let activeColors = ringColors(palette: palette)

        ZStack {
            if reduceMotion {
                ringCanvas(
                    progress: animatedProgress,
                    glowPulse: 0.85,
                    palette: palette,
                    activeStart: activeColors.start,
                    activeEnd: activeColors.end
                )
            } else {
                TimelineView(.animation) { timeline in
                    let elapsed = timeline.date.timeIntervalSinceReferenceDate
                    ringCanvas(
                        progress: animatedProgress,
                        glowPulse: TodayAnimationMath.orbitalGlowPulse(elapsed: elapsed, halfCycle: 2.8),
                        palette: palette,
                        activeStart: activeColors.start,
                        activeEnd: activeColors.end
                    )
                }
            }

            Text(percentageText)
                .bunkMathTextStyle(BunkMathMetricText.title)
                .foregroundStyle(palette.textPrimary)
                .contentTransition(.numericText())
                .minimumScaleFactor(0.75)
                .lineLimit(1)
                .padding(.horizontal, 14)
        }
        .frame(width: ringSize, height: ringSize)
        .onAppear {
            animateProgress(to: targetProgress)
        }
        .onChange(of: targetProgress) { _, newValue in
            animateProgress(to: newValue)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Overall attendance")
        .accessibilityValue("\(percentageText), target \(targetPercent) percent")
    }

    private func animateProgress(to target: Double) {
        if reduceMotion {
            withAnimation(BunkMathMotion.reduceMotionFade) {
                animatedProgress = target
            }
        } else {
            withAnimation(.timingCurve(0.4, 0.0, 0.2, 1.0, duration: 0.70)) {
                animatedProgress = target
            }
        }
    }

    private func ringColors(palette: BunkMathPalette) -> (start: Color, end: Color) {
        if !isOnTrack {
            return (palette.signalRed, palette.status.absentAccent)
        }
        if palette.isDark {
            return (palette.status.presentAccent, Color(hex: 0x38BDF8))
        }
        return (palette.textPrimary, palette.textPrimary)
    }

    private func ringCanvas(
        progress: Double,
        glowPulse: Double,
        palette: BunkMathPalette,
        activeStart: Color,
        activeEnd: Color
    ) -> some View {
        Canvas { context, size in
            let strokeWidth: CGFloat = 8
            let inset = strokeWidth / 2 + 4
            let radius = (min(size.width, size.height) - inset * 2) / 2
            guard radius > 0 else { return }
            let center = CGPoint(x: size.width / 2, y: size.height / 2)

            // Subtle outer orbital hair-ring
            let outerR = radius + 6
            context.stroke(
                Path(ellipseIn: CGRect(
                    x: center.x - outerR,
                    y: center.y - outerR,
                    width: outerR * 2,
                    height: outerR * 2
                )),
                with: .color(palette.isDark ? Color.white.opacity(0.08) : palette.trackNeutral),
                lineWidth: 1
            )

            // Base track
            context.stroke(
                Path(ellipseIn: CGRect(
                    x: center.x - radius,
                    y: center.y - radius,
                    width: radius * 2,
                    height: radius * 2
                )),
                with: .color(palette.isDark ? Color.white.opacity(0.11) : palette.trackNeutral),
                style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round)
            )

            // Soft outer glow + sweep arc
            if progress > 0.005 {
                let sweep = 360.0 * progress
                var activePath = Path()
                activePath.addArc(
                    center: center,
                    radius: radius,
                    startAngle: .degrees(-90),
                    endAngle: .degrees(-90 + sweep),
                    clockwise: false
                )

                let glowAlpha = (palette.isDark ? 0.22 : 0.16) * glowPulse
                context.stroke(
                    activePath,
                    with: .color(activeStart.opacity(glowAlpha)),
                    style: StrokeStyle(lineWidth: strokeWidth + 6, lineCap: .round)
                )

                context.stroke(
                    activePath,
                    with: .conicGradient(
                        Gradient(stops: [
                            .init(color: activeStart, location: 0.0),
                            .init(color: activeEnd, location: 0.55),
                            .init(color: activeStart, location: 1.0)
                        ]),
                        center: center,
                        angle: .degrees(-90)
                    ),
                    style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round)
                )
            }

            // Target threshold tick on orbital track
            let clampedTarget = Double(min(max(targetPercent, 1), 100)) / 100.0
            let targetAngleRad = (-90.0 + 360.0 * clampedTarget) * .pi / 180.0
            let innerTick = radius - strokeWidth * 0.65
            let outerTick = radius + strokeWidth * 0.65
            var tickPath = Path()
            tickPath.move(to: CGPoint(
                x: center.x + cos(targetAngleRad) * innerTick,
                y: center.y + sin(targetAngleRad) * innerTick
            ))
            tickPath.addLine(to: CGPoint(
                x: center.x + cos(targetAngleRad) * outerTick,
                y: center.y + sin(targetAngleRad) * outerTick
            ))
            context.stroke(
                tickPath,
                with: .color(palette.isDark ? Color.white.opacity(0.65) : palette.textPrimary.opacity(0.55)),
                style: StrokeStyle(lineWidth: 1.6, lineCap: .round)
            )
        }
    }
}

// MARK: - Holiday Banner (Android TodayScreen.kt holiday_banner Parity)

/// Cyan-tinted Holiday banner mirroring Android `TodayScreen.kt` `holiday_banner`.
struct TodayHolidayBanner: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let label: String
    let onClear: () -> Void

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let containerBg = palette.subtleSurface
        let contentInk = palette.textPrimary
        let borderHighlight = palette.borderHighlight

        HStack(spacing: 12) {
            Group {
                if reduceMotion {
                    Image(systemName: "sun.horizon.fill")
                } else {
                    Image(systemName: "sun.horizon.fill")
                        .symbolEffect(.breathe.byLayer, options: .repeating)
                }
            }
            .font(.title3)
            .foregroundStyle(contentInk)

            VStack(alignment: .leading, spacing: 2) {
                Text("Holiday: \(label)")
                    .bunkMathTextStyle(BunkMathTypography.titleSmall)
                    .foregroundStyle(contentInk)
                Text("Regular classes are excluded today.")
                    .bunkMathTextStyle(BunkMathTypography.bodySmall)
                    .foregroundStyle(contentInk.opacity(0.88))
            }

            Spacer(minLength: 4)

            Button("Clear", action: onClear)
                .font(.caption.weight(.semibold))
                .foregroundStyle(contentInk)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(Capsule().fill(contentInk.opacity(palette.isDark ? 0.16 : 0.10)))
                .overlay(Capsule().strokeBorder(borderHighlight, lineWidth: 1))
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .fill(containerBg)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .strokeBorder(borderHighlight, lineWidth: 1)
        )
    }
}

// MARK: - Ambient Catch-Up Pulse Icon (Android CatchUpBannerCard Parity)

/// Pulsing signal icon matching Android `CatchUpBannerCard`'s `SignalPulse` glyph.
struct TodayCatchUpPulseIcon: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let tint: Color

    var body: some View {
        Group {
            if reduceMotion {
                Image(systemName: "waveform.path.ecg")
            } else {
                Image(systemName: "waveform.path.ecg")
                    .symbolEffect(.pulse.byLayer, options: .repeating)
            }
        }
        .font(.subheadline.weight(.medium))
        .foregroundStyle(tint)
    }
}
