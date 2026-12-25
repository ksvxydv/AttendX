package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.launch

@Immutable
data class OriginMenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

private enum class MenuPlacementCorner {
    BELOW_LEFT,
    BELOW_RIGHT,
    ABOVE_LEFT,
    ABOVE_RIGHT,
}

private val MenuEnterEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * Context menu that scales out directly from the trigger button's anchor corner
 * (accounting for viewport collision flips) and collapses back cleanly when dismissed.
 */
@Composable
fun OriginAwareMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: List<OriginMenuAction>,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = BunkMathThemeTokens.colors
    val darkMix = rememberCurrentDarkMix()
    val density = LocalDensity.current

    var isMounted by remember { mutableStateOf(expanded) }
    var placementCorner by remember { mutableStateOf(MenuPlacementCorner.BELOW_LEFT) }

    val scaleAnim = remember { Animatable(0.85f) }
    val alphaAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }

    val initialOffsetYPx = with(density) { 4.dp.toPx() }

    LaunchedEffect(expanded, reducedMotion) {
        if (expanded) {
            isMounted = true
            val isAbove = placementCorner == MenuPlacementCorner.ABOVE_LEFT ||
                placementCorner == MenuPlacementCorner.ABOVE_RIGHT
            val startOffset = if (reducedMotion) 0f else if (isAbove) initialOffsetYPx else -initialOffsetYPx
            if (reducedMotion) {
                scaleAnim.snapTo(1f)
                offsetYAnim.snapTo(0f)
                alphaAnim.animateTo(1f, tween(150))
            } else {
                scaleAnim.snapTo(0.85f)
                offsetYAnim.snapTo(startOffset)
                launch {
                    scaleAnim.animateTo(1f, tween(200, easing = MenuEnterEasing))
                }
                launch {
                    alphaAnim.animateTo(1f, tween(180, easing = MenuEnterEasing))
                }
                launch {
                    offsetYAnim.animateTo(0f, tween(200, easing = MenuEnterEasing))
                }
            }
        } else if (isMounted) {
            if (reducedMotion) {
                alphaAnim.animateTo(0f, tween(120))
            } else {
                launch {
                    scaleAnim.animateTo(0.92f, tween(130, easing = FastOutLinearInEasing))
                }
                alphaAnim.animateTo(0f, tween(125, easing = FastOutLinearInEasing))
            }
            isMounted = false
        }
    }

    if (!isMounted) return

    val marginPx = with(density) { 8.dp.roundToPx() }
    val gapPx = with(density) { 4.dp.roundToPx() }

    val positionProvider = remember(marginPx, gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val spaceBelow = windowSize.height - anchorBounds.bottom - marginPx
                val showBelow = spaceBelow >= popupContentSize.height ||
                    spaceBelow >= (anchorBounds.top - marginPx)

                // Default aligns right edge of menu with right edge of trigger (opens below-left)
                val alignRightEdge = anchorBounds.right - popupContentSize.width >= marginPx
                val x = if (alignRightEdge) {
                    (anchorBounds.right - popupContentSize.width).coerceIn(
                        marginPx,
                        (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx),
                    )
                } else {
                    anchorBounds.left.coerceIn(
                        marginPx,
                        (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx),
                    )
                }
                val y = if (showBelow) {
                    (anchorBounds.bottom + gapPx).coerceAtMost(
                        (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx),
                    )
                } else {
                    (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(marginPx)
                }

                placementCorner = when {
                    showBelow && alignRightEdge -> MenuPlacementCorner.BELOW_LEFT
                    showBelow && !alignRightEdge -> MenuPlacementCorner.BELOW_RIGHT
                    !showBelow && alignRightEdge -> MenuPlacementCorner.ABOVE_LEFT
                    else -> MenuPlacementCorner.ABOVE_RIGHT
                }

                return IntOffset(x, y)
            }
        }
    }

    val transformOrigin = when (placementCorner) {
        MenuPlacementCorner.BELOW_LEFT -> TransformOrigin(1f, 0f)
        MenuPlacementCorner.BELOW_RIGHT -> TransformOrigin(0f, 0f)
        MenuPlacementCorner.ABOVE_LEFT -> TransformOrigin(1f, 1f)
        MenuPlacementCorner.ABOVE_RIGHT -> TransformOrigin(0f, 1f)
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        val menuShape = RoundedCornerShape(18.dp)
        val itemShape = RoundedCornerShape(12.dp)
        Surface(
            modifier = modifier
                .widthIn(min = 176.dp, max = 236.dp)
                .graphicsLayer {
                    this.transformOrigin = transformOrigin
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    alpha = alphaAnim.value
                    translationY = offsetYAnim.value
                }
                .obsidianGlass(
                    shape = menuShape,
                    level = ObsidianGlassLevel.ModalSheet,
                    darkMix = darkMix,
                ),
            shape = menuShape,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val standardActions = actions.filter { !it.isDestructive }
                val destructiveActions = actions.filter { it.isDestructive }
                val orderedActions = if (standardActions.isNotEmpty() && destructiveActions.isNotEmpty()) {
                    standardActions + listOf<OriginMenuAction?>(null) + destructiveActions
                } else {
                    standardActions + destructiveActions
                }

                orderedActions.forEach { action ->
                    if (action == null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 6.dp),
                            color = extColors.border,
                        )
                    } else {
                        val contentColor = if (action.isDestructive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(itemShape)
                                .clickable {
                                    onDismissRequest()
                                    action.onClick()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (action.icon != null) {
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = null,
                                    tint = contentColor,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = contentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Convenience Box wrapping an overflow anchor and its [OriginAwareMenu]. */
@Composable
fun OriginAwareMenuAnchor(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: List<OriginMenuAction>,
    modifier: Modifier = Modifier,
    trigger: @Composable () -> Unit,
) {
    Box(modifier = modifier) {
        trigger()
        OriginAwareMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            actions = actions,
        )
    }
}
