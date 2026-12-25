package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.github.ksvxydv.bunkmath.ui.components.motion.ExpandableSearchPill
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.LiquidHeartButton
import io.github.ksvxydv.bunkmath.ui.components.motion.MorphingProgressButton
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginAwareMenuAnchor
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginMenuAction
import io.github.ksvxydv.bunkmath.ui.components.motion.SkeletonHandoff
import io.github.ksvxydv.bunkmath.ui.components.motion.SquashSwitch
import io.github.ksvxydv.bunkmath.ui.components.motion.VelocityTiltSlider
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class HighCraftTransitionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun squashSwitch_togglesCheckedStateAndAccessibilityRole() {
        var checked by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                SquashSwitch(
                    checked = checked,
                    onCheckedChange = { checked = it },
                    modifier = Modifier.testTag("switch"),
                )
            }
        }

        composeRule.onNodeWithTag("switch").assertIsOff()
        composeRule.onNodeWithTag("switch").performClick()
        composeRule.waitForIdle()
        assertEquals(true, checked)
        composeRule.onNodeWithTag("switch").assertIsOn()
    }

    @Test
    fun holdToConfirmButton_ignoresQuickTapAndConfirmsFullHold() {
        var confirmedCount = 0
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                HoldToConfirmButton(
                    text = "Hold to delete",
                    holdDurationMs = 300,
                    onConfirm = { confirmedCount++ },
                    modifier = Modifier.testTag("hold_btn"),
                )
            }
        }

        // Quick tap releases early -> must NOT confirm
        composeRule.onNodeWithTag("hold_btn").performClick()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()
        assertEquals(0, confirmedCount)

        // Full hold past 300ms -> confirms exactly once
        composeRule.onNodeWithTag("hold_btn").performTouchInput {
            down(center)
        }
        composeRule.mainClock.advanceTimeBy(450)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hold_btn").performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1, confirmedCount)
    }

    @Test
    fun glidingSegmentedControl_updatesSelectedTab() {
        var selected by mutableIntStateOf(0)
        val items = listOf("Weekly", "Monthly")
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                GlidingSegmentedControl(
                    options = items,
                    selectedIndex = selected,
                    onSelect = { index, _ -> selected = index },
                    labelProvider = { it },
                )
            }
        }

        composeRule.onNodeWithText("Weekly").assertIsSelected()
        composeRule.onNodeWithText("Monthly").performClick()
        composeRule.waitForIdle()
        assertEquals(1, selected)
        composeRule.onNodeWithText("Monthly").assertIsSelected()
    }

    @Test
    fun skeletonHandoff_unmountsSkeletonOnceLoaded() {
        var loading by mutableStateOf(true)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                SkeletonHandoff(
                    isLoading = loading,
                    revealDurationMs = 200,
                    skeleton = { Text("Loading skeleton") },
                ) {
                    Text("Loaded content")
                }
            }
        }

        composeRule.onNodeWithText("Loading skeleton").assertExists()
        loading = false
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Loading skeleton").assertDoesNotExist()
        composeRule.onNodeWithText("Loaded content").assertExists()
    }

    @Test
    fun expandableSearchPill_expandsAndAcceptsInput() {
        var query by mutableStateOf("")
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                ExpandableSearchPill(
                    query = query,
                    onQueryChange = { query = it },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Open search").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        assertEquals(true, expanded)

        composeRule.onNode(hasSetTextAction()).performTextInput("OS")
        composeRule.waitForIdle()
        assertEquals("OS", query)
    }

    @Test
    fun velocityTiltSlider_updatesValueOnDrag() {
        var value by mutableIntStateOf(50)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                VelocityTiltSlider(
                    value = value,
                    onValueChange = { value = it },
                    valueRange = 1..100,
                    modifier = Modifier.testTag("slider"),
                )
            }
        }

        composeRule.onNodeWithTag("slider").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(120f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(true, value > 50)
    }

    @Test
    fun originAwareMenu_opensAndTriggersAction() {
        var expanded by mutableStateOf(false)
        var picked by mutableStateOf("")
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                OriginAwareMenuAnchor(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    actions = listOf(
                        OriginMenuAction("Edit Slot") { picked = "Edit" },
                    ),
                ) {
                    Button(onClick = { expanded = true }) {
                        Text("Trigger")
                    }
                }
            }
        }

        composeRule.onNodeWithText("Trigger").performClick()
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Edit Slot").performClick()
        composeRule.waitForIdle()
        assertEquals("Edit", picked)
    }

    @Test
    fun liquidHeartAndMorphingButton_interactiveStates() {
        var liked by mutableStateOf(false)
        var busy by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                Column {
                    LiquidHeartButton(
                        liked = liked,
                        onToggle = { liked = it },
                        modifier = Modifier.testTag("heart"),
                    )
                    MorphingProgressButton(
                        label = "Export",
                        isBusy = busy,
                        onClick = { busy = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("heart").performClick()
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()
        assertEquals(true, liked)

        composeRule.onNodeWithText("Export").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        assertEquals(true, busy)
    }
}
