package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.timetable.DayOfWeekChipRow
import io.github.ksvxydv.bunkmath.ui.timetable.DayOfWeekStrip
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableSlotCard
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableSlotItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimetableDayRowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val dayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    @Test
    fun timetableDayStrip_allSevenDaysFitInside360dpWithoutClipping() {
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("day_strip_root"),
                ) {
                    DayOfWeekStrip(
                        selectedDayOfWeek = 7,
                        slotCounts = mapOf(1 to 4, 2 to 3, 3 to 5, 4 to 2, 5 to 4, 6 to 0, 7 to 1),
                        onSelectDay = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertAllDaysFitInsideRoot("day_strip_root")
    }

    @Test
    fun slotEditorDayChipRow_allSevenDaysFitInside360dpWithoutClipping() {
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .padding(horizontal = 20.dp)
                        .testTag("slot_editor_days_root"),
                ) {
                    DayOfWeekChipRow(
                        selectedDayOfWeek = 7,
                        onSelectDay = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertAllDaysFitInsideRoot("slot_editor_days_root")
    }

    @Test
    fun timetableSlotCard_rendersRoomWithoutRoomPrefix() {
        val item = TimetableSlotItem(
            slot = TimetableSlot(
                id = "slot-1",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "GS6",
                effectiveFromEpochDay = 20_000L,
            ),
            subject = Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Automata Theory",
                code = "CSN13403",
                colorArgb = 0xFF38BDF8L,
            ),
        )
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    TimetableSlotCard(
                        item = item,
                        onEdit = {},
                        onDelete = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GS6").assertIsDisplayed()
        composeRule.onNodeWithText("Room GS6").assertDoesNotExist()
    }

    private fun assertAllDaysFitInsideRoot(rootTag: String) {
        val rootBounds = composeRule.onNodeWithTag(rootTag).getUnclippedBoundsInRoot()
        dayLabels.forEach { label ->
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "Expected '$label' right (${bounds.right}) <= root right (${rootBounds.right}) in $rootTag",
                bounds.right <= rootBounds.right,
            )
            assertTrue(
                "Expected '$label' left (${bounds.left}) >= root left (${rootBounds.left}) in $rootTag",
                bounds.left >= rootBounds.left,
            )
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layouts)
            }
            val layout = layouts.single()
            assertEquals(
                "Expected '$label' on 1 line in $rootTag, got ${layout.lineCount}",
                1,
                layout.lineCount,
            )
        }
    }
}
