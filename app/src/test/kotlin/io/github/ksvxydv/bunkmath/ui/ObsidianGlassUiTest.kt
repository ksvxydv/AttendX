package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassSurface
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseToggleMath
import io.github.ksvxydv.bunkmath.ui.components.motion.ExpandableSearchPill
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.LocalThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.components.motion.MagneticButton
import io.github.ksvxydv.bunkmath.ui.components.motion.SquashSwitch
import io.github.ksvxydv.bunkmath.ui.components.motion.ThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h890dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ObsidianGlassUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val darkMixStates = listOf(0f, 0.5f, 1f)
    private val mixEps = 1e-3f

    @After
    fun resetAnimatorScale() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
    }

    @Test
    fun obsidianGlassSurface_rendersAllLevelsAndStatesAcrossLightTwilightAndDark() {
        var activeMix by mutableFloatStateOf(0f)
        var isPressed by mutableStateOf(false)
        var isEnabled by mutableStateOf(true)
        var observedMix = -1f
        val controller = ThemeTransitionController(initialDark = false)

        composeRule.setContent {
            applyDarkMix(controller, activeMix)
            GlassTestHost(controller = controller, darkMix = activeMix) {
                observedMix = rememberCurrentDarkMix()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ObsidianGlassLevel.entries.forEach { level ->
                        ObsidianGlassSurface(
                            modifier = Modifier
                                .size(width = 180.dp, height = 52.dp)
                                .testTag("glass_${level.name}"),
                            shape = RoundedCornerShape(16.dp),
                            level = level,
                            darkMix = observedMix,
                            pressed = isPressed,
                            enabled = isEnabled,
                        ) {
                            Text(
                                text = level.name,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        darkMixStates.forEach { mix ->
            composeRule.runOnIdle {
                activeMix = mix
                isPressed = false
                isEnabled = true
            }
            composeRule.mainClock.advanceTimeBy(180)
            composeRule.waitForIdle()
            assertEquals("Expected rememberCurrentDarkMix() to match $mix", mix, observedMix, mixEps)
            ObsidianGlassLevel.entries.forEach { level ->
                composeRule.onNodeWithTag("glass_${level.name}").assertIsDisplayed()
                composeRule.onNodeWithText(level.name).assertIsDisplayed()
            }

            // Pressed state
            composeRule.runOnIdle { isPressed = true }
            composeRule.mainClock.advanceTimeBy(180)
            composeRule.waitForIdle()
            ObsidianGlassLevel.entries.forEach { level ->
                composeRule.onNodeWithTag("glass_${level.name}").assertIsDisplayed()
            }

            // Disabled state
            composeRule.runOnIdle {
                isPressed = true
                isEnabled = false
            }
            composeRule.mainClock.advanceTimeBy(180)
            composeRule.waitForIdle()
            ObsidianGlassLevel.entries.forEach { level ->
                composeRule.onNodeWithTag("glass_${level.name}").assertIsDisplayed()
            }
        }
    }

    @Test
    fun glidingSegmentedControl_switchesAndPressesCleanlyAcrossAllDarkMixStates() {
        var activeMix by mutableFloatStateOf(0f)
        var selectedIndex by mutableIntStateOf(0)
        val selections = mutableListOf<Pair<Int, String>>()
        val options = listOf("Day", "Week", "Month")
        val controller = ThemeTransitionController(initialDark = false)

        composeRule.setContent {
            applyDarkMix(controller, activeMix)
            GlassTestHost(controller = controller, darkMix = activeMix) {
                GlidingSegmentedControl(
                    options = options,
                    selectedIndex = selectedIndex,
                    onSelect = { index, option ->
                        selectedIndex = index
                        selections += index to option
                    },
                    labelProvider = { it },
                )
            }
        }

        // Verify Tab semantics and initial selection
        options.forEachIndexed { index, label ->
            val node = composeRule.onNodeWithText(label)
            node.assertIsDisplayed()
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            if (index == 0) node.assertIsSelected() else node.assertIsNotSelected()
        }

        darkMixStates.forEachIndexed { step, mix ->
            val targetIndex = (step + 1) % options.size
            val targetLabel = options[targetIndex]
            composeRule.runOnIdle { activeMix = mix }
            composeRule.waitForIdle()

            // Exercise press-reactive state before releasing click
            composeRule.onNodeWithText(targetLabel).performTouchInput {
                down(center)
            }
            composeRule.mainClock.advanceTimeBy(150)
            composeRule.onNodeWithText(targetLabel).performTouchInput {
                up()
            }
            composeRule.mainClock.advanceTimeBy(450)
            composeRule.waitForIdle()

            assertEquals(targetIndex, selectedIndex)
            composeRule.onNodeWithText(targetLabel).assertIsSelected()
            options.forEachIndexed { index, label ->
                if (index != targetIndex) {
                    composeRule.onNodeWithText(label).assertIsNotSelected()
                }
            }
        }

        assertEquals(
            listOf(1 to "Week", 2 to "Month", 0 to "Day"),
            selections,
        )
    }

    @Test
    fun expandableSearchPill_handlesSemanticsExpansionInputClearAndCollapseAcrossDarkMixStates() {
        var activeMix by mutableFloatStateOf(0f)
        var expanded by mutableStateOf(false)
        var query by mutableStateOf("")
        val expandEvents = mutableListOf<Boolean>()
        val controller = ThemeTransitionController(initialDark = false)

        composeRule.setContent {
            applyDarkMix(controller, activeMix)
            GlassTestHost(controller = controller, darkMix = activeMix) {
                ExpandableSearchPill(
                    query = query,
                    onQueryChange = { query = it },
                    expanded = expanded,
                    onExpandedChange = {
                        expanded = it
                        expandEvents += it
                    },
                    placeholder = "Search subjects...",
                )
            }
        }

        darkMixStates.forEach { mix ->
            composeRule.runOnIdle {
                activeMix = mix
                expanded = false
                query = ""
            }
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()

            // Collapsed button semantics & minimum 48dp touch target
            val openButton = composeRule.onNodeWithContentDescription("Open search")
            openButton.assertIsDisplayed()
            openButton.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            openButton.assertWidthIsAtLeast(48.dp)
            openButton.assertHeightIsAtLeast(48.dp)

            // Press state on collapsed pill
            openButton.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(150)
            openButton.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()

            assertTrue("Expected search pill to expand at darkMix=$mix", expanded)
            composeRule.onNodeWithText("Search subjects...").assertIsDisplayed()

            // Enter search text
            val inputNode = composeRule.onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText),
            )
            inputNode.performTextInput("Algorithms")
            composeRule.waitForIdle()
            assertEquals("Algorithms", query)

            // Clear non-empty query keeps pill expanded
            val clearButton = composeRule.onNodeWithContentDescription("Clear search")
            clearButton.assertIsDisplayed()
            clearButton.assertWidthIsAtLeast(48.dp)
            clearButton.assertHeightIsAtLeast(48.dp)
            clearButton.performClick()
            composeRule.waitForIdle()
            assertEquals("", query)
            assertTrue("Clearing text should keep pill expanded at darkMix=$mix", expanded)

            // Close empty pill collapses it
            val closeButton = composeRule.onNodeWithContentDescription("Close search")
            closeButton.assertIsDisplayed()
            closeButton.assertWidthIsAtLeast(48.dp)
            closeButton.assertHeightIsAtLeast(48.dp)
            closeButton.performClick()
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()
            assertFalse("Closing empty search pill should collapse at darkMix=$mix", expanded)
        }

        // Collapse via Close button calls focusManager.clearFocus() before onExpandedChange(false),
        // which can emit consecutive `false` values; assert the transition sequence cleanly.
        val transitions = expandEvents.fold(mutableListOf<Boolean>()) { acc, value ->
            if (acc.lastOrNull() != value) acc += value
            acc
        }
        assertEquals(listOf(true, false, true, false, true, false), transitions)
    }

    @Test
    fun squashSwitch_verifiesSemanticsTogglePressAndDisabledAcrossAllDarkMixStates() {
        var activeMix by mutableFloatStateOf(0f)
        var checked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        val changes = mutableListOf<Boolean>()
        val controller = ThemeTransitionController(initialDark = false)

        composeRule.setContent {
            applyDarkMix(controller, activeMix)
            GlassTestHost(controller = controller, darkMix = activeMix) {
                SquashSwitch(
                    checked = checked,
                    onCheckedChange = {
                        checked = it
                        changes += it
                    },
                    enabled = enabled,
                    modifier = Modifier.testTag("squash_switch"),
                )
            }
        }

        val toggle = composeRule.onNodeWithTag("squash_switch")

        darkMixStates.forEach { mix ->
            composeRule.runOnIdle {
                activeMix = mix
                enabled = true
                checked = false
            }
            composeRule.mainClock.advanceTimeBy(250)
            composeRule.waitForIdle()

            toggle.assertIsDisplayed()
            toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            toggle.assertIsEnabled()
            toggle.assertIsOff()
            toggle.assertWidthIsAtLeast(48.dp)
            // Visual track height is 32dp; minimumInteractiveComponentSize() expands the touch target to 48dp.
            toggle.assertHeightIsAtLeast(32.dp)
            val touchBounds = toggle.fetchSemanticsNode().touchBoundsInRoot
            val minTouchPx = with(composeRule.density) { 48.dp.toPx() }
            assertTrue(
                "Expected SquashSwitch touch height >= 48dp (${minTouchPx}px), got ${touchBounds.height}px",
                touchBounds.height >= minTouchPx - 1f,
            )

            // Press pre-stretch + toggle ON
            toggle.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(150)
            toggle.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(450)
            composeRule.waitForIdle()

            assertTrue("Expected switch ON at darkMix=$mix", checked)
            toggle.assertIsOn()

            // Toggle OFF
            toggle.performClick()
            composeRule.mainClock.advanceTimeBy(450)
            composeRule.waitForIdle()
            assertFalse("Expected switch OFF at darkMix=$mix", checked)
            toggle.assertIsOff()

            // Disabled state ignores interaction
            composeRule.runOnIdle { enabled = false }
            composeRule.waitForIdle()
            toggle.assertIsNotEnabled()
            val countBeforeDisabledClick = changes.size
            toggle.performTouchInput {
                down(center)
                up()
            }
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.waitForIdle()
            assertEquals(countBeforeDisabledClick, changes.size)
            assertFalse(checked)
        }

        assertEquals(listOf(true, false, true, false, true, false), changes)
    }

    @Test
    fun magneticButton_verifiesControlAndSubtleLevelsPressClickAndDisabledAcrossDarkMixStates() {
        var activeMix by mutableFloatStateOf(0f)
        var primaryClicks by mutableIntStateOf(0)
        var secondaryClicks by mutableIntStateOf(0)
        var enabled by mutableStateOf(true)
        val controller = ThemeTransitionController(initialDark = false)

        composeRule.setContent {
            applyDarkMix(controller, activeMix)
            GlassTestHost(controller = controller, darkMix = activeMix) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MagneticButton(
                        onClick = { primaryClicks++ },
                        enabled = enabled,
                        level = ObsidianGlassLevel.Control,
                    ) {
                        Text("Save")
                    }
                    MagneticButton(
                        onClick = { secondaryClicks++ },
                        enabled = enabled,
                        level = ObsidianGlassLevel.Subtle,
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }

        val saveButton = composeRule.onNodeWithText("Save")
        val cancelButton = composeRule.onNodeWithText("Cancel")

        darkMixStates.forEach { mix ->
            composeRule.runOnIdle {
                activeMix = mix
                enabled = true
            }
            composeRule.waitForIdle()

            listOf(saveButton, cancelButton).forEach { button ->
                button.assertIsDisplayed()
                button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                button.assertIsEnabled()
                button.assertWidthIsAtLeast(48.dp)
                button.assertHeightIsAtLeast(48.dp)
            }

            val expectedPrimary = primaryClicks + 1
            val expectedSecondary = secondaryClicks + 1

            // Press-and-release exercises specular press boost + magnetic press scale
            saveButton.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(150)
            saveButton.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(250)
            composeRule.waitForIdle()

            cancelButton.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(150)
            cancelButton.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(250)
            composeRule.waitForIdle()

            assertEquals(expectedPrimary, primaryClicks)
            assertEquals(expectedSecondary, secondaryClicks)

            // Disabled state prevents click callbacks
            composeRule.runOnIdle { enabled = false }
            composeRule.waitForIdle()
            saveButton.assertIsNotEnabled()
            cancelButton.assertIsNotEnabled()
            saveButton.performTouchInput {
                down(center)
                up()
            }
            cancelButton.performTouchInput {
                down(center)
                up()
            }
            composeRule.waitForIdle()
            assertEquals(expectedPrimary, primaryClicks)
            assertEquals(expectedSecondary, secondaryClicks)
        }
    }

    @Test
    fun reducedMotion_glassControlsCompleteInteractionsCleanlyInTwilight() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var selectedIndex by mutableIntStateOf(0)
        var switchChecked by mutableStateOf(false)
        var searchExpanded by mutableStateOf(false)
        var buttonClicks by mutableIntStateOf(0)
        val controller = ThemeTransitionController(initialDark = false)
        applyDarkMix(controller, 0.5f)

        composeRule.setContent {
            GlassTestHost(controller = controller, darkMix = 0.5f) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlidingSegmentedControl(
                        options = listOf("One", "Two"),
                        selectedIndex = selectedIndex,
                        onSelect = { idx, _ -> selectedIndex = idx },
                        labelProvider = { it },
                    )
                    SquashSwitch(
                        checked = switchChecked,
                        onCheckedChange = { switchChecked = it },
                        modifier = Modifier.testTag("twilight_switch"),
                    )
                    ExpandableSearchPill(
                        query = "",
                        onQueryChange = {},
                        expanded = searchExpanded,
                        onExpandedChange = { searchExpanded = it },
                    )
                    MagneticButton(onClick = { buttonClicks++ }) {
                        Text("Confirm")
                    }
                }
            }
        }

        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithTag("twilight_switch").performClick()
        composeRule.onNodeWithContentDescription("Open search").performClick()
        composeRule.onNodeWithText("Confirm").performClick()
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.waitForIdle()

        assertEquals(1, selectedIndex)
        composeRule.onNodeWithText("Two").assertIsSelected()
        assertTrue(switchChecked)
        composeRule.onNodeWithTag("twilight_switch").assertIsOn()
        assertTrue(searchExpanded)
        assertEquals(1, buttonClicks)
    }

    @Composable
    private fun GlassTestHost(
        controller: ThemeTransitionController,
        darkMix: Float,
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(LocalThemeTransitionController provides controller) {
            BunkMathTheme(
                darkTheme = darkMix >= 0.5f,
                darkThemeMix = darkMix,
            ) {
                content()
            }
        }
    }

    private fun applyDarkMix(controller: ThemeTransitionController, targetDarkMix: Float) {
        val progress = progressForThemeMix(targetDarkMix)
        controller.updateFromProgress(progress)
    }

    private fun progressForThemeMix(targetDarkMix: Float): Float {
        val clamped = targetDarkMix.coerceIn(0f, 1f)
        if (clamped == 0f) return 0f
        if (clamped == 1f) return 1f
        var low = 0f
        var high = 1f
        repeat(24) {
            val mid = (low + high) * 0.5f
            if (EclipseToggleMath.themeMix(mid) < clamped) {
                low = mid
            } else {
                high = mid
            }
        }
        return (low + high) * 0.5f
    }
}
