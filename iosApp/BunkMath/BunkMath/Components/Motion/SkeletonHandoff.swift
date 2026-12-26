import SwiftUI

/// Transitions from a layout-matched loading skeleton into real content with a subtle diagonal
/// shimmer sweep (or clean crossfade when Reduce Motion is enabled).
/// Mirrors Android `SkeletonHandoff`.
struct SkeletonHandoff<Skeleton: View, Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let isLoading: Bool
    var onlyOnce: Bool = true
    @ViewBuilder var skeleton: () -> Skeleton
    @ViewBuilder var content: () -> Content

    @State private var hasCompletedHandoff = false
    @State private var revealProgress: Double = 1

    var body: some View {
        ZStack(alignment: .top) {
            if isLoading && !(onlyOnce && hasCompletedHandoff) {
                skeleton()
                    .transition(.opacity)
            } else {
                content()
                    .opacity(reduceMotion ? revealProgress : min(1, 0.25 + 0.75 * revealProgress))
                    .transition(.opacity)
            }
        }
        .animation(
            reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.42),
            value: isLoading
        )
        .onChange(of: isLoading) { oldValue, newValue in
            if oldValue && !newValue {
                revealProgress = 0
                withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.42)) {
                    revealProgress = 1
                }
                hasCompletedHandoff = true
            }
        }
        .onAppear {
            revealProgress = isLoading ? 0 : 1
        }
    }
}

/// Reusable shimmering placeholder bar matching BunkMath surface tokens.
struct SkeletonBone: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var height: CGFloat = 14
    var cornerRadius: CGFloat = 6
    @State private var shimmerPhase: CGFloat = -0.6

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let baseColor = palette.isDark ? Color(hex: 0x15171E) : Color(hex: 0xE9ECEF)
        let highlightColor = palette.isDark ? Color(hex: 0x222632) : Color(hex: 0xF5F6F8)

        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .fill(baseColor)
            .frame(height: height)
            .overlay {
                if !reduceMotion {
                    GeometryReader { proxy in
                        LinearGradient(
                            colors: [.clear, highlightColor, .clear],
                            startPoint: .leading,
                            endPoint: .trailing
                        )
                        .frame(width: max(proxy.size.width * 0.55, 60))
                        .offset(x: shimmerPhase * proxy.size.width)
                    }
                    .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
                    .onAppear {
                        withAnimation(.linear(duration: 1.35).repeatForever(autoreverses: false)) {
                            shimmerPhase = 1.15
                        }
                    }
                }
            }
    }
}
