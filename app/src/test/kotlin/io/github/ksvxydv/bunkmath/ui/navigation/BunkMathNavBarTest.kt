package io.github.ksvxydv.bunkmath.ui.navigation

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BunkMathNavBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun resetAnimatorScale() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
    }

    @Test
    fun bottomNav_rendersAllTabsWithRoleTabAnd48dpTouchTargets() {
        var selectedIndex by mutableIntStateOf(0)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                BunkMathFloatingNavBar(
                    selectedIndex = selectedIndex,
                    extColors = BunkMathThemeTokens.colors,
                    onSelectTab = { tab -> selectedIndex = TopLevelTab.entries.indexOf(tab) },
                )
            }
        }

        val labels = listOf("Today", "Subjects", "Timetable", "Calendar", "Analytics")
        labels.forEachIndexed { index, label ->
            val node = composeRule.onNodeWithText(label, useUnmergedTree = false)
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            node.assertHeightIsAtLeast(48.dp)
            node.assertWidthIsAtLeast(48.dp)
            if (index == 0) {
                node.assertIsSelected()
            } else {
                node.assertIsNotSelected()
            }
        }
    }

    @Test
    fun bottomNav_rapidNonAdjacentSwitching_updatesSelectionInDarkMode() {
        var selectedIndex by mutableIntStateOf(0)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                BunkMathFloatingNavBar(
                    selectedIndex = selectedIndex,
                    extColors = BunkMathThemeTokens.colors,
                    onSelectTab = { tab -> selectedIndex = TopLevelTab.entries.indexOf(tab) },
                )
            }
        }

        composeRule.onNodeWithText("Today").assertIsSelected()

        // Rapidly interrupt Today -> Analytics mid-flight with Subjects
        composeRule.onNodeWithText("Analytics").performClick()
        composeRule.mainClock.advanceTimeBy(45)
        composeRule.onNodeWithText("Subjects").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.Subjects.ordinal, selectedIndex)
        composeRule.onNodeWithText("Subjects").assertIsSelected()
        composeRule.onNodeWithText("Today").assertIsNotSelected()
        composeRule.onNodeWithText("Analytics").assertIsNotSelected()
    }

    @Test
    fun bottomNav_lightMode_switchesTabsCleanly() {
        var selectedIndex by mutableIntStateOf(0)
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                BunkMathFloatingNavBar(
                    selectedIndex = selectedIndex,
                    extColors = BunkMathThemeTokens.colors,
                    onSelectTab = { tab -> selectedIndex = TopLevelTab.entries.indexOf(tab) },
                )
            }
        }

        composeRule.onNodeWithText("Calendar").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.Calendar.ordinal, selectedIndex)
        composeRule.onNodeWithText("Calendar").assertIsSelected()
        composeRule.onNodeWithText("Today").assertIsNotSelected()
    }

    @Test
    fun bottomNav_reducedMotion_completesSelectionWithin120ms() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var selectedIndex by mutableIntStateOf(0)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                BunkMathFloatingNavBar(
                    selectedIndex = selectedIndex,
                    extColors = BunkMathThemeTokens.colors,
                    onSelectTab = { tab -> selectedIndex = TopLevelTab.entries.indexOf(tab) },
                )
            }
        }

        composeRule.onNodeWithText("Analytics").performClick()
        composeRule.mainClock.advanceTimeBy(120)
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.Analytics.ordinal, selectedIndex)
        composeRule.onNodeWithText("Analytics").assertIsSelected()
        composeRule.onNodeWithText("Today").assertIsNotSelected()

        composeRule.onNodeWithText("Timetable").performClick()
        composeRule.mainClock.advanceTimeBy(120)
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.Timetable.ordinal, selectedIndex)
        composeRule.onNodeWithText("Timetable").assertIsSelected()
        composeRule.onNodeWithText("Analytics").assertIsNotSelected()
    }
}
