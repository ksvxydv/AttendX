import SwiftUI

/// Segmented control with a spring-gliding active pill indicator (`matchedGeometryEffect`).
/// Mirrors Android `GlidingSegmentedControl`, honoring `@Environment(\.accessibilityReduceMotion)`.
struct GlidingSegmentedControl<T: Hashable>: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var pillNamespace

    let options: [T]
    @Binding var selection: T
    var cornerRadius: CGFloat = 10
    var minItemHeight: CGFloat = 38
    var horizontalPadding: CGFloat = 6
    let label: (T) -> String

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let containerBackground = palette.isDark ? palette.subtleSurface : Color(hex: 0xF2F2F4)
        let pillBackground = palette.isDark ? palette.textPrimary : Color.white
        let activeTextColor = palette.isDark ? Color(hex: 0x09090B) : palette.textPrimary
        let pillCorner = max(cornerRadius - 2, 4)

        HStack(spacing: 0) {
            ForEach(options, id: \.self) { option in
                let isSelected = option == selection
                Button {
                    guard option != selection else { return }
                    BunkMathHaptics.selection()
                    if reduceMotion {
                        withAnimation(BunkMathMotion.reduceMotionFade) {
                            selection = option
                        }
                    } else {
                        withAnimation(BunkMathMotion.glidingFast) {
                            selection = option
                        }
                    }
                } label: {
                    ZStack {
                        if isSelected {
                            RoundedRectangle(cornerRadius: pillCorner, style: .continuous)
                                .fill(pillBackground)
                                .overlay {
                                    if !palette.isDark {
                                        RoundedRectangle(cornerRadius: pillCorner, style: .continuous)
                                            .strokeBorder(palette.heroBorder, lineWidth: 1)
                                    }
                                }
                                .shadow(
                                    color: palette.isDark ? .clear : Color.black.opacity(0.06),
                                    radius: 2,
                                    x: 0,
                                    y: 1
                                )
                                .matchedGeometryEffect(id: "gliding_pill", in: pillNamespace)
                        }

                        Text(label(option))
                            .font(.system(size: 13.5, weight: isSelected ? .semibold : .medium))
                            .tracking(-0.14)
                            .foregroundStyle(isSelected ? activeTextColor : palette.textMuted)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                            .padding(.horizontal, horizontalPadding)
                            .padding(.vertical, 7)
                    }
                    .frame(maxWidth: .infinity, minHeight: minItemHeight)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? [.isSelected] : [])
            }
        }
        .padding(3)
        .background(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(containerBackground)
        )
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .strokeBorder(palette.border, lineWidth: 1)
        )
    }
}
