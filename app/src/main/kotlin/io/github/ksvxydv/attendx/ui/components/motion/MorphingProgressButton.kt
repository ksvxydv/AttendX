package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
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
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    border: BorderStroke? = null,
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors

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
                    .clip(CircleShape)
                    .background(animatedBg)
                    .then(
                        if (!isBarState && border != null) {
                            Modifier.border(border, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (phase == MorphButtonPhase.IDLE && enabled) {
                            Modifier.clickable(onClick = onClick)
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
                                tint = contentColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = contentColor,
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
                            imageVector = AttendXIcons.Check,
                            contentDescription = "Complete",
                            tint = statusColors.presentAccent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = "${(currentProgress * 100f).roundToInt()}%",
                        style = AttendXMetricText.Code,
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
