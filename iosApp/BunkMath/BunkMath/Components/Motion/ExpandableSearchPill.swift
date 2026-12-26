import SwiftUI

/// Circular search button that expands smoothly into a capsule text field.
/// Mirrors Android `ExpandableSearchPill`, respecting `accessibilityReduceMotion`.
struct ExpandableSearchPill: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding var query: String
    @Binding var isExpanded: Bool
    var placeholder: String = "Search subjects..."
    var collapsedSize: CGFloat = 42

    @FocusState private var isFocused: Bool

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let focusStroke: Color = isExpanded
            ? palette.textPrimary.opacity(0.45)
            : palette.border

        HStack(spacing: isExpanded ? 8 : 0) {
            Button {
                if !isExpanded {
                    BunkMathHaptics.selection()
                    withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.28)) {
                        isExpanded = true
                    }
                    DispatchQueue.main.asyncAfter(deadline: .now() + (reduceMotion ? 0.05 : 0.18)) {
                        isFocused = true
                    }
                } else {
                    isFocused = true
                }
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(isExpanded ? palette.textPrimary : palette.textMuted)
                    .frame(width: collapsedSize, height: collapsedSize)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isExpanded ? "Search" : "Open search")

            if isExpanded {
                TextField(placeholder, text: $query)
                    .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                    .foregroundStyle(palette.textPrimary)
                    .tint(palette.accentChrome)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
                    .focused($isFocused)
                    .onSubmit {
                        isFocused = false
                    }
                    .transition(.opacity)

                Button {
                    if !query.isEmpty {
                        query = ""
                    } else {
                        isFocused = false
                        withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.24)) {
                            isExpanded = false
                        }
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(palette.textMuted)
                        .frame(width: 34, height: collapsedSize)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(query.isEmpty ? "Close search" : "Clear search")
                .transition(.opacity)
            }
        }
        .frame(maxWidth: isExpanded ? .infinity : collapsedSize, alignment: .leading)
        .frame(height: collapsedSize)
        .background(Capsule().fill(palette.subtleSurface))
        .overlay(Capsule().strokeBorder(focusStroke, lineWidth: 1))
        .clipShape(Capsule())
        .onChange(of: isFocused) { _, focused in
            if !focused && isExpanded && query.isEmpty {
                withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : .timingCurve(0.22, 1, 0.36, 1, duration: 0.24)) {
                    isExpanded = false
                }
            }
        }
    }
}
