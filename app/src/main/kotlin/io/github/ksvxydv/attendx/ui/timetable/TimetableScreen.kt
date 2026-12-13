package io.github.ksvxydv.attendx.ui.timetable

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for the weekly Timetable editor tab. */
@Composable
fun TimetableScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Timetable",
        subtitle = "Your weekly lectures, tutorials, and lab slots will be configured here.",
        icon = Icons.Outlined.Schedule,
        modifier = modifier,
    )
}
