import SwiftUI

/// Action button that morphs cleanly into a compact progress pill / spinner track with live
/// percentage or checkmark/error feedback, then returns smoothly to its resting button state.
/// Mirrors Android `MorphingProgressButton` and respects `accessibilityReduceMotion`.
struct MorphingProgressButton: View {
    enum Phase: Equatable {
        case idle
        case loading
        case success
        case failure
    }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let label: String
    var systemImage: String? = nil
    var isBusy: Bool
    var progress: Double? = nil
    var isFailed: Bool = false
    var isEnabled: Bool = true
    var style: ButtonStyleKind = .primary
    var cornerRadius: CGFloat = 10
    let action: () -> Void

    enum ButtonStyleKind {
        case primary
        case secondary
    }

    @State private var phase: Phase = .idle
    @State private var internalProgress: Double = 0
    @State private var transitionTask: Task<Void, Never>?

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let isPrimary = style == .primary
        let baseBg = isPrimary ? palette.textPrimary : palette.subtleSurface
        let baseFg = isPrimary ? (palette.isDark ? Color.black : Color.white) : palette.textPrimary
        let trackBg = palette.isDark ? Color(hex: 0x1E2129) : Color(hex: 0xE5E7EB)
        let currentProgress = min(max(progress ?? internalProgress, 0), 1)
        let isBarState = phase == .loading || phase == .success || phase == .failure

        let activeFill: Color = {
            switch phase {
            case .success: palette.status.presentAccent
            case .failure: palette.status.absentAccent
            case .loading, .idle: palette.textPrimary
            }
        }()

        ZStack {
            if isBarState {
                HStack(spacing: 10) {
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Capsule()
                                .fill(trackBg)
                            Capsule()
                                .fill(activeFill)
                                .frame(width: max(8, proxy.size.width * currentProgress))
                                .animation(.easeInOut(duration: reduceMotion ? 0.1 : 0.18), value: currentProgress)
                        }
                    }
                    .frame(height: 8)
                    .frame(maxWidth: .infinity)

                    HStack(spacing: 4) {
                        if phase == .loading && progress == nil {
                            ProgressView()
                                .controlSize(.mini)
                                .tint(palette.textMuted)
                        } else if phase == .success {
                            Image(systemName: "checkmark.circle.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.status.presentAccent)
                        } else if phase == .failure {
                            Image(systemName: "exclamationmark.circle.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.status.absentAccent)
                        }

                        Text("\(Int((currentProgress * 100).rounded()))%")
                            .bunkMathTextStyle(BunkMathMetricText.code)
                            .foregroundStyle(
                                phase == .success ? palette.status.presentAccent :
                                phase == .failure ? palette.status.absentAccent :
                                palette.textMuted
                            )
                    }
                }
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.96)))
            } else {
                Button {
                    guard isEnabled, !isBusy else { return }
                    BunkMathHaptics.impact(.light)
                    action()
                } label: {
                    HStack(spacing: 7) {
                        if let systemImage {
                            Image(systemName: systemImage)
                                .font(.system(size: 14, weight: .semibold))
                        }
                        Text(label)
                            .bunkMathTextStyle(BunkMathTypography.labelMedium)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 42)
                    .background(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(baseBg.opacity(isEnabled ? 1 : 0.45))
                    )
                    .overlay {
                        if !isPrimary {
                            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                                .strokeBorder(palette.border, lineWidth: 1)
                        }
                    }
                    .foregroundStyle(baseFg.opacity(isEnabled ? 1 : 0.6))
                }
                .buttonStyle(.plain)
                .disabled(!isEnabled)
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 42)
        .animation(reduceMotion ? BunkMathMotion.reduceMotionFade : BunkMathMotion.morphEase, value: phase)
        .onChange(of: isBusy) { oldValue, newValue in
            handleBusyChange(wasBusy: oldValue, isNowBusy: newValue)
        }
        .onChange(of: isFailed) { _, failed in
            if failed && !isBusy {
                showTerminalPhase(.failure)
            }
        }
        .onDisappear {
            transitionTask?.cancel()
            transitionTask = nil
        }
    }

    private func handleBusyChange(wasBusy: Bool, isNowBusy: Bool) {
        transitionTask?.cancel()
        if isNowBusy {
            internalProgress = 0.08
            phase = .loading
            if progress == nil {
                withAnimation(.easeOut(duration: 0.9)) {
                    internalProgress = 0.88
                }
            }
        } else if wasBusy {
            showTerminalPhase(isFailed ? .failure : .success)
        }
    }

    private func showTerminalPhase(_ target: Phase) {
        transitionTask?.cancel()
        withAnimation(.easeOut(duration: reduceMotion ? 0.08 : 0.22)) {
            internalProgress = 1.0
            phase = target
        }
        if target == .success {
            BunkMathHaptics.notification(.success)
        } else if target == .failure {
            BunkMathHaptics.notification(.error)
        }
        transitionTask = Task { @MainActor in
            let pauseMs: UInt64 = reduceMotion ? 220_000_000 : 520_000_000
            try? await Task.sleep(nanoseconds: pauseMs)
            guard !Task.isCancelled else { return }
            withAnimation(reduceMotion ? BunkMathMotion.reduceMotionFade : BunkMathMotion.morphEase) {
                phase = .idle
                internalProgress = 0
            }
        }
    }
}
