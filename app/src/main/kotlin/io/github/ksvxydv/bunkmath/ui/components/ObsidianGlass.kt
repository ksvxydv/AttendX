package io.github.ksvxydv.bunkmath.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.motion.LocalThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk

/**
 * Tiered Apple Liquid Glass elevation levels derived from the monochrome palette proven in
 * [io.github.ksvxydv.bunkmath.ui.components.motion.EclipseThemeToggle].
 *
 * All levels render with pure Canvas gradients and strokes (zero runtime blur, `minSdk 26` safe).
 */
enum class ObsidianGlassLevel {
    /** High-opacity modal bottom sheets and popup menus that cleanly block underlying text on minSdk 26+. */
    ModalSheet,

    /** Floating bottom nav bar — strongest translucency, crisp directional rim, sheen, and shadow. */
    FloatingChrome,

    /** Buttons, pills, switches, segmented controls, sliders — raised glass thumb look with press-light boost. */
    Control,

    /** Hero summary cards & Settings containers — calmer smoked obsidian or milky light glass for readability. */
    Card,

    /** Secondary chips & badges — ultra-light hairline rim and faint fill. */
    Subtle,
}

/**
 * Resolved glass rendering tokens for a given [ObsidianGlassLevel], theme mix, and press state.
 *
 * Values are pure data so both Canvas renderers and JVM unit tests share a single source of truth.
 */
@Immutable
data class ObsidianGlassStyle(
    val fillTop: Color,
    val fillMid: Color,
    val fillBottom: Color,
    val sheenColor: Color,
    val bottomGlowColor: Color,
    val rimTopLeft: Color,
    val rimMid: Color,
    val rimBottomRight: Color,
    val rimWidthDp: Float,
    val shadowAmbientAlpha: Float,
    val shadowKeyAlpha: Float,
    val shadowOffsetYDp: Float,
    val shadowAmbientOffsetYDp: Float,
)

/**
 * Resolved recessed glass track tokens used by toggle tracks (extracted verbatim from EclipseThemeToggle).
 */
@Immutable
data class ObsidianGlassTrackStyle(
    val fillTop: Color,
    val fillMid: Color,
    val fillBottom: Color,
    val innerTopShade: Color,
    val innerBottomGlow: Color,
    val rimTop: Color,
    val rimMid: Color,
    val rimBottom: Color,
    val rimWidthDp: Float,
    val shadowKeyAlpha: Float,
    val shadowAmbientAlpha: Float,
    val shadowKeyOffsetYDp: Float,
    val shadowAmbientOffsetYDp: Float,
)

/**
 * Resolved pill chip colors for toggle-adjacent controls such as `FollowSystemChip`.
 */
@Immutable
data class ObsidianGlassChipColors(
    val containerColor: Color,
    val borderColor: Color,
)

/**
 * Single source of truth for BunkMath Liquid Glass palettes, directional rims, sheens, and shadows.
 *
 * Every palette interpolates smoothly across `darkMix` in `[0f, 1f]` (`0f` = exact Light,
 * `1f` = exact Dark) so glass chrome tracks the Eclipse Twilight transition seamlessly.
 */
object ObsidianGlassTokens {
    // Shared monochrome surface stops derived directly from EclipseThemeToggle.kt
    internal val LightThumbTop = Color(0xFFFFFFFF)
    internal val LightThumbMid = Color(0xFFF6F6F8)
    internal val LightThumbBottom = Color(0xFFEBEBEE)

    internal val LightTrackTop = Color(0xFFE7E7EA)
    internal val LightTrackMid = Color(0xFFF3F3F5)
    internal val LightTrackBottom = Color(0xFFE4E4E7)

    internal val DarkThumbTop = Color(0xFF282A2F)
    internal val DarkThumbMid = Color(0xFF17181C)
    internal val DarkThumbBottom = Color(0xFF101114)

    internal val DarkTrackTop = Color(0xFF0A0B0D)
    internal val DarkTrackMid = Color(0xFF141518)
    internal val DarkTrackBottom = Color(0xFF0B0C0E)

    internal val LightModalTop = Color(0xFFF8F8FA)
    internal val LightModalMid = Color(0xFFF5F5F7)
    internal val LightModalBottom = Color(0xFFF1F1F4)

    internal val DarkModalTop = Color(0xFF0E1014)
    internal val DarkModalMid = Color(0xFF0B0C0F)
    internal val DarkModalBottom = Color(0xFF08090B)

    const val MODAL_SCRIM_LIGHT_ALPHA = 0.55f
    const val MODAL_SCRIM_DARK_ALPHA = 0.72f

    private const val DISABLED_ALPHA_SCALE = 0.55f

    /** Resolves modal bottom sheet scrim opacity (`0.55f` Light -> `0.72f` Dark). */
    fun modalSheetScrimAlpha(darkMix: Float): Float =
        lerpFloat(MODAL_SCRIM_LIGHT_ALPHA, MODAL_SCRIM_DARK_ALPHA, darkMix.coerceIn(0f, 1f))

    /**
     * Resolves an [ObsidianGlassStyle] for [level] at theme mix [darkMix] (`0f` = Light, `1f` = Dark).
     *
     * @param pressedMix Normalized touch-illumination intensity in `[0f, 1f]`.
     * @param enabled When `false`, softens fill, sheen, rim, and shadows and suppresses press boost.
     */
    fun resolve(
        level: ObsidianGlassLevel,
        darkMix: Float,
        pressedMix: Float = 0f,
        enabled: Boolean = true,
    ): ObsidianGlassStyle {
        val g = darkMix.coerceIn(0f, 1f)
        val press = if (enabled) pressedMix.coerceIn(0f, 1f) else 0f

        val base = when (level) {
            ObsidianGlassLevel.ModalSheet -> resolveModalSheet(g, press)
            ObsidianGlassLevel.FloatingChrome -> resolveFloatingChrome(g, press)
            ObsidianGlassLevel.Control -> resolveControl(g, press)
            ObsidianGlassLevel.Card -> resolveCard(g, press)
            ObsidianGlassLevel.Subtle -> resolveSubtle(g, press)
        }

        if (enabled) return base
        return base.copy(
            fillTop = base.fillTop.scaleAlpha(DISABLED_ALPHA_SCALE),
            fillMid = base.fillMid.scaleAlpha(DISABLED_ALPHA_SCALE),
            fillBottom = base.fillBottom.scaleAlpha(DISABLED_ALPHA_SCALE),
            sheenColor = base.sheenColor.scaleAlpha(DISABLED_ALPHA_SCALE * 0.6f),
            bottomGlowColor = base.bottomGlowColor.scaleAlpha(DISABLED_ALPHA_SCALE * 0.6f),
            rimTopLeft = base.rimTopLeft.scaleAlpha(DISABLED_ALPHA_SCALE),
            rimMid = base.rimMid.scaleAlpha(DISABLED_ALPHA_SCALE),
            rimBottomRight = base.rimBottomRight.scaleAlpha(DISABLED_ALPHA_SCALE),
            shadowAmbientAlpha = base.shadowAmbientAlpha * DISABLED_ALPHA_SCALE,
            shadowKeyAlpha = base.shadowKeyAlpha * DISABLED_ALPHA_SCALE,
        )
    }

    /** Resolves recessed liquid-glass track tokens matching `EclipseThemeToggle` exactly. */
    fun resolveTrack(darkMix: Float): ObsidianGlassTrackStyle {
        val g = darkMix.coerceIn(0f, 1f)
        val shadowKeyAlpha = lerpFloat(0.075f, 0.28f, g)
        return ObsidianGlassTrackStyle(
            fillTop = lerp(LightTrackTop, DarkTrackTop, g),
            fillMid = lerp(LightTrackMid, DarkTrackMid, g),
            fillBottom = lerp(LightTrackBottom, DarkTrackBottom, g),
            innerTopShade = lerp(Color.Black.copy(alpha = 0.085f), Color.White.copy(alpha = 0.06f), g),
            innerBottomGlow = lerp(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.05f), g),
            rimTop = lerp(Color.Black.copy(alpha = 0.11f), Color.White.copy(alpha = 0.24f), g),
            rimMid = lerp(Color.Black.copy(alpha = 0.06f), Color.White.copy(alpha = 0.08f), g),
            rimBottom = lerp(Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.15f), g),
            rimWidthDp = 0.9f,
            shadowKeyAlpha = shadowKeyAlpha,
            shadowAmbientAlpha = shadowKeyAlpha * 0.55f,
            shadowKeyOffsetYDp = 1.0f,
            shadowAmbientOffsetYDp = 2.5f,
        )
    }

    /** Resolves translucent pill chip container/border colors for `FollowSystemChip`. */
    fun resolveChipColors(
        selected: Boolean,
        darkMix: Float,
        unselectedBorder: Color,
    ): ObsidianGlassChipColors {
        val g = darkMix.coerceIn(0f, 1f)
        return if (selected) {
            ObsidianGlassChipColors(
                containerColor = lerp(
                    LightObsidianInk.copy(alpha = 0.08f),
                    Color.White.copy(alpha = 0.14f),
                    g,
                ),
                borderColor = lerp(
                    LightObsidianInk.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.34f),
                    g,
                ),
            )
        } else {
            ObsidianGlassChipColors(
                containerColor = Color.Transparent,
                borderColor = unselectedBorder,
            )
        }
    }

    private fun resolveModalSheet(g: Float, press: Float): ObsidianGlassStyle {
        val sheenAlpha = (lerpFloat(0.36f, 0.11f, g) + lerpFloat(0.10f, 0.09f, g) * press)
            .coerceIn(0f, 1f)
        val rimTopLeftAlpha = (lerpFloat(0.90f, 0.36f, g) + lerpFloat(0.08f, 0.18f, g) * press)
            .coerceIn(0f, 1f)
        return ObsidianGlassStyle(
            fillTop = lerp(LightModalTop.copy(alpha = 0.975f), DarkModalTop.copy(alpha = 0.965f), g),
            fillMid = lerp(LightModalMid.copy(alpha = 0.98f), DarkModalMid.copy(alpha = 0.97f), g),
            fillBottom = lerp(LightModalBottom.copy(alpha = 0.985f), DarkModalBottom.copy(alpha = 0.975f), g),
            sheenColor = Color.White.copy(alpha = sheenAlpha),
            bottomGlowColor = Color.White.copy(alpha = lerpFloat(0.24f, 0.04f, g)),
            rimTopLeft = Color.White.copy(alpha = rimTopLeftAlpha),
            rimMid = lerp(Color.Black.copy(alpha = 0.06f), Color.White.copy(alpha = 0.09f), g),
            rimBottomRight = lerp(Color.Black.copy(alpha = 0.12f), Color.White.copy(alpha = 0.18f), g),
            rimWidthDp = 1.0f,
            shadowAmbientAlpha = lerpFloat(0.08f, 0.28f, g),
            shadowKeyAlpha = lerpFloat(0.14f, 0.48f, g),
            shadowOffsetYDp = 1.5f,
            shadowAmbientOffsetYDp = 4.0f,
        )
    }

    private fun resolveFloatingChrome(g: Float, press: Float): ObsidianGlassStyle {
        val sheenAlpha = (lerpFloat(0.72f, 0.20f, g) + lerpFloat(0.18f, 0.16f, g) * press)
            .coerceIn(0f, 1f)
        val rimTopLeftAlpha = (lerpFloat(0.94f, 0.42f, g) + lerpFloat(0.06f, 0.20f, g) * press)
            .coerceIn(0f, 1f)
        return ObsidianGlassStyle(
            fillTop = lerp(LightThumbTop.copy(alpha = 0.84f), DarkThumbTop.copy(alpha = 0.72f), g),
            fillMid = lerp(LightThumbMid.copy(alpha = 0.78f), DarkThumbMid.copy(alpha = 0.78f), g),
            fillBottom = lerp(LightThumbBottom.copy(alpha = 0.80f), DarkThumbBottom.copy(alpha = 0.84f), g),
            sheenColor = Color.White.copy(alpha = sheenAlpha),
            bottomGlowColor = Color.White.copy(alpha = lerpFloat(0.48f, 0.08f, g)),
            rimTopLeft = Color.White.copy(alpha = rimTopLeftAlpha),
            rimMid = lerp(Color.Black.copy(alpha = 0.06f), Color.White.copy(alpha = 0.10f), g),
            rimBottomRight = lerp(Color.Black.copy(alpha = 0.14f), Color.White.copy(alpha = 0.24f), g),
            rimWidthDp = 1.0f,
            shadowAmbientAlpha = lerpFloat(0.065f, 0.24f, g),
            shadowKeyAlpha = lerpFloat(0.12f, 0.44f, g),
            shadowOffsetYDp = 1.5f,
            shadowAmbientOffsetYDp = 4.0f,
        )
    }

    private fun resolveControl(g: Float, press: Float): ObsidianGlassStyle {
        // At pressedMix = 0f these values match EclipseThemeToggle's drawGlassThumb verbatim.
        val shadowKeyAlpha = lerpFloat(0.10f, 0.42f, g)
        val sheenAlpha = (lerpFloat(0.85f, 0.16f, g) + lerpFloat(0.13f, 0.14f, g) * press)
            .coerceIn(0f, 1f)
        val rimTopLeftAlpha = (lerpFloat(0.96f, 0.40f, g) + lerpFloat(0.04f, 0.18f, g) * press)
            .coerceIn(0f, 1f)
        return ObsidianGlassStyle(
            fillTop = lerp(LightThumbTop, DarkThumbTop, g),
            fillMid = lerp(LightThumbMid, DarkThumbMid, g),
            fillBottom = lerp(LightThumbBottom, DarkThumbBottom, g),
            sheenColor = Color.White.copy(alpha = sheenAlpha),
            bottomGlowColor = Color.White.copy(alpha = lerpFloat(0.55f, 0.07f, g)),
            rimTopLeft = Color.White.copy(alpha = rimTopLeftAlpha),
            rimMid = lerp(Color.Black.copy(alpha = 0.07f), Color.White.copy(alpha = 0.09f), g),
            rimBottomRight = lerp(Color.Black.copy(alpha = 0.12f), Color.White.copy(alpha = 0.22f), g),
            rimWidthDp = 1.0f,
            shadowAmbientAlpha = shadowKeyAlpha * 0.55f,
            shadowKeyAlpha = shadowKeyAlpha,
            shadowOffsetYDp = 1.1f,
            shadowAmbientOffsetYDp = 2.8f,
        )
    }

    private fun resolveCard(g: Float, press: Float): ObsidianGlassStyle {
        val sheenAlpha = (lerpFloat(0.32f, 0.07f, g) + lerpFloat(0.10f, 0.08f, g) * press)
            .coerceIn(0f, 1f)
        val rimTopLeftAlpha = (lerpFloat(0.80f, 0.22f, g) + lerpFloat(0.12f, 0.14f, g) * press)
            .coerceIn(0f, 1f)
        return ObsidianGlassStyle(
            fillTop = lerp(LightThumbTop.copy(alpha = 0.94f), DarkTrackMid.copy(alpha = 0.88f), g),
            fillMid = lerp(LightThumbMid.copy(alpha = 0.92f), DarkTrackBottom.copy(alpha = 0.86f), g),
            fillBottom = lerp(LightThumbBottom.copy(alpha = 0.90f), DarkTrackTop.copy(alpha = 0.88f), g),
            sheenColor = Color.White.copy(alpha = sheenAlpha),
            bottomGlowColor = Color.White.copy(alpha = lerpFloat(0.18f, 0.03f, g)),
            rimTopLeft = Color.White.copy(alpha = rimTopLeftAlpha),
            rimMid = lerp(Color.Black.copy(alpha = 0.05f), Color.White.copy(alpha = 0.06f), g),
            rimBottomRight = lerp(Color.Black.copy(alpha = 0.09f), Color.White.copy(alpha = 0.12f), g),
            rimWidthDp = 0.9f,
            shadowAmbientAlpha = lerpFloat(0.03f, 0.12f, g),
            shadowKeyAlpha = lerpFloat(0.06f, 0.24f, g),
            shadowOffsetYDp = 1.0f,
            shadowAmbientOffsetYDp = 2.2f,
        )
    }

    private fun resolveSubtle(g: Float, press: Float): ObsidianGlassStyle {
        val sheenAlpha = (lerpFloat(0.20f, 0.06f, g) + lerpFloat(0.10f, 0.08f, g) * press)
            .coerceIn(0f, 1f)
        val rimTopLeftAlpha = (lerpFloat(0.65f, 0.20f, g) + lerpFloat(0.15f, 0.14f, g) * press)
            .coerceIn(0f, 1f)
        return ObsidianGlassStyle(
            fillTop = lerp(LightThumbTop.copy(alpha = 0.62f), Color.White.copy(alpha = 0.11f), g),
            fillMid = lerp(LightTrackMid.copy(alpha = 0.50f), Color.White.copy(alpha = 0.07f), g),
            fillBottom = lerp(LightTrackTop.copy(alpha = 0.44f), Color.White.copy(alpha = 0.05f), g),
            sheenColor = Color.White.copy(alpha = sheenAlpha),
            bottomGlowColor = Color.White.copy(alpha = lerpFloat(0.12f, 0.02f, g)),
            rimTopLeft = Color.White.copy(alpha = rimTopLeftAlpha),
            rimMid = lerp(Color.Black.copy(alpha = 0.05f), Color.White.copy(alpha = 0.07f), g),
            rimBottomRight = lerp(Color.Black.copy(alpha = 0.08f), Color.White.copy(alpha = 0.11f), g),
            rimWidthDp = 0.75f,
            shadowAmbientAlpha = 0f,
            shadowKeyAlpha = 0f,
            shadowOffsetYDp = 0f,
            shadowAmbientOffsetYDp = 0f,
        )
    }

    private fun Color.scaleAlpha(factor: Float): Color = copy(alpha = (alpha * factor).coerceIn(0f, 1f))

    private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction
}

/**
 * Reads the live Eclipse Twilight `darkMix` (`0f` = Light, `1f` = Dark) from
 * [LocalThemeTransitionController], falling back to `BunkMathThemeTokens.colors.isDark` at rest.
 */
@Composable
fun rememberCurrentDarkMix(): Float {
    val controller = LocalThemeTransitionController.current
    val isDark = BunkMathThemeTokens.colors.isDark
    return (controller?.overrideThemeMix ?: if (isDark) 1f else 0f).coerceIn(0f, 1f)
}

/**
 * Applies BunkMath's zero-dependency Apple Liquid Glass material using cached Canvas brushes
 * and strokes (`minSdk 26` safe; zero per-frame brush allocations at rest).
 *
 * When [pressed] is `true`, top-left specular rim and inner sheen smoothly brighten to mimic
 * touch illumination while honoring [rememberReducedMotion].
 */
@Composable
fun Modifier.obsidianGlass(
    shape: Shape,
    level: ObsidianGlassLevel,
    darkMix: Float,
    pressed: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    val reducedMotion = rememberReducedMotion()
    val pressTarget = if (pressed && enabled) 1f else 0f
    val pressMix by animateFloatAsState(
        targetValue = pressTarget,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        },
        label = "obsidian_glass_press",
    )

    return this.drawWithCache {
        val style = ObsidianGlassTokens.resolve(
            level = level,
            darkMix = darkMix,
            pressedMix = pressMix,
            enabled = enabled,
        )
        val w = size.width
        val h = size.height
        val outline = shape.createOutline(size, layoutDirection, this)
        val clipPath = Path().apply { addOutline(outline) }

        val fillBrush = Brush.verticalGradient(
            colors = listOf(style.fillTop, style.fillMid, style.fillBottom),
            startY = 0f,
            endY = h,
        )
        val sheenCenter = Offset(w * 0.36f, h * 0.14f)
        val sheenRadius = maxOf(w, h) * 0.72f
        val sheenBrush = Brush.radialGradient(
            colors = listOf(style.sheenColor, Color.Transparent),
            center = sheenCenter,
            radius = sheenRadius.coerceAtLeast(1f),
        )
        val bottomGlowStartY = h * 0.76f
        val bottomGlowSize = Size(w, h - bottomGlowStartY)
        val bottomGlowBrush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, style.bottomGlowColor),
            startY = bottomGlowStartY,
            endY = h,
        )
        val rimWidthPx = style.rimWidthDp.dp.toPx()
        val halfRim = rimWidthPx * 0.5f
        val rimBrush = Brush.linearGradient(
            colors = listOf(style.rimTopLeft, style.rimMid, style.rimBottomRight),
            start = Offset.Zero,
            end = Offset(w, h),
        )
        val rimStroke = Stroke(width = rimWidthPx)

        val shadowKeyColor = Color.Black.copy(alpha = style.shadowKeyAlpha)
        val shadowAmbientColor = Color.Black.copy(alpha = style.shadowAmbientAlpha)
        val shadowKeyOffsetY = style.shadowOffsetYDp.dp.toPx()
        val shadowAmbientOffsetY = style.shadowAmbientOffsetYDp.dp.toPx()
        val hasShadow = style.shadowKeyAlpha > 0.001f || style.shadowAmbientAlpha > 0.001f

        val roundRect = (outline as? Outline.Rounded)?.roundRect
        val uniformCorner = roundRect?.let { rr ->
            rr.topLeftCornerRadius
                .takeIf {
                    it == rr.topRightCornerRadius &&
                        it == rr.bottomLeftCornerRadius &&
                        it == rr.bottomRightCornerRadius
                }
        }
        val insetCorner = uniformCorner?.let { cr ->
            CornerRadius(
                x = (cr.x - halfRim).coerceAtLeast(0f),
                y = (cr.y - halfRim).coerceAtLeast(0f),
            )
        }
        val insetSize = Size(
            width = (w - rimWidthPx).coerceAtLeast(0f),
            height = (h - rimWidthPx).coerceAtLeast(0f),
        )
        val insetTopLeft = Offset(halfRim, halfRim)

        onDrawBehind {
            if (hasShadow) {
                drawGlassShadow(
                    shadowAmbientColor = shadowAmbientColor,
                    shadowKeyColor = shadowKeyColor,
                    ambientOffsetY = shadowAmbientOffsetY,
                    keyOffsetY = shadowKeyOffsetY,
                    size = size,
                    uniformCorner = uniformCorner,
                    outline = outline,
                    clipPath = clipPath,
                )
            }

            // Glass body fill
            if (uniformCorner != null) {
                drawRoundRect(
                    brush = fillBrush,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = uniformCorner,
                )
            } else if (outline is Outline.Rectangle) {
                drawRect(brush = fillBrush, topLeft = Offset.Zero, size = size)
            } else {
                drawPath(path = clipPath, brush = fillBrush)
            }

            // Clipped internal specular sheen + faint lower bounce rim
            clipPath(clipPath) {
                drawCircle(
                    brush = sheenBrush,
                    radius = sheenRadius,
                    center = sheenCenter,
                )
                drawRect(
                    brush = bottomGlowBrush,
                    topLeft = Offset(0f, bottomGlowStartY),
                    size = bottomGlowSize,
                )
            }

            // Directional top-left -> bottom-right specular rim
            if (insetCorner != null) {
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = insetTopLeft,
                    size = insetSize,
                    cornerRadius = insetCorner,
                    style = rimStroke,
                )
            } else if (outline is Outline.Rectangle) {
                drawRect(
                    brush = rimBrush,
                    topLeft = insetTopLeft,
                    size = insetSize,
                    style = rimStroke,
                )
            } else {
                clipPath(clipPath) {
                    drawPath(path = clipPath, brush = rimBrush, style = Stroke(width = rimWidthPx * 2f))
                }
            }
        }
    }
}

private fun DrawScope.drawGlassShadow(
    shadowAmbientColor: Color,
    shadowKeyColor: Color,
    ambientOffsetY: Float,
    keyOffsetY: Float,
    size: Size,
    uniformCorner: CornerRadius?,
    outline: Outline,
    clipPath: Path,
) {
    when {
        uniformCorner != null -> {
            drawRoundRect(
                color = shadowAmbientColor,
                topLeft = Offset(0f, ambientOffsetY),
                size = size,
                cornerRadius = uniformCorner,
            )
            drawRoundRect(
                color = shadowKeyColor,
                topLeft = Offset(0f, keyOffsetY),
                size = size,
                cornerRadius = uniformCorner,
            )
        }
        outline is Outline.Rectangle -> {
            drawRect(
                color = shadowAmbientColor,
                topLeft = Offset(0f, ambientOffsetY),
                size = size,
            )
            drawRect(
                color = shadowKeyColor,
                topLeft = Offset(0f, keyOffsetY),
                size = size,
            )
        }
        else -> {
            translate(left = 0f, top = ambientOffsetY) {
                drawPath(path = clipPath, color = shadowAmbientColor)
            }
            translate(left = 0f, top = keyOffsetY) {
                drawPath(path = clipPath, color = shadowKeyColor)
            }
        }
    }
}

/**
 * Convenience surface container backed by [Modifier.obsidianGlass].
 */
@Composable
fun ObsidianGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    level: ObsidianGlassLevel = ObsidianGlassLevel.Card,
    darkMix: Float = rememberCurrentDarkMix(),
    pressed: Boolean = false,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = modifier.obsidianGlass(
                shape = shape,
                level = level,
                darkMix = darkMix,
                pressed = pressed,
                enabled = enabled,
            ),
            content = content,
        )
    }
}
