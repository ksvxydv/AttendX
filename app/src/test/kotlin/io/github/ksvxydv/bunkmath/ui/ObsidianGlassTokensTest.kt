package io.github.ksvxydv.bunkmath.ui

import androidx.compose.ui.graphics.Color
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObsidianGlassTokensTest {

    private val eps = 1e-4f
    // Compose sRGB Color stores channels at 8-bit precision (step = 1/255 ≈ 0.00392f).
    private val colorEps = 1f / 255f
    private val mixPoints = listOf(0f, 0.5f, 1f)

    @Test
    fun allLevels_produceValidBoundedTokensAcrossLightTwilightAndDark() {
        ObsidianGlassLevel.entries.forEach { level ->
            mixPoints.forEach { darkMix ->
                val style = ObsidianGlassTokens.resolve(level = level, darkMix = darkMix)

                assertUnitAlpha("fillTop $level@$darkMix", style.fillTop)
                assertUnitAlpha("fillMid $level@$darkMix", style.fillMid)
                assertUnitAlpha("fillBottom $level@$darkMix", style.fillBottom)
                assertUnitAlpha("sheenColor $level@$darkMix", style.sheenColor)
                assertUnitAlpha("bottomGlowColor $level@$darkMix", style.bottomGlowColor)
                assertUnitAlpha("rimTopLeft $level@$darkMix", style.rimTopLeft)
                assertUnitAlpha("rimMid $level@$darkMix", style.rimMid)
                assertUnitAlpha("rimBottomRight $level@$darkMix", style.rimBottomRight)

                assertTrue("rimWidthDp must be positive for $level", style.rimWidthDp > 0f)
                assertTrue("shadowAmbientAlpha out of bounds for $level@$darkMix", style.shadowAmbientAlpha in 0f..1f)
                assertTrue("shadowKeyAlpha out of bounds for $level@$darkMix", style.shadowKeyAlpha in 0f..1f)
                assertTrue("shadowOffsetYDp negative for $level", style.shadowOffsetYDp >= 0f)
                assertTrue("shadowAmbientOffsetYDp negative for $level", style.shadowAmbientOffsetYDp >= 0f)
            }
        }
    }

    @Test
    fun allLevels_pressedStateIntensifiesTopLeftRimAndSheen() {
        ObsidianGlassLevel.entries.forEach { level ->
            mixPoints.forEach { darkMix ->
                val rest = ObsidianGlassTokens.resolve(
                    level = level,
                    darkMix = darkMix,
                    pressedMix = 0f,
                    enabled = true,
                )
                val pressed = ObsidianGlassTokens.resolve(
                    level = level,
                    darkMix = darkMix,
                    pressedMix = 1f,
                    enabled = true,
                )

                assertTrue(
                    "Expected pressed rimTopLeft alpha > rest for $level@$darkMix (${pressed.rimTopLeft.alpha} vs ${rest.rimTopLeft.alpha})",
                    pressed.rimTopLeft.alpha > rest.rimTopLeft.alpha,
                )
                assertTrue(
                    "Expected pressed sheenColor alpha > rest for $level@$darkMix (${pressed.sheenColor.alpha} vs ${rest.sheenColor.alpha})",
                    pressed.sheenColor.alpha > rest.sheenColor.alpha,
                )
            }
        }
    }

    @Test
    fun disabledState_softensTokensAndSuppressesPressBoost() {
        ObsidianGlassLevel.entries.forEach { level ->
            val enabledRest = ObsidianGlassTokens.resolve(level = level, darkMix = 1f, pressedMix = 0f, enabled = true)
            val disabledRest = ObsidianGlassTokens.resolve(level = level, darkMix = 1f, pressedMix = 0f, enabled = false)
            val disabledPressed = ObsidianGlassTokens.resolve(level = level, darkMix = 1f, pressedMix = 1f, enabled = false)

            assertTrue("Expected disabled rimTopLeft alpha < enabled for $level", disabledRest.rimTopLeft.alpha < enabledRest.rimTopLeft.alpha)
            assertEquals("Disabled press should not boost rim for $level", disabledRest.rimTopLeft.alpha, disabledPressed.rimTopLeft.alpha, eps)
            assertEquals("Disabled press should not boost sheen for $level", disabledRest.sheenColor.alpha, disabledPressed.sheenColor.alpha, eps)
        }
    }

    @Test
    fun darkMix_clampsInputsAndInterpolatesMidpointBetweenLightAndDark() {
        val belowZero = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = -1f)
        val zero = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 0f)
        val half = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 0.5f)
        val one = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 1f)
        val aboveOne = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 2f)

        assertEquals(zero, belowZero)
        assertEquals(one, aboveOne)

        val expectedMidRimAlpha = (zero.rimTopLeft.alpha + one.rimTopLeft.alpha) * 0.5f
        assertEquals(expectedMidRimAlpha, half.rimTopLeft.alpha, colorEps)
        val expectedMidSheenAlpha = (zero.sheenColor.alpha + one.sheenColor.alpha) * 0.5f
        assertEquals(expectedMidSheenAlpha, half.sheenColor.alpha, colorEps)
    }

    @Test
    fun controlAndTrackTokens_matchEclipseToggleReferencePaletteExactly() {
        val lightControl = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 0f)
        assertEquals(Color(0xFFFFFFFF), lightControl.fillTop)
        assertEquals(Color(0xFFF6F6F8), lightControl.fillMid)
        assertEquals(Color(0xFFEBEBEE), lightControl.fillBottom)
        assertEquals(0.96f, lightControl.rimTopLeft.alpha, colorEps)
        assertEquals(0.85f, lightControl.sheenColor.alpha, colorEps)
        assertEquals(0.10f, lightControl.shadowKeyAlpha, eps)

        val darkControl = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 1f)
        assertEquals(Color(0xFF282A2F), darkControl.fillTop)
        assertEquals(Color(0xFF17181C), darkControl.fillMid)
        assertEquals(Color(0xFF101114), darkControl.fillBottom)
        assertEquals(0.40f, darkControl.rimTopLeft.alpha, colorEps)
        assertEquals(0.16f, darkControl.sheenColor.alpha, colorEps)
        assertEquals(0.42f, darkControl.shadowKeyAlpha, eps)

        val lightTrack = ObsidianGlassTokens.resolveTrack(darkMix = 0f)
        assertEquals(Color(0xFFE7E7EA), lightTrack.fillTop)
        assertEquals(Color(0xFFF3F3F5), lightTrack.fillMid)
        assertEquals(Color(0xFFE4E4E7), lightTrack.fillBottom)
        assertEquals(0.075f, lightTrack.shadowKeyAlpha, eps)

        val darkTrack = ObsidianGlassTokens.resolveTrack(darkMix = 1f)
        assertEquals(Color(0xFF0A0B0D), darkTrack.fillTop)
        assertEquals(Color(0xFF141518), darkTrack.fillMid)
        assertEquals(Color(0xFF0B0C0E), darkTrack.fillBottom)
        assertEquals(0.28f, darkTrack.shadowKeyAlpha, eps)

        val lightChip = ObsidianGlassTokens.resolveChipColors(selected = true, darkMix = 0f, unselectedBorder = Color.Gray)
        assertEquals(LightObsidianInk.copy(alpha = 0.08f), lightChip.containerColor)
        assertEquals(LightObsidianInk.copy(alpha = 0.28f), lightChip.borderColor)

        val darkChip = ObsidianGlassTokens.resolveChipColors(selected = true, darkMix = 1f, unselectedBorder = Color.Gray)
        assertEquals(Color.White.copy(alpha = 0.14f), darkChip.containerColor)
        assertEquals(Color.White.copy(alpha = 0.34f), darkChip.borderColor)

        val unselectedChip = ObsidianGlassTokens.resolveChipColors(selected = false, darkMix = 0.5f, unselectedBorder = Color.Gray)
        assertEquals(Color.Transparent, unselectedChip.containerColor)
        assertEquals(Color.Gray, unselectedChip.borderColor)
    }

    @Test
    fun levelHierarchy_keepsSubtleQuieterThanFloatingChromeAndControl() {
        val floatingDark = ObsidianGlassTokens.resolve(ObsidianGlassLevel.FloatingChrome, darkMix = 1f)
        val controlDark = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Control, darkMix = 1f)
        val cardDark = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Card, darkMix = 1f)
        val subtleDark = ObsidianGlassTokens.resolve(ObsidianGlassLevel.Subtle, darkMix = 1f)

        assertTrue(floatingDark.rimTopLeft.alpha > cardDark.rimTopLeft.alpha)
        assertTrue(controlDark.sheenColor.alpha > cardDark.sheenColor.alpha)
        assertTrue(cardDark.rimWidthDp > subtleDark.rimWidthDp)
        assertEquals(0f, subtleDark.shadowKeyAlpha, eps)
        assertTrue(floatingDark.shadowKeyAlpha > cardDark.shadowKeyAlpha)
    }

    @Test
    fun modalSheet_enforcesHighOpacityAcrossLightTwilightAndDark() {
        mixPoints.forEach { darkMix ->
            val modal = ObsidianGlassTokens.resolve(ObsidianGlassLevel.ModalSheet, darkMix = darkMix)
            assertTrue(
                "Expected ModalSheet fillTop alpha >= 0.94f at darkMix=$darkMix, got ${modal.fillTop.alpha}",
                modal.fillTop.alpha >= 0.94f,
            )
            assertTrue(
                "Expected ModalSheet fillMid alpha >= 0.94f at darkMix=$darkMix, got ${modal.fillMid.alpha}",
                modal.fillMid.alpha >= 0.94f,
            )
            assertTrue(
                "Expected ModalSheet fillBottom alpha >= 0.94f at darkMix=$darkMix, got ${modal.fillBottom.alpha}",
                modal.fillBottom.alpha >= 0.94f,
            )
        }

        val lightModal = ObsidianGlassTokens.resolve(ObsidianGlassLevel.ModalSheet, darkMix = 0f)
        val darkModal = ObsidianGlassTokens.resolve(ObsidianGlassLevel.ModalSheet, darkMix = 1f)
        val lightFloating = ObsidianGlassTokens.resolve(ObsidianGlassLevel.FloatingChrome, darkMix = 0f)
        val darkFloating = ObsidianGlassTokens.resolve(ObsidianGlassLevel.FloatingChrome, darkMix = 1f)

        assertTrue(lightModal.fillTop.alpha > lightFloating.fillTop.alpha)
        assertTrue(darkModal.fillTop.alpha > darkFloating.fillTop.alpha)

        assertEquals(Color(0xFFF8F8FA).copy(alpha = 0.975f), lightModal.fillTop)
        assertEquals(Color(0xFFF1F1F4).copy(alpha = 0.985f), lightModal.fillBottom)
        assertEquals(Color(0xFF0E1014).copy(alpha = 0.965f), darkModal.fillTop)
        assertEquals(Color(0xFF08090B).copy(alpha = 0.975f), darkModal.fillBottom)

        assertEquals(0.55f, ObsidianGlassTokens.modalSheetScrimAlpha(0f), eps)
        assertEquals(0.635f, ObsidianGlassTokens.modalSheetScrimAlpha(0.5f), eps)
        assertEquals(0.72f, ObsidianGlassTokens.modalSheetScrimAlpha(1f), eps)
        assertEquals(0.55f, ObsidianGlassTokens.modalSheetScrimAlpha(-1f), eps)
        assertEquals(0.72f, ObsidianGlassTokens.modalSheetScrimAlpha(2f), eps)
    }

    private fun assertUnitAlpha(label: String, color: Color) {
        assertTrue("$label alpha out of range: ${color.alpha}", color.alpha in 0f..1f)
    }
}
