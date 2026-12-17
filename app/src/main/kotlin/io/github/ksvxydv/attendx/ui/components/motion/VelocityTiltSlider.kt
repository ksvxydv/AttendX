package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.LightObsidianInk
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Custom integer range slider with a floating value bubble above the thumb that
 * tilts opposite to drag velocity (`TransformOrigin(0.5f, 1f)` at the stem tip)
 * and springs upright smoothly when drag velocity stops or the pointer lifts.
 */
@Composable
fun VelocityTiltSlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: IntRange = 1..100,
    valueFormatter: (Int) -> String = { "$it%" },
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = AttendXThemeTokens.colors
    val density = LocalDensity.current

    val minVal = valueRange.first
    val maxVal = valueRange.last.coerceAtLeast(minVal + 1)
    val span = (maxVal - minVal).toFloat()
    val fraction = ((value - minVal) / span).coerceIn(0f, 1f)

    var trackWidthPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var targetTiltAngle by remember { mutableFloatStateOf(0f) }
    var lastMoveTimestamp by remember { mutableStateOf(0L) }

    val thumbRadiusDp = 11.dp
    val thumbRadiusPx = with(density) { thumbRadiusDp.toPx() }
    val bubbleWidthPx = with(density) { 48.dp.toPx() }
    val bubbleStemGapPx = with(density) { 42.dp.toPx() }

    val animatedAngle by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else targetTiltAngle,
        animationSpec = spring(stiffness = 300f, dampingRatio = 0.56f),
        label = "velocity_tilt_angle",
    )

    val bubbleAlpha = remember { Animatable(0f) }
    val bubbleScale = remember { Animatable(0.85f) }

    LaunchedEffect(isDragging, reducedMotion) {
        if (isDragging) {
            if (reducedMotion) {
                bubbleScale.snapTo(1f)
                bubbleAlpha.animateTo(1f, tween(120))
            } else {
                bubbleScale.animateTo(1f, spring(stiffness = 500f, dampingRatio = 0.72f))
                bubbleAlpha.animateTo(1f, tween(100))
            }
        } else {
            targetTiltAngle = 0f
            bubbleAlpha.animateTo(0f, tween(140))
            bubbleScale.snapTo(0.85f)
        }
    }

    // Settle bubble upright naturally when user pauses finger while still holding
    LaunchedEffect(lastMoveTimestamp, isDragging) {
        if (isDragging && lastMoveTimestamp > 0L) {
            delay(55L)
            targetTiltAngle = 0f
        }
    }

    val activeTrackColor = if (extColors.isDark) {
        extColors.cyanHighlight
    } else {
        LightObsidianInk
    }
    val inactiveTrackColor = if (extColors.isDark) Color(0xFF23252E) else Color(0xFFE0E2E8)
    val thumbColor = if (extColors.isDark) Color.White else LightObsidianInk
    val bubbleBg = if (extColors.isDark) Color(0xFFF5F5F7) else LightObsidianInk
    val bubbleText = if (extColors.isDark) Color(0xFF090A0C) else Color.White

    fun positionToValue(xPx: Float): Int {
        val usableWidth = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
        val rawFraction = ((xPx - thumbRadiusPx) / usableWidth).coerceIn(0f, 1f)
        return (minVal + (rawFraction * span)).roundToInt().coerceIn(minVal, maxVal)
    }

    val usableWidth = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(0f)
    val thumbCenterX = thumbRadiusPx + fraction * usableWidth

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .onSizeChanged { trackWidthPx = it.width }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.toFloat(),
                    range = minVal.toFloat()..maxVal.toFloat(),
                    steps = (maxVal - minVal - 1).coerceAtLeast(0),
                )
                setProgress { target ->
                    val clamped = target.roundToInt().coerceIn(minVal, maxVal)
                    if (clamped != value) {
                        onValueChange(clamped)
                        true
                    } else {
                        false
                    }
                }
            }
            .pointerInput(minVal, maxVal, trackWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isDragging = true
                    targetTiltAngle = 0f
                    onValueChange(positionToValue(down.position.x))

                    var prevX = down.position.x
                    var prevTime = down.uptimeMillis
                    var vSmooth = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()

                        val now = change.uptimeMillis
                        val dt = max(now - prevTime, 1L).toFloat()
                        val dx = change.position.x - prevX
                        val vRaw = dx / dt
                        vSmooth = 0.7f * vSmooth + 0.3f * vRaw

                        targetTiltAngle = (-vSmooth * 14f).coerceIn(-25f, 25f)
                        lastMoveTimestamp = now
                        prevX = change.position.x
                        prevTime = now

                        onValueChange(positionToValue(change.position.x))
                    }

                    targetTiltAngle = 0f
                    isDragging = false
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Track & Thumb Canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        ) {
            val trackHeight = 6.dp.toPx()
            val trackTop = (size.height - trackHeight) / 2f
            val trackStart = thumbRadiusPx
            val trackLen = (size.width - thumbRadiusPx * 2f).coerceAtLeast(0f)

            drawRoundRect(
                color = inactiveTrackColor,
                topLeft = Offset(trackStart, trackTop),
                size = Size(trackLen, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )

            val activeLen = (trackLen * fraction).coerceAtLeast(0f)
            if (activeLen > 0f) {
                drawRoundRect(
                    color = activeTrackColor,
                    topLeft = Offset(trackStart, trackTop),
                    size = Size(activeLen, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                )
            }

            // Thumb outer halo on drag
            val center = Offset(thumbCenterX, size.height / 2f)
            if (isDragging) {
                drawCircle(
                    color = activeTrackColor.copy(alpha = 0.22f),
                    radius = thumbRadiusPx + 5.dp.toPx(),
                    center = center,
                )
            }
            drawCircle(
                color = thumbColor,
                radius = thumbRadiusPx,
                center = center,
            )
            if (!extColors.isDark) {
                drawCircle(
                    color = Color.White,
                    radius = thumbRadiusPx * 0.42f,
                    center = center,
                )
            }
        }

        // Floating velocity-tilted tooltip bubble anchored at its pointer tip (bottom center)
        if (bubbleAlpha.value > 0.01f && trackWidthPx > 0) {
            Column(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (thumbCenterX - bubbleWidthPx / 2f).roundToInt(),
                            y = (-bubbleStemGapPx).roundToInt(),
                        )
                    }
                    .size(width = 48.dp, height = 38.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        rotationZ = animatedAngle
                        alpha = bubbleAlpha.value
                        scaleX = bubbleScale.value
                        scaleY = bubbleScale.value
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(bubbleBg)
                        .border(1.dp, extColors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = valueFormatter(value),
                        style = AttendXMetricText.Code,
                        color = bubbleText,
                    )
                }
                Canvas(modifier = Modifier.size(width = 10.dp, height = 6.dp)) {
                    val stem = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width / 2f, size.height)
                        close()
                    }
                    drawPath(stem, color = bubbleBg)
                }
            }
        }
    }
}
