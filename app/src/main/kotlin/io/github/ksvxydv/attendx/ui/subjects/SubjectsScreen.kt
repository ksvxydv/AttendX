package io.github.ksvxydv.attendx.ui.subjects

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ksvxydv.attendx.ui.components.PlaceholderScreen

/** Placeholder screen for the Subjects management tab. */
@Composable
fun SubjectsScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = "Subjects",
        subtitle = "Manage your courses, attendance targets, and mid-semester baselines here.",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
        modifier = modifier,
    )
}
