package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.CosmosPureWhite
import io.github.ksvxydv.attendx.ui.theme.LightHeroBorder
import io.github.ksvxydv.attendx.ui.theme.LightObsidianInk
import io.github.ksvxydv.attendx.ui.theme.LightTrackSurface
import kotlinx.coroutines.launch

/**
 * Segmented control where the active background pill stretches horizontally as it glides:
 * the leading edge shoots out first while the trailing edge catches up cleanly,
 * with full mid-flight interruptibility and zero layout reflow.
 */
@Composable
fun <T> GlidingSegmentedControl(
    options: List<T>,
    selectedIndex: Int,
    onSelect: (Int, T) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
) {
    if (options.isEmpty()) return

    val reducedMotion = rememberReducedMotion()
    val extColors = AttendXThemeTokens.colors

    val containerColor = if (extColors.isDark) extColors.subtleSurface else LightTrackSurface
    val pillColor = if (extColors.isDark) {
        MaterialTheme.colorScheme.primary
    } else {
        CosmosPureWhite
    }
    val activeTextColor = if (extColors.isDark) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        LightObsidianInk
    }
    val inactiveTextColor = extColors.muted

    val itemBounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val leftEdge = remember { Animatable(0f) }
    val rightEdge = remember { Animatable(0f) }
    var previousIndex by remember { mutableIntStateOf(selectedIndex) }
    var hasSnappedInitial by remember { mutableStateOf(false) }

    val clampedSelected = selectedIndex.coerceIn(0, options.lastIndex)
    val currentBounds = itemBounds[clampedSelected]

    LaunchedEffect(clampedSelected, currentBounds, reducedMotion) {
        val target = currentBounds ?: return@LaunchedEffect
        val (targetLeft, targetRight) = target

        if (!hasSnappedInitial || reducedMotion) {
            leftEdge.snapTo(targetLeft)
            rightEdge.snapTo(targetRight)
            hasSnappedInitial = true
            previousIndex = clampedSelected
            return@LaunchedEffect
        }

        val movingRight = clampedSelected >= previousIndex
        previousIndex = clampedSelected

        val fastSpring = spring<Float>(stiffness = 500f, dampingRatio = 0.72f)
        val catchUpSpring = spring<Float>(stiffness = 280f, dampingRatio = 0.80f)

        val leftSpec = if (movingRight) catchUpSpring else fastSpring
        val rightSpec = if (movingRight) fastSpring else catchUpSpring

        launch { leftEdge.animateTo(targetLeft, animationSpec = leftSpec) }
        launch { rightEdge.animateTo(targetRight, animationSpec = rightSpec) }
    }

    val containerShape = RoundedCornerShape(cornerRadius)
    val pillCornerDp = (cornerRadius - 2.dp).coerceAtLeast(4.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(containerColor)
            .border(BorderStroke(1.dp, extColors.border), containerShape)
            .padding(3.dp)
            .selectableGroup()
            .drawBehind {
                val left = leftEdge.value
                val right = rightEdge.value
                val width = (right - left).coerceAtLeast(0f)
                if (width > 0f) {
                    val radiusPx = pillCornerDp.toPx()
                    if (!extColors.isDark) {
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.06f),
                            topLeft = Offset(left, 1.dp.toPx()),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                    }
                    drawRoundRect(
                        color = pillColor,
                        topLeft = Offset(left, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    if (!extColors.isDark) {
                        drawRoundRect(
                            color = LightHeroBorder,
                            topLeft = Offset(left, 0f),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == clampedSelected
            val textColor by animateColorAsState(
                targetValue = if (selected) activeTextColor else inactiveTextColor,
                animationSpec = tween(durationMillis = if (reducedMotion) 150 else 180),
                label = "gliding_tab_text_$index",
            )
            val interactionSource = remember { MutableInteractionSource() }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(pillCornerDp))
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInParent()
                        val pair = bounds.left to bounds.right
                        if (itemBounds[index] != pair) {
                            itemBounds[index] = pair
                        }
                    }
                    .selectable(
                        selected = selected,
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index, option) },
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelProvider(option),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
