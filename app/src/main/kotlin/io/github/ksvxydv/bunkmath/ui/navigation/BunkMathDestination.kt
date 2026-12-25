package io.github.ksvxydv.bunkmath.ui.navigation

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons

/** Navigation route constants and top-level tab definitions for BunkMath. */
object BunkMathRoutes {
    const val TODAY = "today"
    const val SUBJECTS = "subjects"
    const val TIMETABLE = "timetable"
    const val CALENDAR = "calendar"
    const val ANALYTICS = "analytics"
    const val SETTINGS = "settings"
    const val SHOWCASE = "motion_showcase"
    const val SUBJECT_EDITOR = "subject_editor?subjectId={subjectId}"
    const val TIMETABLE_IMPORT = "timetable_import?sessionId={sessionId}"
    const val ARG_SESSION_ID = "sessionId"

    fun subjectEditorRoute(subjectId: String? = null): String =
        if (subjectId == null) "subject_editor" else "subject_editor?subjectId=$subjectId"

    fun timetableImportRoute(sessionId: String): String =
        "timetable_import?$ARG_SESSION_ID=${Uri.encode(sessionId)}"

    fun titleResForRoute(route: String?): Int = when {
        route == TODAY -> R.string.nav_today
        route == SUBJECTS -> R.string.nav_subjects
        route == TIMETABLE -> R.string.nav_timetable
        route == CALENDAR -> R.string.nav_calendar
        route == ANALYTICS -> R.string.nav_analytics
        route == SETTINGS -> R.string.nav_settings
        route == SHOWCASE -> R.string.nav_showcase
        route?.startsWith("subject_editor") == true -> R.string.nav_add_subject
        route?.startsWith("timetable_import") == true -> R.string.nav_scan_timetable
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
        route = BunkMathRoutes.TODAY,
        labelRes = R.string.nav_today,
        selectedIcon = BunkMathIcons.TodaySelected,
        unselectedIcon = BunkMathIcons.TodayOutlined,
    ),
    Subjects(
        route = BunkMathRoutes.SUBJECTS,
        labelRes = R.string.nav_subjects,
        selectedIcon = BunkMathIcons.SubjectsSelected,
        unselectedIcon = BunkMathIcons.SubjectsOutlined,
    ),
    Timetable(
        route = BunkMathRoutes.TIMETABLE,
        labelRes = R.string.nav_timetable,
        selectedIcon = BunkMathIcons.TimetableSelected,
        unselectedIcon = BunkMathIcons.TimetableOutlined,
    ),
    Calendar(
        route = BunkMathRoutes.CALENDAR,
        labelRes = R.string.nav_calendar,
        selectedIcon = BunkMathIcons.CalendarSelected,
        unselectedIcon = BunkMathIcons.CalendarOutlined,
    ),
    Analytics(
        route = BunkMathRoutes.ANALYTICS,
        labelRes = R.string.nav_analytics,
        selectedIcon = BunkMathIcons.AnalyticsSelected,
        unselectedIcon = BunkMathIcons.AnalyticsOutlined,
    ),
}
