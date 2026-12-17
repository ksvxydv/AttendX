package io.github.ksvxydv.attendx.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.CosmicCyan
import io.github.ksvxydv.attendx.ui.theme.CosmosSignalRed
import io.github.ksvxydv.attendx.ui.theme.LightHeroBorder
import io.github.ksvxydv.attendx.ui.theme.LightHeroInk
import io.github.ksvxydv.attendx.ui.theme.LightHeroSurfaceBottom
import io.github.ksvxydv.attendx.ui.theme.LightHeroSurfaceTop
import io.github.ksvxydv.attendx.ui.theme.LightTrackNeutral
import io.github.ksvxydv.attendx.ui.theme.ObsidianBlack
import io.github.ksvxydv.attendx.ui.theme.ObsidianDepth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class StarSpec(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val baseAlpha: Float,
    val phaseOffset: Float,
)

/**
 * Pure obsidian atmospheric backdrop with true-black depth, faint neutral vignette,
 * and ultra-subtle monochrome starlight dust in Dark Mode; clean Cosmos Studio neutral in Light Mode.
 */
@Composable
fun CosmicBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val extColors = AttendXThemeTokens.colors

    if (!extColors.isDark) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(extColors.canvas),
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                content()
            }
        }
        return
    }

    val stars = remember {
        List(36) { index ->
            // Deterministic golden-ratio distribution so starlight dust never flickers on recomposition
            val x = ((index * 0.61803398875f) % 1f)
            val y = (((index * 0.38196601125f) + 0.07f * (index % 5)) % 1f)
            val radius = when (index % 4) {
                0 -> 1.15f
                1 -> 0.9f
                else -> 0.65f
            }
            StarSpec(
                xFraction = x,
                yFraction = y,
                radiusDp = radius,
                baseAlpha = 0.045f + (index % 5) * 0.025f,
                phaseOffset = (index * 0.43f) % (2f * PI.toFloat()),
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "obsidian_starlight")
    val starPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "star_twinkle",
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Pure obsidian vertical depth (#000000 -> #060608 -> #000000)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(ObsidianBlack, ObsidianDepth, ObsidianBlack),
                ),
            )

            // Very faint neutral radial vignette so status colors pop cleanly against pure black
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.024f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.18f),
                    radius = size.maxDimension * 0.62f,
                ),
                radius = size.maxDimension * 0.62f,
                center = Offset(size.width * 0.5f, size.height * 0.18f),
            )

            // Ultra-subtle monochrome starlight dust
            stars.forEach { star ->
                val twinkle = 0.55f + 0.45f * sin(starPhase + star.phaseOffset)
                drawCircle(
                    color = Color.White.copy(alpha = (star.baseAlpha * twinkle).coerceIn(0.02f, 0.18f)),
                    radius = star.radiusDp.dp.toPx(),
                    center = Offset(size.width * star.xFraction, size.height * star.yFraction),
                )
            }
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            content()
        }
    }
}

/**
 * Hero panel matching `design.md` `hero-panel` (`rounded.xl` 20dp, obsidian interior,
 * crisp neutral top highlight border, and 20dp padding).
 */
@Composable
fun CosmicHeroPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = AttendXThemeTokens.colors
    val shape = RoundedCornerShape(20.dp)
    val borderStroke = if (extColors.isDark) {
        BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.16f),
                    Color.White.copy(alpha = 0.09f),
                ),
            ),
        )
    } else {
        BorderStroke(1.dp, LightHeroBorder)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = extColors.heroBackground,
        contentColor = extColors.heroContent,
        border = borderStroke,
        shadowElevation = if (extColors.isDark) 0.dp else 2.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!extColors.isDark) {
                        Modifier.background(
                            Brush.verticalGradient(
                                colors = listOf(LightHeroSurfaceTop, LightHeroSurfaceBottom),
                            ),
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            // Subtle neutral sheen inside obsidian hero panel (Dark Mode)
            if (extColors.isDark) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.032f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.22f),
                            radius = size.maxDimension * 0.65f,
                        ),
                        radius = size.maxDimension * 0.65f,
                        center = Offset(size.width * 0.18f, size.height * 0.22f),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * Animated cosmic orbital attendance ring with target threshold marker and gentle arc glow.
 */
@Composable
fun CosmicOrbitalRing(
    percentageText: String,
    progressFraction: Float,
    isOnTrack: Boolean,
    targetPercent: Int,
    modifier: Modifier = Modifier,
    ringSize: Dp = 112.dp,
    textStyle: TextStyle = AttendXMetricText.Title,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "orbital_ring_progress",
    )
    val transition = rememberInfiniteTransition(label = "orbital_glow")
    val glowPulse by transition.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_pulse",
    )

    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors

    val activeStart = if (isOnTrack) statusColors.presentAccent else CosmosSignalRed
    val activeEnd = if (isOnTrack) CosmicCyan else statusColors.absentAccent

    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 8.dp.toPx()
            val inset = strokeWidth / 2f + 4.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = arcSize.width / 2f

            // Subtle outer orbital hair-ring
            drawCircle(
                color = if (extColors.isDark) Color.White.copy(alpha = 0.08f) else LightTrackNeutral,
                radius = radius + 6.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            // Base track
            drawArc(
                color = if (extColors.isDark) Color.White.copy(alpha = 0.11f) else LightTrackNeutral,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )

            // Soft outer glow under active sweep
            if (animatedProgress > 0.005f) {
                drawArc(
                    color = activeStart.copy(alpha = (if (extColors.isDark) 0.22f else 0.16f) * glowPulse),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth + 6.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to activeStart,
                        0.55f to activeEnd,
                        1f to activeStart,
                        center = center,
                    ),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }

            // Target threshold tick on orbital track
            val targetAngleRad = ((-90f + 360f * (targetPercent / 100f)) * PI / 180.0)
            val innerTick = radius - strokeWidth * 0.65f
            val outerTick = radius + strokeWidth * 0.65f
            drawLine(
                color = if (extColors.isDark) {
                    Color.White.copy(alpha = 0.65f)
                } else {
                    LightHeroInk.copy(alpha = 0.55f)
                },
                start = Offset(
                    center.x + (cos(targetAngleRad) * innerTick).toFloat(),
                    center.y + (sin(targetAngleRad) * innerTick).toFloat(),
                ),
                end = Offset(
                    center.x + (cos(targetAngleRad) * outerTick).toFloat(),
                    center.y + (sin(targetAngleRad) * outerTick).toFloat(),
                ),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        Text(
            text = percentageText,
            style = textStyle,
            color = extColors.heroContent,
        )
    }
}

/**
 * Animated linear attendance progress indicator with a target-percentage tick mark.
 */
@Composable
fun AttendanceEligibilityBar(
    progressFraction: Float,
    targetPercent: Int,
    isOnTrack: Boolean,
    modifier: Modifier = Modifier,
    onDarkSurface: Boolean = false,
) {
    val animatedFraction by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "eligibility_bar_progress",
    )
    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors

    val trackColor = if (onDarkSurface || extColors.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        LightTrackNeutral
    }
    val fillBrush = if (isOnTrack) {
        Brush.horizontalGradient(listOf(statusColors.presentAccent, CosmicCyan))
    } else {
        Brush.horizontalGradient(listOf(CosmosSignalRed, statusColors.absentAccent))
    }
    val tickColor = if (onDarkSurface || extColors.isDark) {
        Color.White.copy(alpha = 0.7f)
    } else {
        LightHeroInk.copy(alpha = 0.55f)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp)),
    ) {
        val barHeight = 5.dp.toPx()
        val yOffset = (size.height - barHeight) / 2f
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, yOffset),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )

        if (animatedFraction > 0f) {
            drawRoundRect(
                brush = fillBrush,
                topLeft = Offset(0f, yOffset),
                size = Size((size.width * animatedFraction).coerceAtLeast(barHeight), barHeight),
                cornerRadius = radius,
            )
        }

        val targetX = (size.width * (targetPercent.coerceIn(1, 100) / 100f))
            .coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
        drawLine(
            color = tickColor,
            start = Offset(targetX, 0f),
            end = Offset(targetX, size.height),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}
