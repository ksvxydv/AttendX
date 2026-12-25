package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.today.OverallSummaryHeroCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayHeroLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val epochDay = LocalDate.of(2026, 12, 20).toEpochDay()

    private fun sampleSummary(canSkip: Long = 1336L) = AttendanceSummary(
        presentUnits = 4024L,
        absentUnits = 5L,
        excusedUnits = 0L,
        cancelledUnits = 0L,
        totalCountedUnits = 4029L,
        targetPercent = 75,
        percentageHundredths = 9980,
        percentage = 99.8,
        standing = AttendanceStanding.Safe(canSkipUnits = canSkip),
    )

    @Test
    fun heroCard_targetLabelStaysSingleLine_at360dpCompactWidth() {
        assertTargetSingleLine(fontScale = 1.0f)
    }

    @Test
    fun heroCard_targetLabelStaysSingleLine_at360dpWithLargeFont115() {
        assertTargetSingleLine(fontScale = 1.15f)
    }

    @Test
    fun heroCard_targetLabelStaysSingleLine_at360dpWithLargeFont130() {
        assertTargetSingleLine(fontScale = 1.30f)
    }

    private fun assertTargetSingleLine(fontScale: Float) {
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = currentDensity.density,
                    fontScale = fontScale,
                ),
            ) {
                BunkMathTheme(darkTheme = false) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .padding(horizontal = 16.dp)
                            .testTag("hero_root"),
                    ) {
                        OverallSummaryHeroCard(
                            todayEpochDay = epochDay,
                            summary = sampleSummary(),
                            ringProgressFraction = 0.998f,
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()

        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Target 75%")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layouts)
            }
        val layout = layouts.single()
        assertEquals(
            "Expected 'Target 75%' on 1 line at 360dp fontScale=$fontScale, got ${layout.lineCount} " +
                "(size=${layout.size}, overflowW=${layout.didOverflowWidth}, maxW=${layout.layoutInput.constraints.maxWidth})",
            1,
            layout.lineCount,
        )
        assertFalse(
            "Expected 'Target 75%' not to overflow vertically at 360dp fontScale=$fontScale",
            layout.didOverflowHeight,
        )
        assertFalse(
            "Expected 'Target 75%' not to be ellipsized at 360dp fontScale=$fontScale",
            layout.isLineEllipsized(0),
        )
        assertTrue(
            "Expected 'Target 75%' text (${layout.getLineRight(0)}) to fit in laid-out width (${layout.size.width}) " +
                "at 360dp fontScale=$fontScale",
            layout.getLineRight(0) <= layout.size.width + 1f,
        )
        val rootRight = composeRule.onNodeWithTag("hero_root").getUnclippedBoundsInRoot().right
        val targetBounds = composeRule.onNodeWithText("Target 75%").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected 'Target 75%' right (${targetBounds.right}) <= hero root right ($rootRight)",
            targetBounds.right <= rootRight,
        )
    }
}
