package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Outlined heart button that fills from bottom to top like liquid with a sinusoidal
 * sloshing wave surface that settles flat full, topped by a crisp heart outline stroke.
 */
@Composable
fun LiquidHeartButton(
    liked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = if (liked) "Remove from priority subjects" else "Pin as priority subject",
    iconSize: Dp = 22.dp,
    liquidColor: Color = Color(0xFFFF3B5C),
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = BunkMathThemeTokens.colors
    val haptic = LocalHapticFeedback.current

    val fillLevel = remember { Animatable(if (liked) 1f else 0f) }
    val wavePhase = remember { Animatable(0f) }
    val popScale = remember { Animatable(1f) }
    var hasRenderedInitial by remember { mutableStateOf(false) }

    LaunchedEffect(liked, reducedMotion) {
        if (!hasRenderedInitial) {
            hasRenderedInitial = true
            fillLevel.snapTo(if (liked) 1f else 0f)
            return@LaunchedEffect
        }

        if (reducedMotion) {
            popScale.snapTo(1f)
            fillLevel.animateTo(if (liked) 1f else 0f, tween(150))
            return@LaunchedEffect
        }

        if (liked) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            launch {
                popScale.snapTo(1f)
                popScale.animateTo(1.16f, spring(stiffness = 650f, dampingRatio = 0.45f))
                popScale.animateTo(1f, spring(stiffness = 450f, dampingRatio = 0.6f))
            }
            launch {
                wavePhase.snapTo(0f)
                wavePhase.animateTo(
                    targetValue = (4f * PI).toFloat(),
                    animationSpec = tween(durationMillis = 720, easing = LinearEasing),
                )
            }
            fillLevel.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
            )
        } else {
            launch {
                popScale.animateTo(0.92f, tween(90))
                popScale.animateTo(1f, spring(stiffness = 450f, dampingRatio = 0.7f))
            }
            fillLevel.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            )
        }
    }

    val outlineColor = if (liked) {
        liquidColor
    } else if (extColors.isDark) {
        extColors.muted
    } else {
        extColors.muted
    }

    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .minimumInteractiveComponentSize()
            .semantics { this.contentDescription = contentDescription }
            .toggleable(
                value = liked,
                role = Role.Switch,
                onValueChange = onToggle,
            )
            .graphicsLayer {
                scaleX = popScale.value
                scaleY = popScale.value
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            val heartPath = buildHeartPath(w, h)
            val level = fillLevel.value.coerceIn(0f, 1f)

            if (level > 0.005f) {
                clipPath(heartPath) {
                    if (reducedMotion || level >= 0.995f) {
                        drawRect(
                            color = liquidColor.copy(alpha = if (reducedMotion) level else 1f),
                        )
                    } else {
                        val baseHeightY = h * (1f - level)
                        // Amplitude peaks mid-fill and decays cleanly to 0 as glass fills completely
                        val amplitude = (h * 0.10f) * (1f - level * 0.85f) * sin(level * PI.toFloat())
                        val phase = wavePhase.value
                        val wavePath = Path().apply {
                            moveTo(0f, h + 4f)
                            lineTo(0f, baseHeightY)
                            val steps = 20
                            for (i in 0..steps) {
                                val x = w * (i.toFloat() / steps)
                                val yOffset = amplitude * sin((i.toFloat() / steps) * (2.2f * PI.toFloat()) + phase)
                                lineTo(x, baseHeightY + yOffset)
                            }
                            lineTo(w, h + 4f)
                            close()
                        }
                        drawPath(path = wavePath, color = liquidColor)
                    }
                }
            }

            // Crisp heart outline rendered ON TOP of clipped liquid
            drawPath(
                path = heartPath,
                color = outlineColor,
                style = Stroke(
                    width = 1.65.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

private fun buildHeartPath(width: Float, height: Float): Path {
    val sx = width / 24f
    val sy = height / 24f
    return Path().apply {
        moveTo(12f * sx, 20.6f * sy)
        cubicTo(
            11.7f * sx, 20.6f * sy,
            4.2f * sx, 15.2f * sy,
            2.6f * sx, 9.7f * sy,
        )
        cubicTo(
            1.6f * sx, 6.2f * sy,
            3.9f * sx, 3.2f * sy,
            7.2f * sx, 3.2f * sy,
        )
        cubicTo(
            9.3f * sx, 3.2f * sy,
            11.1f * sx, 4.4f * sy,
            12f * sx, 6.0f * sy,
        )
        cubicTo(
            12.9f * sx, 4.4f * sy,
            14.7f * sx, 3.2f * sy,
            16.8f * sx, 3.2f * sy,
        )
        cubicTo(
            20.1f * sx, 3.2f * sy,
            22.4f * sx, 6.2f * sy,
            21.4f * sx, 9.7f * sy,
        )
        cubicTo(
            19.8f * sx, 15.2f * sy,
            12.3f * sx, 20.6f * sy,
            12f * sx, 20.6f * sy,
        )
        close()
    }
}
