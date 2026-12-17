package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.launch

/**
 * Layered magnetic container that pulls toward fine pointers (mouse/trackpad/stylus) on hover
 * (`0.20x` container, `+0.15x` inner content = `0.35x` total parallax) and springs back on exit.
 * Coarse touch pointers skip hover magnetism and receive a crisp damped press micro-scale instead.
 */
@Composable
fun MagneticContainer(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxDisplacementPx: Float = 18f,
    content: @Composable (innerParallaxModifier: Modifier) -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var isPressed by remember { mutableStateOf(false) }

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    val pressScale = remember { Animatable(1f) }

    LaunchedEffect(isPressed, reducedMotion, enabled) {
        val target = if (enabled && isPressed && !reducedMotion) 0.965f else 1f
        if (reducedMotion) {
            pressScale.snapTo(1f)
        } else {
            pressScale.animateTo(
                targetValue = target,
                animationSpec = spring(stiffness = 550f, dampingRatio = 0.7f),
            )
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .pointerInput(enabled, reducedMotion, boxSize) {
                if (!enabled || reducedMotion) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        val isFinePointer = change.type == PointerType.Mouse ||
                            change.type == PointerType.Stylus
                        if (!isFinePointer) continue

                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                if (boxSize.width > 0 && boxSize.height > 0) {
                                    val centerX = boxSize.width / 2f
                                    val centerY = boxSize.height / 2f
                                    val dx = (change.position.x - centerX)
                                        .coerceIn(-maxDisplacementPx * 3f, maxDisplacementPx * 3f)
                                    val dy = (change.position.y - centerY)
                                        .coerceIn(-maxDisplacementPx * 3f, maxDisplacementPx * 3f)
                                    scope.launch {
                                        offsetX.animateTo(
                                            targetValue = dx,
                                            animationSpec = tween(durationMillis = 60),
                                        )
                                    }
                                    scope.launch {
                                        offsetY.animateTo(
                                            targetValue = dy,
                                            animationSpec = tween(durationMillis = 60),
                                        )
                                    }
                                }
                            }
                            PointerEventType.Exit -> {
                                scope.launch {
                                    offsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(stiffness = 180f, dampingRatio = 0.56f),
                                    )
                                }
                                scope.launch {
                                    offsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(stiffness = 180f, dampingRatio = 0.56f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
            .graphicsLayer {
                translationX = offsetX.value * 0.20f
                translationY = offsetY.value * 0.20f
                scaleX = pressScale.value
                scaleY = pressScale.value
            },
    ) {
        val innerModifier = Modifier.graphicsLayer {
            translationX = offsetX.value * 0.15f
            translationY = offsetY.value * 0.15f
        }
        content(innerModifier)
    }
}
