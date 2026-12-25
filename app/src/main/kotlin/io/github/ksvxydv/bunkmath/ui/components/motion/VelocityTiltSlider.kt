package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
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
    val darkMix = rememberCurrentDarkMix()
    val foregroundMix = EclipseToggleMath.foregroundMix(darkMix)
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

    val pressMix by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "velocity_tilt_press",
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

    val trackStyle = remember(darkMix) { ObsidianGlassTokens.resolveTrack(darkMix) }
    val thumbStyle = remember(darkMix, pressMix) {
        ObsidianGlassTokens.resolve(
            level = ObsidianGlassLevel.Control,
            darkMix = darkMix,
            pressedMix = pressMix,
        )
    }
    val activeTrackColor = lerp(LightObsidianInk, Color.White, foregroundMix)
    val bubbleText = lerp(LightObsidianInk, Color.White, foregroundMix)
    val bubbleShape = remember { RoundedCornerShape(10.dp) }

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
        // Recessed liquid-glass track & raised Control glass thumb (zero draw-phase brush allocations)
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .drawWithCache {
                    val trackHeight = 6.dp.toPx()
                    val trackTop = (size.height - trackHeight) / 2f
                    val trackStart = thumbRadiusPx
                    val trackLen = (size.width - thumbRadiusPx * 2f).coerceAtLeast(0f)
                    val trackCorner = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
                    val trackRimPx = 0.75.dp.toPx()
                    val trackRimStroke = Stroke(width = trackRimPx)

                    val trackFillBrush = Brush.verticalGradient(
                        colors = listOf(trackStyle.fillTop, trackStyle.fillMid, trackStyle.fillBottom),
                        startY = trackTop,
                        endY = trackTop + trackHeight,
                    )
                    val trackRimBrush = Brush.verticalGradient(
                        colors = listOf(trackStyle.rimTop, trackStyle.rimMid, trackStyle.rimBottom),
                        startY = trackTop,
                        endY = trackTop + trackHeight,
                    )

                    val thumbDiameter = thumbRadiusPx * 2f
                    val thumbRimPx = thumbStyle.rimWidthDp.dp.toPx()
                    val thumbRimStroke = Stroke(width = thumbRimPx)
                    val thumbHaloRadius = thumbRadiusPx + 5.dp.toPx()
                    val thumbShadowAmbientOffsetY = thumbStyle.shadowAmbientOffsetYDp.dp.toPx()
                    val thumbShadowKeyOffsetY = thumbStyle.shadowOffsetYDp.dp.toPx()
                    val thumbShadowAmbientColor = Color.Black.copy(alpha = thumbStyle.shadowAmbientAlpha)
                    val thumbShadowKeyColor = Color.Black.copy(alpha = thumbStyle.shadowKeyAlpha)
                    val thumbHaloColor = lerp(
                        LightObsidianInk.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.20f),
                        darkMix,
                    )

                    val thumbFillBrush = Brush.verticalGradient(
                        colors = listOf(thumbStyle.fillTop, thumbStyle.fillMid, thumbStyle.fillBottom),
                        startY = 0f,
                        endY = thumbDiameter,
                    )
                    val thumbSheenBrush = Brush.radialGradient(
                        colors = listOf(thumbStyle.sheenColor, Color.Transparent),
                        center = Offset(thumbDiameter * 0.36f, thumbDiameter * 0.20f),
                        radius = thumbRadiusPx * 1.15f,
                    )
                    val thumbRimBrush = Brush.linearGradient(
                        colors = listOf(thumbStyle.rimTopLeft, thumbStyle.rimMid, thumbStyle.rimBottomRight),
                        start = Offset.Zero,
                        end = Offset(thumbDiameter, thumbDiameter),
                    )
                    val thumbLocalCenter = Offset(thumbRadiusPx, thumbRadiusPx)
                    val thumbRimRadius = (thumbRadiusPx - thumbRimPx * 0.5f).coerceAtLeast(1f)

                    onDrawBehind {
                        // Recessed track groove
                        drawRoundRect(
                            brush = trackFillBrush,
                            topLeft = Offset(trackStart, trackTop),
                            size = Size(trackLen, trackHeight),
                            cornerRadius = trackCorner,
                        )
                        if (trackLen > trackRimPx) {
                            drawRoundRect(
                                brush = trackRimBrush,
                                topLeft = Offset(trackStart + trackRimPx * 0.5f, trackTop + trackRimPx * 0.5f),
                                size = Size(trackLen - trackRimPx, trackHeight - trackRimPx),
                                cornerRadius = CornerRadius(
                                    (trackHeight * 0.5f - trackRimPx * 0.5f).coerceAtLeast(0f),
                                    (trackHeight * 0.5f - trackRimPx * 0.5f).coerceAtLeast(0f),
                                ),
                                style = trackRimStroke,
                            )
                        }

                        // Active monochrome fill
                        val activeLen = (trackLen * fraction).coerceAtLeast(0f)
                        if (activeLen > 0f) {
                            drawRoundRect(
                                color = activeTrackColor,
                                topLeft = Offset(trackStart, trackTop),
                                size = Size(activeLen, trackHeight),
                                cornerRadius = trackCorner,
                            )
                        }

                        // Raised Control liquid-glass thumb translated to live thumb position
                        val centerY = size.height * 0.5f
                        translate(left = thumbCenterX - thumbRadiusPx, top = centerY - thumbRadiusPx) {
                            if (pressMix > 0.01f) {
                                drawCircle(
                                    color = thumbHaloColor.copy(alpha = thumbHaloColor.alpha * pressMix),
                                    radius = thumbHaloRadius,
                                    center = thumbLocalCenter,
                                )
                            }
                            if (thumbStyle.shadowAmbientAlpha > 0.001f) {
                                drawCircle(
                                    color = thumbShadowAmbientColor,
                                    radius = thumbRadiusPx,
                                    center = Offset(thumbRadiusPx, thumbRadiusPx + thumbShadowAmbientOffsetY),
                                )
                            }
                            if (thumbStyle.shadowKeyAlpha > 0.001f) {
                                drawCircle(
                                    color = thumbShadowKeyColor,
                                    radius = thumbRadiusPx,
                                    center = Offset(thumbRadiusPx, thumbRadiusPx + thumbShadowKeyOffsetY),
                                )
                            }
                            drawCircle(
                                brush = thumbFillBrush,
                                radius = thumbRadiusPx,
                                center = thumbLocalCenter,
                            )
                            drawCircle(
                                brush = thumbSheenBrush,
                                radius = thumbRadiusPx,
                                center = thumbLocalCenter,
                            )
                            drawCircle(
                                brush = thumbRimBrush,
                                radius = thumbRimRadius,
                                center = thumbLocalCenter,
                                style = thumbRimStroke,
                            )
                        }
                    }
                },
        )

        // Floating velocity-tilted tooltip bubble anchored at its pointer tip (bottom center)
        if (bubbleAlpha.value > 0.01f && trackWidthPx > 0) {
            val stemPath = remember { Path() }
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
                        .obsidianGlass(
                            shape = bubbleShape,
                            level = ObsidianGlassLevel.Control,
                            darkMix = darkMix,
                            pressed = isDragging,
                        )
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = valueFormatter(value),
                        style = BunkMathMetricText.Code,
                        color = bubbleText,
                    )
                }
                Canvas(modifier = Modifier.size(width = 10.dp, height = 6.dp)) {
                    stemPath.reset()
                    stemPath.moveTo(0f, 0f)
                    stemPath.lineTo(size.width, 0f)
                    stemPath.lineTo(size.width / 2f, size.height)
                    stemPath.close()
                    drawPath(stemPath, color = thumbStyle.fillBottom)
                    drawLine(
                        color = thumbStyle.rimBottomRight,
                        start = Offset(0f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = 0.85.dp.toPx(),
                    )
                    drawLine(
                        color = thumbStyle.rimBottomRight,
                        start = Offset(size.width / 2f, size.height),
                        end = Offset(size.width, 0f),
                        strokeWidth = 0.85.dp.toPx(),
                    )
                }
            }
        }
    }
}
