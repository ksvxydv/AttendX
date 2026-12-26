import SwiftUI

/// Pill-shaped toggle switch whose circular thumb stretches horizontally into a capsule
/// mid-flight as it glides across the track, anchored inward so it never clips track padding.
/// Mirrors Android `SquashSwitch` and respects `accessibilityReduceMotion`.
struct SquashSwitch: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.bunkMathThemeProgress) private var themeProgress
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding var isOn: Bool
    var isEnabled: Bool = true
    var accessibilityLabelText: String = "Toggle"

    @State private var thumbProgress: CGFloat = 0
    @State private var isPressed = false

    private let trackWidth: CGFloat = 52
    private let trackHeight: CGFloat = 32
    private let trackPadding: CGFloat = 4

    var body: some View {
        let palette = BunkMathPalette.resolve(colorScheme: colorScheme, progress: themeProgress)
        let activeTrack = palette.isDark ? palette.status.presentAccent : palette.textPrimary
        let inactiveTrack = palette.isDark ? Color(hex: 0x262830) : Color(hex: 0xD5D8DF)
        let trackColor: Color = {
            if !isEnabled { return inactiveTrack.opacity(0.5) }
            return isOn ? activeTrack : inactiveTrack
        }()
        let borderColor = isOn && isEnabled ? activeTrack : palette.border

        let innerWidth = trackWidth - trackPadding * 2
        let innerHeight = trackHeight - trackPadding * 2
        let stretch = BunkMathMotionMath.squashStretchFactor(
            progress: thumbProgress,
            pressPreStretch: isPressed ? 1 : 0,
            reduceMotion: reduceMotion
        )
        let thumbRect = BunkMathMotionMath.squashThumbRect(
            progress: thumbProgress,
            trackInnerWidth: innerWidth,
            trackInnerHeight: innerHeight,
            thumbBaseSize: 24,
            maxExtraWidth: 10,
            stretchFactor: stretch
        )

        ZStack(alignment: .topLeading) {
            Capsule()
                .fill(trackColor)
                .overlay(Capsule().strokeBorder(borderColor, lineWidth: 1))
                .frame(width: trackWidth, height: trackHeight)

            Capsule()
                .fill(isEnabled ? Color.white : Color.white.opacity(0.72))
                .shadow(
                    color: palette.isDark ? .clear : Color.black.opacity(0.14),
                    radius: 1.5,
                    x: 0,
                    y: 1
                )
                .frame(width: thumbRect.width, height: thumbRect.height)
                .offset(x: trackPadding + thumbRect.minX, y: trackPadding + thumbRect.minY)
        }
        .frame(width: trackWidth, height: trackHeight)
        .contentShape(Rectangle())
        .onAppear {
            thumbProgress = isOn ? 1 : 0
        }
        .onChange(of: isOn) { _, newValue in
            let target: CGFloat = newValue ? 1 : 0
            if reduceMotion {
                withAnimation(BunkMathMotion.reduceMotionFade) {
                    thumbProgress = target
                }
            } else {
                withAnimation(BunkMathMotion.squashSpring) {
                    thumbProgress = target
                }
            }
        }
        .onTapGesture {
            guard isEnabled else { return }
            BunkMathHaptics.impact(.light)
            if reduceMotion {
                withAnimation(BunkMathMotion.reduceMotionFade) {
                    isOn.toggle()
                }
            } else {
                withAnimation(BunkMathMotion.squashSpring) {
                    isOn.toggle()
                }
            }
        }
        .simultaneousGesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard isEnabled, !reduceMotion else { return }
                    if !isPressed {
                        withAnimation(.easeInOut(duration: 0.11)) {
                            isPressed = true
                        }
                    }
                }
                .onEnded { _ in
                    if isPressed {
                        withAnimation(.easeInOut(duration: 0.11)) {
                            isPressed = false
                        }
                    }
                }
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityLabelText)
        .accessibilityValue(isOn ? "On" : "Off")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction {
            guard isEnabled else { return }
            BunkMathHaptics.impact(.light)
            isOn.toggle()
        }
    }
}
