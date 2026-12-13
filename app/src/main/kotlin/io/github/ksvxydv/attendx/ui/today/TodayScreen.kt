package io.github.ksvxydv.attendx.ui.today

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Today
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for the Today attendance dashboard tab. */
@Composable
fun TodayScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Today",
        subtitle = "Your daily attendance summary and scheduled classes will appear here.",
        icon = Icons.Outlined.Today,
        modifier = modifier,
    )
}
