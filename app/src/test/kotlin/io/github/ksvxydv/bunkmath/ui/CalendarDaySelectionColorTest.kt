package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarDayTone
import io.github.ksvxydv.bunkmath.ui.calendar.resolveCalendarDayCellVisuals
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import io.github.ksvxydv.bunkmath.ui.theme.ObsidianTextPrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CalendarDaySelectionColorTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun lightMode_selectedEmptyUnmarkedHolidayDays_doNotUsePresentFill_andUseObsidianInkOutline() {
        verifySelectionVisuals(darkTheme = false, expectedBorder = LightObsidianInk)
    }

    @Test
    fun darkMode_selectedEmptyUnmarkedHolidayDays_doNotUsePresentFill_andUseMonochromeOutline() {
        verifySelectionVisuals(darkTheme = true, expectedBorder = ObsidianTextPrimary)
    }

    private fun verifySelectionVisuals(darkTheme: Boolean, expectedBorder: Color) {
        composeRule.setContent {
            BunkMathTheme(darkTheme = darkTheme) {
                val statusColors = BunkMathThemeTokens.statusColors
                val extColors = BunkMathThemeTokens.colors
                val primary = MaterialTheme.colorScheme.primary
                val primaryContainer = MaterialTheme.colorScheme.primaryContainer
                val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
                val onSurface = MaterialTheme.colorScheme.onSurface

                for (tone in listOf(CalendarDayTone.NONE, CalendarDayTone.UNMARKED, CalendarDayTone.HOLIDAY)) {
                    val visuals = resolveCalendarDayCellVisuals(
                        isSelected = true,
                        isToday = false,
                        tone = tone,
                        statusColors = statusColors,
                        extColors = extColors,
                        primaryColor = primary,
                        primaryContainerColor = primaryContainer,
                        onPrimaryContainerColor = onPrimaryContainer,
                        onSurfaceColor = onSurface,
                    )

                    assertFalse("dark=$darkTheme tone=$tone should not be filled", visuals.isFilledBlock)
                    assertNotEquals(
                        "dark=$darkTheme tone=$tone must not use presentFill",
                        statusColors.presentFill,
                        visuals.containerColor,
                    )
                    assertNotEquals(
                        "dark=$darkTheme tone=$tone text must remain readable (not forced white)",
                        Color.White,
                        visuals.contentColor,
                    )
                    val border = requireNotNull(visuals.borderStroke)
                    assertEquals(2.dp, border.width)
                    assertEquals(expectedBorder, (border.brush as SolidColor).value)

                    if (tone == CalendarDayTone.HOLIDAY) {
                        val expectedHolidayBg = if (darkTheme) Color(0x338B7BFF) else primaryContainer
                        assertEquals(expectedHolidayBg, visuals.containerColor)
                    } else {
                        assertEquals(Color.Transparent, visuals.containerColor)
                    }
                }

                // Genuine attendance tones still retain their semantic fills when selected.
                val present = resolveCalendarDayCellVisuals(
                    isSelected = true,
                    isToday = false,
                    tone = CalendarDayTone.ALL_ATTENDED,
                    statusColors = statusColors,
                    extColors = extColors,
                    primaryColor = primary,
                    primaryContainerColor = primaryContainer,
                    onPrimaryContainerColor = onPrimaryContainer,
                    onSurfaceColor = onSurface,
                )
                assertTrue(present.isFilledBlock)
                assertEquals(statusColors.presentFill, present.containerColor)
                assertEquals(Color.White, present.contentColor)

                val absent = resolveCalendarDayCellVisuals(
                    isSelected = true,
                    isToday = false,
                    tone = CalendarDayTone.HAS_ABSENT,
                    statusColors = statusColors,
                    extColors = extColors,
                    primaryColor = primary,
                    primaryContainerColor = primaryContainer,
                    onPrimaryContainerColor = onPrimaryContainer,
                    onSurfaceColor = onSurface,
                )
                assertTrue(absent.isFilledBlock)
                assertEquals(statusColors.absentFill, absent.containerColor)

                val cancelled = resolveCalendarDayCellVisuals(
                    isSelected = true,
                    isToday = false,
                    tone = CalendarDayTone.CANCELLED,
                    statusColors = statusColors,
                    extColors = extColors,
                    primaryColor = primary,
                    primaryContainerColor = primaryContainer,
                    onPrimaryContainerColor = onPrimaryContainer,
                    onSurfaceColor = onSurface,
                )
                assertTrue(cancelled.isFilledBlock)
                assertEquals(statusColors.cancelledFill, cancelled.containerColor)
            }
        }
        composeRule.waitForIdle()
    }
}
