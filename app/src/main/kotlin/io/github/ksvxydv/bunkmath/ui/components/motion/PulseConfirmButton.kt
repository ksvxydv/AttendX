package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Visual lifecycle states for [PulseConfirmButton]. */
enum class PulseConfirmState {
    IDLE,
    SAVING,
    CONFIRMED,
}

private val CheckDrawEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Primary confirmation button that transitions into a semantic success color, draws a
 * checkmark stroke (`pathTrim` 0 -> 1 over 240ms), and triggers a celebratory damped
 * scale pulse (`1.0 -> 1.04 -> 1.0`) with tactile feedback and live accessibility state.
 */
@Composable
fun PulseConfirmButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    state: PulseConfirmState = PulseConfirmState.IDLE,
    confirmedText: String = "Saved",
    savingText: String = "Saving…",
    enabled: Boolean = true,
    autoResetDelayMs: Long? = null,
    onAutoReset: (() -> Unit)? = null,
    shape: Shape = CircleShape,
    glassLevel: ObsidianGlassLevel = ObsidianGlassLevel.Control,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    confirmedContainerColor: Color = BunkMathThemeTokens.statusColors.presentFill,
    confirmedContentColor: Color = BunkMathThemeTokens.statusColors.onPresentFilled,
    border: BorderStroke? = null,
) {
    val reducedMotion = rememberReducedMotion()
    val darkMix = rememberCurrentDarkMix()
    val foregroundMix = EclipseToggleMath.foregroundMix(darkMix)
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val isConfirmed = state == PulseConfirmState.CONFIRMED
    val hasCustomContainer = containerColor != Color.Unspecified
    val isPureGlass = !isConfirmed && !hasCustomContainer

    val baseContentColor = if (contentColor != Color.Unspecified) {
        contentColor
    } else {
        lerp(LightObsidianInk, Color.White, foregroundMix)
    }

    val targetContainerColor = when {
        isConfirmed -> confirmedContainerColor
        !hasCustomContainer -> Color.Transparent
        !enabled -> containerColor.copy(alpha = 0.42f)
        else -> containerColor
    }
    val targetContentColor = when {
        isConfirmed -> confirmedContentColor
        !enabled -> baseContentColor.copy(alpha = if (contentColor != Color.Unspecified) 0.65f else 0.45f)
        else -> baseContentColor
    }

    val animatedBgColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 120 else 200,
            easing = FastOutSlowInEasing,
        ),
        label = "pulse_confirm_bg",
    )
    val animatedFgColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 120 else 180,
            easing = FastOutSlowInEasing,
        ),
        label = "pulse_confirm_fg",
    )

    val pressMix by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "pulse_confirm_press",
    )
    val overlayStyle = remember(glassLevel, darkMix, pressMix, enabled) {
        ObsidianGlassTokens.resolve(
            level = glassLevel,
            darkMix = darkMix,
            pressedMix = pressMix,
            enabled = enabled,
        )
    }

    val checkTrim = remember { Animatable(if (state == PulseConfirmState.CONFIRMED) 1f else 0f) }
    val pulseScale = remember { Animatable(1f) }
    val labelAlpha = remember { Animatable(1f) }

    LaunchedEffect(state, reducedMotion) {
        when (state) {
            PulseConfirmState.IDLE -> {
                checkTrim.snapTo(0f)
                pulseScale.snapTo(1f)
                labelAlpha.animateTo(1f, tween(if (reducedMotion) 100 else 150))
            }
            PulseConfirmState.SAVING -> {
                checkTrim.snapTo(0f)
                pulseScale.snapTo(1f)
                labelAlpha.animateTo(0.85f, tween(if (reducedMotion) 100 else 140))
            }
            PulseConfirmState.CONFIRMED -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (reducedMotion) {
                    checkTrim.snapTo(1f)
                    pulseScale.snapTo(1f)
                    labelAlpha.snapTo(0f)
                    labelAlpha.animateTo(1f, tween(130))
                } else {
                    labelAlpha.snapTo(0f)
                    launch {
                        labelAlpha.animateTo(1f, tween(160, delayMillis = 40))
                    }
                    launch {
                        checkTrim.snapTo(0f)
                        checkTrim.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 240, easing = CheckDrawEasing),
                        )
                    }
                    launch {
                        pulseScale.snapTo(1f)
                        pulseScale.animateTo(
                            targetValue = 1.04f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
                        )
                        pulseScale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
                        )
                    }
                }
                if (autoResetDelayMs != null && onAutoReset != null) {
                    delay(autoResetDelayMs)
                    onAutoReset()
                }
            }
        }
    }

    val currentLabel = when (state) {
        PulseConfirmState.IDLE -> text
        PulseConfirmState.SAVING -> savingText
        PulseConfirmState.CONFIRMED -> confirmedText
    }

    val isInteractive = enabled && state == PulseConfirmState.IDLE

    Box(
        modifier = modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 50.dp)
            .graphicsLayer {
                scaleX = pulseScale.value
                scaleY = pulseScale.value
            }
            .obsidianGlass(
                shape = shape,
                level = glassLevel,
                darkMix = darkMix,
                pressed = isPressed,
                enabled = enabled,
            )
            .clip(shape)
            .then(
                if (!isPureGlass || animatedBgColor.alpha > 0.001f) {
                    Modifier.drawWithCache {
                            val w = size.width
                            val h = size.height
                            val outline = shape.createOutline(size, layoutDirection, this)
                            val clipPath = Path().apply { addOutline(outline) }
                            val sheenCenter = Offset(w * 0.34f, h * 0.14f)
                            val sheenRadius = maxOf(w, h) * 0.68f
                            val sheenBrush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                                center = sheenCenter,
                                radius = sheenRadius.coerceAtLeast(1f),
                            )
                            val rimWidthPx = overlayStyle.rimWidthDp.dp.toPx()
                            val halfRim = rimWidthPx * 0.5f
                            val rimBrush = Brush.linearGradient(
                                colors = listOf(
                                    overlayStyle.rimTopLeft.copy(
                                        alpha = (overlayStyle.rimTopLeft.alpha * 0.55f).coerceIn(0f, 1f),
                                    ),
                                    overlayStyle.rimMid.copy(alpha = overlayStyle.rimMid.alpha * 0.5f),
                                    overlayStyle.rimBottomRight.copy(
                                        alpha = (overlayStyle.rimBottomRight.alpha * 0.55f).coerceIn(0f, 1f),
                                    ),
                                ),
                                start = Offset.Zero,
                                end = Offset(w, h),
                            )
                            val rimStroke = Stroke(width = rimWidthPx)
                            val roundRect = (outline as? Outline.Rounded)?.roundRect
                            val uniformCorner = roundRect?.let { rr ->
                                rr.topLeftCornerRadius.takeIf {
                                    it == rr.topRightCornerRadius &&
                                        it == rr.bottomLeftCornerRadius &&
                                        it == rr.bottomRightCornerRadius
                                }
                            }
                            val insetCorner = uniformCorner?.let { cr ->
                                CornerRadius(
                                    x = (cr.x - halfRim).coerceAtLeast(0f),
                                    y = (cr.y - halfRim).coerceAtLeast(0f),
                                )
                            }
                            val insetSize = Size(
                                width = (w - rimWidthPx).coerceAtLeast(0f),
                                height = (h - rimWidthPx).coerceAtLeast(0f),
                            )
                            val insetTopLeft = Offset(halfRim, halfRim)
                            onDrawBehind {
                                if (uniformCorner != null) {
                                    drawRoundRect(
                                        color = animatedBgColor,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = uniformCorner,
                                    )
                                } else {
                                    drawPath(path = clipPath, color = animatedBgColor)
                                }
                                clipPath(clipPath) {
                                    drawCircle(
                                        brush = sheenBrush,
                                        radius = sheenRadius,
                                        center = sheenCenter,
                                    )
                                }
                                if (insetCorner != null) {
                                    drawRoundRect(
                                        brush = rimBrush,
                                        topLeft = insetTopLeft,
                                        size = insetSize,
                                        cornerRadius = insetCorner,
                                        style = rimStroke,
                                    )
                                } else {
                                    clipPath(clipPath) {
                                        drawPath(
                                            path = clipPath,
                                            brush = rimBrush,
                                            style = Stroke(width = rimWidthPx * 2f),
                                        )
                                    }
                                }
                            }
                        }
                } else {
                    Modifier
                },
            )
            .then(
                if (!isConfirmed && border != null) {
                    Modifier.border(border = border, shape = shape)
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = isInteractive,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                role = Role.Button
                stateDescription = currentLabel
                if (isConfirmed) {
                    liveRegion = LiveRegionMode.Polite
                }
            }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.graphicsLayer { alpha = labelAlpha.value },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            when (state) {
                PulseConfirmState.SAVING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = animatedFgColor,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                PulseConfirmState.CONFIRMED -> {
                    AnimatedCheckmarkGlyph(
                        trimProgress = checkTrim.value,
                        color = animatedFgColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                PulseConfirmState.IDLE -> Unit
            }
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.labelLarge,
                color = animatedFgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AnimatedCheckmarkGlyph(
    trimProgress: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val fullPath = remember { Path() }
    val partialPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        fullPath.reset()
        fullPath.moveTo(w * 0.18f, h * 0.52f)
        fullPath.lineTo(w * 0.41f, h * 0.74f)
        fullPath.lineTo(w * 0.84f, h * 0.28f)

        pathMeasure.setPath(fullPath, false)
        partialPath.reset()
        val length = pathMeasure.length
        val endDistance = (length * trimProgress.coerceIn(0f, 1f)).coerceAtLeast(0f)
        if (endDistance > 0f) {
            pathMeasure.getSegment(0f, endDistance, partialPath, true)
            drawPath(
                path = partialPath,
                color = color,
                style = Stroke(
                    width = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}
