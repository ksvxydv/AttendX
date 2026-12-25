package io.github.ksvxydv.bunkmath.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseToggleMath
import io.github.ksvxydv.bunkmath.ui.theme.CosmosLightBg
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import io.github.ksvxydv.bunkmath.ui.theme.ObsidianBlack
import io.github.ksvxydv.bunkmath.ui.theme.ObsidianTextPrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class EclipseToggleMathTest {

    private val eps = 1e-4f

    @Test
    fun themeMix_matchesFullTravelTwilightAnchorPoints() {
        assertEquals(0.00f, EclipseToggleMath.themeMix(-0.5f), eps)
        assertEquals(0.00f, EclipseToggleMath.themeMix(0.00f), eps)
        assertEquals(0.24f, EclipseToggleMath.themeMix(0.25f), 0.02f)
        val midpointMix = EclipseToggleMath.themeMix(0.50f)
        assertTrue("Expected twilight midpoint in 0.55..0.65, got $midpointMix", midpointMix in 0.55f..0.65f)
        assertEquals(0.84f, EclipseToggleMath.themeMix(0.75f), 0.02f)
        assertTrue("Expected themeMix(0.9f) < 1f, got ${EclipseToggleMath.themeMix(0.90f)}", EclipseToggleMath.themeMix(0.90f) < 1f)
        assertEquals(1.00f, EclipseToggleMath.themeMix(1.00f), eps)
        assertEquals(1.00f, EclipseToggleMath.themeMix(1.5f), eps)
    }

    @Test
    fun themeMix_isStrictlyMonotonicAcrossFullTravelAndExactlyReversible() {
        var prev = EclipseToggleMath.themeMix(0f)
        for (i in 1..1000) {
            val p = i / 1000f
            val current = EclipseToggleMath.themeMix(p)
            assertTrue("themeMix must strictly increase at p=$p: $prev -> $current", current > prev)
            assertTrue("themeMix out of bounds at p=$p: $current", current in 0f..1f)
            prev = current
        }

        // Dark -> Light playback maps through the exact reverse themeMix progression.
        for (i in 0..200) {
            val t = i / 200f
            val forwardMix = EclipseToggleMath.themeMix(EclipseToggleMath.progressForNormalizedTime(t))
            val reverseMix = EclipseToggleMath.themeMix(EclipseToggleMath.reverseProgressForNormalizedTime(1f - t))
            assertEquals("reverse themeMix mismatch at t=$t", forwardMix, reverseMix, 1e-6f)
        }
    }

    @Test
    fun foregroundMix_flipsCrisplyBeforeTotalityAndKeepsHighContrast() {
        assertEquals(0.0f, EclipseToggleMath.foregroundMix(0.00f), eps)
        assertEquals(0.0f, EclipseToggleMath.foregroundMix(0.35f), eps)
        assertEquals(0.5f, EclipseToggleMath.foregroundMix(0.45f), eps)
        assertEquals(1.0f, EclipseToggleMath.foregroundMix(0.55f), eps)
        assertEquals(1.0f, EclipseToggleMath.foregroundMix(1.00f), eps)

        val surfaceMixAtTotality = EclipseToggleMath.themeMix(0.50f)
        val fgMixAtTotality = EclipseToggleMath.foregroundMix(surfaceMixAtTotality)
        assertEquals(1.0f, fgMixAtTotality, eps)

        val bgAtTotality = lerp(CosmosLightBg, ObsidianBlack, surfaceMixAtTotality)
        val fgAtTotality = lerp(LightObsidianInk, ObsidianTextPrimary, fgMixAtTotality)
        val contrast = contrastRatio(fgAtTotality, bgAtTotality)
        assertTrue("Expected WCAG AA+ contrast at totality (p=0.50), got $contrast", contrast >= 4.5f)
    }

    @Test
    fun totalityCoronaAlpha_peaksDuringTotalityAndZeroesOutsideWindow() {
        assertEquals(0.0f, EclipseToggleMath.totalityCoronaAlpha(0.00f), eps)
        assertEquals(0.0f, EclipseToggleMath.totalityCoronaAlpha(0.35f), eps)
        assertEquals(0.5f, EclipseToggleMath.totalityCoronaAlpha(0.40f), eps)
        assertEquals(1.0f, EclipseToggleMath.totalityCoronaAlpha(0.45f), eps)
        assertEquals(1.0f, EclipseToggleMath.totalityCoronaAlpha(0.50f), eps)
        assertEquals(1.0f, EclipseToggleMath.totalityCoronaAlpha(0.55f), eps)
        assertEquals(0.5f, EclipseToggleMath.totalityCoronaAlpha(0.60f), eps)
        assertEquals(0.0f, EclipseToggleMath.totalityCoronaAlpha(0.65f), eps)
        assertEquals(0.0f, EclipseToggleMath.totalityCoronaAlpha(1.00f), eps)
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        val lighter = max(la, lb)
        val darker = min(la, lb)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun timingCurve_hitsExpectedSplitsAndLingerIsLinear() {
        assertEquals(1150L, EclipseToggleMath.TOGGLE_DURATION_MS)
        assertEquals(0.00f, EclipseToggleMath.progressForNormalizedTime(0.00f), eps)
        assertEquals(0.50f, EclipseToggleMath.progressForNormalizedTime(0.38f), eps)
        assertEquals(0.525f, EclipseToggleMath.progressForNormalizedTime(0.48f), eps)
        assertEquals(0.55f, EclipseToggleMath.progressForNormalizedTime(0.58f), eps)
        assertEquals(1.00f, EclipseToggleMath.progressForNormalizedTime(1.00f), eps)
    }

    @Test
    fun timingCurve_isMonotonicInvertibleAndExactlyReversible() {
        var prev = EclipseToggleMath.progressForNormalizedTime(0f)
        for (i in 0..200) {
            val t = i / 200f
            val p = EclipseToggleMath.progressForNormalizedTime(t)
            assertTrue("progress decreased at t=$t: $prev -> $p", p >= prev - 1e-6f)
            assertTrue("progress out of bounds at t=$t: $p", p in 0f..1f)
            prev = p

            val reverse = EclipseToggleMath.reverseProgressForNormalizedTime(1f - t)
            assertEquals("reverse mismatch at t=$t", p, reverse, 1e-6f)

            val roundTripT = EclipseToggleMath.normalizedTimeForProgress(p)
            assertEquals("inverse mismatch at p=$p", t, roundTripT, 1e-4f)
        }
    }

    @Test
    fun geometryAndEclipseStages_matchSpecBoundaries() {
        // Thumb center travel
        assertEquals(0.26f, EclipseToggleMath.thumbCenterXFraction(0f), eps)
        assertEquals(0.50f, EclipseToggleMath.thumbCenterXFraction(0.5f), eps)
        assertEquals(0.74f, EclipseToggleMath.thumbCenterXFraction(1f), eps)

        // Inactive moon fades 1 -> 0 across 0.00..0.30
        assertEquals(1.0f, EclipseToggleMath.inactiveMoonAlpha(0.00f), eps)
        assertEquals(0.5f, EclipseToggleMath.inactiveMoonAlpha(0.15f), eps)
        assertEquals(0.0f, EclipseToggleMath.inactiveMoonAlpha(0.30f), eps)
        assertEquals(0.0f, EclipseToggleMath.inactiveMoonAlpha(1.00f), eps)

        // Active sun scales 1.00 -> 1.28 across 0.00..0.30
        assertEquals(1.00f, EclipseToggleMath.activeSunScale(0.00f), eps)
        assertEquals(1.14f, EclipseToggleMath.activeSunScale(0.15f), eps)
        assertEquals(1.28f, EclipseToggleMath.activeSunScale(0.30f), eps)
        assertEquals(1.28f, EclipseToggleMath.activeSunScale(0.50f), eps)

        // Sun rays turn white across 0.30..0.40
        assertEquals(0.0f, EclipseToggleMath.sunRayWhiteMix(0.30f), eps)
        assertEquals(0.5f, EclipseToggleMath.sunRayWhiteMix(0.35f), eps)
        assertEquals(1.0f, EclipseToggleMath.sunRayWhiteMix(0.40f), eps)

        // Rays retract 1 -> 0 and eclipse ring fades 0 -> 1 across 0.40..0.50
        assertEquals(1.0f, EclipseToggleMath.rayLengthFactor(0.40f), eps)
        assertEquals(0.5f, EclipseToggleMath.rayLengthFactor(0.45f), eps)
        assertEquals(0.0f, EclipseToggleMath.rayLengthFactor(0.50f), eps)
        assertEquals(0.0f, EclipseToggleMath.eclipseRingMix(0.40f), eps)
        assertEquals(0.5f, EclipseToggleMath.eclipseRingMix(0.45f), eps)
        assertEquals(1.0f, EclipseToggleMath.eclipseRingMix(0.50f), eps)

        // Dark backing active during eclipse transition and off at rest
        assertEquals(0.0f, EclipseToggleMath.eclipseBackingAlpha(0.00f), eps)
        assertEquals(0.0f, EclipseToggleMath.eclipseBackingAlpha(0.30f), eps)
        assertEquals(1.0f, EclipseToggleMath.eclipseBackingAlpha(0.42f), eps)
        assertEquals(1.0f, EclipseToggleMath.eclipseBackingAlpha(0.50f), eps)
        assertEquals(0.0f, EclipseToggleMath.eclipseBackingAlpha(0.55f), eps)
        assertEquals(0.0f, EclipseToggleMath.eclipseBackingAlpha(1.00f), eps)

        // Glint bead peaks at 0.50 across 0.45..0.55
        assertEquals(0.0f, EclipseToggleMath.glintAlpha(0.45f), eps)
        assertEquals(1.0f, EclipseToggleMath.glintAlpha(0.50f), eps)
        assertEquals(0.0f, EclipseToggleMath.glintAlpha(0.55f), eps)

        // Occluder slides to crescent across 0.55..0.80
        assertEquals(0.0f, EclipseToggleMath.crescentMorph(0.55f), eps)
        assertEquals(0.5f, EclipseToggleMath.crescentMorph(0.675f), eps)
        assertEquals(1.0f, EclipseToggleMath.crescentMorph(0.80f), eps)
        assertEquals(1.0f, EclipseToggleMath.crescentMorph(1.00f), eps)

        // Inactive hollow sun fades 0 -> 0.65 across 0.65..0.90
        assertEquals(0.0f, EclipseToggleMath.inactiveSunAlpha(0.65f), eps)
        assertEquals(0.325f, EclipseToggleMath.inactiveSunAlpha(0.775f), eps)
        assertEquals(0.65f, EclipseToggleMath.inactiveSunAlpha(0.90f), eps)
        assertEquals(0.65f, EclipseToggleMath.inactiveSunAlpha(1.00f), eps)
    }

    @Test
    fun dragSettle_respectsMidpointAndFlingDirection() {
        assertFalse(EclipseToggleMath.resolveDragSettleDark(0.49f, 0f, 300f))
        assertTrue(EclipseToggleMath.resolveDragSettleDark(0.50f, 0f, 300f))
        assertTrue(EclipseToggleMath.resolveDragSettleDark(0.20f, 500f, 300f))
        assertFalse(EclipseToggleMath.resolveDragSettleDark(0.85f, -500f, 300f))
    }
}
