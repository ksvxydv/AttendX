import CoreGraphics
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
}
