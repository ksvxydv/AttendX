import SwiftUI

/// Overlapping SF Symbol transition swapping states with crossfade, subtle scale, and GPU blur.
/// Mirrors Android `BlurCrossfadeIcon` and degrades cleanly to a fade under Reduce Motion.
struct BlurCrossfadeIcon: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let systemName: String
    var font: Font = .system(size: 16, weight: .medium)
    var color: Color = .primary

    var body: some View {
        Image(systemName: systemName)
            .font(font)
            .foregroundStyle(color)
            .contentTransition(reduceMotion ? .opacity : .symbolEffect(.replace.byLayer))
            .animation(
                reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.22),
                value: systemName
            )
    }
}
