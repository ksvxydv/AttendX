package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics

private val FocusStageEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Tracks active modal sheets/dialogs so underlying shell content can step back cleanly. */
@Stable
class FocusStageController {
    var activeOverlayCount by mutableIntStateOf(0)
        internal set

    val isOverlayOpen: Boolean
        get() = activeOverlayCount > 0
}

val LocalFocusStageController = staticCompositionLocalOf<FocusStageController?> { null }

/** Provides a [FocusStageController] to descendant screens, sheets, and dialogs. */
@Composable
fun ProvideFocusStage(content: @Composable () -> Unit) {
    val controller = remember { FocusStageController() }
    CompositionLocalProvider(LocalFocusStageController provides controller, content = content)
}

/** Registers an active modal overlay with the nearest [FocusStageController] while composed. */
@Composable
fun FocusStageObserver(active: Boolean = true) {
    val controller = LocalFocusStageController.current ?: return
    DisposableEffect(controller, active) {
        if (active) {
            controller.activeOverlayCount++
        }
        onDispose {
            if (active && controller.activeOverlayCount > 0) {
                controller.activeOverlayCount--
            }
        }
    }
}

/**
 * Steps the underlying shell content back (`1.0 -> 0.97f` over `240ms`) when a modal sheet
 * or dialog is open, and hides background content from accessibility traversal.
 */
@Composable
fun FocusStageBackdropContent(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val controller = LocalFocusStageController.current
    val reducedMotion = rememberReducedMotion()
    val isOverlayOpen = controller?.isOverlayOpen == true

    val backdropScale by animateFloatAsState(
        targetValue = if (isOverlayOpen && !reducedMotion) 0.97f else 1f,
        animationSpec = tween(durationMillis = 240, easing = FocusStageEasing),
        label = "focus_stage_scale",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = backdropScale
                scaleY = backdropScale
            }
            .semantics {
                if (isOverlayOpen) {
                    hideFromAccessibility()
                }
            },
    ) {
        content()
    }
}
