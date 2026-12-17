package io.github.ksvxydv.attendx.ui.theme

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** High-contrast semantic attendance status colors independent of brand theme tinting. */
@Immutable
data class AttendXStatusColors(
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
data class AttendXExtendedColors(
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

private val LightStatusColors = AttendXStatusColors(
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

private val DarkStatusColors = AttendXStatusColors(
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

private val LightExtendedColors = AttendXExtendedColors(
    isDark = false,
    canvas = CosmosLightBg,
    canvasDeep = Color(0xFFECEEF1),
    cardBackground = CosmosPureWhite,
    subtleSurface = Color(0xFFF7F8FA),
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

private val DarkExtendedColors = AttendXExtendedColors(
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

val LocalAttendXStatusColors = staticCompositionLocalOf { DarkStatusColors }
val LocalAttendXExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

/** Shapes aligned with design.md: sm 4dp, md 8dp (cards/buttons/inputs), lg 12dp (navbar), xl 20dp (hero). */
val AttendXShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

private val LightColorScheme = lightColorScheme(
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

object AttendXThemeTokens {
    val statusColors: AttendXStatusColors
        @Composable get() = LocalAttendXStatusColors.current

    val colors: AttendXExtendedColors
        @Composable get() = LocalAttendXExtendedColors.current
}

/** Root Material 3 + Cosmic Studio theme supporting Deep-Space Dark and Cosmos Studio Light. */
@Composable
fun AttendXTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(
        LocalAttendXStatusColors provides statusColors,
        LocalAttendXExtendedColors provides extendedColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AttendXTypography,
            shapes = AttendXShapes,
            content = content,
        )
    }
}
