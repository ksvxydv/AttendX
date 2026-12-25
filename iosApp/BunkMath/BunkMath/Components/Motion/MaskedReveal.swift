import SwiftUI

/// Directional wipe reveal (`280–340ms`) with subtle `8pt` translation and leading opacity.
/// Mirrors Android `MaskedReveal`; plays once per identity and respects `accessibilityReduceMotion`.
struct MaskedRevealModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let replayKey: String
    var travelOffset: CGFloat = 8
    var delay: Double = 0

    @State private var revealed = false

    func body(content: Content) -> some View {
        content
            .opacity(revealed ? 1 : (reduceMotion ? 0 : 0.2))
            .offset(y: reduceMotion ? 0 : (revealed ? 0 : travelOffset))
            .onAppear {
                guard !revealed else { return }
                let animation = reduceMotion
                    ? BunkMathMotion.reduceMotionFade
                    : BunkMathMotion.revealEase.delay(delay)
                withAnimation(animation) {
                    revealed = true
                }
            }
            .id(replayKey)
    }
}

extension View {
    func maskedReveal(replayKey: String, travelOffset: CGFloat = 8, delay: Double = 0) -> some View {
        modifier(MaskedRevealModifier(replayKey: replayKey, travelOffset: travelOffset, delay: delay))
    }
}
