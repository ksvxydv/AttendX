package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.ui.components.CosmicBackdrop
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h890dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSwitchNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun switchingThemeModeInsideCosmicBackdrop_staysOnSettingsAndUpdatesSelectedChip() {
        var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        val systemDark = true
        var observedIsDark = true
        var currentRoute = "today"

        composeRule.setContent {
            val resolvedDark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            BunkMathTheme(darkTheme = resolvedDark) {
                observedIsDark = BunkMathThemeTokens.colors.isDark
                CosmicBackdrop {
                    val navController = rememberNavController()
                    NavHost(
                        navController = navController,
                        startDestination = "today",
                    ) {
                        composable("today") {
                            currentRoute = "today"
                            Column {
                                Text("Today Screen")
                                Button(onClick = { navController.navigate("settings") }) {
                                    Text("Open Settings")
                                }
                            }
                        }
                        composable("settings") {
                            currentRoute = "settings"
                            Column {
                                Text("Settings Screen")
                                GlidingSegmentedControl(
                                    options = ThemeMode.entries,
                                    selectedIndex = ThemeMode.entries.indexOf(themeMode),
                                    onSelect = { _, mode -> themeMode = mode },
                                    labelProvider = { mode ->
                                        when (mode) {
                                            ThemeMode.SYSTEM -> "System"
                                            ThemeMode.LIGHT -> "Light"
                                            ThemeMode.DARK -> "Dark"
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Navigate to Settings
        composeRule.onNodeWithText("Open Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Settings Screen").assertIsDisplayed()
        assertEquals("settings", currentRoute)

        // SYSTEM (dark) -> LIGHT (flips isDark true -> false)
        composeRule.onNodeWithText("Light").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, themeMode)
        assertEquals(false, observedIsDark)
        assertEquals("settings", currentRoute)
        composeRule.onNodeWithText("Settings Screen").assertIsDisplayed()
        composeRule.onNodeWithText("Light").assertIsSelected()

        // LIGHT -> DARK (flips isDark false -> true)
        composeRule.onNodeWithText("Dark").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, themeMode)
        assertEquals(true, observedIsDark)
        assertEquals("settings", currentRoute)
        composeRule.onNodeWithText("Settings Screen").assertIsDisplayed()
        composeRule.onNodeWithText("Dark").assertIsSelected()

        // DARK -> SYSTEM
        composeRule.onNodeWithText("System").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        assertEquals(ThemeMode.SYSTEM, themeMode)
        assertEquals(true, observedIsDark)
        assertEquals("settings", currentRoute)
        composeRule.onNodeWithText("Settings Screen").assertIsDisplayed()
        composeRule.onNodeWithText("System").assertIsSelected()
    }
}
