package io.github.ksvxydv.bunkmath.ui.settings

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseAppearanceControl
import io.github.ksvxydv.bunkmath.ui.components.motion.LocalThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.components.motion.ThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h890dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EclipseAppearanceControlTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tapToggleWhenFollowSystemIsOn_turnsOffAndCommitsOppositeThemeOnce() {
        var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        val systemDark = false
        val commits = mutableListOf<ThemeMode>()
        val controller = ThemeTransitionController(initialDark = systemDark)

        composeRule.setContent {
            CompositionLocalProvider(LocalThemeTransitionController provides controller) {
                BunkMathTheme(
                    darkTheme = themeMode == ThemeMode.DARK || (themeMode == ThemeMode.SYSTEM && systemDark),
                    darkThemeMix = controller.overrideThemeMix ?: if (themeMode == ThemeMode.DARK) 1f else 0f,
                ) {
                    EclipseAppearanceControl(
                        themeMode = themeMode,
                        systemDark = systemDark,
                        onCommitThemeMode = {
                            commits += it
                            themeMode = it
                        },
                    )
                }
            }
        }

        val toggle = composeRule.onNodeWithContentDescription("Dark theme")
        val chip = composeRule.onNodeWithText("Follow system")

        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        toggle.assertIsOff()
        toggle.assertHeightIsAtLeast(48.dp)
        toggle.assertWidthIsAtLeast(48.dp)
        chip.assertHeightIsAtLeast(48.dp)
        chip.assertIsOn()

        // Tap toggle with manual clock -> Follow system visually turns OFF immediately, persists once on completion.
        composeRule.mainClock.autoAdvance = false
        toggle.performClick()
        composeRule.mainClock.advanceTimeBy(300)
        chip.assertIsOff()
        assertEquals(emptyList<ThemeMode>(), commits)
        assertNotNull(controller.overrideThemeMix)

        composeRule.mainClock.advanceTimeBy(1200)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf(ThemeMode.DARK), commits)
        assertEquals(ThemeMode.DARK, themeMode)
        assertNull(controller.overrideThemeMix)
        toggle.assertIsOn()
        chip.assertIsOff()
    }

    @Test
    fun turningFollowSystemOffDirectly_keepsDisplayedTheme() {
        var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        val commits = mutableListOf<ThemeMode>()

        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                EclipseAppearanceControl(
                    themeMode = themeMode,
                    systemDark = true,
                    onCommitThemeMode = {
                        commits += it
                        themeMode = it
                    },
                )
            }
        }

        composeRule.onNodeWithText("Follow system").assertIsOn()
        composeRule.onNodeWithText("Follow system").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(ThemeMode.DARK), commits)
        assertEquals(ThemeMode.DARK, themeMode)
        composeRule.onNodeWithText("Follow system").assertIsOff()
        composeRule.onNodeWithContentDescription("Dark theme").assertIsOn()
    }

    @Test
    fun midAnimationTap_reversesCleanlyAndCommitsFinalTargetOnce() {
        var themeMode by mutableStateOf(ThemeMode.LIGHT)
        val commits = mutableListOf<ThemeMode>()

        composeRule.setContent {
            BunkMathTheme(darkTheme = themeMode == ThemeMode.DARK) {
                EclipseAppearanceControl(
                    themeMode = themeMode,
                    systemDark = false,
                    onCommitThemeMode = {
                        commits += it
                        themeMode = it
                    },
                )
            }
        }

        val toggle = composeRule.onNodeWithContentDescription("Dark theme")
        composeRule.mainClock.autoAdvance = false
        toggle.performClick()
        composeRule.mainClock.advanceTimeBy(450)
        assertEquals(emptyList<ThemeMode>(), commits)

        // Tap again mid-animation -> reverse back to LIGHT.
        toggle.performClick()
        composeRule.mainClock.advanceTimeBy(1200)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf(ThemeMode.LIGHT), commits)
        toggle.assertIsOff()
    }

    @Test
    fun horizontalDragAcrossToggle_switchesTheme() {
        var themeMode by mutableStateOf(ThemeMode.LIGHT)
        val commits = mutableListOf<ThemeMode>()

        composeRule.setContent {
            BunkMathTheme(darkTheme = themeMode == ThemeMode.DARK) {
                EclipseAppearanceControl(
                    themeMode = themeMode,
                    systemDark = false,
                    onCommitThemeMode = {
                        commits += it
                        themeMode = it
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Dark theme").performTouchInput {
            down(centerLeft + Offset(24f, 0f))
            moveBy(Offset(260f, 0f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(1300)
        composeRule.waitForIdle()
        assertEquals(listOf(ThemeMode.DARK), commits)
    }

    @Test
    fun systemThemeChangeWhileFollowSystemOn_animatesWithoutOverwritingPreference() {
        var systemDark by mutableStateOf(false)
        val commits = mutableListOf<ThemeMode>()

        composeRule.setContent {
            BunkMathTheme(darkTheme = systemDark) {
                EclipseAppearanceControl(
                    themeMode = ThemeMode.SYSTEM,
                    systemDark = systemDark,
                    onCommitThemeMode = { commits += it },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Dark theme").assertIsOff()
        systemDark = true
        composeRule.mainClock.advanceTimeBy(1300)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Dark theme").assertIsOn()
        composeRule.onNodeWithText("Follow system").assertIsOn()
        assertEquals(emptyList<ThemeMode>(), commits)
    }
}
