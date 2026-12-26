import SwiftUI

/// Custom integer slider with a floating value bubble anchored above the thumb that
/// tilts opposite to drag velocity (`[-25°, 25°]`) and springs upright when paused or released.
/// Mirrors Android `VelocityTiltSlider` and honors `accessibilityReduceMotion`.
struct VelocityTiltSlider: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding var value: Int
    var range: ClosedRange<Int> = 1...100
    var formatter: (Int) -> String = { "\($0)%" }

    @State private var isDragging = false
    @State private var targetTiltDegrees: CGFloat = 0
    @State private var previousX: CGFloat?
    @State private var previousTimestamp: TimeInterval?
    @State private var smoothedVelocity: CGFloat = 0
    @State private var settleTask: Task<Void, Never>?

    private let thumbRadius: CGFloat = 11
    private let trackHeight: CGFloat = 6

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let activeColor = palette.textPrimary
        let inactiveColor = palette.isDark ? Color(hex: 0x23252E) : Color(hex: 0xE0E2E8)
        let thumbColor = palette.isDark ? Color.white : palette.textPrimary
        let bubbleBg = palette.isDark ? Color(hex: 0xF5F5F7) : palette.textPrimary
        let bubbleFg = palette.isDark ? Color(hex: 0x090A0C) : Color.white

        let span = CGFloat(max(range.upperBound - range.lowerBound, 1))
        let fraction = min(max(CGFloat(value - range.lowerBound) / span, 0), 1)

        GeometryReader { proxy in
            let width = proxy.size.width
            let usableWidth = max(width - thumbRadius * 2, 0)
            let thumbCenterX = thumbRadius + fraction * usableWidth
            let activeWidth = max(0, usableWidth * fraction)

            ZStack(alignment: .leading) {
                // Inactive track
                Capsule()
                    .fill(inactiveColor)
                    .frame(width: usableWidth, height: trackHeight)
                    .offset(x: thumbRadius)

                // Active track
                if activeWidth > 0 {
                    Capsule()
                        .fill(activeColor)
                        .frame(width: activeWidth, height: trackHeight)
                        .offset(x: thumbRadius)
                }

                // Drag halo
                if isDragging {
                    Circle()
                        .fill(activeColor.opacity(0.22))
                        .frame(width: (thumbRadius + 5) * 2, height: (thumbRadius + 5) * 2)
                        .position(x: thumbCenterX, y: proxy.size.height / 2)
                }

                // Thumb
                Circle()
                    .fill(thumbColor)
                    .frame(width: thumbRadius * 2, height: thumbRadius * 2)
                    .overlay {
                        if !palette.isDark {
                            Circle()
                                .fill(Color.white)
                                .frame(width: thumbRadius * 0.84, height: thumbRadius * 0.84)
                        }
                    }
                    .shadow(color: palette.isDark ? .clear : Color.black.opacity(0.15), radius: 2, y: 1)
                    .position(x: thumbCenterX, y: proxy.size.height / 2)

                // Velocity-tilted floating tooltip bubble
                if isDragging {
                    VStack(spacing: 0) {
                        Text(formatter(value))
                            .bunkMathTextStyle(BunkMathMetricText.code)
                            .foregroundStyle(bubbleFg)
                            .frame(width: 48, height: 28)
                            .background(
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .fill(bubbleBg)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .strokeBorder(palette.border, lineWidth: 1)
                            )

                        BubbleStemTriangle()
                            .fill(bubbleBg)
                            .frame(width: 10, height: 5)
                    }
                    .rotationEffect(
                        .degrees(reduceMotion ? 0 : Double(targetTiltDegrees)),
                        anchor: .bottom
                    )
                    .animation(reduceMotion ? .none : BunkMathMotion.tiltSpring, value: targetTiltDegrees)
                    .position(x: thumbCenterX, y: -12)
                    .transition(.opacity.combined(with: .scale(scale: 0.85, anchor: .bottom)))
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { gesture in
                        let now = CACurrentMediaTime()
                        if !isDragging {
                            BunkMathHaptics.selection()
                            withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : BunkMathMotion.glidingFast) {
                                isDragging = true
                            }
                            previousX = gesture.location.x
                            previousTimestamp = now
                            smoothedVelocity = 0
                            targetTiltDegrees = 0
                        } else if let prevX = previousX, let prevT = previousTimestamp {
                            let dtMs = max((now - prevT) * 1000.0, 1.0)
                            let dx = gesture.location.x - prevX
                            let rawV = dx / CGFloat(dtMs)
                            smoothedVelocity = BunkMathMotionMath.smoothVelocity(previous: smoothedVelocity, raw: rawV)
                            targetTiltDegrees = BunkMathMotionMath.tiltAngleDegrees(forVelocity: smoothedVelocity)
                            previousX = gesture.location.x
                            previousTimestamp = now
                            scheduleSettle()
                        }

                        let updated = BunkMathMotionMath.sliderValue(
                            xPosition: gesture.location.x,
                            trackWidth: width,
                            thumbRadius: thumbRadius,
                            range: range
                        )
                        if updated != value {
                            value = updated
                            BunkMathHaptics.selection()
                        }
                    }
                    .onEnded { _ in
                        settleTask?.cancel()
                        previousX = nil
                        previousTimestamp = nil
                        smoothedVelocity = 0
                        targetTiltDegrees = 0
                        withAnimation(.easeOut(duration: 0.14)) {
                            isDragging = false
                        }
                    }
            )
        }
        .frame(height: 36)
        .onDisappear {
            settleTask?.cancel()
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Target percentage")
        .accessibilityValue(formatter(value))
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: value = min(range.upperBound, value + 1)
            case .decrement: value = max(range.lowerBound, value - 1)
            default: break
            }
        }
    }

    private func scheduleSettle() {
        settleTask?.cancel()
        settleTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 55_000_000)
            guard !Task.isCancelled else { return }
            targetTiltDegrees = 0
        }
    }
}

private struct BubbleStemTriangle: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        path.closeSubpath()
        return path
    }
}
