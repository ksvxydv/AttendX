import SwiftUI

/// Layered magnetic container pulling slightly toward pointer hover (`0.20x` container,
/// `+0.15x` inner parallax) on iPadOS/macOS pointers, with a crisp damped press micro-scale
/// on touch devices. Mirrors Android `MagneticContainer` and honors `accessibilityReduceMotion`.
struct MagneticContainer<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var isEnabled: Bool = true
    var maxDisplacement: CGFloat = 18
    @ViewBuilder var content: (_ innerParallaxOffset: CGSize) -> Content

    @State private var hoverDelta: CGSize = .zero
    @State private var isPressed = false

    var body: some View {
        let offsets = reduceMotion || !isEnabled
            ? (container: CGSize.zero, inner: CGSize.zero)
            : BunkMathMotionMath.magneticOffsets(delta: hoverDelta, maxDisplacement: maxDisplacement)
        let pressScale: CGFloat = (!reduceMotion && isEnabled && isPressed) ? 0.96 : 1.0

        GeometryReader { proxy in
            content(offsets.inner)
                .offset(offsets.container)
                .scaleEffect(pressScale)
                .animation(BunkMathMotion.pressSpring, value: isPressed)
                .animation(BunkMathMotion.settleSpring, value: hoverDelta)
                .onContinuousHover { phase in
                    guard isEnabled, !reduceMotion else { return }
                    switch phase {
                    case .active(let location):
                        let center = CGPoint(x: proxy.size.width / 2, y: proxy.size.height / 2)
                        hoverDelta = CGSize(width: location.x - center.x, height: location.y - center.y)
                    case .ended:
                        hoverDelta = .zero
                    }
                }
                .simultaneousGesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { _ in
                            guard isEnabled, !reduceMotion else { return }
                            if !isPressed { isPressed = true }
                        }
                        .onEnded { _ in
                            if isPressed { isPressed = false }
                        }
                )
        }
    }
}

/// Lightweight modifier form applying magnetic press micro-scale directly to compact buttons.
struct MagneticPressModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var isEnabled: Bool = true
    @State private var isPressed = false

    func body(content: Content) -> some View {
        content
            .scaleEffect(!reduceMotion && isEnabled && isPressed ? 0.95 : 1.0)
            .animation(BunkMathMotion.pressSpring, value: isPressed)
            .simultaneousGesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard isEnabled, !reduceMotion else { return }
                        if !isPressed { isPressed = true }
                    }
                    .onEnded { _ in
                        if isPressed { isPressed = false }
                    }
            )
    }
}

extension View {
    func magneticPressFeedback(isEnabled: Bool = true) -> some View {
        modifier(MagneticPressModifier(isEnabled: isEnabled))
    }
}
