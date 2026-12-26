import CoreGraphics
import SwiftUI
import XCTest
@testable import BunkMath

final class MotionMathTests: XCTestCase {
    func testVelocityTiltAngleClampsAndInvertsDirection() {
        XCTAssertEqual(BunkMathMotionMath.tiltAngleDegrees(forVelocity: 0), 0, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.tiltAngleDegrees(forVelocity: 1.0), -14, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.tiltAngleDegrees(forVelocity: -1.0), 14, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.tiltAngleDegrees(forVelocity: 10.0), -25, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.tiltAngleDegrees(forVelocity: -10.0), 25, accuracy: 0.001)
    }

    func testSmoothVelocityUsesExpectedWeights() {
        let smoothed = BunkMathMotionMath.smoothVelocity(previous: 1.0, raw: 2.0)
        XCTAssertEqual(smoothed, 1.3, accuracy: 0.0001)
    }

    func testSliderValueMapsAndClampsBounds() {
        XCTAssertEqual(
            BunkMathMotionMath.sliderValue(xPosition: -50, trackWidth: 222, thumbRadius: 11, range: 1...100),
            1
        )
        XCTAssertEqual(
            BunkMathMotionMath.sliderValue(xPosition: 300, trackWidth: 222, thumbRadius: 11, range: 1...100),
            100
        )
        XCTAssertEqual(
            BunkMathMotionMath.sliderValue(xPosition: 111, trackWidth: 222, thumbRadius: 11, range: 1...100),
            51
        )
    }

    func testHoldToConfirmProgressAndDrainDuration() {
        XCTAssertEqual(BunkMathMotionMath.holdProgressFraction(elapsedMs: -10, holdDurationMs: 1000), 0)
        XCTAssertEqual(BunkMathMotionMath.holdProgressFraction(elapsedMs: 500, holdDurationMs: 1000), 0.5, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.holdProgressFraction(elapsedMs: 1500, holdDurationMs: 1000), 1.0)
        XCTAssertEqual(BunkMathMotionMath.holdProgressFraction(elapsedMs: 100, holdDurationMs: 0), 1.0)

        XCTAssertEqual(BunkMathMotionMath.holdDrainDuration(currentProgress: 0), 0)
        XCTAssertEqual(BunkMathMotionMath.holdDrainDuration(currentProgress: 0.05, baseDrainDurationMs: 300), 0.045, accuracy: 0.001)
        XCTAssertEqual(BunkMathMotionMath.holdDrainDuration(currentProgress: 1.0, baseDrainDurationMs: 300), 0.30, accuracy: 0.001)
    }

    func testSquashStretchAndThumbRectStayWithinBounds() {
        XCTAssertEqual(
            BunkMathMotionMath.squashStretchFactor(progress: 0.5, velocity: 2, pressPreStretch: 1, reduceMotion: true),
            0
        )
        let midStretch = BunkMathMotionMath.squashStretchFactor(progress: 0.5, velocity: 0, pressPreStretch: 0, reduceMotion: false)
        XCTAssertEqual(midStretch, 0.85, accuracy: 0.001)

        let leftRect = BunkMathMotionMath.squashThumbRect(progress: 0, trackInnerWidth: 44, trackInnerHeight: 24, stretchFactor: 0.85)
        XCTAssertEqual(leftRect.minX, 0, accuracy: 0.001)
        let rightRect = BunkMathMotionMath.squashThumbRect(progress: 1, trackInnerWidth: 44, trackInnerHeight: 24, stretchFactor: 0.85)
        XCTAssertEqual(rightRect.maxX, 44, accuracy: 0.001)
    }

    func testLiquidWaveAmplitudeSettlesAtFull() {
        let midWave = BunkMathMotionMath.liquidWaveOffset(normalizedX: 0.25, fillLevel: 0.5, phase: 0, height: 24)
        XCTAssertNotEqual(midWave, 0)
        let fullWave = BunkMathMotionMath.liquidWaveOffset(normalizedX: 0.25, fillLevel: 1.0, phase: 0, height: 24)
        XCTAssertEqual(fullWave, 0, accuracy: 0.0001)
    }

    func testMagneticOffsetsClampAndSplitParallax() {
        let offsets = BunkMathMotionMath.magneticOffsets(delta: CGSize(width: 500, height: -500), maxDisplacement: 18)
        XCTAssertEqual(offsets.container.width, 54 * 0.20, accuracy: 0.001)
        XCTAssertEqual(offsets.container.height, -54 * 0.20, accuracy: 0.001)
        XCTAssertEqual(offsets.inner.width, 54 * 0.15, accuracy: 0.001)
        XCTAssertEqual(offsets.inner.height, -54 * 0.15, accuracy: 0.001)
    }

    func testPaletteInterpolationMatchesEndpointsAndStaysLegibleAtTotality() {
        let light = BunkMathPalette.interpolated(progress: 0.0)
        XCTAssertFalse(light.isDark)
        XCTAssertEqual(light.totality, 0.0, accuracy: 0.0001)
        XCTAssertEqual(light.canvasRGBA, BunkMathPalette.light.canvasRGBA)
        XCTAssertEqual(light.textPrimaryRGBA, BunkMathPalette.light.textPrimaryRGBA)
        XCTAssertEqual(light.borderHighlightRGBA, BunkMathPalette.light.borderHighlightRGBA)

        let dark = BunkMathPalette.interpolated(progress: 1.0)
        XCTAssertTrue(dark.isDark)
        XCTAssertEqual(dark.totality, 0.0, accuracy: 0.0001)
        XCTAssertEqual(dark.canvasRGBA, BunkMathPalette.dark.canvasRGBA)
        XCTAssertEqual(dark.textPrimaryRGBA, BunkMathPalette.dark.textPrimaryRGBA)
        XCTAssertEqual(dark.borderHighlightRGBA, BunkMathPalette.dark.borderHighlightRGBA)

        let totality = BunkMathPalette.interpolated(progress: 0.5)
        XCTAssertTrue(totality.isDark)
        XCTAssertEqual(totality.totality, 1.0, accuracy: 0.0001)
        // Canvas lands near cool graphite #1E2026 rather than 50% grey mud.
        XCTAssertEqual(totality.canvasRGBA.r, Double(0x1E) / 255.0, accuracy: 0.01)
        XCTAssertEqual(totality.canvasRGBA.g, Double(0x20) / 255.0, accuracy: 0.01)
        XCTAssertEqual(totality.canvasRGBA.b, Double(0x26) / 255.0, accuracy: 0.01)
        // Primary & muted ink retain high WCAG contrast at totality.
        XCTAssertGreaterThanOrEqual(totality.textPrimaryRGBA.contrastRatio(with: totality.canvasRGBA), 12.0)
        XCTAssertGreaterThanOrEqual(totality.textMutedRGBA.contrastRatio(with: totality.canvasRGBA), 4.5)
        // Corona rim boost is strictly monochrome and stronger than both endpoints.
        XCTAssertEqual(totality.borderHighlightRGBA.r, totality.borderHighlightRGBA.g, accuracy: 0.0001)
        XCTAssertEqual(totality.borderHighlightRGBA.g, totality.borderHighlightRGBA.b, accuracy: 0.0001)
        XCTAssertGreaterThan(totality.borderHighlightRGBA.a, light.borderHighlightRGBA.a)
        XCTAssertGreaterThan(totality.borderHighlightRGBA.a, dark.borderHighlightRGBA.a)
        // Out-of-bounds progress clamps safely.
        XCTAssertEqual(BunkMathPalette.interpolated(progress: -0.5).canvasRGBA, light.canvasRGBA)
        XCTAssertEqual(BunkMathPalette.interpolated(progress: 1.5).canvasRGBA, dark.canvasRGBA)
        // Toggle duration matches cinematic 1.15s spec and eclipse-dwell curve is monotonic & slower at 0.5.
        XCTAssertEqual(EclipseToggleMath.toggleDurationSeconds, 1.15, accuracy: 0.001)
        XCTAssertEqual(EclipseToggleMath.settleDuration(from: 0.0, to: 1.0), 1.15, accuracy: 0.001)
        XCTAssertEqual(EclipseToggleMath.settleDuration(from: 0.9, to: 1.0), 0.30, accuracy: 0.001)
        XCTAssertEqual(EclipseToggleMath.settleDuration(from: 0.2, to: 1.0), 0.92, accuracy: 0.001)
        XCTAssertEqual(EclipseToggleMath.progressForNormalizedTime(0.0), 0.0, accuracy: 0.0001)
        XCTAssertEqual(EclipseToggleMath.progressForNormalizedTime(0.5), 0.5, accuracy: 0.0001)
        XCTAssertEqual(EclipseToggleMath.progressForNormalizedTime(1.0), 1.0, accuracy: 0.0001)
        var prevP = -1.0
        for step in 0...100 {
            let p = EclipseToggleMath.progressForNormalizedTime(Double(step) / 100.0)
            XCTAssertGreaterThan(p, prevP - 0.000001)
            prevP = p
        }
        // Slower near totality (0.45..0.55) than mid-approach (0.20..0.30).
        let midApproachDelta = EclipseToggleMath.progressForNormalizedTime(0.30) - EclipseToggleMath.progressForNormalizedTime(0.20)
        let totalityDelta = EclipseToggleMath.progressForNormalizedTime(0.55) - EclipseToggleMath.progressForNormalizedTime(0.45)
        XCTAssertLessThan(totalityDelta, midApproachDelta)
    }

    func testThemeManagerVisualProgressScrubbingDoesNotPersistUntilCommit() {
        let suiteName = "io.github.ksvxydv.bunkmath.tests.\(UUID().uuidString)"
        guard let defaults = UserDefaults(suiteName: suiteName) else {
            return XCTFail("Could not create test UserDefaults suite")
        }
        defer { defaults.removePersistentDomain(forName: suiteName) }

        MainActor.assumeIsolated {
            let manager = ThemeManager(defaults: defaults, systemColorScheme: .light)
            XCTAssertEqual(manager.visualProgress, 0.0, accuracy: 0.0001)
            XCTAssertEqual(manager.effectiveColorScheme, .light)

            // Scrubbing updates visualProgress and effectiveColorScheme without writing UserDefaults.
            manager.visualProgress = 0.49
            XCTAssertEqual(manager.effectiveColorScheme, .light)
            XCTAssertNil(defaults.string(forKey: ThemeManager.storageKey))

            manager.visualProgress = 0.5
            XCTAssertEqual(manager.effectiveColorScheme, .dark)
            XCTAssertEqual(manager.totality, 1.0, accuracy: 0.0001)
            XCTAssertNil(defaults.string(forKey: ThemeManager.storageKey))

            // Committing writes persisted mode once.
            manager.commitMode(.dark, settledProgress: 1.0)
            XCTAssertEqual(manager.mode, .dark)
            XCTAssertEqual(manager.visualProgress, 1.0, accuracy: 0.0001)
            XCTAssertEqual(defaults.string(forKey: ThemeManager.storageKey), AppearanceMode.dark.rawValue)
        }
    }
}
