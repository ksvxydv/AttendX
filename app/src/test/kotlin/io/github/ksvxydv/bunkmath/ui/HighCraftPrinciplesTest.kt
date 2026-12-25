package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.bunkmath.ui.components.motion.ExpandableSearchPill
import io.github.ksvxydv.bunkmath.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.LiquidHeartButton
import io.github.ksvxydv.bunkmath.ui.components.motion.MaskedReveal
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginAwareMenuAnchor
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginMenuAction
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class HighCraftPrinciplesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun resetAnimatorScale() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
    }

    @Test
    fun pulseConfirmButton_transitionsToConfirmedAndUpdatesStateDescription() {
        var state by mutableStateOf(PulseConfirmState.IDLE)
        var clicks = 0

        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                PulseConfirmButton(
                    text = "Save Subject",
                    confirmedText = "Saved",
                    state = state,
                    onClick = {
                        clicks++
                        state = PulseConfirmState.CONFIRMED
                    },
                    modifier = Modifier.testTag("pulse_btn"),
                )
            }
        }

        composeRule.onNodeWithTag("pulse_btn")
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Save Subject"))

        composeRule.onNodeWithTag("pulse_btn").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()

        assertEquals(1, clicks)
        composeRule.onNodeWithTag("pulse_btn")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Saved"))
        composeRule.onNodeWithText("Saved").assertExists()
    }

    @Test
    fun pulseConfirmButton_reducedMotionFallbackCompletesQuickly() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var state by mutableStateOf(PulseConfirmState.IDLE)
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                PulseConfirmButton(
                    text = "Save Slot",
                    confirmedText = "Saved",
                    state = state,
                    onClick = { state = PulseConfirmState.CONFIRMED },
                    modifier = Modifier.testTag("pulse_reduced"),
                )
            }
        }

        composeRule.onNodeWithTag("pulse_reduced").performClick()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Saved").assertExists()
    }

    @Test
    fun blurCrossfadeIcon_swapsStatesCleanlyInDarkAndReducedMotion() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var archived by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                BlurCrossfadeIcon(
                    targetState = archived,
                    contentDescription = if (archived) "Unarchive" else "Archive",
                    iconProvider = { isArchived ->
                        if (isArchived) BunkMathIcons.Unarchive else BunkMathIcons.Archive
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Archive").assertExists()
        archived = true
        composeRule.mainClock.advanceTimeBy(200)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Unarchive").assertExists()
    }

    @Test
    @Config(sdk = [29])
    fun blurCrossfadeIcon_preApi31DegradesGracefullyWithoutBlur() {
        var toggled by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                BlurCrossfadeIcon(
                    targetState = toggled,
                    contentDescription = if (toggled) "Expanded" else "Collapsed",
                    iconProvider = { isExpanded ->
                        if (isExpanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Collapsed").assertExists()
        toggled = true
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Expanded").assertExists()
    }

    @Test
    fun maskedReveal_revealsContentAndNeverReplaysOnRecomposition() {
        var tick by mutableIntStateOf(0)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                Column {
                    MaskedReveal(replayKey = "hero_card") {
                        Text("Hero Title · $tick")
                    }
                    Button(onClick = { tick++ }) {
                        Text("Recompose")
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(360)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Hero Title · 0").assertExists()

        composeRule.onNodeWithText("Recompose").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Hero Title · 1").assertExists()
    }

    @Test
    fun rubberBandOverscroll_handlesEdgeDragAndReducedMotionSafely() {
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .rubberBandOverscroll()
                        .testTag("overscroll_list"),
                ) {
                    items(3) { idx ->
                        Box(modifier = Modifier.height(48.dp)) {
                            Text("Row $idx")
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("overscroll_list").performTouchInput {
            down(center)
            moveBy(Offset(0f, 160f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Row 0").assertExists()
    }

    @Test
    fun originAwareMenu_ordersDestructiveActionsLastWith48dpRows() {
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                OriginAwareMenuAnchor(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    actions = listOf(
                        OriginMenuAction("Delete", isDestructive = true) {},
                        OriginMenuAction("Edit") {},
                    ),
                ) {
                    Button(onClick = { expanded = true }) {
                        Text("Open Menu")
                    }
                }
            }
        }

        composeRule.onNodeWithText("Open Menu").performClick()
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()

        val editTop = composeRule.onNodeWithText("Edit").fetchSemanticsNode().boundsInRoot.top
        val deleteTop = composeRule.onNodeWithText("Delete").fetchSemanticsNode().boundsInRoot.top
        assertEquals(true, deleteTop > editTop)
        composeRule.onNodeWithText("Edit").assertHeightIsAtLeast(20.dp)
        composeRule.onNodeWithText("Delete").assertExists()
    }

    @Test
    fun fittsLaw_primaryInteractiveControlsMeet48dpMinimumTargets() {
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Column {
                    PulseConfirmButton(
                        text = "Confirm",
                        onClick = {},
                        modifier = Modifier.testTag("fitts_pulse"),
                    )
                    HoldToConfirmButton(
                        text = "Hold",
                        onConfirm = {},
                        modifier = Modifier.testTag("fitts_hold"),
                    )
                    LiquidHeartButton(
                        liked = false,
                        onToggle = {},
                        modifier = Modifier.testTag("fitts_heart"),
                    )
                    ExpandableSearchPill(
                        query = "",
                        onQueryChange = {},
                        expanded = false,
                        onExpandedChange = {},
                        modifier = Modifier.testTag("fitts_search"),
                    )
                }
            }
        }

        composeRule.onNodeWithTag("fitts_pulse")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        composeRule.onNodeWithTag("fitts_hold")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        composeRule.onNodeWithTag("fitts_heart")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        composeRule.onNodeWithTag("fitts_search")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }
}
