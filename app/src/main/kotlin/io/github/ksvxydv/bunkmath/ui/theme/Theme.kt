package io.github.ksvxydv.bunkmath.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseToggleMath

/** High-contrast semantic attendance status colors independent of brand theme tinting. */
@Immutable
data class BunkMathStatusColors(
    val presentFill: Color,
    val presentAccent: Color,
    val presentSoftContainer: Color,
    val onPresentSoft: Color,
    val onPresentFilled: Color,
    val absentFill: Color,
    val absentAccent: Color,
    val absentSoftContainer: Color,
    val onAbsentSoft: Color,
    val onAbsentFilled: Color,
    val cancelledFill: Color,
    val cancelledDot: Color,
    val cancelledSoftContainer: Color,
    val onCancelledSoft: Color,
    val onCancelledFilled: Color,
    val unmarkedText: Color,
    val unmarkedDot: Color,
    val excusedFill: Color,
    val excusedAccent: Color,
    val onExcusedFilled: Color,
)

/** Cosmic Command Centre & Cosmos Studio extended structural tokens. */
@Immutable
data class BunkMathExtendedColors(
    val isDark: Boolean,
    val canvas: Color,
    val canvasDeep: Color,
    val cardBackground: Color,
    val subtleSurface: Color,
    val heroBackground: Color,
    val heroContent: Color,
    val heroMuted: Color,
    val navOverlay: Color,
    val border: Color,
    val borderGlow: Color,
    val muted: Color,
    val violetHighlight: Color,
    val indigoHighlight: Color,
    val cyanHighlight: Color,
    val signalRed: Color,
)

private val LightStatusColors = BunkMathStatusColors(
    presentFill = StatusPresentFill,
    presentAccent = StatusPresentAccent,
    presentSoftContainer = Color(0xFFE8F5E9),
    onPresentSoft = StatusPresentFill,
    onPresentFilled = Color.White,
    absentFill = StatusAbsentFill,
    absentAccent = StatusAbsentAccent,
    absentSoftContainer = Color(0xFFFDECEC),
    onAbsentSoft = StatusAbsentFill,
    onAbsentFilled = Color.White,
    cancelledFill = StatusCancelledFill,
    cancelledDot = StatusCancelledDot,
    cancelledSoftContainer = Color(0xFFE1F5FE),
    onCancelledSoft = StatusCancelledFill,
    onCancelledFilled = Color.White,
    unmarkedText = StatusUnmarkedMuted,
    unmarkedDot = StatusUnmarkedDot,
    excusedFill = StatusExcusedFill,
    excusedAccent = StatusExcusedAccent,
    onExcusedFilled = Color.White,
)

private val DarkStatusColors = BunkMathStatusColors(
    presentFill = StatusPresentAccent,
    presentAccent = StatusPresentNeon,
    presentSoftContainer = Color(0x4010B981),
    onPresentSoft = Color(0xFF6EE7B7),
    onPresentFilled = Color.White,
    absentFill = StatusAbsentFill,
    absentAccent = StatusAbsentAccent,
    absentSoftContainer = Color(0x40EE3028),
    onAbsentSoft = Color(0xFFFF8A80),
    onAbsentFilled = Color.White,
    cancelledFill = StatusCancelledFill,
    cancelledDot = CosmicCyan,
    cancelledSoftContainer = Color(0x3338BDF8),
    onCancelledSoft = Color(0xFF7DD3FC),
    onCancelledFilled = Color.White,
    unmarkedText = ObsidianTextMuted,
    unmarkedDot = StatusUnmarkedDot,
    excusedFill = CosmicIndigo,
    excusedAccent = CosmicViolet,
    onExcusedFilled = Color.White,
)

private val LightExtendedColors = BunkMathExtendedColors(
    isDark = false,
    canvas = CosmosLightBg,
    canvasDeep = Color(0xFFECECEE),
    cardBackground = CosmosPureWhite,
    subtleSurface = Color(0xFFF7F7F8),
    heroBackground = LightHeroSurfaceTop,
    heroContent = LightHeroInk,
    heroMuted = LightHeroMuted,
    navOverlay = Color(0xEBFFFFFF),
    border = CosmosLightBorder,
    borderGlow = Color(0x1F111215),
    muted = LightSlateMuted,
    violetHighlight = CosmicViolet,
    indigoHighlight = CosmicIndigo,
    cyanHighlight = Color(0xFF0284C7),
    signalRed = CosmosSignalRed,
)

private val DarkExtendedColors = BunkMathExtendedColors(
    isDark = true,
    canvas = ObsidianBlack,
    canvasDeep = ObsidianDepth,
    cardBackground = ObsidianCard,
    subtleSurface = ObsidianElevated,
    heroBackground = ObsidianHeroBg,
    heroContent = ObsidianTextPrimary,
    heroMuted = ObsidianTextMuted,
    navOverlay = ObsidianNavOverlay,
    border = ObsidianBorder,
    borderGlow = ObsidianBorderHighlight,
    muted = ObsidianTextMuted,
    violetHighlight = CosmicViolet,
    indigoHighlight = CosmicIndigo,
    cyanHighlight = CosmicCyan,
    signalRed = CosmosSignalRed,
)

val LocalBunkMathStatusColors = staticCompositionLocalOf { DarkStatusColors }
val LocalBunkMathExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

/** Shapes aligned with design.md: sm 4dp, md 8dp (cards/buttons/inputs), lg 12dp (navbar), xl 20dp (hero). */
val BunkMathShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

internal val LightBunkMathColorScheme = lightColorScheme(
    primary = primaryLight,
    onPrimary = onPrimaryLight,
    primaryContainer = primaryContainerLight,
    onPrimaryContainer = onPrimaryContainerLight,
    secondary = secondaryLight,
    onSecondary = onSecondaryLight,
    secondaryContainer = secondaryContainerLight,
    onSecondaryContainer = onSecondaryContainerLight,
    tertiary = tertiaryLight,
    onTertiary = onTertiaryLight,
    tertiaryContainer = tertiaryContainerLight,
    onTertiaryContainer = onTertiaryContainerLight,
    error = errorLight,
    onError = onErrorLight,
    errorContainer = errorContainerLight,
    onErrorContainer = onErrorContainerLight,
    background = backgroundLight,
    onBackground = onBackgroundLight,
    surface = surfaceLight,
    onSurface = onSurfaceLight,
    surfaceVariant = surfaceVariantLight,
    onSurfaceVariant = onSurfaceVariantLight,
    outline = outlineLight,
    outlineVariant = outlineVariantLight,
    scrim = scrimLight,
    inverseSurface = inverseSurfaceLight,
    inverseOnSurface = inverseOnSurfaceLight,
    inversePrimary = inversePrimaryLight,
    surfaceDim = surfaceDimLight,
    surfaceBright = surfaceBrightLight,
    surfaceContainerLowest = surfaceContainerLowestLight,
    surfaceContainerLow = surfaceContainerLowLight,
    surfaceContainer = surfaceContainerLight,
    surfaceContainerHigh = surfaceContainerHighLight,
    surfaceContainerHighest = surfaceContainerHighestLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = primaryDark,
    onPrimary = onPrimaryDark,
    primaryContainer = primaryContainerDark,
    onPrimaryContainer = onPrimaryContainerDark,
    secondary = secondaryDark,
    onSecondary = onSecondaryDark,
    secondaryContainer = secondaryContainerDark,
    onSecondaryContainer = onSecondaryContainerDark,
    tertiary = tertiaryDark,
    onTertiary = onTertiaryDark,
    tertiaryContainer = tertiaryContainerDark,
    onTertiaryContainer = onTertiaryContainerDark,
    error = errorDark,
    onError = onErrorDark,
    errorContainer = errorContainerDark,
    onErrorContainer = onErrorContainerDark,
    background = backgroundDark,
    onBackground = onBackgroundDark,
    surface = surfaceDark,
    onSurface = onSurfaceDark,
    surfaceVariant = surfaceVariantDark,
    onSurfaceVariant = onSurfaceVariantDark,
    outline = outlineDark,
    outlineVariant = outlineVariantDark,
    scrim = scrimDark,
    inverseSurface = inverseSurfaceDark,
    inverseOnSurface = inverseOnSurfaceDark,
    inversePrimary = inversePrimaryDark,
    surfaceDim = surfaceDimDark,
    surfaceBright = surfaceBrightDark,
    surfaceContainerLowest = surfaceContainerLowestDark,
    surfaceContainerLow = surfaceContainerLowDark,
    surfaceContainer = surfaceContainerDark,
    surfaceContainerHigh = surfaceContainerHighDark,
    surfaceContainerHighest = surfaceContainerHighestDark,
)

object BunkMathThemeTokens {
    val statusColors: BunkMathStatusColors
        @Composable get() = LocalBunkMathStatusColors.current

    val colors: BunkMathExtendedColors
        @Composable get() = LocalBunkMathExtendedColors.current
}

private fun lerpBunkMathStatusColors(
    light: BunkMathStatusColors,
    dark: BunkMathStatusColors,
    surfaceMix: Float,
    foregroundMix: Float,
): BunkMathStatusColors = BunkMathStatusColors(
    presentFill = lerp(light.presentFill, dark.presentFill, surfaceMix),
    presentAccent = lerp(light.presentAccent, dark.presentAccent, surfaceMix),
    presentSoftContainer = lerp(light.presentSoftContainer, dark.presentSoftContainer, surfaceMix),
    onPresentSoft = lerp(light.onPresentSoft, dark.onPresentSoft, foregroundMix),
    onPresentFilled = lerp(light.onPresentFilled, dark.onPresentFilled, foregroundMix),
    absentFill = lerp(light.absentFill, dark.absentFill, surfaceMix),
    absentAccent = lerp(light.absentAccent, dark.absentAccent, surfaceMix),
    absentSoftContainer = lerp(light.absentSoftContainer, dark.absentSoftContainer, surfaceMix),
    onAbsentSoft = lerp(light.onAbsentSoft, dark.onAbsentSoft, foregroundMix),
    onAbsentFilled = lerp(light.onAbsentFilled, dark.onAbsentFilled, foregroundMix),
    cancelledFill = lerp(light.cancelledFill, dark.cancelledFill, surfaceMix),
    cancelledDot = lerp(light.cancelledDot, dark.cancelledDot, surfaceMix),
    cancelledSoftContainer = lerp(light.cancelledSoftContainer, dark.cancelledSoftContainer, surfaceMix),
    onCancelledSoft = lerp(light.onCancelledSoft, dark.onCancelledSoft, foregroundMix),
    onCancelledFilled = lerp(light.onCancelledFilled, dark.onCancelledFilled, foregroundMix),
    unmarkedText = lerp(light.unmarkedText, dark.unmarkedText, foregroundMix),
    unmarkedDot = lerp(light.unmarkedDot, dark.unmarkedDot, surfaceMix),
    excusedFill = lerp(light.excusedFill, dark.excusedFill, surfaceMix),
    excusedAccent = lerp(light.excusedAccent, dark.excusedAccent, surfaceMix),
    onExcusedFilled = lerp(light.onExcusedFilled, dark.onExcusedFilled, foregroundMix),
)

private fun lerpBunkMathExtendedColors(
    light: BunkMathExtendedColors,
    dark: BunkMathExtendedColors,
    surfaceMix: Float,
    foregroundMix: Float,
): BunkMathExtendedColors = BunkMathExtendedColors(
    isDark = surfaceMix >= 0.5f,
    canvas = lerp(light.canvas, dark.canvas, surfaceMix),
    canvasDeep = lerp(light.canvasDeep, dark.canvasDeep, surfaceMix),
    cardBackground = lerp(light.cardBackground, dark.cardBackground, surfaceMix),
    subtleSurface = lerp(light.subtleSurface, dark.subtleSurface, surfaceMix),
    heroBackground = lerp(light.heroBackground, dark.heroBackground, surfaceMix),
    heroContent = lerp(light.heroContent, dark.heroContent, foregroundMix),
    heroMuted = lerp(light.heroMuted, dark.heroMuted, foregroundMix),
    navOverlay = lerp(light.navOverlay, dark.navOverlay, surfaceMix),
    border = lerp(light.border, dark.border, surfaceMix),
    borderGlow = lerp(light.borderGlow, dark.borderGlow, surfaceMix),
    muted = lerp(light.muted, dark.muted, foregroundMix),
    violetHighlight = lerp(light.violetHighlight, dark.violetHighlight, surfaceMix),
    indigoHighlight = lerp(light.indigoHighlight, dark.indigoHighlight, surfaceMix),
    cyanHighlight = lerp(light.cyanHighlight, dark.cyanHighlight, surfaceMix),
    signalRed = lerp(light.signalRed, dark.signalRed, surfaceMix),
)

private fun lerpColorScheme(
    light: androidx.compose.material3.ColorScheme,
    dark: androidx.compose.material3.ColorScheme,
    surfaceMix: Float,
    foregroundMix: Float,
): androidx.compose.material3.ColorScheme = light.copy(
    primary = lerp(light.primary, dark.primary, foregroundMix),
    onPrimary = lerp(light.onPrimary, dark.onPrimary, foregroundMix),
    primaryContainer = lerp(light.primaryContainer, dark.primaryContainer, surfaceMix),
    onPrimaryContainer = lerp(light.onPrimaryContainer, dark.onPrimaryContainer, foregroundMix),
    inversePrimary = lerp(light.inversePrimary, dark.inversePrimary, surfaceMix),
    secondary = lerp(light.secondary, dark.secondary, surfaceMix),
    onSecondary = lerp(light.onSecondary, dark.onSecondary, foregroundMix),
    secondaryContainer = lerp(light.secondaryContainer, dark.secondaryContainer, surfaceMix),
    onSecondaryContainer = lerp(light.onSecondaryContainer, dark.onSecondaryContainer, foregroundMix),
    tertiary = lerp(light.tertiary, dark.tertiary, surfaceMix),
    onTertiary = lerp(light.onTertiary, dark.onTertiary, foregroundMix),
    tertiaryContainer = lerp(light.tertiaryContainer, dark.tertiaryContainer, surfaceMix),
    onTertiaryContainer = lerp(light.onTertiaryContainer, dark.onTertiaryContainer, foregroundMix),
    background = lerp(light.background, dark.background, surfaceMix),
    onBackground = lerp(light.onBackground, dark.onBackground, foregroundMix),
    surface = lerp(light.surface, dark.surface, surfaceMix),
    onSurface = lerp(light.onSurface, dark.onSurface, foregroundMix),
    surfaceVariant = lerp(light.surfaceVariant, dark.surfaceVariant, surfaceMix),
    onSurfaceVariant = lerp(light.onSurfaceVariant, dark.onSurfaceVariant, foregroundMix),
    surfaceTint = lerp(light.surfaceTint, dark.surfaceTint, surfaceMix),
    inverseSurface = lerp(light.inverseSurface, dark.inverseSurface, surfaceMix),
    inverseOnSurface = lerp(light.inverseOnSurface, dark.inverseOnSurface, surfaceMix),
    error = lerp(light.error, dark.error, surfaceMix),
    onError = lerp(light.onError, dark.onError, foregroundMix),
    errorContainer = lerp(light.errorContainer, dark.errorContainer, surfaceMix),
    onErrorContainer = lerp(light.onErrorContainer, dark.onErrorContainer, foregroundMix),
    outline = lerp(light.outline, dark.outline, surfaceMix),
    outlineVariant = lerp(light.outlineVariant, dark.outlineVariant, surfaceMix),
    scrim = lerp(light.scrim, dark.scrim, surfaceMix),
    surfaceBright = lerp(light.surfaceBright, dark.surfaceBright, surfaceMix),
    surfaceDim = lerp(light.surfaceDim, dark.surfaceDim, surfaceMix),
    surfaceContainer = lerp(light.surfaceContainer, dark.surfaceContainer, surfaceMix),
    surfaceContainerHigh = lerp(light.surfaceContainerHigh, dark.surfaceContainerHigh, surfaceMix),
    surfaceContainerHighest = lerp(light.surfaceContainerHighest, dark.surfaceContainerHighest, surfaceMix),
    surfaceContainerLow = lerp(light.surfaceContainerLow, dark.surfaceContainerLow, surfaceMix),
    surfaceContainerLowest = lerp(light.surfaceContainerLowest, dark.surfaceContainerLowest, surfaceMix),
)

/** Root Material 3 + Cosmic Studio theme supporting Deep-Space Dark and Cosmos Studio Light. */
@Composable
fun BunkMathTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    darkThemeMix: Float = if (darkTheme) 1f else 0f,
    content: @Composable () -> Unit,
) {
    val surfaceMix = darkThemeMix.coerceIn(0f, 1f)
    val isAtLightRest = surfaceMix <= 0.001f
    val isAtDarkRest = surfaceMix >= 0.999f
    val foregroundMix = EclipseToggleMath.foregroundMix(surfaceMix)
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        useDynamic -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            when {
                isAtLightRest -> dynamicLightColorScheme(context)
                isAtDarkRest -> dynamicDarkColorScheme(context)
                else -> lerpColorScheme(
                    light = dynamicLightColorScheme(context),
                    dark = dynamicDarkColorScheme(context),
                    surfaceMix = surfaceMix,
                    foregroundMix = foregroundMix,
                )
            }
        }
        isAtLightRest -> LightBunkMathColorScheme
        isAtDarkRest -> DarkColorScheme
        else -> lerpColorScheme(
            light = LightBunkMathColorScheme,
            dark = DarkColorScheme,
            surfaceMix = surfaceMix,
            foregroundMix = foregroundMix,
        )
    }

    val statusColors = when {
        isAtLightRest -> LightStatusColors
        isAtDarkRest -> DarkStatusColors
        else -> lerpBunkMathStatusColors(LightStatusColors, DarkStatusColors, surfaceMix, foregroundMix)
    }
    val extendedColors = when {
        isAtLightRest -> LightExtendedColors
        isAtDarkRest -> DarkExtendedColors
        else -> lerpBunkMathExtendedColors(LightExtendedColors, DarkExtendedColors, surfaceMix, foregroundMix)
    }

    CompositionLocalProvider(
        LocalBunkMathStatusColors provides statusColors,
        LocalBunkMathExtendedColors provides extendedColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BunkMathTypography,
            shapes = BunkMathShapes,
            content = content,
        )
    }
}
