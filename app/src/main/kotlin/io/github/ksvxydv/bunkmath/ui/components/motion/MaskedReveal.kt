package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Wipe axis for [MaskedReveal]. */
enum class MaskedRevealDirection {
    BOTTOM_UP,
    TOP_DOWN,
    LEFT_TO_RIGHT,
}

private val MaskWipeEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Directional clip-mask wipe reveal (`280–340ms`) paired with subtle `8.dp` translation and
 * soft leading opacity. Uses [rememberSaveable] keyed on [replayKey] when [onlyOnce] is true
 * so hero surfaces never replay on recomposition, scrolling, or tab switches.
 */
@Composable
fun MaskedReveal(
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    replayKey: String? = null,
    direction: MaskedRevealDirection = MaskedRevealDirection.BOTTOM_UP,
    durationMs: Int = 310,
    travelOffset: Dp = 8.dp,
    onlyOnce: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var hasRevealed by rememberSaveable(replayKey) { mutableStateOf(false) }

    if (onlyOnce && hasRevealed && visible) {
        Box(modifier = modifier) {
            content()
        }
        return
    }

    val progress = remember { Animatable(if (visible) 0f else 0f) }
    val travelPx = with(LocalDensity.current) { travelOffset.toPx() }

    LaunchedEffect(visible, reducedMotion, durationMs, onlyOnce) {
        if (visible) {
            if (onlyOnce && hasRevealed) {
                progress.snapTo(1f)
            } else {
                progress.snapTo(0f)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 140 else durationMs,
                        easing = MaskWipeEasing,
                    ),
                )
                hasRevealed = true
            }
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = if (reducedMotion) 100 else 180),
            )
        }
    }

    val p = progress.value.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .graphicsLayer {
                if (reducedMotion) {
                    alpha = p
                } else {
                    alpha = 0.2f + 0.8f * p
                    when (direction) {
                        MaskedRevealDirection.BOTTOM_UP -> translationY = travelPx * (1f - p)
                        MaskedRevealDirection.TOP_DOWN -> translationY = -travelPx * (1f - p)
                        MaskedRevealDirection.LEFT_TO_RIGHT -> translationX = -travelPx * (1f - p)
                    }
                }
            }
            .drawWithContent {
                if (reducedMotion || p >= 0.999f) {
                    drawContent()
                    return@drawWithContent
                }
                if (p <= 0.001f) return@drawWithContent

                when (direction) {
                    MaskedRevealDirection.BOTTOM_UP -> {
                        clipRect(top = size.height * (1f - p)) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    MaskedRevealDirection.TOP_DOWN -> {
                        clipRect(bottom = size.height * p) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    MaskedRevealDirection.LEFT_TO_RIGHT -> {
                        clipRect(right = size.width * p) {
                            this@drawWithContent.drawContent()
                        }
                    }
                }
            },
    ) {
        content()
    }
}
