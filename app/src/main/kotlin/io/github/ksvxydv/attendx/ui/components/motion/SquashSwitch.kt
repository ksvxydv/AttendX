package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.LightObsidianInk
import kotlin.math.abs

/**
 * Pill-shaped toggle switch whose circular thumb stretches horizontally into a capsule
 * mid-flight as it glides across the track, anchored inward so it never clips the track padding.
 */
@Composable
fun SquashSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors

    val trackWidthDp = 52.dp
    val trackHeightDp = 32.dp
    val trackPaddingDp = 4.dp
    val thumbBaseSizeDp = 24.dp
    val maxExtraWidthDp = 10.dp

    val density = LocalDensity.current
    val trackPaddingPx = with(density) { trackPaddingDp.toPx() }
    val thumbBaseSizePx = with(density) { thumbBaseSizeDp.toPx() }
    val maxExtraWidthPx = with(density) { maxExtraWidthDp.toPx() }

    val activeTrackColor = if (extColors.isDark) {
        statusColors.presentAccent
    } else {
        LightObsidianInk
    }
    val inactiveTrackColor = if (extColors.isDark) {
        Color(0xFF262830)
    } else {
        Color(0xFFD5D8DF)
    }
    val trackBorderColor = if (checked) {
        activeTrackColor
    } else {
        extColors.border
    }

    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> inactiveTrackColor.copy(alpha = 0.5f)
            checked -> activeTrackColor
            else -> inactiveTrackColor
        },
        animationSpec = tween(
            durationMillis = if (reducedMotion) 150 else 200,
            easing = FastOutSlowInEasing,
        ),
        label = "squash_switch_track",
    )

    val thumbProgress = remember { Animatable(if (checked) 1f else 0f) }
    val pressPreStretch = remember { Animatable(0f) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(checked, reducedMotion) {
        val target = if (checked) 1f else 0f
        if (reducedMotion) {
            thumbProgress.snapTo(target)
        } else {
            // stiffness: 500, damping: 30, mass: 1 => dampingRatio ~ 0.67
            thumbProgress.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.67f,
                    stiffness = 500f,
                ),
            )
        }
    }

    LaunchedEffect(isPressed, reducedMotion) {
        if (reducedMotion) {
            pressPreStretch.snapTo(0f)
        } else {
            pressPreStretch.animateTo(
                targetValue = if (isPressed) 1f else 0f,
                animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing),
            )
        }
    }

    val thumbColor = if (enabled) Color.White else Color.White.copy(alpha = 0.72f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .width(trackWidthDp)
            .height(trackHeightDp)
            .clip(CircleShape)
            .background(trackColor)
            .border(width = 1.dp, color = trackBorderColor, shape = CircleShape)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
            .padding(trackPaddingDp)
            .drawBehind {
                val p = thumbProgress.value.coerceIn(0f, 1f)
                val velocityStretch = if (reducedMotion) {
                    0f
                } else {
                    (abs(thumbProgress.velocity) * 0.22f).coerceIn(0f, 1f)
                }
                // Parabolic travel stretch peaks mid-flight + velocity boost + subtle press pre-stretch
                val flightCurve = if (reducedMotion) 0f else (4f * p * (1f - p)).coerceIn(0f, 1f)
                val stretchFactor = maxOf(
                    flightCurve * 0.85f,
                    velocityStretch,
                    pressPreStretch.value * 0.30f,
                ).coerceIn(0f, 1f)

                val extraWidth = maxExtraWidthPx * stretchFactor
                val thumbWidth = thumbBaseSizePx + extraWidth
                val thumbHeight = thumbBaseSizePx - (extraWidth * 0.22f)
                val travelSpan = (size.width - thumbBaseSizePx).coerceAtLeast(0f)

                // Anchor inward along travel path so stretched capsule never clips padding
                val left = (p * travelSpan) - (p * extraWidth)
                val top = (size.height - thumbHeight) / 2f
                val cornerRadius = thumbHeight / 2f

                // Soft subtle shadow under thumb in light mode
                if (!extColors.isDark) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.14f),
                        topLeft = Offset(left, top + 1.dp.toPx()),
                        size = Size(thumbWidth, thumbHeight),
                        cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                    )
                }

                drawRoundRect(
                    color = thumbColor,
                    topLeft = Offset(left, top),
                    size = Size(thumbWidth, thumbHeight),
                    cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                )
            },
        contentAlignment = Alignment.Center,
    ) {}
}
