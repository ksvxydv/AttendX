package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlin.math.roundToInt

/**
 * High-stakes destructive button that fills linearly left-to-right while held (`holdDurationMs`),
 * drains back proportionally on early release, and cleanly inverts text & icon contrast
 * letter-by-letter via a clipped overlay layer.
 */
@Composable
fun HoldToConfirmButton(
    text: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    holdDurationMs: Int = 1150,
    drainDurationMs: Int = 300,
    shape: Shape = CircleShape,
) {
    val reducedMotion = rememberReducedMotion()
    val darkMix = rememberCurrentDarkMix()
    val statusColors = BunkMathThemeTokens.statusColors
    val haptic = LocalHapticFeedback.current

    val softBackground = statusColors.absentSoftContainer
    val softContent = statusColors.onAbsentSoft
    val solidBackground = statusColors.absentFill
    val solidContent = statusColors.onAbsentFilled
    // Light mode's soft container is opaque, so soften it over Control glass; Dark mode is already translucent.
    val softTintAlpha = (0.58f + 0.42f * darkMix) * if (enabled) 1f else 0.45f

    val progress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }
    var confirmedThisPress by remember { mutableStateOf(false) }
    val currentOnConfirm by rememberUpdatedState(onConfirm)

    LaunchedEffect(isHolding, enabled, reducedMotion) {
        if (!enabled) {
            isHolding = false
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        if (isHolding && !confirmedThisPress) {
            val remainingFraction = (1f - progress.value).coerceIn(0f, 1f)
            val duration = (holdDurationMs * remainingFraction).roundToInt().coerceAtLeast(16)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = duration, easing = LinearEasing),
            )
            if (progress.value >= 0.999f && isHolding && !confirmedThisPress) {
                confirmedThisPress = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                currentOnConfirm()
                // Reset after brief completion beat so button stays clean if dialog stays open
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 120 else 220,
                        easing = FastOutSlowInEasing,
                    ),
                )
                isHolding = false
            }
        } else {
            val current = progress.value.coerceIn(0f, 1f)
            if (current > 0f) {
                val drainMs = (drainDurationMs * current).roundToInt().coerceAtLeast(45)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 120 else drainMs,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        }
    }

    val pressScale = if (!reducedMotion && isHolding) 0.985f else 1f

    Box(
        modifier = modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .obsidianGlass(
                shape = shape,
                level = ObsidianGlassLevel.Control,
                darkMix = darkMix,
                pressed = isHolding,
                enabled = enabled,
            )
            .clip(shape)
            .border(
                border = BorderStroke(
                    width = 1.dp,
                    color = statusColors.absentAccent.copy(alpha = if (enabled) 0.40f else 0.16f),
                ),
                shape = shape,
            )
            .semantics {
                role = Role.Button
                contentDescription = "$text. Press and hold to confirm."
                onClick(label = "Hold to confirm") {
                    false
                }
            }
            .focusable(enabled = enabled)
            .onFocusChanged { focusState ->
                if (!focusState.isFocused && isHolding) {
                    isHolding = false
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (!enabled) return@onPreviewKeyEvent false
                val isConfirmKey = keyEvent.key == Key.Spacebar || keyEvent.key == Key.Enter
                if (!isConfirmKey) return@onPreviewKeyEvent false

                when (keyEvent.type) {
                    KeyEventType.KeyDown -> {
                        if (keyEvent.nativeKeyEvent.repeatCount == 0 && !isHolding) {
                            confirmedThisPress = false
                            isHolding = true
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        isHolding = false
                        confirmedThisPress = false
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    confirmedThisPress = false
                    isHolding = true
                    waitForUpOrCancellation()
                    isHolding = false
                    confirmedThisPress = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Layer 1: Translucent danger wash over Control liquid-glass base
        HoldButtonContentRow(
            text = text,
            icon = icon,
            backgroundColor = softBackground.copy(alpha = softBackground.alpha * softTintAlpha),
            contentColor = softContent.copy(alpha = if (enabled) 1f else 0.5f),
            modifier = Modifier.matchParentSize(),
        )

        // Layer 2: Solid danger overlay clipped dynamically by current progress for crisp letter inversion
        HoldButtonContentRow(
            text = text,
            icon = icon,
            backgroundColor = solidBackground,
            contentColor = solidContent,
            addGlassSheen = true,
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    val clipWidth = size.width * progress.value.coerceIn(0f, 1f)
                    if (clipWidth > 0f) {
                        clipRect(right = clipWidth) {
                            this@drawWithContent.drawContent()
                        }
                    }
                },
        )

        // Invisible sizing child to give Box intrinsic width & height when used outside fillMaxWidth
        HoldButtonContentRow(
            text = text,
            icon = icon,
            backgroundColor = Color.Transparent,
            contentColor = Color.Transparent,
            modifier = Modifier.graphicsLayer { alpha = 0f },
        )
    }
}

@Composable
private fun HoldButtonContentRow(
    text: String,
    icon: ImageVector?,
    backgroundColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    addGlassSheen: Boolean = false,
) {
    Row(
        modifier = modifier
            .background(backgroundColor)
            .then(
                if (addGlassSheen) {
                    Modifier.drawWithCache {
                        val sheenBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.08f),
                            ),
                            startY = 0f,
                            endY = size.height,
                        )
                        onDrawBehind {
                            drawRect(
                                brush = sheenBrush,
                                topLeft = Offset.Zero,
                                size = size,
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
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
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
