package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class MorphButtonPhase {
    IDLE,
    MORPHING_TO_BAR,
    PROGRESS,
    COMPLETE,
    MORPHING_TO_BUTTON,
}

private val MorphEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Action button that fades out its label, morphs into a horizontal pill progress track
 * with GPU-composited `scaleX` fill and live percentage readout, pauses briefly at 100%,
 * and morphs smoothly back to the button.
 *
 * Driven externally via [isBusy] (plus optional determinate [progress], or smooth asymptotic
 * advancement while [isBusy] is true).
 */
@Composable
fun MorphingProgressButton(
    label: String,
    isBusy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    glassLevel: ObsidianGlassLevel = ObsidianGlassLevel.Control,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    border: BorderStroke? = null,
) {
    val reducedMotion = rememberReducedMotion()
    val darkMix = rememberCurrentDarkMix()
    val foregroundMix = EclipseToggleMath.foregroundMix(darkMix)
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val hasCustomContainer = containerColor != Color.Unspecified
    val baseContentColor = if (contentColor != Color.Unspecified) {
        contentColor
    } else {
        lerp(LightObsidianInk, Color.White, foregroundMix)
    }
    val resolvedContentColor = if (enabled) {
        baseContentColor
    } else {
        baseContentColor.copy(alpha = baseContentColor.alpha * 0.45f)
    }
    val pressMix by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "morph_btn_press",
    )
    val trackStyle = remember(darkMix) { ObsidianGlassTokens.resolveTrack(darkMix) }
    val overlayStyle = remember(glassLevel, darkMix, pressMix, enabled) {
        ObsidianGlassTokens.resolve(
            level = glassLevel,
            darkMix = darkMix,
            pressedMix = pressMix,
            enabled = enabled,
        )
    }

    var phase by remember { mutableStateOf(MorphButtonPhase.IDLE) }
    val internalProgress = remember { Animatable(0f) }
    var wasBusy by remember { mutableStateOf(false) }

    LaunchedEffect(isBusy, reducedMotion) {
        if (isBusy) {
            wasBusy = true
            internalProgress.snapTo(0f)
            phase = MorphButtonPhase.MORPHING_TO_BAR
            delay(if (reducedMotion) 60L else 280L)
            phase = MorphButtonPhase.PROGRESS
            if (progress == null) {
                internalProgress.animateTo(
                    targetValue = 0.88f,
                    animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                )
            }
        } else if (wasBusy) {
            wasBusy = false
            phase = MorphButtonPhase.PROGRESS
            internalProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (reducedMotion) 80 else 220,
                    easing = FastOutSlowInEasing,
                ),
            )
            phase = MorphButtonPhase.COMPLETE
            delay(if (reducedMotion) 120L else 320L)
            phase = MorphButtonPhase.MORPHING_TO_BUTTON
            delay(if (reducedMotion) 80L else 280L)
            internalProgress.snapTo(0f)
            phase = MorphButtonPhase.IDLE
        }
    }

    LaunchedEffect(progress, phase) {
        if (progress != null && phase == MorphButtonPhase.PROGRESS) {
            internalProgress.animateTo(
                targetValue = progress.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
            )
        }
    }

    val isBarState = phase == MorphButtonPhase.MORPHING_TO_BAR ||
        phase == MorphButtonPhase.PROGRESS ||
        phase == MorphButtonPhase.COMPLETE

    val containerHeight by animateDpAsState(
        targetValue = if (isBarState) 8.dp else 48.dp,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 150 else 260,
            easing = MorphEasing,
        ),
        label = "morph_btn_height",
    )

    val trackColor = if (extColors.isDark) Color(0xFF1E2129) else Color(0xFFE5E7EB)
    val animatedBg by animateColorAsState(
        targetValue = when {
            isBarState -> trackColor
            !hasCustomContainer -> Color.Transparent
            !enabled -> containerColor.copy(alpha = 0.45f)
            else -> containerColor
        },
        animationSpec = tween(durationMillis = if (reducedMotion) 150 else 220),
        label = "morph_btn_bg",
    )

    val labelAlpha = remember { Animatable(1f) }
    val readoutAlpha = remember { Animatable(0f) }

    LaunchedEffect(phase, reducedMotion) {
        when (phase) {
            MorphButtonPhase.IDLE -> {
                readoutAlpha.snapTo(0f)
                labelAlpha.animateTo(1f, tween(if (reducedMotion) 150 else 160))
            }
            MorphButtonPhase.MORPHING_TO_BAR -> {
                labelAlpha.animateTo(0f, tween(if (reducedMotion) 80 else 100))
            }
            MorphButtonPhase.PROGRESS, MorphButtonPhase.COMPLETE -> {
                labelAlpha.snapTo(0f)
                readoutAlpha.animateTo(1f, tween(if (reducedMotion) 80 else 150))
            }
            MorphButtonPhase.MORPHING_TO_BUTTON -> {
                readoutAlpha.animateTo(0f, tween(if (reducedMotion) 80 else 100))
            }
        }
    }

    val currentProgress = (progress ?: internalProgress.value).coerceIn(0f, 1f)
    val activeFillColor = if (phase == MorphButtonPhase.COMPLETE) {
        statusColors.presentAccent
    } else if (extColors.isDark) {
        extColors.cyanHighlight
    } else {
        MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                if (isBarState) {
                    progressBarRangeInfo = ProgressBarRangeInfo(currentProgress, 0f..1f)
                } else {
                    role = Role.Button
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(containerHeight)
                    .then(
                        if (!isBarState) {
                            Modifier.obsidianGlass(
                                shape = CircleShape,
                                level = glassLevel,
                                darkMix = darkMix,
                                pressed = isPressed,
                                enabled = enabled,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(CircleShape)
                    .then(
                        if (isBarState) {
                            Modifier.drawWithCache {
                                val r = size.height / 2f
                                val corner = CornerRadius(r, r)
                                val trackFill = Brush.verticalGradient(
                                    colors = listOf(
                                        trackStyle.fillTop,
                                        trackStyle.fillMid,
                                        trackStyle.fillBottom,
                                    ),
                                    startY = 0f,
                                    endY = size.height,
                                )
                                val rimPx = trackStyle.rimWidthDp.dp.toPx()
                                val halfRim = rimPx * 0.5f
                                val trackRim = Brush.verticalGradient(
                                    colors = listOf(
                                        trackStyle.rimTop,
                                        trackStyle.rimMid,
                                        trackStyle.rimBottom,
                                    ),
                                    startY = 0f,
                                    endY = size.height,
                                )
                                val insetSize = Size(
                                    width = (size.width - rimPx).coerceAtLeast(0f),
                                    height = (size.height - rimPx).coerceAtLeast(0f),
                                )
                                val insetCorner = CornerRadius(
                                    x = (r - halfRim).coerceAtLeast(0f),
                                    y = (r - halfRim).coerceAtLeast(0f),
                                )
                                val rimStroke = Stroke(width = rimPx)
                                onDrawBehind {
                                    drawRoundRect(
                                        brush = trackFill,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = corner,
                                    )
                                    drawRoundRect(
                                        brush = trackRim,
                                        topLeft = Offset(halfRim, halfRim),
                                        size = insetSize,
                                        cornerRadius = insetCorner,
                                        style = rimStroke,
                                    )
                                }
                            }
                        } else if (hasCustomContainer) {
                            Modifier.drawWithCache {
                                val w = size.width
                                val h = size.height
                                val r = h / 2f
                                val corner = CornerRadius(r, r)
                                val sheenCenter = Offset(w * 0.34f, h * 0.14f)
                                val sheenRadius = maxOf(w, h) * 0.68f
                                val sheenBrush = Brush.radialGradient(
                                    colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                                    center = sheenCenter,
                                    radius = sheenRadius.coerceAtLeast(1f),
                                )
                                val rimPx = overlayStyle.rimWidthDp.dp.toPx()
                                val halfRim = rimPx * 0.5f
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
                                val insetSize = Size(
                                    width = (w - rimPx).coerceAtLeast(0f),
                                    height = (h - rimPx).coerceAtLeast(0f),
                                )
                                val insetCorner = CornerRadius(
                                    x = (r - halfRim).coerceAtLeast(0f),
                                    y = (r - halfRim).coerceAtLeast(0f),
                                )
                                val rimStroke = Stroke(width = rimPx)
                                onDrawBehind {
                                    drawRoundRect(
                                        color = animatedBg,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = corner,
                                    )
                                    drawCircle(
                                        brush = sheenBrush,
                                        radius = sheenRadius,
                                        center = sheenCenter,
                                    )
                                    drawRoundRect(
                                        brush = rimBrush,
                                        topLeft = Offset(halfRim, halfRim),
                                        size = insetSize,
                                        cornerRadius = insetCorner,
                                        style = rimStroke,
                                    )
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (!isBarState && border != null) {
                            Modifier.border(border, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (phase == MorphButtonPhase.IDLE && enabled) {
                            Modifier.clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = onClick,
                            )
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Button label (visible in IDLE)
                if (!isBarState && labelAlpha.value > 0.01f) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .graphicsLayer { alpha = labelAlpha.value },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = resolvedContentColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = resolvedContentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Progress bar fill (GPU-composited scaleX)
                if (isBarState) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .graphicsLayer {
                                scaleX = currentProgress
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .background(activeFillColor),
                    )
                }
            }

            if (isBarState && readoutAlpha.value > 0.01f) {
                Row(
                    modifier = Modifier.graphicsLayer { alpha = readoutAlpha.value },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (phase == MorphButtonPhase.COMPLETE) {
                        Icon(
                            imageVector = BunkMathIcons.Check,
                            contentDescription = "Complete",
                            tint = statusColors.presentAccent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = "${(currentProgress * 100f).roundToInt()}%",
                        style = BunkMathMetricText.Code,
                        color = if (phase == MorphButtonPhase.COMPLETE) {
                            statusColors.onPresentSoft
                        } else {
                            extColors.muted
                        },
                    )
                }
            }
        }
    }
}
