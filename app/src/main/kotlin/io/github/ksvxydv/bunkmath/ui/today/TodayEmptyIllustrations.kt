package io.github.ksvxydv.bunkmath.ui.today

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.CosmicCyan
import io.github.ksvxydv.bunkmath.ui.theme.StatusAbsentAccent
import io.github.ksvxydv.bunkmath.ui.theme.StatusPresentNeon
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Contextual Today Dashboard illustration states driven by today's scheduled & marked classes. */
enum class TodayIllustrationState(
    val title: String,
    val subtitle: String,
) {
    NO_CLASSES(
        title = "No classes scheduled today",
        subtitle = "Enjoy your free day!",
    ),
    ALL_ATTENDED(
        title = "Perfect day! 100% attended",
        subtitle = "Keep the streak going!",
    ),
    ALL_MISSED(
        title = "Zero classes attended today",
        subtitle = "Reset and recover tomorrow",
    ),
    ALL_CANCELLED(
        title = "All classes were cancelled today",
        subtitle = "Unscheduled free day!",
    ),
}

/**
 * Dedicated minimalist animated Canvas visual card for Today Dashboard contextual states (Cases A–D).
 */
@Composable
fun TodayContextualIllustrationCard(
    state: TodayIllustrationState,
    modifier: Modifier = Modifier,
    subtitleOverride: String? = null,
) {
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors

    val accentBorder = when (state) {
        TodayIllustrationState.NO_CLASSES -> extColors.border
        TodayIllustrationState.ALL_ATTENDED -> statusColors.presentAccent.copy(alpha = 0.34f)
        TodayIllustrationState.ALL_MISSED -> statusColors.absentAccent.copy(alpha = 0.30f)
        TodayIllustrationState.ALL_CANCELLED -> statusColors.cancelledDot.copy(alpha = 0.34f)
    }

    StripeCard(
        modifier = modifier,
        borderColor = accentBorder,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TodayAnimatedIllustration(
                state = state,
                modifier = Modifier.size(width = 200.dp, height = 104.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitleOverride ?: state.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = extColors.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun TodayAnimatedIllustration(
    state: TodayIllustrationState,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "today_generative_visual")
    val orbitalPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbital_phase",
    )
    val breathPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath_phase",
    )

    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    val isDark = extColors.isDark
    val silver = if (isDark) Color(0xFFE2E4E9) else Color(0xFF1F2329)
    val emerald = if (isDark) StatusPresentNeon else statusColors.presentAccent
    val iceBlue = if (isDark) CosmicCyan else statusColors.cancelledFill
    val crimson = if (isDark) StatusAbsentAccent else statusColors.absentFill

    Canvas(modifier = modifier) {
        when (state) {
            TodayIllustrationState.ALL_ATTENDED -> drawHarmonicOrbitalAlignment(
                orbitalPhase = orbitalPhase,
                breathPhase = breathPhase,
                isDark = isDark,
                silver = silver,
                emerald = emerald,
            )
            TodayIllustrationState.ALL_MISSED -> drawSolarEclipseReset(
                orbitalPhase = orbitalPhase,
                breathPhase = breathPhase,
                isDark = isDark,
                silver = silver,
                crimson = crimson,
            )
            TodayIllustrationState.NO_CLASSES -> drawWireframeAstrolabe(
                orbitalPhase = orbitalPhase,
                breathPhase = breathPhase,
                silver = silver,
                muted = extColors.muted,
            )
            TodayIllustrationState.ALL_CANCELLED -> drawSuspendedRipples(
                orbitalPhase = orbitalPhase,
                isDark = isDark,
                iceBlue = iceBlue,
                silver = silver,
            )
        }
    }
}

/**
 * CASE A — All Classes Attended: "Harmonic Orbital Alignment"
 * Opposite-rotating ultra-thin silver/emerald telemetry rings, subtle radial emerald aura pulse
 * behind a minimal glass ring with a precision checkmark, and fine orbiting light particles.
 */
private fun DrawScope.drawHarmonicOrbitalAlignment(
    orbitalPhase: Float,
    breathPhase: Float,
    isDark: Boolean,
    silver: Color,
    emerald: Color,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val coreRadius = size.minDimension * 0.19f
    val rInner = coreRadius * 1.38f
    val rMid = coreRadius * 1.78f
    val rOuter = coreRadius * 2.18f

    // Subtle radial emerald aura pulse
    val auraRadius = coreRadius * (2.2f + 0.25f * breathPhase)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                emerald.copy(alpha = if (isDark) 0.22f + 0.10f * breathPhase else 0.14f + 0.06f * breathPhase),
                emerald.copy(alpha = 0.05f),
                Color.Transparent,
            ),
            center = center,
            radius = auraRadius,
        ),
        radius = auraRadius,
        center = center,
    )

    // Outer silver telemetry ring (clockwise)
    rotate(degrees = orbitalPhase * 360f, pivot = center) {
        val arcTopLeft = Offset(center.x - rOuter, center.y - rOuter)
        val arcSize = Size(rOuter * 2f, rOuter * 2f)
        for (i in 0..2) {
            drawArc(
                color = silver.copy(alpha = if (isDark) 0.26f else 0.22f),
                startAngle = i * 120f + 8f,
                sweepAngle = 92f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 0.9.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }

    // Middle emerald/silver telemetry ring (counter-clockwise)
    rotate(degrees = -orbitalPhase * 360f, pivot = center) {
        val arcTopLeft = Offset(center.x - rMid, center.y - rMid)
        val arcSize = Size(rMid * 2f, rMid * 2f)
        drawArc(
            color = emerald.copy(alpha = 0.65f),
            startAngle = 15f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round),
        )
        drawArc(
            color = silver.copy(alpha = 0.36f),
            startAngle = 195f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    // Inner rapid telemetry hairline ring (clockwise 2x)
    rotate(degrees = orbitalPhase * 720f, pivot = center) {
        val arcTopLeft = Offset(center.x - rInner, center.y - rInner)
        val arcSize = Size(rInner * 2f, rInner * 2f)
        for (i in 0..3) {
            drawArc(
                color = emerald.copy(alpha = 0.42f),
                startAngle = i * 90f + 12f,
                sweepAngle = 52f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }

    // Fine orbiting light particles
    val particleSpecs = listOf(
        Triple(rOuter, 1f, emerald),
        Triple(rOuter, 1f, silver),
        Triple(rMid, -1f, emerald),
        Triple(rMid, -1f, silver),
    )
    particleSpecs.forEachIndexed { idx, (orbitR, dir, color) ->
        val angle = (orbitalPhase * dir * 2.0 * PI) + idx * (PI / 2.0)
        val pos = Offset(
            center.x + (cos(angle) * orbitR).toFloat(),
            center.y + (sin(angle) * orbitR).toFloat(),
        )
        drawCircle(
            color = color.copy(alpha = 0.28f),
            radius = 3.5.dp.toPx(),
            center = pos,
        )
        drawCircle(
            color = color.copy(alpha = 0.95f),
            radius = 1.4.dp.toPx(),
            center = pos,
        )
    }

    // Minimal glass ring at center containing precision checkmark
    val glassBg = if (isDark) Color(0xD90A0D0C) else Color(0xF2FFFFFF)
    drawCircle(
        color = glassBg,
        radius = coreRadius,
        center = center,
    )
    drawCircle(
        brush = Brush.verticalGradient(
            colors = listOf(
                emerald.copy(alpha = 0.78f),
                silver.copy(alpha = 0.25f),
            ),
        ),
        radius = coreRadius,
        center = center,
        style = Stroke(width = 1.25.dp.toPx()),
    )

    val checkPath = Path().apply {
        moveTo(center.x - coreRadius * 0.38f, center.y + coreRadius * 0.03f)
        lineTo(center.x - coreRadius * 0.10f, center.y + coreRadius * 0.30f)
        lineTo(center.x + coreRadius * 0.40f, center.y - coreRadius * 0.26f)
    }
    drawPath(
        path = checkPath,
        color = if (isDark) Color.White else emerald,
        style = Stroke(
            width = 1.9.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

/**
 * CASE B — All Classes Missed: "Solar Eclipse / Reset"
 * Matte pitch-black sphere eclipsing a soft, slowly breathing crimson-amber corona glow,
 * surrounded by faint drifting dust motes and a minimal hairline arc.
 */
private fun DrawScope.drawSolarEclipseReset(
    orbitalPhase: Float,
    breathPhase: Float,
    isDark: Boolean,
    silver: Color,
    crimson: Color,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val sphereRadius = size.minDimension * 0.24f
    val amber = Color(0xFFF59E0B)
    val coronaOffset = Offset(center.x + 2.2.dp.toPx(), center.y - 2.2.dp.toPx())

    // Soft breathing crimson-amber corona
    val coronaOuterR = sphereRadius * (2.25f + 0.18f * breathPhase)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                amber.copy(alpha = 0.28f + 0.12f * breathPhase),
                crimson.copy(alpha = 0.20f + 0.08f * breathPhase),
                crimson.copy(alpha = 0.04f),
                Color.Transparent,
            ),
            center = coronaOffset,
            radius = coronaOuterR,
        ),
        radius = coronaOuterR,
        center = coronaOffset,
    )

    // Concentrated eclipse rim flare
    drawCircle(
        color = amber.copy(alpha = 0.55f + 0.20f * breathPhase),
        radius = sphereRadius * 1.03f,
        center = coronaOffset,
        style = Stroke(width = 1.6.dp.toPx()),
    )

    // Minimal hairline ecliptic arc around the eclipse
    val arcR = sphereRadius * 1.62f
    drawArc(
        color = silver.copy(alpha = 0.18f),
        startAngle = 205f,
        sweepAngle = 155f,
        useCenter = false,
        topLeft = Offset(center.x - arcR, center.y - arcR),
        size = Size(arcR * 2f, arcR * 2f),
        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round),
    )
    drawArc(
        color = crimson.copy(alpha = 0.30f),
        startAngle = 25f,
        sweepAngle = 95f,
        useCenter = false,
        topLeft = Offset(center.x - arcR, center.y - arcR),
        size = Size(arcR * 2f, arcR * 2f),
        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round),
    )

    // Faint drifting dust motes
    val moteSpecs = listOf(
        Triple(0.20f, 0.78f, 0.0f),
        Triple(0.31f, 0.26f, 0.22f),
        Triple(0.72f, 0.24f, 0.45f),
        Triple(0.81f, 0.68f, 0.68f),
        Triple(0.25f, 0.52f, 0.84f),
        Triple(0.77f, 0.44f, 0.35f),
    )
    moteSpecs.forEachIndexed { idx, (xFrac, yBase, offset) ->
        val p = (orbitalPhase + offset) % 1f
        val alpha = sin(p * PI).toFloat().coerceIn(0f, 1f) * 0.55f
        val x = size.width * xFrac + sin(p * 2.0 * PI + idx).toFloat() * 4.dp.toPx()
        val y = size.height * yBase - p * 14.dp.toPx()
        drawCircle(
            color = (if (idx % 2 == 0) amber else silver).copy(alpha = alpha),
            radius = if (idx % 3 == 0) 1.35.dp.toPx() else 0.95.dp.toPx(),
            center = Offset(x, y),
        )
    }

    // Matte pitch-black occulting sphere
    val eclipseBody = if (isDark) Color(0xFF020203) else Color(0xFF0F1012)
    drawCircle(
        color = eclipseBody,
        radius = sphereRadius,
        center = center,
    )
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.14f),
                crimson.copy(alpha = 0.25f),
            ),
            start = Offset(center.x - sphereRadius, center.y + sphereRadius),
            end = Offset(center.x + sphereRadius, center.y - sphereRadius),
        ),
        radius = sphereRadius,
        center = center,
        style = Stroke(width = 0.9.dp.toPx()),
    )
}

/**
 * CASE C — No Classes Today: "Wireframe Astrolabe"
 * Minimalist 3D-projected wireframe celestial sphere with ultra-thin silver meridian/latitude arcs
 * slowly precessing, accented by 4 tiny pinpoint star nodes.
 */
private fun DrawScope.drawWireframeAstrolabe(
    orbitalPhase: Float,
    breathPhase: Float,
    silver: Color,
    muted: Color,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension * 0.34f

    // Faint ambient radial depth
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                silver.copy(alpha = 0.05f),
                Color.Transparent,
            ),
            center = center,
            radius = radius * 1.45f,
        ),
        radius = radius * 1.45f,
        center = center,
    )

    rotate(degrees = -16f, pivot = center) {
        // Outer celestial sphere boundary
        drawCircle(
            color = silver.copy(alpha = 0.45f),
            radius = radius,
            center = center,
            style = Stroke(width = 1.05.dp.toPx()),
        )

        // 3D-projected latitude ellipses
        for (factor in listOf(-0.52f, 0f, 0.52f)) {
            val y = center.y + radius * factor
            val halfChord = sqrt((radius * radius - (radius * factor) * (radius * factor)).coerceAtLeast(0f))
            val perspectiveHeight = halfChord * 0.24f
            drawOval(
                color = silver.copy(alpha = if (factor == 0f) 0.48f else 0.24f),
                topLeft = Offset(center.x - halfChord, y - perspectiveHeight),
                size = Size(halfChord * 2f, (perspectiveHeight * 2f).coerceAtLeast(1f)),
                style = Stroke(width = 0.85.dp.toPx()),
            )
        }

        // Slowly precessing meridian ellipses
        for (i in 0..2) {
            val angle = (orbitalPhase + i / 3f) * PI.toFloat()
            val rx = abs(cos(angle) * radius).coerceAtLeast(1.5f)
            val depthAlpha = 0.18f + 0.36f * abs(sin(angle))
            drawOval(
                color = silver.copy(alpha = depthAlpha),
                topLeft = Offset(center.x - rx, center.y - radius),
                size = Size(rx * 2f, radius * 2f),
                style = Stroke(width = 0.9.dp.toPx()),
            )
        }

        // Outer gimbal astrolabe ring
        drawOval(
            color = muted.copy(alpha = 0.45f),
            topLeft = Offset(center.x - radius * 1.38f, center.y - radius * 0.34f),
            size = Size(radius * 2.76f, radius * 0.68f),
            style = Stroke(width = 0.85.dp.toPx()),
        )
    }

    // 4 tiny pinpoint star nodes
    val starNodes = listOf(
        Offset(center.x - radius * 1.48f, center.y - radius * 0.70f),
        Offset(center.x + radius * 1.44f, center.y - radius * 0.54f),
        Offset(center.x + radius * 1.24f, center.y + radius * 0.84f),
        Offset(center.x - radius * 1.32f, center.y + radius * 0.72f),
    )
    starNodes.forEachIndexed { idx, pos ->
        val twinkle = 0.45f + 0.55f * abs(sin(breathPhase * PI + idx * 0.85)).toFloat()
        drawCircle(
            color = silver.copy(alpha = 0.18f * twinkle),
            radius = 3.5.dp.toPx(),
            center = pos,
        )
        drawCircle(
            color = silver.copy(alpha = 0.90f * twinkle),
            radius = 1.3.dp.toPx(),
            center = pos,
        )
    }
}

/**
 * CASE D — All Classes Cancelled: "Suspended Ripples"
 * Serene, slowly expanding hairline ice-blue concentric wave rings fading into pure black stillness
 * with faint floating light motes.
 */
private fun DrawScope.drawSuspendedRipples(
    orbitalPhase: Float,
    isDark: Boolean,
    iceBlue: Color,
    silver: Color,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val maxRadius = size.minDimension * 0.46f

    // Faint ice-blue radial center mist
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                iceBlue.copy(alpha = if (isDark) 0.14f else 0.08f),
                Color.Transparent,
            ),
            center = center,
            radius = maxRadius * 0.85f,
        ),
        radius = maxRadius * 0.85f,
        center = center,
    )

    // 4 expanding hairline concentric wave rings
    for (i in 0..3) {
        val p = (orbitalPhase + i * 0.25f) % 1f
        val r = 5.dp.toPx() + (maxRadius - 5.dp.toPx()) * p
        val waveAlpha = sin(p * PI).toFloat().coerceIn(0f, 1f) * 0.58f
        val strokeWidth = (1.35f - 0.55f * p).dp.toPx()
        drawCircle(
            color = iceBlue.copy(alpha = waveAlpha),
            radius = r,
            center = center,
            style = Stroke(width = strokeWidth),
        )
    }

    // Center stillness ring & pinpoint core
    drawCircle(
        color = iceBlue.copy(alpha = 0.65f),
        radius = 5.dp.toPx(),
        center = center,
        style = Stroke(width = 1.dp.toPx()),
    )
    drawCircle(
        color = if (isDark) Color.White else iceBlue,
        radius = 1.8.dp.toPx(),
        center = center,
    )

    // Faint floating light motes
    val motes = listOf(
        Triple(0.18f, 0.28f, 0.10f),
        Triple(0.82f, 0.26f, 0.35f),
        Triple(0.15f, 0.72f, 0.60f),
        Triple(0.84f, 0.74f, 0.85f),
        Triple(0.50f, 0.14f, 0.50f),
    )
    motes.forEachIndexed { idx, (xFrac, yFrac, offset) ->
        val p = (orbitalPhase + offset) % 1f
        val bobY = sin(p * 2.0 * PI + idx).toFloat() * 3.5.dp.toPx()
        val alpha = (0.35f + 0.45f * sin(p * PI).toFloat()).coerceIn(0f, 0.8f)
        val pos = Offset(size.width * xFrac, size.height * yFrac + bobY)
        drawCircle(
            color = (if (idx % 2 == 0) iceBlue else silver).copy(alpha = alpha),
            radius = 1.2.dp.toPx(),
            center = pos,
        )
    }
}
