import SwiftUI

/// Primary confirmation button that transitions into semantic success color, draws an animated
/// checkmark stroke, and pulses softly with haptic feedback. Mirrors Android `PulseConfirmButton`.
enum PulseConfirmState: Equatable {
    case idle
    case saving
    case confirmed
}

struct PulseConfirmButton: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let title: String
    var state: PulseConfirmState = .idle
    var confirmedTitle: String = "Saved"
    var savingTitle: String = "Saving…"
    var isEnabled: Bool = true
    var cornerRadius: CGFloat = 10
    let action: () -> Void

    @State private var pulseScale: CGFloat = 1.0
    @State private var checkTrim: CGFloat = 0

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let isConfirmed = state == .confirmed
        let bgColor: Color = isConfirmed
            ? palette.status.presentFill
            : palette.textPrimary.opacity(isEnabled ? 1 : 0.42)
        let fgColor: Color = isConfirmed
            ? Color.white
            : (palette.isDark ? Color.black : Color.white).opacity(isEnabled ? 1 : 0.7)
        let displayTitle: String = switch state {
        case .idle: title
        case .saving: savingTitle
        case .confirmed: confirmedTitle
        }

        Button {
            guard isEnabled, state == .idle else { return }
            BunkMathHaptics.impact(.light)
            action()
        } label: {
            HStack(spacing: 8) {
                switch state {
                case .saving:
                    ProgressView()
                        .controlSize(.small)
                        .tint(fgColor)
                case .confirmed:
                    CheckmarkStrokeShape()
                        .trim(from: 0, to: checkTrim)
                        .stroke(fgColor, style: StrokeStyle(lineWidth: 2.2, lineCap: .round, lineJoin: .round))
                        .frame(width: 16, height: 16)
                case .idle:
                    EmptyView()
                }
                Text(displayTitle)
                    .bunkMathTextStyle(BunkMathTypography.labelLarge)
                    .lineLimit(1)
            }
            .foregroundStyle(fgColor)
            .frame(maxWidth: .infinity)
            .frame(height: 46)
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(bgColor)
            )
            .scaleEffect(pulseScale)
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled || state != .idle)
        .animation(reduceMotion ? BunkMathMotion.reduceMotionFade : .easeInOut(duration: 0.2), value: state)
        .onChange(of: state) { _, newState in
            if newState == .confirmed {
                BunkMathHaptics.notification(.success)
                if reduceMotion {
                    checkTrim = 1
                    pulseScale = 1
                } else {
                    checkTrim = 0
                    withAnimation(.timingCurve(0.22, 1, 0.36, 1, duration: 0.24)) {
                        checkTrim = 1
                    }
                    withAnimation(BunkMathMotion.pulseSpring) {
                        pulseScale = 1.04
                    }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.16) {
                        withAnimation(BunkMathMotion.pulseSpring) {
                            pulseScale = 1.0
                        }
                    }
                }
            } else {
                checkTrim = 0
                pulseScale = 1
            }
        }
        .onAppear {
            checkTrim = state == .confirmed ? 1 : 0
        }
    }
}

private struct CheckmarkStrokeShape: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.width * 0.18, y: rect.height * 0.52))
        path.addLine(to: CGPoint(x: rect.width * 0.41, y: rect.height * 0.74))
        path.addLine(to: CGPoint(x: rect.width * 0.84, y: rect.height * 0.28))
        return path
    }
}
