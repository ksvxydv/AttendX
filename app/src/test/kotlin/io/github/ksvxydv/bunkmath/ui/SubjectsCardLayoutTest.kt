package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectCard
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectListItemUiState
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import org.junit.Assert.assertFalse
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
class SubjectsCardLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(
        id: String = "sub-1",
        name: String = "Data Structures & Algorithms",
        code: String = "CS201",
    ) = SubjectListItemUiState(
        subject = Subject(
            id = id,
            semesterId = "sem-1",
            name = name,
            code = code,
            colorArgb = 0xFF8B7BFF,
            targetPercentOverride = 100,
            instructorName = "Dr. Sen",
            meetingUrl = "https://meet.google.com/abc-defg-hij",
            isArchived = false,
        ),
        summary = AttendanceSummary(
            presentUnits = 24L,
            absentUnits = 6L,
            totalCountedUnits = 30L,
            excusedUnits = 0L,
            cancelledUnits = 0L,
            targetPercent = 75,
            percentageHundredths = 8000,
            percentage = 80.0,
            standing = AttendanceStanding.Safe(canSkipUnits = 2L),
        ),
        effectiveTargetPercent = 100,
        hasCustomTarget = true,
        baselines = emptyList(),
    )

    @Test
    fun collapsedSubjectCards_fitAtLeastFourOn360x800AndFiveOn411x890() {
        val items = (1..6).map { i ->
            sampleItem(
                id = "sub-$i",
                name = "Computer Science Course $i",
                code = "CSN1340$i",
            )
        }

        // Usable list height below TopAppBar (~64dp) + controls (~58dp) + above floating nav (~92dp)
        // on 360x800dp phone = ~586dp; conservatively assert against 540dp viewport.
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(540.dp)
                        .padding(horizontal = 16.dp)
                        .testTag("subjects_viewport_360"),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEach { item ->
                            SubjectCard(
                                item = item,
                                isFavorite = false,
                                onToggleFavorite = {},
                                onClick = {},
                                onToggleArchive = {},
                                onJoinMeeting = {},
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val viewport360 = composeRule.onNodeWithTag("subjects_viewport_360").getUnclippedBoundsInRoot()
        val fullCards360 = items.count { item ->
            val b = composeRule.onNodeWithTag("subject_card_${item.subject.id}").getUnclippedBoundsInRoot()
            val heightDp = (b.bottom - b.top).value
            assertTrue(
                "Expected collapsed card height <= 96dp, got ${heightDp}dp",
                heightDp <= 96f,
            )
            b.bottom <= viewport360.bottom
        }
        assertTrue(
            "Expected at least 4 full collapsed cards inside 360x800 usable viewport, got $fullCards360",
            fullCards360 >= 4,
        )

        // Check 5 cards fit on 411x890dp (usable list height ~630dp below chrome/header & above nav).
        val tallerViewportBottom = viewport360.top + 630.dp
        val fullCards411 = items.count { item ->
            val b = composeRule.onNodeWithTag("subject_card_${item.subject.id}").getUnclippedBoundsInRoot()
            b.bottom <= tallerViewportBottom
        }
        assertTrue(
            "Expected at least 5 full collapsed cards inside 411x890 usable viewport, got $fullCards411",
            fullCards411 >= 5,
        )
    }

    @Test
    fun expandedSubjectCard_statsAndSubtitleDoNotEllipsize_at360dpCompactWidth() {
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .padding(horizontal = 16.dp)
                        .testTag("subjects_root"),
                ) {
                    SubjectCard(
                        item = sampleItem(),
                        isFavorite = true,
                        onToggleFavorite = {},
                        onClick = {},
                        onToggleArchive = {},
                        onJoinMeeting = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Expand via chevron arrow
        composeRule.onNodeWithContentDescription("Expand subject details").performClick()
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()

        val rootRight = composeRule.onNodeWithTag("subjects_root").getUnclippedBoundsInRoot().right
        val labelsToCheck = listOf(
            "80%",
            "24/30",
            "Safe · can skip 2",
            "24 att · 6 miss",
            "Dr. Sen · Target 100% (custom)",
        )
        val singleLineLabels = setOf(
            "80%",
            "24/30",
            "Safe · can skip 2",
            "24 att · 6 miss",
        )
        labelsToCheck.forEach { label ->
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(layouts)
            }
            val layout = layouts.single()
            val metrics = "lineCount=${layout.lineCount}, size=${layout.size}, overflowW=${layout.didOverflowWidth}, maxW=${layout.layoutInput.constraints.maxWidth}"
            if (label in singleLineLabels) {
                org.junit.Assert.assertEquals(
                    "Expected '$label' on 1 line at 360dp ($metrics)",
                    1,
                    layout.lineCount,
                )
            }
            for (line in 0 until layout.lineCount) {
                assertFalse(
                    "Expected '$label' line $line not to be ellipsized at 360dp ($metrics)",
                    layout.isLineEllipsized(line),
                )
            }
            assertFalse(
                "Expected '$label' not to overflow vertically at 360dp ($metrics)",
                layout.didOverflowHeight,
            )
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "Expected '$label' right (${bounds.right}) <= root right ($rootRight) ($metrics)",
                bounds.right <= rootRight,
            )
        }
    }
}
