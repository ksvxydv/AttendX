package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassStyle
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import kotlin.math.abs

private val DarkActiveTrackTop = Color(0xFFF5F5F7)
private val DarkActiveTrackMid = Color(0xFFE9E9EE)
private val DarkActiveTrackBottom = Color(0xFFD9D9E0)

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
    val darkMix = rememberCurrentDarkMix()

    val trackWidthDp = 52.dp
    val trackHeightDp = 32.dp
    val trackPaddingDp = 4.dp
    val thumbBaseSizeDp = 24.dp
    val maxExtraWidthDp = 10.dp

    val density = LocalDensity.current
    val trackPaddingPx = with(density) { trackPaddingDp.toPx() }
    val thumbBaseSizePx = with(density) { thumbBaseSizeDp.toPx() }
    val maxExtraWidthPx = with(density) { maxExtraWidthDp.toPx() }

    val thumbProgress = remember { Animatable(if (checked) 1f else 0f) }
    val pressPreStretch = remember { Animatable(0f) }
    var isPressed by remember { mutableStateOf(false) }

    val checkedMix by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 150 else 200,
            easing = FastOutSlowInEasing,
        ),
        label = "squash_switch_track",
    )

    val pressMix by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "squash_switch_press",
    )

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

    val inactiveTrackStyle = remember(darkMix) { ObsidianGlassTokens.resolveTrack(darkMix) }
    val darkTrackStyle = remember { ObsidianGlassTokens.resolveTrack(1f) }
    val lightThumbStyle = remember(pressMix, enabled) {
        ObsidianGlassTokens.resolve(
            level = ObsidianGlassLevel.Control,
            darkMix = 0f,
            pressedMix = pressMix,
            enabled = enabled,
        )
    }
    val darkThumbStyle = remember(pressMix, enabled) {
        ObsidianGlassTokens.resolve(
            level = ObsidianGlassLevel.Control,
            darkMix = 1f,
            pressedMix = pressMix,
            enabled = enabled,
        )
    }
    // High-contrast monochrome thumb: light glass in Light mode & Dark-OFF; obsidian glass in Dark-ON.
    val thumbStyle = remember(lightThumbStyle, darkThumbStyle, darkMix, checkedMix) {
        val thumbDarkMix = darkMix * checkedMix
        lerpGlassStyle(lightThumbStyle, darkThumbStyle, thumbDarkMix)
    }

    val trackAlphaScale = if (enabled) 1f else 0.55f

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .width(trackWidthDp)
            .height(trackHeightDp)
            .clip(CircleShape)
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
            .drawWithCache {
                val w = size.width
                val h = size.height
                val trackCorner = CornerRadius(h * 0.5f, h * 0.5f)
                val rimWidthPx = inactiveTrackStyle.rimWidthDp.dp.toPx()
                val halfRim = rimWidthPx * 0.5f
                val rimStroke = Stroke(width = rimWidthPx)

                // Interpolate track fill smoothly between recessed glass (OFF) and monochrome active glass (ON)
                val activeTop = lerp(darkTrackStyle.fillTop, DarkActiveTrackTop, darkMix)
                val activeMid = lerp(darkTrackStyle.fillMid, DarkActiveTrackMid, darkMix)
                val activeBottom = lerp(darkTrackStyle.fillBottom, DarkActiveTrackBottom, darkMix)

                val trackFillBrush = Brush.verticalGradient(
                    colors = listOf(
                        lerp(inactiveTrackStyle.fillTop, activeTop, checkedMix).copy(alpha = trackAlphaScale),
                        lerp(inactiveTrackStyle.fillMid, activeMid, checkedMix).copy(alpha = trackAlphaScale),
                        lerp(inactiveTrackStyle.fillBottom, activeBottom, checkedMix).copy(alpha = trackAlphaScale),
                    ),
                    startY = 0f,
                    endY = h,
                )

                val innerTopColor = lerp(
                    inactiveTrackStyle.innerTopShade,
                    lerp(Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.08f), darkMix),
                    checkedMix,
                )
                val innerTopBrush = Brush.verticalGradient(
                    colors = listOf(innerTopColor, Color.Transparent),
                    startY = 0f,
                    endY = h * 0.32f,
                )
                val innerBottomStartY = h * 0.72f
                val innerBottomBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        lerp(inactiveTrackStyle.innerBottomGlow, Color.White.copy(alpha = 0.14f), checkedMix),
                    ),
                    startY = innerBottomStartY,
                    endY = h,
                )
                val pressRimBoost = 0.18f * pressMix
                val rimTopBase = lerp(
                    inactiveTrackStyle.rimTop,
                    lerp(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.90f), darkMix),
                    checkedMix,
                )
                val rimTopColor = lerp(rimTopBase, Color.White, pressRimBoost)
                val rimMidColor = lerp(inactiveTrackStyle.rimMid, Color.White.copy(alpha = 0.16f), checkedMix)
                val rimBottomColor = lerp(inactiveTrackStyle.rimBottom, Color.White.copy(alpha = 0.28f), checkedMix)
                val trackRimBrush = Brush.verticalGradient(
                    colors = listOf(
                        rimTopColor.copy(alpha = (rimTopColor.alpha * trackAlphaScale).coerceIn(0f, 1f)),
                        rimMidColor.copy(alpha = (rimMidColor.alpha * trackAlphaScale).coerceIn(0f, 1f)),
                        rimBottomColor.copy(alpha = (rimBottomColor.alpha * trackAlphaScale).coerceIn(0f, 1f)),
                    ),
                    startY = 0f,
                    endY = h,
                )
                val trackClipPath = Path().apply {
                    addRoundRect(RoundRect(left = 0f, top = 0f, right = w, bottom = h, cornerRadius = trackCorner))
                }
                val trackInsetSize = Size(
                    width = (w - rimWidthPx).coerceAtLeast(0f),
                    height = (h - rimWidthPx).coerceAtLeast(0f),
                )
                val trackInsetCorner = CornerRadius(
                    (h * 0.5f - halfRim).coerceAtLeast(0f),
                    (h * 0.5f - halfRim).coerceAtLeast(0f),
                )
                val innerTopSize = Size(w, h * 0.32f)
                val innerBottomSize = Size(w, (h - innerBottomStartY).coerceAtLeast(0f))

                // Cached vertical liquid-glass brushes for the squashing thumb
                val thumbTopRest = (h - thumbBaseSizePx) * 0.5f
                val thumbBottomRest = thumbTopRest + thumbBaseSizePx
                val thumbRimPx = thumbStyle.rimWidthDp.dp.toPx()
                val thumbHalfRim = thumbRimPx * 0.5f
                val thumbRimStroke = Stroke(width = thumbRimPx)
                val thumbShadowAmbientOffsetY = thumbStyle.shadowAmbientOffsetYDp.dp.toPx()
                val thumbShadowKeyOffsetY = thumbStyle.shadowOffsetYDp.dp.toPx()
                val thumbShadowAmbientColor = Color.Black.copy(alpha = thumbStyle.shadowAmbientAlpha)
                val thumbShadowKeyColor = Color.Black.copy(alpha = thumbStyle.shadowKeyAlpha)

                val thumbFillBrush = Brush.verticalGradient(
                    colors = listOf(thumbStyle.fillTop, thumbStyle.fillMid, thumbStyle.fillBottom),
                    startY = thumbTopRest,
                    endY = thumbBottomRest,
                )
                val thumbSheenBrush = Brush.verticalGradient(
                    colors = listOf(thumbStyle.sheenColor, Color.Transparent),
                    startY = thumbTopRest,
                    endY = thumbTopRest + thumbBaseSizePx * 0.58f,
                )
                val thumbBottomGlowBrush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, thumbStyle.bottomGlowColor),
                    startY = thumbTopRest + thumbBaseSizePx * 0.72f,
                    endY = thumbBottomRest,
                )
                val thumbRimBrush = Brush.verticalGradient(
                    colors = listOf(thumbStyle.rimTopLeft, thumbStyle.rimMid, thumbStyle.rimBottomRight),
                    startY = thumbTopRest,
                    endY = thumbBottomRest,
                )
                val innerTravelWidth = (w - trackPaddingPx * 2f).coerceAtLeast(thumbBaseSizePx)

                onDrawBehind {
                    // 1. Recessed liquid-glass track
                    drawRoundRect(
                        brush = trackFillBrush,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = trackCorner,
                    )
                    clipPath(trackClipPath) {
                        drawRect(brush = innerTopBrush, topLeft = Offset.Zero, size = innerTopSize)
                        drawRect(
                            brush = innerBottomBrush,
                            topLeft = Offset(0f, innerBottomStartY),
                            size = innerBottomSize,
                        )
                    }
                    if (w > rimWidthPx && h > rimWidthPx) {
                        drawRoundRect(
                            brush = trackRimBrush,
                            topLeft = Offset(halfRim, halfRim),
                            size = trackInsetSize,
                            cornerRadius = trackInsetCorner,
                            style = rimStroke,
                        )
                    }

                    // 2. Squashing liquid-glass thumb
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
                    val travelSpan = (innerTravelWidth - thumbBaseSizePx).coerceAtLeast(0f)

                    // Anchor inward along travel path so stretched capsule never clips padding
                    val left = trackPaddingPx + (p * travelSpan) - (p * extraWidth)
                    val top = (h - thumbHeight) / 2f
                    val cornerRadius = thumbHeight / 2f
                    val thumbCorner = CornerRadius(cornerRadius, cornerRadius)
                    val thumbSize = Size(thumbWidth, thumbHeight)
                    val thumbTopLeft = Offset(left, top)

                    if (thumbStyle.shadowAmbientAlpha > 0.001f) {
                        drawRoundRect(
                            color = thumbShadowAmbientColor,
                            topLeft = Offset(left, top + thumbShadowAmbientOffsetY),
                            size = thumbSize,
                            cornerRadius = thumbCorner,
                        )
                    }
                    if (thumbStyle.shadowKeyAlpha > 0.001f) {
                        drawRoundRect(
                            color = thumbShadowKeyColor,
                            topLeft = Offset(left, top + thumbShadowKeyOffsetY),
                            size = thumbSize,
                            cornerRadius = thumbCorner,
                        )
                    }
                    drawRoundRect(
                        brush = thumbFillBrush,
                        topLeft = thumbTopLeft,
                        size = thumbSize,
                        cornerRadius = thumbCorner,
                    )
                    drawRoundRect(
                        brush = thumbSheenBrush,
                        topLeft = thumbTopLeft,
                        size = thumbSize,
                        cornerRadius = thumbCorner,
                    )
                    drawRoundRect(
                        brush = thumbBottomGlowBrush,
                        topLeft = thumbTopLeft,
                        size = thumbSize,
                        cornerRadius = thumbCorner,
                    )
                    if (thumbWidth > thumbRimPx && thumbHeight > thumbRimPx) {
                        drawRoundRect(
                            brush = thumbRimBrush,
                            topLeft = Offset(left + thumbHalfRim, top + thumbHalfRim),
                            size = Size(thumbWidth - thumbRimPx, thumbHeight - thumbRimPx),
                            cornerRadius = CornerRadius(
                                (cornerRadius - thumbHalfRim).coerceAtLeast(0f),
                                (cornerRadius - thumbHalfRim).coerceAtLeast(0f),
                            ),
                            style = thumbRimStroke,
                        )
                    }
                }
            }
            .padding(trackPaddingDp),
        contentAlignment = Alignment.Center,
    ) {}
}

private fun lerpGlassStyle(
    start: ObsidianGlassStyle,
    stop: ObsidianGlassStyle,
    fraction: Float,
): ObsidianGlassStyle {
    val t = fraction.coerceIn(0f, 1f)
    return ObsidianGlassStyle(
        fillTop = lerp(start.fillTop, stop.fillTop, t),
        fillMid = lerp(start.fillMid, stop.fillMid, t),
        fillBottom = lerp(start.fillBottom, stop.fillBottom, t),
        sheenColor = lerp(start.sheenColor, stop.sheenColor, t),
        bottomGlowColor = lerp(start.bottomGlowColor, stop.bottomGlowColor, t),
        rimTopLeft = lerp(start.rimTopLeft, stop.rimTopLeft, t),
        rimMid = lerp(start.rimMid, stop.rimMid, t),
        rimBottomRight = lerp(start.rimBottomRight, stop.rimBottomRight, t),
        rimWidthDp = start.rimWidthDp + (stop.rimWidthDp - start.rimWidthDp) * t,
        shadowAmbientAlpha = start.shadowAmbientAlpha + (stop.shadowAmbientAlpha - start.shadowAmbientAlpha) * t,
        shadowKeyAlpha = start.shadowKeyAlpha + (stop.shadowKeyAlpha - start.shadowKeyAlpha) * t,
        shadowOffsetYDp = start.shadowOffsetYDp + (stop.shadowOffsetYDp - start.shadowOffsetYDp) * t,
        shadowAmbientOffsetYDp = start.shadowAmbientOffsetYDp + (stop.shadowAmbientOffsetYDp - start.shadowAmbientOffsetYDp) * t,
    )
}
