package io.github.ksvxydv.bunkmath.ui.components.motion

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val IconMorphEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Overlapping icon transition that swaps between states using simultaneous crossfade,
 * subtle scale (`0.82 <-> 1.0`), and GPU `Modifier.blur(4.dp)` on Android 12+ (API 31+),
 * degrading cleanly to `scale + alpha` on API < 31 and a crisp fade under reduced motion.
 */
@Composable
fun <T> BlurCrossfadeIcon(
    targetState: T,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    durationMillis: Int = 200,
    tint: Color = LocalContentColor.current,
    iconProvider: (T) -> ImageVector,
) {
    val reducedMotion = rememberReducedMotion()
    var currentState by remember { mutableStateOf(targetState) }
    var previousState by remember { mutableStateOf<T?>(null) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(targetState, reducedMotion, durationMillis) {
        if (targetState != currentState) {
            previousState = currentState
            currentState = targetState
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (reducedMotion) minOf(durationMillis, 140) else durationMillis,
                    easing = IconMorphEasing,
                ),
            )
            previousState = null
        }
    }

    val p = progress.value.coerceIn(0f, 1f)
    val supportsBlur = !reducedMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val outgoing = previousState
        if (outgoing != null && p < 0.999f) {
            val outgoingScale = if (reducedMotion) 1f else 1f - 0.18f * p
            val outgoingBlur = if (supportsBlur) (4f * p).dp else 0.dp
            Icon(
                imageVector = iconProvider(outgoing),
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(iconSize)
                    .then(if (outgoingBlur > 0.dp) Modifier.blur(outgoingBlur) else Modifier)
                    .graphicsLayer {
                        alpha = 1f - p
                        scaleX = outgoingScale
                        scaleY = outgoingScale
                    },
            )
        }

        val incomingScale = if (reducedMotion) 1f else 0.82f + 0.18f * p
        val incomingBlur = if (supportsBlur && p < 0.999f) (4f * (1f - p)).dp else 0.dp
        Icon(
            imageVector = iconProvider(currentState),
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .size(iconSize)
                .then(if (incomingBlur > 0.dp) Modifier.blur(incomingBlur) else Modifier)
                .graphicsLayer {
                    alpha = p
                    scaleX = incomingScale
                    scaleY = incomingScale
                },
        )
    }
}
