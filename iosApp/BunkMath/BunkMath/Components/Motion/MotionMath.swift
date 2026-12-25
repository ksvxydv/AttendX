import SwiftUI
import UIKit

/// Pure-Swift motion math helpers mirrored from Android's Compose motion components.
/// Kept free of SwiftUI runtime state so every calculation is deterministically unit-testable.
enum BunkMathMotionMath {
    // MARK: - VelocityTiltSlider

    /// Smooths horizontal drag velocity (`pt/ms`) with exponential moving average matching Android (`0.7 / 0.3`).
    static func smoothVelocity(previous: CGFloat, raw: CGFloat) -> CGFloat {
        0.7 * previous + 0.3 * raw
    }

    /// Maps smoothed drag velocity (`pt/ms`) to bubble tilt angle in degrees, clamped to `[-25, 25]`.
    static func tiltAngleDegrees(forVelocity velocity: CGFloat, maxAngle: CGFloat = 25) -> CGFloat {
        let clampedLimit = abs(maxAngle)
        return min(max(-velocity * 14, -clampedLimit), clampedLimit)
    }

    /// Converts a pointer X coordinate along a slider track to a clamped integer value in `range`.
    static func sliderValue(
        xPosition: CGFloat,
        trackWidth: CGFloat,
        thumbRadius: CGFloat,
        range: ClosedRange<Int>
    ) -> Int {
        let usable = max(trackWidth - thumbRadius * 2, 1)
        let fraction = min(max((xPosition - thumbRadius) / usable, 0), 1)
        let span = CGFloat(max(range.upperBound - range.lowerBound, 1))
        let rounded = Int((CGFloat(range.lowerBound) + fraction * span).rounded())
        return min(max(rounded, range.lowerBound), range.upperBound)
    }

    // MARK: - HoldToConfirmButton

    /// Advances normalized hold progress `[0, 1]` given elapsed hold time and duration.
    static func holdProgressFraction(elapsedMs: Double, holdDurationMs: Double) -> Double {
        guard holdDurationMs > 0 else { return elapsedMs > 0 ? 1 : 0 }
        return min(max(elapsedMs / holdDurationMs, 0), 1)
    }

    /// Proportional drain duration (in seconds) when user releases early.
    static func holdDrainDuration(currentProgress: Double, baseDrainDurationMs: Double = 300) -> Double {
        let clamped = min(max(currentProgress, 0), 1)
        guard clamped > 0 else { return 0 }
        return max(baseDrainDurationMs * clamped, 45) / 1000.0
    }

    // MARK: - SquashSwitch

    /// Computes horizontal capsule stretch factor `[0, 1]` from travel progress, velocity, and press state.
    static func squashStretchFactor(
        progress: CGFloat,
        velocity: CGFloat = 0,
        pressPreStretch: CGFloat = 0,
        reduceMotion: Bool = false
    ) -> CGFloat {
        guard !reduceMotion else { return 0 }
        let p = min(max(progress, 0), 1)
        let flightCurve = min(max(4 * p * (1 - p), 0), 1)
        let velocityStretch = min(max(abs(velocity) * 0.22, 0), 1)
        return min(max(max(flightCurve * 0.85, max(velocityStretch, pressPreStretch * 0.30)), 0), 1)
    }

    /// Computes the thumb rectangle inside the padded track so it stretches inward without clipping.
    static func squashThumbRect(
        progress: CGFloat,
        trackInnerWidth: CGFloat,
        trackInnerHeight: CGFloat,
        thumbBaseSize: CGFloat = 24,
        maxExtraWidth: CGFloat = 10,
        stretchFactor: CGFloat
    ) -> CGRect {
        let p = min(max(progress, 0), 1)
        let s = min(max(stretchFactor, 0), 1)
        let extraWidth = maxExtraWidth * s
        let width = thumbBaseSize + extraWidth
        let height = thumbBaseSize - (extraWidth * 0.22)
        let travelSpan = max(trackInnerWidth - thumbBaseSize, 0)
        let left = (p * travelSpan) - (p * extraWidth)
        let top = (trackInnerHeight - height) / 2
        return CGRect(x: left, y: top, width: width, height: height)
    }

    // MARK: - LiquidHeartButton

    /// Computes sinusoidal wave surface Y offset for the liquid heart fill.
    /// Amplitude peaks mid-fill and settles smoothly to `0` at `level == 1`.
    static func liquidWaveOffset(
        normalizedX: CGFloat,
        fillLevel: CGFloat,
        phase: CGFloat,
        height: CGFloat
    ) -> CGFloat {
        let level = min(max(fillLevel, 0), 1)
        let amplitude = (height * 0.10) * (1 - level * 0.85) * sin(level * .pi)
        return amplitude * sin(normalizedX * (2.2 * .pi) + phase)
    }

    // MARK: - MagneticContainer

    /// Clamps fine-pointer hover displacement and returns `(containerOffset, innerParallaxOffset)`.
    static func magneticOffsets(
        delta: CGSize,
        maxDisplacement: CGFloat = 18
    ) -> (container: CGSize, inner: CGSize) {
        let cap = maxDisplacement * 3
        let clampedX = min(max(delta.width, -cap), cap)
        let clampedY = min(max(delta.height, -cap), cap)
        return (
            container: CGSize(width: clampedX * 0.20, height: clampedY * 0.20),
            inner: CGSize(width: clampedX * 0.15, height: clampedY * 0.15)
        )
    }
}

/// Shared spring presets matching Android's stiffness/damping ratios.
enum BunkMathMotion {
    static let glidingFast = Animation.spring(response: 0.28, dampingFraction: 0.72)
    static let glidingCatchUp = Animation.spring(response: 0.37, dampingFraction: 0.80)
    static let squashSpring = Animation.spring(response: 0.28, dampingFraction: 0.67)
    static let tiltSpring = Animation.spring(response: 0.36, dampingFraction: 0.56)
    static let popSpring = Animation.spring(response: 0.25, dampingFraction: 0.45)
    static let settleSpring = Animation.spring(response: 0.30, dampingFraction: 0.60)
    static let pressSpring = Animation.spring(response: 0.24, dampingFraction: 0.70)
    static let pulseSpring = Animation.spring(response: 0.30, dampingFraction: 0.55)
    static let revealEase = Animation.timingCurve(0.22, 1.0, 0.36, 1.0, duration: 0.31)
    static let morphEase = Animation.timingCurve(0.22, 1.0, 0.36, 1.0, duration: 0.26)
    static let menuEnterEase = Animation.timingCurve(0.16, 1.0, 0.30, 1.0, duration: 0.20)
    static let reduceMotionFade = Animation.easeInOut(duration: 0.15)
}

/// Subtle UIKit haptic wrappers safe to invoke from main-actor SwiftUI controls.
@MainActor
enum BunkMathHaptics {
    static func impact(_ style: UIImpactFeedbackGenerator.FeedbackStyle = .light) {
        let generator = UIImpactFeedbackGenerator(style: style)
        generator.impactOccurred()
    }

    static func selection() {
        let generator = UISelectionFeedbackGenerator()
        generator.selectionChanged()
    }

    static func notification(_ type: UINotificationFeedbackGenerator.FeedbackType) {
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(type)
    }
}
