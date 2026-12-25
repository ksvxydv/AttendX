package io.github.ksvxydv.bunkmath.ui

import androidx.compose.ui.graphics.Color
import io.github.ksvxydv.bunkmath.ui.components.heroProgressBarColors
import io.github.ksvxydv.bunkmath.ui.components.orbitalRingColors
import io.github.ksvxydv.bunkmath.ui.theme.CosmicCyan
import io.github.ksvxydv.bunkmath.ui.theme.CosmosSignalRed
import io.github.ksvxydv.bunkmath.ui.theme.LightBunkMathColorScheme
import io.github.ksvxydv.bunkmath.ui.theme.LightCharcoal
import io.github.ksvxydv.bunkmath.ui.theme.LightChipSurface
import io.github.ksvxydv.bunkmath.ui.theme.LightCoolStone
import io.github.ksvxydv.bunkmath.ui.theme.LightFabBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroSurfaceBottom
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroSurfaceTop
import io.github.ksvxydv.bunkmath.ui.theme.LightNavPill
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import io.github.ksvxydv.bunkmath.ui.theme.LightSlateMuted
import io.github.ksvxydv.bunkmath.ui.theme.LightTrackNeutral
import io.github.ksvxydv.bunkmath.ui.theme.LightTrackSurface
import io.github.ksvxydv.bunkmath.ui.theme.StatusAbsentAccent
import io.github.ksvxydv.bunkmath.ui.theme.StatusPresentAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightThemeMonochromeTest {

    // Allows #111215 obsidian ink (B-R = 4/255 = 0.0157f) while catching blue-tinted grays like #F3F6FB (8/255).
    private val maxBlueMinusRed = 5f / 255f

    private fun assertAchromatic(name: String, color: Color) {
        val diff = color.blue - color.red
        assertTrue(
            "Expected Light neutral '$name' to have no blue/cyan tint " +
                "(R=${(color.red * 255).toInt()}, G=${(color.green * 255).toInt()}, B=${(color.blue * 255).toInt()}, B-R=${(diff * 255).toInt()})",
            diff <= maxBlueMinusRed,
        )
    }

    @Test
    fun lightColorScheme_neutralTokensHaveNoBlueTint() {
        val s = LightBunkMathColorScheme
        val tokens = mapOf(
            "primary" to s.primary,
            "secondary" to s.secondary,
            "primaryContainer" to s.primaryContainer,
            "secondaryContainer" to s.secondaryContainer,
            "background" to s.background,
            "surface" to s.surface,
            "surfaceVariant" to s.surfaceVariant,
            "outline" to s.outline,
            "outlineVariant" to s.outlineVariant,
            "surfaceDim" to s.surfaceDim,
            "surfaceBright" to s.surfaceBright,
            "surfaceContainerLowest" to s.surfaceContainerLowest,
            "surfaceContainerLow" to s.surfaceContainerLow,
            "surfaceContainer" to s.surfaceContainer,
            "surfaceContainerHigh" to s.surfaceContainerHigh,
            "surfaceContainerHighest" to s.surfaceContainerHighest,
            "LightCharcoal" to LightCharcoal,
            "LightSlateMuted" to LightSlateMuted,
            "LightCoolStone" to LightCoolStone,
            "LightTrackSurface" to LightTrackSurface,
            "LightChipSurface" to LightChipSurface,
            "LightHeroSurfaceTop" to LightHeroSurfaceTop,
            "LightHeroSurfaceBottom" to LightHeroSurfaceBottom,
            "LightHeroBorder" to LightHeroBorder,
            "LightTrackNeutral" to LightTrackNeutral,
            "LightFabBorder" to LightFabBorder,
            "LightNavPill" to LightNavPill,
        )
        tokens.forEach { (name, color) -> assertAchromatic(name, color) }
    }

    @Test
    fun heroProgressBar_lightModeOnTrackUsesStrictMonochromeInk_darkModePreservesCyan() {
        val (lightStart, lightEnd) = heroProgressBarColors(
            isDark = false,
            isOnTrack = true,
            presentAccent = StatusPresentAccent,
            absentAccent = StatusAbsentAccent,
        )
        assertEquals(LightObsidianInk, lightStart)
        assertEquals(LightObsidianInk, lightEnd)

        val (lightOffStart, lightOffEnd) = heroProgressBarColors(
            isDark = false,
            isOnTrack = false,
            presentAccent = StatusPresentAccent,
            absentAccent = StatusAbsentAccent,
        )
        assertEquals(CosmosSignalRed, lightOffStart)
        assertEquals(StatusAbsentAccent, lightOffEnd)

        val (darkStart, darkEnd) = heroProgressBarColors(
            isDark = true,
            isOnTrack = true,
            presentAccent = StatusPresentAccent,
            absentAccent = StatusAbsentAccent,
        )
        assertEquals(StatusPresentAccent, darkStart)
        assertEquals(CosmicCyan, darkEnd)
    }

    @Test
    fun orbitalRing_lightModeOnTrackRemovesCyan_darkModePreservesCyan() {
        val (lightStart, lightEnd) = orbitalRingColors(
            isDark = false,
            isOnTrack = true,
            presentAccent = StatusPresentAccent,
            absentAccent = StatusAbsentAccent,
        )
        assertNotEquals(CosmicCyan, lightEnd)
        assertEquals(StatusPresentAccent, lightStart)
        assertEquals(StatusPresentAccent, lightEnd)

        val (_, darkEnd) = orbitalRingColors(
            isDark = true,
            isOnTrack = true,
            presentAccent = StatusPresentAccent,
            absentAccent = StatusAbsentAccent,
        )
        assertEquals(CosmicCyan, darkEnd)
    }
}
