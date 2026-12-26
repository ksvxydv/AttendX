import SwiftUI

// MARK: - Deterministic Eclipse Toggle Math (Android EclipseToggleMath Parity)

/// Pure, deterministic math driving the single-progress (`p`: `0` = Light, `1` = Dark)
/// liquid-glass solar-eclipse theme toggle.
///
/// Dark -> Light is the exact mathematical reverse of Light -> Dark with zero bounce or squash.
nonisolated enum EclipseToggleMath {
    static let toggleDurationSeconds: TimeInterval = 1.15
    static let minimumSettleDurationSeconds: TimeInterval = 0.30
    static let dwellAmplitude: Double = 0.55

    static let trackWidth: CGFloat = 156
    static let trackHeight: CGFloat = 68
    static let thumbWidthFraction: CGFloat = 0.47
    static let thumbHeightFraction: CGFloat = 0.87
    static let thumbCenterLightFraction: CGFloat = 0.26
    static let thumbCenterDarkFraction: CGFloat = 0.74

    static let eclipseDiameterHeightFraction: CGFloat = 0.30
    static let eclipseRimWidth: CGFloat = 1.5
    static let sunMaxScale: Double = 1.28
    static let inactiveSunMaxAlpha: Double = 0.65

    private static let themeMixSegment: Double = 0.25
    private static let themeMixY: [Double] = [0.00, 0.24, 0.60, 0.84, 1.00]
    private static let themeMixM: [Double] = [0.00, 1.20, 1.20, 0.80, 0.00]

    static func themeMix(_ p: Double) -> Double {
        let x = clamp01(p)
        if x <= 0 { return 0 }
        if x >= 1 { return 1 }
        let seg = min(max(Int(x / themeMixSegment), 0), themeMixY.count - 2)
        let x0 = Double(seg) * themeMixSegment
        let t = clamp01((x - x0) / themeMixSegment)
        let t2 = t * t
        let t3 = t2 * t
        let h00 = 2 * t3 - 3 * t2 + 1
        let h10 = t3 - 2 * t2 + t
        let h01 = -2 * t3 + 3 * t2
        let h11 = t3 - t2
        let y0 = themeMixY[seg]
        let y1 = themeMixY[seg + 1]
        let m0 = themeMixM[seg] * themeMixSegment
        let m1 = themeMixM[seg + 1] * themeMixSegment
        return clamp01(h00 * y0 + h10 * m0 + h01 * y1 + h11 * m1)
    }

    static func foregroundMix(_ surfaceMix: Double) -> Double {
        smoothstep(stage(surfaceMix, 0.35, 0.55))
    }

    static func totalityCoronaAlpha(_ p: Double) -> Double {
        let x = clamp01(p)
        if x <= 0.35 || x >= 0.65 { return 0 }
        if x < 0.45 { return smoothstep((x - 0.35) / 0.10) }
        if x <= 0.55 { return 1 }
        return smoothstep((0.65 - x) / 0.10)
    }

    /// Strictly monotonic totality-dwell curve:
    /// `e = smoothstep(u)`, then `p = e + (0.55 / (2 * pi)) * sin(2 * pi * e)`.
    /// Keeps zero-velocity starts/ends, guarantees `dp/de >= 0.45`, and lingers around `p = 0.5`.
    static func progressForNormalizedTime(_ t: Double) -> Double {
        let e = smoothstep(t)
        return clamp01(e + (dwellAmplitude / (2.0 * .pi)) * sin(2.0 * .pi * e))
    }

    static func normalizedTimeForProgress(_ p: Double) -> Double {
        let target = clamp01(p)
        if target == 0 { return 0 }
        if target == 1 { return 1 }
        var low: Double = 0
        var high: Double = 1
        for _ in 0..<28 {
            let mid = (low + high) * 0.5
            if progressForNormalizedTime(mid) < target {
                low = mid
            } else {
                high = mid
            }
        }
        return (low + high) * 0.5
    }

    /// Scales transition duration proportionally to remaining distance with a crisp floor.
    static func settleDuration(from startProgress: Double, to destProgress: Double) -> TimeInterval {
        let distance = abs(clamp01(destProgress) - clamp01(startProgress))
        return max(minimumSettleDurationSeconds, distance * toggleDurationSeconds)
    }

    static func thumbCenterXFraction(_ p: Double) -> CGFloat {
        CGFloat(lerp(Double(thumbCenterLightFraction), Double(thumbCenterDarkFraction), clamp01(p)))
    }

    static func inactiveMoonAlpha(_ p: Double) -> Double {
        1.0 - stage(p, 0.00, 0.30)
    }

    static func activeSunScale(_ p: Double) -> Double {
        lerp(1.0, sunMaxScale, stage(p, 0.00, 0.30))
    }

    static func sunRayWhiteMix(_ p: Double) -> Double {
        stage(p, 0.30, 0.40)
    }

    static func rayLengthFactor(_ p: Double) -> Double {
        1.0 - stage(p, 0.40, 0.50)
    }

    static func eclipseRingMix(_ p: Double) -> Double {
        stage(p, 0.40, 0.50)
    }

    static func eclipseBackingAlpha(_ p: Double) -> Double {
        let x = clamp01(p)
        if x <= 0.30 { return 0 }
        if x < 0.35 { return (x - 0.30) / 0.05 }
        if x <= 0.50 { return 1 }
        if x < 0.55 { return 1 - (x - 0.50) / 0.05 }
        return 0
    }

    static func glintAlpha(_ p: Double) -> Double {
        let x = clamp01(p)
        if x <= 0.45 || x >= 0.55 { return 0 }
        let local = (x - 0.45) / 0.10
        return clamp01(sin(local * .pi))
    }

    static func crescentMorph(_ p: Double) -> Double {
        stage(p, 0.55, 0.80)
    }

    static func inactiveSunAlpha(_ p: Double) -> Double {
        inactiveSunMaxAlpha * stage(p, 0.65, 0.90)
    }

    static func resolveDragSettleDark(
        currentP: Double,
        velocityX: CGFloat,
        flingThreshold: CGFloat = 260
    ) -> Bool {
        if velocityX > flingThreshold { return true }
        if velocityX < -flingThreshold { return false }
        return clamp01(currentP) >= 0.5
    }

    private static func clamp01(_ value: Double) -> Double {
        min(max(value, 0), 1)
    }

    private static func stage(_ p: Double, _ start: Double, _ end: Double) -> Double {
        guard end > start else { return p >= end ? 1 : 0 }
        return clamp01((p - start) / (end - start))
    }

    private static func smoothstep(_ u: Double) -> Double {
        let x = clamp01(u)
        return x * x * (3 - 2 * x)
    }

    private static func lerp(_ a: Double, _ b: Double, _ t: Double) -> Double {
        a + (b - a) * t
    }
}

// MARK: - Standalone Monochrome Celestial Glyph (Settings Header Icon)

/// Monochrome 8-ray Sun (Light) / Crescent Moon (Dark) glyph reusing the exact geometry
/// drawn inside `EclipseThemeToggle`. Matches Android `EclipseCelestialGlyph`.
struct EclipseCelestialGlyph: View {
    let darkMix: Double
    var size: CGFloat = 24
    var tint: Color? = nil

    var body: some View {
        let mix = min(max(darkMix, 0), 1)
        let moonMix = EclipseToggleMath.foregroundMix(mix)
        let sunAlpha = 1.0 - moonMix
        let resolvedTint = tint ?? ObsidianGlassTokens.lerpColor(Color(hex: 0x111215), .white, moonMix)

        Canvas { context, canvasSize in
            let d = min(canvasSize.width, canvasSize.height)
            let center = CGPoint(x: canvasSize.width * 0.5, y: canvasSize.height * 0.5)

            if sunAlpha > 0.005 {
                let coreRadius = d * 0.21
                let rayGap = d * 0.085
                let rayLength = d * 0.125
                let rayStroke = max(d * 0.075, 1.0)
                let sunColor = resolvedTint.opacity(sunAlpha)

                context.fill(
                    Path(ellipseIn: CGRect(
                        x: center.x - coreRadius,
                        y: center.y - coreRadius,
                        width: coreRadius * 2,
                        height: coreRadius * 2
                    )),
                    with: .color(sunColor)
                )
                drawEightSunRays(
                    in: &context,
                    center: center,
                    startR: coreRadius + rayGap,
                    endR: coreRadius + rayGap + rayLength,
                    lineWidth: rayStroke,
                    color: sunColor
                )
            }

            if moonMix > 0.005 {
                let moonRadius = d * 0.36
                let moonPath = crescentMoonPath(
                    center: center,
                    radius: moonRadius,
                    occluderRadius: moonRadius * 0.85,
                    slideDistance: moonRadius * 0.50
                )
                context.fill(moonPath, with: .color(resolvedTint.opacity(moonMix)))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

// MARK: - Display-Link Frame Driver

/// Vsync-synchronized frame animator for smooth 60/120Hz `EclipseAppearanceControl` transitions.
@MainActor
private final class EclipseDisplayLinkDriver: NSObject {
    private var displayLink: CADisplayLink?
    private var startTimestamp: CFTimeInterval = 0
    private var duration: TimeInterval = 0.65
    private var onFrame: ((Double) -> Void)?
    private var onComplete: (() -> Void)?

    func start(
        duration: TimeInterval,
        onFrame: @escaping (Double) -> Void,
        onComplete: @escaping () -> Void
    ) {
        cancel()
        self.duration = max(duration, 0.01)
        self.startTimestamp = CACurrentMediaTime()
        self.onFrame = onFrame
        self.onComplete = onComplete

        let link = CADisplayLink(target: self, selector: #selector(handleTick(_:)))
        link.add(to: .main, forMode: .common)
        self.displayLink = link
    }

    func cancel() {
        displayLink?.invalidate()
        displayLink = nil
        onFrame = nil
        onComplete = nil
    }

    @objc private func handleTick(_ link: CADisplayLink) {
        let elapsed = CACurrentMediaTime() - startTimestamp
        let u = min(max(elapsed / duration, 0.0), 1.0)
        onFrame?(u)
        if u >= 1.0 {
            let completion = onComplete
            cancel()
            completion?()
        }
    }

    deinit {
        displayLink?.invalidate()
    }
}

// MARK: - Full Appearance Control (Toggle + "Follow system" Chip)

/// Liquid-glass solar-eclipse Day/Night toggle paired with a compact `"Follow system"` chip
/// preserving BunkMath's 3-state `AppearanceMode`. Mirrors Android `EclipseAppearanceControl`.
struct EclipseAppearanceControl: View {
    @Environment(\.colorScheme) private var environmentColorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    @Binding var mode: AppearanceMode
    /// Optional true OS system color scheme (unaffected by window-level `.preferredColorScheme`).
    var resolvedSystemColorScheme: ColorScheme? = nil
    /// Invoked every frame during drag scrubbing and tap/`"Follow system"` transitions.
    var onProgressChange: ((Double) -> Void)? = nil
    /// Invoked once when the interaction settles (or flushes on background/disappear).
    var onCommit: ((AppearanceMode) -> Void)? = nil

    @State private var progress: Double = 1.0
    @State private var pendingMode: AppearanceMode?
    @State private var isDragging = false
    @State private var dragStartProgress: Double?
    @State private var lastCrossedDarkSide: Bool?
    @State private var displayDriver = EclipseDisplayLinkDriver()

    private var effectiveSystemColorScheme: ColorScheme {
        resolvedSystemColorScheme ?? environmentColorScheme
    }

    private var displayedIsDark: Bool {
        switch pendingMode ?? mode {
        case .system: effectiveSystemColorScheme == .dark
        case .light: false
        case .dark: true
        }
    }

    private var isAnimating: Bool {
        pendingMode != nil
    }

    var body: some View {
        let effectiveMode = pendingMode ?? mode
        let followSystem = effectiveMode == .system
        let darkTarget = displayedIsDark
        let mix = EclipseToggleMath.themeMix(progress)

        VStack(spacing: 10) {
            EclipseThemeToggleCanvas(
                progress: progress,
                isDarkTarget: darkTarget,
                followSystemActive: followSystem
            )
            .frame(width: EclipseToggleMath.trackWidth, height: EclipseToggleMath.trackHeight)
            .clipShape(Capsule())
            .contentShape(Capsule())
            .onTapGesture {
                let nextDark = !darkTarget
                let nextMode: AppearanceMode = nextDark ? .dark : .light
                animate(toDark: nextDark, commitMode: nextMode)
            }
            .gesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { value in
                        displayDriver.cancel()
                        isDragging = true
                        let start = dragStartProgress ?? progress
                        if dragStartProgress == nil {
                            dragStartProgress = start
                        }
                        let travel = EclipseToggleMath.trackWidth * (
                            EclipseToggleMath.thumbCenterDarkFraction - EclipseToggleMath.thumbCenterLightFraction
                        )
                        let deltaFraction = Double(value.translation.width / max(travel, 1))
                        let nextProgress = min(max(start + deltaFraction, 0), 1)
                        applyLiveProgress(nextProgress, fireTotalityHaptic: !reduceMotion)
                    }
                    .onEnded { value in
                        isDragging = false
                        dragStartProgress = nil
                        let velocityX = value.predictedEndTranslation.width - value.translation.width
                        let destDark = EclipseToggleMath.resolveDragSettleDark(
                            currentP: progress,
                            velocityX: velocityX
                        )
                        let nextMode: AppearanceMode = destDark ? .dark : .light
                        animate(toDark: destDark, commitMode: nextMode)
                    }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Dark theme")
            .accessibilityValue(accessibilityState(isDark: darkTarget, followSystem: followSystem))
            .accessibilityAddTraits(.isButton)
            .accessibilityAction {
                let nextDark = !darkTarget
                animate(toDark: nextDark, commitMode: nextDark ? .dark : .light)
            }

            followSystemChip(selected: followSystem, darkMix: mix) {
                if followSystem {
                    let keepMode: AppearanceMode = darkTarget ? .dark : .light
                    BunkMathHaptics.impact(.soft)
                    commitImmediately(keepMode, targetDark: darkTarget)
                } else {
                    let sysDark = effectiveSystemColorScheme == .dark
                    animate(toDark: sysDark, commitMode: .system)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .onAppear {
            let initialDark: Bool = switch mode {
            case .system: effectiveSystemColorScheme == .dark
            case .light: false
            case .dark: true
            }
            let initialProgress = initialDark ? 1.0 : 0.0
            progress = initialProgress
            lastCrossedDarkSide = initialDark
            onProgressChange?(initialProgress)
        }
        .onChange(of: mode) { _, newMode in
            guard !isDragging, !isAnimating else { return }
            let targetDark: Bool = switch newMode {
            case .system: effectiveSystemColorScheme == .dark
            case .light: false
            case .dark: true
            }
            if abs(progress - (targetDark ? 1.0 : 0.0)) > 0.001 {
                animate(toDark: targetDark, commitMode: nil)
            }
        }
        .onChange(of: effectiveSystemColorScheme) { _, newScheme in
            guard !isDragging, (pendingMode ?? mode) == .system else { return }
            animate(toDark: newScheme == .dark, commitMode: nil)
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase != .active {
                flushPendingTransition()
            }
        }
        .onDisappear {
            flushPendingTransition()
        }
    }

    private func accessibilityState(isDark: Bool, followSystem: Bool) -> String {
        switch (followSystem, isDark) {
        case (true, true): "Dark, following system"
        case (true, false): "Light, following system"
        case (false, true): "Dark"
        case (false, false): "Light"
        }
    }

    private func applyLiveProgress(_ nextProgress: Double, fireTotalityHaptic: Bool) {
        let clamped = min(max(nextProgress, 0.0), 1.0)
        progress = clamped
        onProgressChange?(clamped)

        guard fireTotalityHaptic else {
            lastCrossedDarkSide = clamped >= 0.5
            return
        }

        if let prevDark = lastCrossedDarkSide {
            // Tiny hysteresis deadband around 0.5 prevents double-buzzing when holding at totality.
            if !prevDark && clamped >= 0.504 {
                lastCrossedDarkSide = true
                BunkMathHaptics.impact(.rigid)
            } else if prevDark && clamped <= 0.496 {
                lastCrossedDarkSide = false
                BunkMathHaptics.impact(.rigid)
            }
        } else {
            lastCrossedDarkSide = clamped >= 0.5
        }
    }

    private func commitModeOnce(_ finalMode: AppearanceMode, targetProgress: Double) {
        progress = targetProgress
        lastCrossedDarkSide = targetProgress >= 0.5
        onProgressChange?(targetProgress)
        if mode != finalMode {
            mode = finalMode
        }
        onCommit?(finalMode)
    }

    private func flushPendingTransition() {
        displayDriver.cancel()
        if let modeToCommit = pendingMode {
            pendingMode = nil
            let destDark: Bool = switch modeToCommit {
            case .system: effectiveSystemColorScheme == .dark
            case .light: false
            case .dark: true
            }
            commitModeOnce(modeToCommit, targetProgress: destDark ? 1.0 : 0.0)
        } else if isDragging {
            isDragging = false
            dragStartProgress = nil
            let settledDark: Bool = switch mode {
            case .system: effectiveSystemColorScheme == .dark
            case .light: false
            case .dark: true
            }
            applyLiveProgress(settledDark ? 1.0 : 0.0, fireTotalityHaptic: false)
        }
    }

    private func commitImmediately(_ targetMode: AppearanceMode, targetDark: Bool) {
        displayDriver.cancel()
        pendingMode = nil
        commitModeOnce(targetMode, targetProgress: targetDark ? 1.0 : 0.0)
    }

    private func animate(toDark destDark: Bool, commitMode: AppearanceMode?) {
        displayDriver.cancel()
        pendingMode = commitMode

        let destP = destDark ? 1.0 : 0.0

        if abs(destP - progress) < 0.001 {
            if let finalMode = pendingMode {
                pendingMode = nil
                commitModeOnce(finalMode, targetProgress: destP)
            } else {
                applyLiveProgress(destP, fireTotalityHaptic: false)
            }
            BunkMathHaptics.impact(.soft)
            return
        }

        if reduceMotion {
            let finalMode = pendingMode
            pendingMode = nil
            withAnimation(BunkMathMotion.reduceMotionFade) {
                progress = destP
                lastCrossedDarkSide = destDark
                onProgressChange?(destP)
            }
            if let finalMode {
                if mode != finalMode {
                    mode = finalMode
                }
                onCommit?(finalMode)
            }
            BunkMathHaptics.impact(.soft)
            return
        }

        let startP = min(max(progress, 0), 1)
        let tStart = EclipseToggleMath.normalizedTimeForProgress(startP)
        let tEnd = destDark ? 1.0 : 0.0
        let duration = EclipseToggleMath.settleDuration(from: startP, to: destP)

        displayDriver.start(
            duration: duration,
            onFrame: { u in
                let t = tStart + (tEnd - tStart) * u
                let nextP = EclipseToggleMath.progressForNormalizedTime(t)
                applyLiveProgress(nextP, fireTotalityHaptic: true)
            },
            onComplete: {
                let finalMode = pendingMode
                pendingMode = nil
                if let finalMode {
                    commitModeOnce(finalMode, targetProgress: destP)
                } else {
                    applyLiveProgress(destP, fireTotalityHaptic: true)
                }
                BunkMathHaptics.impact(.soft)
            }
        )
    }

    private func followSystemChip(selected: Bool, darkMix: Double, action: @escaping () -> Void) -> some View {
        let fgMix = EclipseToggleMath.foregroundMix(darkMix)
        let ink = ObsidianGlassTokens.lerpColor(Color(hex: 0x111215), .white, fgMix)
        let muted = ObsidianGlassTokens.lerpColor(Color(hex: 0x636366), Color(hex: 0x989CA6), fgMix)
        let bg = selected
            ? ObsidianGlassTokens.lerpColor(Color(hex: 0x111215).opacity(0.08), Color.white.opacity(0.14), darkMix)
            : Color.clear
        let border = selected
            ? ObsidianGlassTokens.lerpColor(Color(hex: 0x111215).opacity(0.28), Color.white.opacity(0.34), darkMix)
            : ObsidianGlassTokens.lerpColor(Color(hex: 0xDDDDDD), Color.white.opacity(0.12), darkMix)

        return Button(action: action) {
            HStack(spacing: 6) {
                Circle()
                    .fill(selected ? ink : muted.opacity(0.5))
                    .frame(width: 6, height: 6)
                Text("Follow system")
                    .font(.system(size: 12, weight: selected ? .semibold : .medium))
                    .foregroundStyle(selected ? ink : muted)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(Capsule().fill(bg))
            .overlay(Capsule().strokeBorder(border, lineWidth: 1))
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Follow system appearance")
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}

// MARK: - Pure Canvas Liquid-Glass Solar Eclipse Renderer

private struct EclipseThemeToggleCanvas: View {
    let progress: Double
    let isDarkTarget: Bool
    let followSystemActive: Bool

    var body: some View {
        Canvas { context, size in
            let p = min(max(progress, 0), 1)
            let g = EclipseToggleMath.themeMix(p)
            let w = size.width
            let h = size.height
            let trackRadius = h * 0.5

            let thumbW = w * EclipseToggleMath.thumbWidthFraction
            let thumbH = h * EclipseToggleMath.thumbHeightFraction
            let thumbRadius = thumbH * 0.5
            let thumbCenterX = w * EclipseToggleMath.thumbCenterXFraction(p)
            let thumbCenterY = h * 0.5
            let thumbRect = CGRect(
                x: thumbCenterX - thumbW * 0.5,
                y: thumbCenterY - thumbH * 0.5,
                width: thumbW,
                height: thumbH
            )

            // 1. Recessed liquid-glass track
            drawTrack(in: &context, rect: CGRect(origin: .zero, size: size), radius: trackRadius, darkMix: g)

            // 2. Inactive hollow moon on right slot (fades 1 -> 0 across 0.00..0.30)
            let inactiveMoonAlpha = EclipseToggleMath.inactiveMoonAlpha(p)
            if inactiveMoonAlpha > 0.005 {
                let moonColor = ObsidianGlassTokens.lerpColor(Color(hex: 0x111215), .white, g)
                let moonCenter = CGPoint(x: w * EclipseToggleMath.thumbCenterDarkFraction, y: h * 0.5)
                let moonRadius = h * 0.128
                let moonPath = crescentMoonPath(
                    center: moonCenter,
                    radius: moonRadius,
                    occluderRadius: moonRadius * 0.85,
                    slideDistance: moonRadius * 0.50
                )
                context.stroke(
                    moonPath,
                    with: .color(moonColor.opacity(0.62 * inactiveMoonAlpha)),
                    lineWidth: 1.45
                )
            }

            // 3. Inactive hollow sun on left slot (fades 0 -> 0.65 across 0.65..0.90)
            let inactiveSunAlpha = EclipseToggleMath.inactiveSunAlpha(p)
            if inactiveSunAlpha > 0.005 {
                let sunColor = ObsidianGlassTokens.lerpColor(Color(hex: 0x111215), .white, g)
                    .opacity(inactiveSunAlpha)
                let sunCenter = CGPoint(x: w * EclipseToggleMath.thumbCenterLightFraction, y: h * 0.5)
                let coreR = h * 0.072
                context.stroke(
                    Path(ellipseIn: CGRect(x: sunCenter.x - coreR, y: sunCenter.y - coreR, width: coreR * 2, height: coreR * 2)),
                    with: .color(sunColor),
                    lineWidth: 1.35
                )
                drawEightSunRays(
                    in: &context,
                    center: sunCenter,
                    startR: coreR + h * 0.032,
                    endR: coreR + h * 0.084,
                    lineWidth: 1.35,
                    color: sunColor
                )
            }

            // 4. Monochrome silver-white corona glow behind thumb during totality (0.35..0.65)
            let coronaAlpha = EclipseToggleMath.totalityCoronaAlpha(p)
            if coronaAlpha > 0.005 {
                let coronaR = thumbW * 0.82
                let coronaCenter = CGPoint(x: thumbCenterX, y: thumbCenterY)
                context.fill(
                    Path(ellipseIn: CGRect(
                        x: coronaCenter.x - coronaR,
                        y: coronaCenter.y - coronaR,
                        width: coronaR * 2,
                        height: coronaR * 2
                    )),
                    with: .radialGradient(
                        Gradient(colors: [
                            Color.white.opacity(0.42 * coronaAlpha),
                            Color(hex: 0xE4E4E7).opacity(0.18 * coronaAlpha),
                            Color(hex: 0xC8C8CE).opacity(0.05 * coronaAlpha),
                            .clear
                        ]),
                        center: coronaCenter,
                        startRadius: 0,
                        endRadius: coronaR
                    )
                )
            }

            // 5. Raised liquid-glass thumb
            drawThumb(
                in: &context,
                rect: thumbRect,
                radius: thumbRadius,
                darkMix: g,
                totality: BunkMathPalette.totalityFactor(for: p),
                eclipseBackingAlpha: EclipseToggleMath.eclipseBackingAlpha(p)
            )

            // 6. Active morphing Sun -> Total Eclipse -> Diamond Ring -> Crescent Moon
            drawActiveCelestialIcon(
                in: &context,
                center: CGPoint(x: thumbCenterX, y: thumbCenterY),
                trackHeight: h,
                p: p
            )
        }
    }

    private func drawTrack(in context: inout GraphicsContext, rect: CGRect, radius: CGFloat, darkMix: Double) {
        let style = ObsidianGlassTokens.resolveTrack(darkMix: darkMix)
        let trackPath = Path(roundedRect: rect, cornerRadius: radius, style: .continuous)

        context.fill(
            trackPath,
            with: .linearGradient(
                Gradient(colors: [style.fillTop, style.fillMid, style.fillBottom]),
                startPoint: CGPoint(x: rect.midX, y: rect.minY),
                endPoint: CGPoint(x: rect.midX, y: rect.maxY)
            )
        )

        context.drawLayer { layer in
            layer.clip(to: trackPath)
            layer.fill(
                Path(CGRect(x: 0, y: 0, width: rect.width, height: rect.height * 0.30)),
                with: .linearGradient(
                    Gradient(colors: [style.innerTopShade, .clear]),
                    startPoint: .zero,
                    endPoint: CGPoint(x: 0, y: rect.height * 0.30)
                )
            )
            layer.fill(
                Path(CGRect(x: 0, y: rect.height * 0.72, width: rect.width, height: rect.height * 0.28)),
                with: .linearGradient(
                    Gradient(colors: [.clear, style.innerBottomGlow]),
                    startPoint: CGPoint(x: 0, y: rect.height * 0.72),
                    endPoint: CGPoint(x: 0, y: rect.height)
                )
            )
        }

        let inset = style.rimWidth * 0.5
        let rimPath = Path(
            roundedRect: rect.insetBy(dx: inset, dy: inset),
            cornerRadius: max(radius - inset, 0),
            style: .continuous
        )
        context.stroke(
            rimPath,
            with: .linearGradient(
                Gradient(colors: [style.rimTop, style.rimMid, style.rimBottom]),
                startPoint: CGPoint(x: rect.midX, y: rect.minY),
                endPoint: CGPoint(x: rect.midX, y: rect.maxY)
            ),
            lineWidth: style.rimWidth
        )
    }

    private func drawThumb(
        in context: inout GraphicsContext,
        rect: CGRect,
        radius: CGFloat,
        darkMix: Double,
        totality: Double,
        eclipseBackingAlpha: Double
    ) {
        let style = ObsidianGlassTokens.resolve(level: .control, darkMix: darkMix, totality: totality)
        let thumbPath = Path(roundedRect: rect, cornerRadius: radius, style: .continuous)

        // Grounded drop shadows
        context.fill(
            Path(roundedRect: rect.offsetBy(dx: 0, dy: style.shadowAmbientOffsetY), cornerRadius: radius, style: .continuous),
            with: .color(Color.black.opacity(style.shadowAmbientOpacity))
        )
        context.fill(
            Path(roundedRect: rect.offsetBy(dx: 0, dy: style.shadowKeyOffsetY), cornerRadius: radius, style: .continuous),
            with: .color(Color.black.opacity(style.shadowKeyOpacity))
        )

        // Body gradient
        context.fill(
            thumbPath,
            with: .linearGradient(
                Gradient(colors: [style.fillTop, style.fillMid, style.fillBottom]),
                startPoint: CGPoint(x: rect.midX, y: rect.minY),
                endPoint: CGPoint(x: rect.midX, y: rect.maxY)
            )
        )

        // Clipped sheen + eclipse legibility backing + lower bounce rim
        context.drawLayer { layer in
            layer.clip(to: thumbPath)
            let sheenCenter = CGPoint(x: rect.minX + rect.width * 0.36, y: rect.minY + rect.height * 0.14)
            let sheenR = rect.width * 0.72
            layer.fill(
                Path(ellipseIn: CGRect(x: sheenCenter.x - sheenR, y: sheenCenter.y - sheenR, width: sheenR * 2, height: sheenR * 2)),
                with: .radialGradient(
                    Gradient(colors: [style.sheenColor, .clear]),
                    center: sheenCenter,
                    startRadius: 0,
                    endRadius: sheenR
                )
            )

            if eclipseBackingAlpha > 0.005 {
                let bCenter = CGPoint(x: rect.midX, y: rect.midY)
                let bR = rect.height * 0.48
                layer.fill(
                    Path(ellipseIn: CGRect(x: bCenter.x - bR, y: bCenter.y - bR, width: bR * 2, height: bR * 2)),
                    with: .radialGradient(
                        Gradient(colors: [
                            Color(hex: 0x0A0B0E).opacity(0.78 * eclipseBackingAlpha),
                            Color(hex: 0x0A0B0E).opacity(0.42 * eclipseBackingAlpha),
                            .clear
                        ]),
                        center: bCenter,
                        startRadius: 0,
                        endRadius: bR
                    )
                )
            }

            layer.fill(
                Path(CGRect(x: rect.minX, y: rect.minY + rect.height * 0.76, width: rect.width, height: rect.height * 0.24)),
                with: .linearGradient(
                    Gradient(colors: [.clear, style.bottomGlowColor]),
                    startPoint: CGPoint(x: rect.midX, y: rect.minY + rect.height * 0.76),
                    endPoint: CGPoint(x: rect.midX, y: rect.maxY)
                )
            )
        }

        let inset = style.rimWidth * 0.5
        let rimPath = Path(
            roundedRect: rect.insetBy(dx: inset, dy: inset),
            cornerRadius: max(radius - inset, 0),
            style: .continuous
        )
        context.stroke(
            rimPath,
            with: .linearGradient(
                Gradient(colors: [style.rimTopLeft, style.rimMid, style.rimBottomRight]),
                startPoint: CGPoint(x: rect.midX, y: rect.minY),
                endPoint: CGPoint(x: rect.midX, y: rect.maxY)
            ),
            lineWidth: style.rimWidth
        )
    }

    private func drawActiveCelestialIcon(
        in context: inout GraphicsContext,
        center: CGPoint,
        trackHeight: CGFloat,
        p: Double
    ) {
        let eclipseRadius = trackHeight * (EclipseToggleMath.eclipseDiameterHeightFraction * 0.5)
        let baseCoreRadius = eclipseRadius / CGFloat(EclipseToggleMath.sunMaxScale)
        let sunScale = CGFloat(EclipseToggleMath.activeSunScale(p))
        let coreRadius = baseCoreRadius * sunScale
        let rimWidth = EclipseToggleMath.eclipseRimWidth

        // A. Sun rays (0.00..0.50)
        let rayFactor = CGFloat(EclipseToggleMath.rayLengthFactor(p))
        if rayFactor > 0.005 {
            let rayColor = ObsidianGlassTokens.lerpColor(Color(hex: 0x111215), .white, EclipseToggleMath.sunRayWhiteMix(p))
            let scaleNorm = Double((sunScale - 1.0) / 0.28)
            let rayStroke = max(2.1 * CGFloat(1.0 + 0.12 * min(max(scaleNorm, 0), 1)), 1.0)
            let rayGap = trackHeight * 0.036 * sunScale
            let rayLength = trackHeight * 0.056 * sunScale * rayFactor
            drawEightSunRays(
                in: &context,
                center: center,
                startR: coreRadius + rayGap,
                endR: coreRadius + rayGap + rayLength,
                lineWidth: rayStroke,
                color: rayColor
            )
        }

        // B. Dark sun core -> total eclipse ring -> crescent moon
        if p <= 0.50 {
            context.fill(
                Path(ellipseIn: CGRect(
                    x: center.x - coreRadius,
                    y: center.y - coreRadius,
                    width: coreRadius * 2,
                    height: coreRadius * 2
                )),
                with: .color(Color(hex: 0x111215))
            )
            let ringMix = EclipseToggleMath.eclipseRingMix(p)
            if ringMix > 0.005 {
                let ringR = max(eclipseRadius - rimWidth * 0.5, 1.0)
                context.stroke(
                    Path(ellipseIn: CGRect(
                        x: center.x - ringR,
                        y: center.y - ringR,
                        width: ringR * 2,
                        height: ringR * 2
                    )),
                    with: .color(Color.white.opacity(ringMix)),
                    lineWidth: rimWidth
                )
            }
        } else {
            let morph = CGFloat(EclipseToggleMath.crescentMorph(p))
            let occRadius = max((eclipseRadius - rimWidth) + ((eclipseRadius * 0.85) - (eclipseRadius - rimWidth)) * morph, 0.5)
            let slide = eclipseRadius * 0.50 * morph
            let moonPath = crescentMoonPath(
                center: center,
                radius: eclipseRadius,
                occluderRadius: occRadius,
                slideDistance: slide
            )
            context.fill(moonPath, with: .color(.white))
        }

        // C. Diamond-ring glint bead & faint halo at ~1:30 o'clock (0.45..0.55)
        let glint = EclipseToggleMath.glintAlpha(p)
        if glint > 0.005 {
            let angleRad = -42.0 * (.pi / 180.0)
            let rimMid = eclipseRadius - rimWidth * 0.5
            let gCenter = CGPoint(
                x: center.x + CGFloat(cos(angleRad)) * rimMid,
                y: center.y + CGFloat(sin(angleRad)) * rimMid
            )
            let haloR: CGFloat = 6.5
            context.fill(
                Path(ellipseIn: CGRect(x: gCenter.x - haloR, y: gCenter.y - haloR, width: haloR * 2, height: haloR * 2)),
                with: .radialGradient(
                    Gradient(colors: [
                        Color.white.opacity(0.42 * glint),
                        Color.white.opacity(0.12 * glint),
                        .clear
                    ]),
                    center: gCenter,
                    startRadius: 0,
                    endRadius: haloR
                )
            )
            let beadR: CGFloat = 1.9
            context.fill(
                Path(ellipseIn: CGRect(x: gCenter.x - beadR, y: gCenter.y - beadR, width: beadR * 2, height: beadR * 2)),
                with: .color(Color.white.opacity(0.96 * glint))
            )
            let arm: CGFloat = 3.8 * CGFloat(0.6 + 0.4 * glint)
            var hLine = Path()
            hLine.move(to: CGPoint(x: gCenter.x - arm, y: gCenter.y))
            hLine.addLine(to: CGPoint(x: gCenter.x + arm, y: gCenter.y))
            var vLine = Path()
            vLine.move(to: CGPoint(x: gCenter.x, y: gCenter.y - arm))
            vLine.addLine(to: CGPoint(x: gCenter.x, y: gCenter.y + arm))
            context.stroke(hLine, with: .color(Color.white.opacity(0.55 * glint)), style: StrokeStyle(lineWidth: 0.75, lineCap: .round))
            context.stroke(vLine, with: .color(Color.white.opacity(0.55 * glint)), style: StrokeStyle(lineWidth: 0.75, lineCap: .round))
        }
    }
}

// MARK: - Shared Geometry Helpers

private func drawEightSunRays(
    in context: inout GraphicsContext,
    center: CGPoint,
    startR: CGFloat,
    endR: CGFloat,
    lineWidth: CGFloat,
    color: Color
) {
    let style = StrokeStyle(lineWidth: lineWidth, lineCap: .round)
    for i in 0..<8 {
        let angle = Double(i) * (.pi / 4.0)
        let dx = CGFloat(cos(angle))
        let dy = CGFloat(sin(angle))
        var ray = Path()
        ray.move(to: CGPoint(x: center.x + dx * startR, y: center.y + dy * startR))
        ray.addLine(to: CGPoint(x: center.x + dx * endR, y: center.y + dy * endR))
        context.stroke(ray, with: .color(color), style: style)
    }
}

private func crescentMoonPath(
    center: CGPoint,
    radius: CGFloat,
    occluderRadius: CGFloat,
    slideDistance: CGFloat
) -> Path {
    let angleRad = -42.0 * (.pi / 180.0)
    let occCenter = CGPoint(
        x: center.x + CGFloat(cos(angleRad)) * slideDistance,
        y: center.y + CGFloat(sin(angleRad)) * slideDistance
    )
    let outer = Path(ellipseIn: CGRect(
        x: center.x - radius,
        y: center.y - radius,
        width: radius * 2,
        height: radius * 2
    ))
    let occluder = Path(ellipseIn: CGRect(
        x: occCenter.x - occluderRadius,
        y: occCenter.y - occluderRadius,
        width: occluderRadius * 2,
        height: occluderRadius * 2
    ))
    return outer.subtracting(occluder)
}
