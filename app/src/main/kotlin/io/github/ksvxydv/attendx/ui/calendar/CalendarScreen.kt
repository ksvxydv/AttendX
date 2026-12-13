package io.github.ksvxydv.attendx.ui.calendar

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for the Calendar history and holidays tab. */
@Composable
fun CalendarScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Calendar",
        subtitle = "Browse past attendance records, holidays, and day cancellations here.",
        icon = Icons.Outlined.CalendarMonth,
        modifier = modifier,
    )
}
