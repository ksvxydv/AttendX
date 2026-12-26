import SwiftUI

/// Outlined heart button that fills from bottom to top like liquid with a sinusoidal sloshing
/// wave surface that settles flat full, topped by a crisp heart outline stroke.
/// Mirrors Android `LiquidHeartButton` and respects `accessibilityReduceMotion`.
struct LiquidHeartButton: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let isLiked: Bool
    var iconSize: CGFloat = 20
    var liquidColor: Color = Color(hex: 0xFF3B5C)
    var accessibilityLabelText: String? = nil
    let onToggle: () -> Void

    @State private var fillLevel: CGFloat = 0
    @State private var wavePhase: CGFloat = 0
    @State private var popScale: CGFloat = 1
    @State private var hasAppeared = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let outlineColor = isLiked ? liquidColor : palette.textMuted
        let label = accessibilityLabelText ?? (isLiked ? "Remove from priority subjects" : "Pin as priority subject")

        Button {
            if !isLiked {
                BunkMathHaptics.impact(.soft)
            } else {
                BunkMathHaptics.selection()
            }
            onToggle()
        } label: {
            Canvas { context, size in
                let heartPath = HeartVectorShape.buildPath(in: CGRect(origin: .zero, size: size))
                let level = min(max(fillLevel, 0), 1)

                if level > 0.005 {
                    var fillContext = context
                    fillContext.clip(to: heartPath)
                    if reduceMotion || level >= 0.995 {
                        fillContext.fill(
                            Path(CGRect(origin: .zero, size: size)),
                            with: .color(liquidColor.opacity(reduceMotion ? Double(level) : 1.0))
                        )
                    } else {
                        let baseHeightY = size.height * (1 - level)
                        var wavePath = Path()
                        wavePath.move(to: CGPoint(x: 0, y: size.height + 4))
                        wavePath.addLine(to: CGPoint(x: 0, y: baseHeightY))
                        let steps = 20
                        for i in 0...steps {
                            let nx = CGFloat(i) / CGFloat(steps)
                            let x = size.width * nx
                            let yOffset = BunkMathMotionMath.liquidWaveOffset(
                                normalizedX: nx,
                                fillLevel: level,
                                phase: wavePhase,
                                height: size.height
                            )
                            wavePath.addLine(to: CGPoint(x: x, y: baseHeightY + yOffset))
                        }
                        wavePath.addLine(to: CGPoint(x: size.width, y: size.height + 4))
                        wavePath.closeSubpath()
                        fillContext.fill(wavePath, with: .color(liquidColor))
                    }
                }

                context.stroke(
                    heartPath,
                    with: .color(outlineColor),
                    style: StrokeStyle(lineWidth: 1.65, lineCap: .round, lineJoin: .round)
                )
            }
            .frame(width: iconSize, height: iconSize)
            .scaleEffect(popScale)
            .frame(width: 36, height: 36)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(isLiked ? [.isSelected] : [])
        .onAppear {
            fillLevel = isLiked ? 1 : 0
            hasAppeared = true
        }
        .onChange(of: isLiked) { _, liked in
            guard hasAppeared else { return }
            if reduceMotion {
                popScale = 1
                withAnimation(BunkMathMotion.reduceMotionFade) {
                    fillLevel = liked ? 1 : 0
                }
                return
            }

            if liked {
                wavePhase = 0
                withAnimation(.linear(duration: 0.72)) {
                    wavePhase = 4 * .pi
                }
                withAnimation(.easeInOut(duration: 0.68)) {
                    fillLevel = 1
                }
                withAnimation(BunkMathMotion.popSpring) {
                    popScale = 1.16
                }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.16) {
                    withAnimation(BunkMathMotion.settleSpring) {
                        popScale = 1.0
                    }
                }
            } else {
                withAnimation(.easeOut(duration: 0.09)) {
                    popScale = 0.92
                }
                withAnimation(.easeInOut(duration: 0.20)) {
                    fillLevel = 0
                }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.09) {
                    withAnimation(BunkMathMotion.settleSpring) {
                        popScale = 1.0
                    }
                }
            }
        }
    }
}

private enum HeartVectorShape {
    static func buildPath(in rect: CGRect) -> Path {
        let sx = rect.width / 24.0
        let sy = rect.height / 24.0
        var path = Path()
        path.move(to: CGPoint(x: 12 * sx, y: 20.6 * sy))
        path.addCurve(
            to: CGPoint(x: 2.6 * sx, y: 9.7 * sy),
            control1: CGPoint(x: 11.7 * sx, y: 20.6 * sy),
            control2: CGPoint(x: 4.2 * sx, y: 15.2 * sy)
        )
        path.addCurve(
            to: CGPoint(x: 7.2 * sx, y: 3.2 * sy),
            control1: CGPoint(x: 1.6 * sx, y: 6.2 * sy),
            control2: CGPoint(x: 3.9 * sx, y: 3.2 * sy)
        )
        path.addCurve(
            to: CGPoint(x: 12 * sx, y: 6.0 * sy),
            control1: CGPoint(x: 9.3 * sx, y: 3.2 * sy),
            control2: CGPoint(x: 11.1 * sx, y: 4.4 * sy)
        )
        path.addCurve(
            to: CGPoint(x: 16.8 * sx, y: 3.2 * sy),
            control1: CGPoint(x: 12.9 * sx, y: 4.4 * sy),
            control2: CGPoint(x: 14.7 * sx, y: 3.2 * sy)
        )
        path.addCurve(
            to: CGPoint(x: 21.4 * sx, y: 9.7 * sy),
            control1: CGPoint(x: 20.1 * sx, y: 3.2 * sy),
            control2: CGPoint(x: 22.4 * sx, y: 6.2 * sy)
        )
        path.addCurve(
            to: CGPoint(x: 12 * sx, y: 20.6 * sy),
            control1: CGPoint(x: 19.8 * sx, y: 15.2 * sy),
            control2: CGPoint(x: 12.3 * sx, y: 20.6 * sy)
        )
        path.closeSubpath()
        return path
    }
}
