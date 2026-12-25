package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/**
 * Adds damped elastic overscroll past the top and bottom edges of a primary scrollable list
 * using GPU-composited `graphicsLayer { translationY }`, with zero per-frame layout passes
 * and zero interference with normal fling velocity. Disabled under reduced motion.
 *
 * Do NOT apply to modal bottom sheets (`BunkMathModalBottomSheet`).
 */
fun Modifier.rubberBandOverscroll(
    maxPull: Dp = 48.dp,
    resistanceK: Dp = 180.dp,
    enabled: Boolean = true,
): Modifier = composed {
    val reducedMotion = rememberReducedMotion()
    if (!enabled || reducedMotion) {
        return@composed this
    }

    val density = LocalDensity.current
    val maxPullPx = with(density) { maxPull.toPx() }
    val kPx = with(density) { resistanceK.toPx().coerceAtLeast(1f) }

    val scope = rememberCoroutineScope()
    var rawPull by remember { mutableFloatStateOf(0f) }
    val visualOffset = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            rawPull = 0f
            visualOffset.snapTo(0f)
        }
    }

    fun dampedOffsetFor(raw: Float): Float {
        if (raw == 0f) return 0f
        return sign(raw) * maxPullPx * (1f - exp(-abs(raw) / kPx))
    }

    val connection = remember(maxPullPx, kPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || rawPull == 0f || available.y == 0f) {
                    return Offset.Zero
                }
                // Unwind overscroll smoothly before forwarding drag back into the list
                if (rawPull > 0f && available.y < 0f) {
                    val nextRaw = (rawPull + available.y).coerceAtLeast(0f)
                    val consumedY = nextRaw - rawPull
                    rawPull = nextRaw
                    scope.launch { visualOffset.snapTo(dampedOffsetFor(rawPull)) }
                    return Offset(0f, consumedY)
                }
                if (rawPull < 0f && available.y > 0f) {
                    val nextRaw = (rawPull + available.y).coerceAtMost(0f)
                    val consumedY = nextRaw - rawPull
                    rawPull = nextRaw
                    scope.launch { visualOffset.snapTo(dampedOffsetFor(rawPull)) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f) {
                    return Offset.Zero
                }
                rawPull += available.y
                val damped = dampedOffsetFor(rawPull)
                scope.launch { visualOffset.snapTo(damped) }
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (rawPull != 0f || visualOffset.value != 0f) {
                    rawPull = 0f
                    scope.launch {
                        visualOffset.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 350f),
                        )
                    }
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (rawPull != 0f || visualOffset.value != 0f) {
                    rawPull = 0f
                    scope.launch {
                        visualOffset.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 350f),
                        )
                    }
                }
                return Velocity.Zero
            }
        }
    }

    this
        .nestedScroll(connection)
        .graphicsLayer {
            translationY = visualOffset.value
        }
}
