import SwiftUI

/// Action descriptor for `OriginAwareMenuAnchor`.
struct OriginMenuAction: Identifiable {
    let id = UUID()
    let title: String
    var systemImage: String? = nil
    var isDestructive: Bool = false
    let action: () -> Void
}

/// Anchored overflow trigger wrapping a menu that pops smoothly from the button's corner.
/// Uses SwiftUI's native `.popover` (compact-adapted) on iOS 18 with spring scale/opacity
/// motion so it never clips inside scroll containers, respecting `accessibilityReduceMotion`.
struct OriginAwareMenuAnchor<Trigger: View>: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let actions: [OriginMenuAction]
    @ViewBuilder var trigger: () -> Trigger

    @State private var isPresented = false

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let standardActions = actions.filter { !$0.isDestructive }
        let destructiveActions = actions.filter { $0.isDestructive }

        Button {
            BunkMathHaptics.impact(.light)
            if reduceMotion {
                withAnimation(BunkMathMotion.reduceMotionFade) {
                    isPresented = true
                }
            } else {
                withAnimation(BunkMathMotion.menuEnterEase) {
                    isPresented = true
                }
            }
        } label: {
            trigger()
        }
        .buttonStyle(.plain)
        .popover(isPresented: $isPresented, attachmentAnchor: .rect(.bounds), arrowEdge: .top) {
            VStack(alignment: .leading, spacing: 2) {
                ForEach(standardActions) { item in
                    menuRow(item: item, palette: palette)
                }
                if !standardActions.isEmpty && !destructiveActions.isEmpty {
                    Divider()
                        .overlay(palette.border)
                        .padding(.vertical, 4)
                        .padding(.horizontal, 6)
                }
                ForEach(destructiveActions) { item in
                    menuRow(item: item, palette: palette)
                }
            }
            .padding(6)
            .frame(minWidth: 184, maxWidth: 240, alignment: .leading)
            .presentationBackground {
                ObsidianModalBackdropView()
            }
            .overlay {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(
                        palette.isDark ? Color.white.opacity(0.14) : Color.black.opacity(0.08),
                        lineWidth: 0.75
                    )
                    .allowsHitTesting(false)
            }
            .presentationCompactAdaptation(.popover)
        }
    }

    private func menuRow(item: OriginMenuAction, palette: BunkMathPalette) -> some View {
        let tint = item.isDestructive ? palette.status.absentAccent : palette.textPrimary

        return Button {
            isPresented = false
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
                item.action()
            }
        } label: {
            HStack(spacing: 10) {
                if let systemImage = item.systemImage {
                    Image(systemName: systemImage)
                        .font(.system(size: 15, weight: .medium))
                        .frame(width: 20)
                }
                Text(item.title)
                    .bunkMathTextStyle(BunkMathTypography.bodyMedium)
                Spacer(minLength: 8)
            }
            .foregroundStyle(tint)
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
