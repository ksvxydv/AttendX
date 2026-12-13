package io.github.ksvxydv.attendx.ui.analytics

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for the Analytics and semester-end projections tab. */
@Composable
fun AnalyticsScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Analytics",
        subtitle = "Attendance trends and semester-end skip projections will appear here.",
        icon = Icons.Outlined.Insights,
        modifier = modifier,
    )
}
