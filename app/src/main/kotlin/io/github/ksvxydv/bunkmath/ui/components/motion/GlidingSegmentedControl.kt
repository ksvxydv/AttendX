package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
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
    val darkMix = rememberCurrentDarkMix()
    val foregroundMix = EclipseToggleMath.foregroundMix(darkMix)
    var isPressed by remember { mutableStateOf(false) }

    val pressMix by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "gliding_segment_press",
    )

    val trackStyle = remember(darkMix) { ObsidianGlassTokens.resolveTrack(darkMix) }
    val pillStyle = remember(darkMix, pressMix) {
        ObsidianGlassTokens.resolve(
            level = ObsidianGlassLevel.Control,
            darkMix = darkMix,
            pressedMix = pressMix,
        )
    }

    val activeTextColor = lerp(LightObsidianInk, Color.White, foregroundMix)
    val inactiveTextColor = lerp(
        LightObsidianInk.copy(alpha = 0.62f),
        Color.White.copy(alpha = 0.62f),
        foregroundMix,
    )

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

    val containerPaddingDp = 3.dp
    val containerShape = RoundedCornerShape(cornerRadius)
    val pillCornerDp = (cornerRadius - containerPaddingDp).coerceAtLeast(4.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val padPx = containerPaddingDp.toPx()
                val trackCornerPx = cornerRadius.toPx().coerceAtMost(h * 0.5f)
                val trackCorner = CornerRadius(trackCornerPx, trackCornerPx)
                val trackRimPx = trackStyle.rimWidthDp.dp.toPx()
                val trackHalfRim = trackRimPx * 0.5f
                val trackRimStroke = Stroke(width = trackRimPx)

                val trackClipPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = w,
                            bottom = h,
                            cornerRadius = trackCorner,
                        ),
                    )
                }
                val trackFillBrush = Brush.verticalGradient(
                    colors = listOf(trackStyle.fillTop, trackStyle.fillMid, trackStyle.fillBottom),
                    startY = 0f,
                    endY = h,
                )
                val trackInnerTopBrush = Brush.verticalGradient(
                    colors = listOf(trackStyle.innerTopShade, Color.Transparent),
                    startY = 0f,
                    endY = h * 0.30f,
                )
                val trackInnerBottomStartY = h * 0.72f
                val trackInnerBottomBrush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, trackStyle.innerBottomGlow),
                    startY = trackInnerBottomStartY,
                    endY = h,
                )
                val trackRimBrush = Brush.verticalGradient(
                    colors = listOf(trackStyle.rimTop, trackStyle.rimMid, trackStyle.rimBottom),
                    startY = 0f,
                    endY = h,
                )
                val trackInnerTopSize = Size(w, h * 0.30f)
                val trackInnerBottomSize = Size(w, (h - trackInnerBottomStartY).coerceAtLeast(0f))
                val trackInsetSize = Size(
                    width = (w - trackRimPx).coerceAtLeast(0f),
                    height = (h - trackRimPx).coerceAtLeast(0f),
                )
                val trackInsetCorner = CornerRadius(
                    (trackCornerPx - trackHalfRim).coerceAtLeast(0f),
                    (trackCornerPx - trackHalfRim).coerceAtLeast(0f),
                )

                // Active gliding pill brushes (vertical only so they remain invariant as the pill glides)
                val pillTop = padPx
                val pillHeight = (h - padPx * 2f).coerceAtLeast(0f)
                val pillEndY = (pillTop + pillHeight).coerceAtLeast(pillTop + 1f)
                val pillCornerPx = pillCornerDp.toPx().coerceAtMost(pillHeight * 0.5f)
                val pillCorner = CornerRadius(pillCornerPx, pillCornerPx)
                val pillRimPx = pillStyle.rimWidthDp.dp.toPx()
                val pillHalfRim = pillRimPx * 0.5f
                val pillRimStroke = Stroke(width = pillRimPx)
                val pillShadowAmbientOffsetY = pillStyle.shadowAmbientOffsetYDp.dp.toPx()
                val pillShadowKeyOffsetY = pillStyle.shadowOffsetYDp.dp.toPx()
                val pillShadowAmbientColor = Color.Black.copy(alpha = pillStyle.shadowAmbientAlpha)
                val pillShadowKeyColor = Color.Black.copy(alpha = pillStyle.shadowKeyAlpha)

                val pillFillBrush = Brush.verticalGradient(
                    colors = listOf(pillStyle.fillTop, pillStyle.fillMid, pillStyle.fillBottom),
                    startY = pillTop,
                    endY = pillEndY,
                )
                val pillSheenBrush = Brush.verticalGradient(
                    colors = listOf(pillStyle.sheenColor, Color.Transparent),
                    startY = pillTop,
                    endY = (pillTop + pillHeight * 0.58f).coerceAtLeast(pillTop + 1f),
                )
                val pillBottomGlowStartY = pillTop + pillHeight * 0.72f
                val pillBottomGlowBrush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, pillStyle.bottomGlowColor),
                    startY = pillBottomGlowStartY,
                    endY = pillEndY,
                )
                val pillRimBrush = Brush.verticalGradient(
                    colors = listOf(pillStyle.rimTopLeft, pillStyle.rimMid, pillStyle.rimBottomRight),
                    startY = pillTop,
                    endY = pillEndY,
                )
                val pillInsetCorner = CornerRadius(
                    (pillCornerPx - pillHalfRim).coerceAtLeast(0f),
                    (pillCornerPx - pillHalfRim).coerceAtLeast(0f),
                )

                onDrawBehind {
                    // 1. Recessed liquid-glass track
                    drawRoundRect(
                        brush = trackFillBrush,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = trackCorner,
                    )
                    clipPath(trackClipPath) {
                        drawRect(
                            brush = trackInnerTopBrush,
                            topLeft = Offset.Zero,
                            size = trackInnerTopSize,
                        )
                        drawRect(
                            brush = trackInnerBottomBrush,
                            topLeft = Offset(0f, trackInnerBottomStartY),
                            size = trackInnerBottomSize,
                        )
                    }
                    if (w > trackRimPx && h > trackRimPx) {
                        drawRoundRect(
                            brush = trackRimBrush,
                            topLeft = Offset(trackHalfRim, trackHalfRim),
                            size = trackInsetSize,
                            cornerRadius = trackInsetCorner,
                            style = trackRimStroke,
                        )
                    }

                    // 2. Gliding liquid-glass control pill
                    val left = padPx + leftEdge.value
                    val right = padPx + rightEdge.value
                    val width = (right - left).coerceAtLeast(0f)
                    if (width > 0f && pillHeight > 0f) {
                        val pillSize = Size(width, pillHeight)
                        val pillTopLeft = Offset(left, pillTop)

                        if (pillStyle.shadowAmbientAlpha > 0.001f) {
                            drawRoundRect(
                                color = pillShadowAmbientColor,
                                topLeft = Offset(left, pillTop + pillShadowAmbientOffsetY),
                                size = pillSize,
                                cornerRadius = pillCorner,
                            )
                        }
                        if (pillStyle.shadowKeyAlpha > 0.001f) {
                            drawRoundRect(
                                color = pillShadowKeyColor,
                                topLeft = Offset(left, pillTop + pillShadowKeyOffsetY),
                                size = pillSize,
                                cornerRadius = pillCorner,
                            )
                        }
                        drawRoundRect(
                            brush = pillFillBrush,
                            topLeft = pillTopLeft,
                            size = pillSize,
                            cornerRadius = pillCorner,
                        )
                        drawRoundRect(
                            brush = pillSheenBrush,
                            topLeft = pillTopLeft,
                            size = pillSize,
                            cornerRadius = pillCorner,
                        )
                        drawRoundRect(
                            brush = pillBottomGlowBrush,
                            topLeft = pillTopLeft,
                            size = pillSize,
                            cornerRadius = pillCorner,
                        )
                        if (width > pillRimPx && pillHeight > pillRimPx) {
                            drawRoundRect(
                                brush = pillRimBrush,
                                topLeft = Offset(left + pillHalfRim, pillTop + pillHalfRim),
                                size = Size(width - pillRimPx, pillHeight - pillRimPx),
                                cornerRadius = pillInsetCorner,
                                style = pillRimStroke,
                            )
                        }
                    }
                }
            }
            .padding(containerPaddingDp)
            .selectableGroup(),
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
                    .heightIn(min = 42.dp)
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
