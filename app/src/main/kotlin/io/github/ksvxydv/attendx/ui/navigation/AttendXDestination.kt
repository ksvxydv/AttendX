package io.github.ksvxydv.attendx.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Today
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.ksvxydv.attendx.R

/** Navigation route constants and top-level tab definitions for AttendX. */
object AttendXRoutes {
    const val TODAY = "today"
    const val SUBJECTS = "subjects"
    const val TIMETABLE = "timetable"
    const val CALENDAR = "calendar"
    const val ANALYTICS = "analytics"
    const val SETTINGS = "settings"
    const val SUBJECT_EDITOR = "subject_editor?subjectId={subjectId}"

    fun subjectEditorRoute(subjectId: String? = null): String =
        if (subjectId == null) "subject_editor" else "subject_editor?subjectId=$subjectId"

    fun titleResForRoute(route: String?): Int = when {
        route == TODAY -> R.string.nav_today
        route == SUBJECTS -> R.string.nav_subjects
        route == TIMETABLE -> R.string.nav_timetable
        route == CALENDAR -> R.string.nav_calendar
        route == ANALYTICS -> R.string.nav_analytics
        route == SETTINGS -> R.string.nav_settings
        route?.startsWith("subject_editor") == true -> R.string.nav_add_subject
        else -> R.string.app_name
    }
}

/** Ordered bottom-navigation destinations in the main app shell. */
enum class TopLevelTab(
    val route: String,
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Today(
        route = AttendXRoutes.TODAY,
        labelRes = R.string.nav_today,
        selectedIcon = Icons.Filled.Today,
        unselectedIcon = Icons.Outlined.Today,
    ),
    Subjects(
        route = AttendXRoutes.SUBJECTS,
        labelRes = R.string.nav_subjects,
        selectedIcon = Icons.AutoMirrored.Filled.MenuBook,
        unselectedIcon = Icons.AutoMirrored.Outlined.MenuBook,
    ),
    Timetable(
        route = AttendXRoutes.TIMETABLE,
        labelRes = R.string.nav_timetable,
        selectedIcon = Icons.Filled.Schedule,
        unselectedIcon = Icons.Outlined.Schedule,
    ),
    Calendar(
        route = AttendXRoutes.CALENDAR,
        labelRes = R.string.nav_calendar,
        selectedIcon = Icons.Filled.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth,
    ),
    Analytics(
        route = AttendXRoutes.ANALYTICS,
        labelRes = R.string.nav_analytics,
        selectedIcon = Icons.Filled.Insights,
        unselectedIcon = Icons.Outlined.Insights,
    ),
}
