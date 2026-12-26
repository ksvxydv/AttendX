import SwiftUI

/// High-stakes destructive button that fills linearly left-to-right while held (`holdDurationMs`),
/// drains back proportionally on early release, cleanly inverts text & icon contrast via a clipped
/// overlay layer, and fires a haptic tick on completion. Mirrors Android `HoldToConfirmButton`.
struct HoldToConfirmButton: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let title: String
    var systemImage: String? = nil
    var isEnabled: Bool = true
    var holdDurationMs: Double = 1150
    var drainDurationMs: Double = 300
    var isCapsule: Bool = true
    var fullWidth: Bool = true
    let onConfirm: () -> Void

    @State private var progress: Double = 0
    @State private var isHolding = false
    @State private var holdTask: Task<Void, Never>?

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let softBg = palette.status.absentSoftBackground
        let softFg = palette.status.onAbsentSoft
        let solidBg = palette.status.absentFill
        let solidFg = Color.white
        let shape = RoundedRectangle(cornerRadius: isCapsule ? 999 : 10, style: .continuous)

        ZStack {
            contentRow(
                background: softBg.opacity(isEnabled ? 1 : 0.45),
                foreground: softFg.opacity(isEnabled ? 1 : 0.50)
            )

            contentRow(
                background: solidBg,
                foreground: solidFg
            )
            .mask(alignment: .leading) {
                GeometryReader { proxy in
                    Rectangle()
                        .frame(width: proxy.size.width * min(max(progress, 0), 1))
                }
            }
        }
        .frame(maxWidth: fullWidth ? .infinity : nil, minHeight: 46)
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(
                palette.status.absentAccent.opacity(isEnabled ? 0.35 : 0.15),
                lineWidth: 1
            )
        )
        .scaleEffect(!reduceMotion && isHolding ? 0.985 : 1.0)
        .animation(.easeOut(duration: 0.12), value: isHolding)
        .contentShape(shape)
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard isEnabled else { return }
                    if !isHolding {
                        startHold()
                    }
                }
                .onEnded { _ in
                    if isHolding {
                        cancelHold()
                    }
                }
        )
        .onDisappear {
            holdTask?.cancel()
            holdTask = nil
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(title). Press and hold to confirm.")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction {
            guard isEnabled else { return }
            BunkMathHaptics.notification(.warning)
            onConfirm()
        }
    }

    private func contentRow(background: Color, foreground: Color) -> some View {
        HStack(spacing: 8) {
            if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: 15, weight: .medium))
            }
            Text(title)
                .bunkMathTextStyle(BunkMathTypography.labelLarge)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .foregroundStyle(foreground)
        .frame(maxWidth: fullWidth ? .infinity : nil, minHeight: 46)
        .padding(.horizontal, 18)
        .background(background)
    }

    private func startHold() {
        holdTask?.cancel()
        isHolding = true
        BunkMathHaptics.impact(.light)

        let startProgress = min(max(progress, 0), 1)
        let remainingFraction = 1 - startProgress
        let durationSeconds = max((holdDurationMs * remainingFraction) / 1000.0, 0.016)

        withAnimation(.linear(duration: durationSeconds)) {
            progress = 1.0
        }

        holdTask = Task { @MainActor in
            let sleepNanos = UInt64(durationSeconds * 1_000_000_000)
            try? await Task.sleep(nanoseconds: sleepNanos)
            guard !Task.isCancelled, isHolding else { return }
            BunkMathHaptics.notification(.warning)
            onConfirm()
            let resetDuration = reduceMotion ? 0.12 : 0.22
            withAnimation(.easeInOut(duration: resetDuration)) {
                progress = 0
            }
            isHolding = false
        }
    }

    private func cancelHold() {
        holdTask?.cancel()
        holdTask = nil
        isHolding = false
        let drainDuration = reduceMotion
            ? 0.12
            : BunkMathMotionMath.holdDrainDuration(currentProgress: progress, baseDrainDurationMs: drainDurationMs)
        withAnimation(.easeInOut(duration: drainDuration)) {
            progress = 0
        }
    }
}
