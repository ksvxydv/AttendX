package io.github.ksvxydv.attendx.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for application and semester settings. */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Settings",
        subtitle = "Semester archives, notification reminders, and JSON backups will live here.",
        icon = Icons.Outlined.Settings,
        modifier = modifier,
    )
}
