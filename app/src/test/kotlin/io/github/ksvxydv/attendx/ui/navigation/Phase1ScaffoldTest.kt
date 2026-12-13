package io.github.ksvxydv.attendx.ui.navigation

import io.github.ksvxydv.attendx.R
import io.github.ksvxydv.attendx.domain.DomainLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase1ScaffoldTest {

    @Test
    fun topLevelTabs_matchExpectedOrderAndRoutes() {
        val routes = TopLevelTab.entries.map { it.route }
        assertEquals(
            listOf(
                AttendXRoutes.TODAY,
                AttendXRoutes.SUBJECTS,
                AttendXRoutes.TIMETABLE,
                AttendXRoutes.CALENDAR,
                AttendXRoutes.ANALYTICS,
            ),
            routes,
        )
    }

    @Test
    fun titleResForRoute_mapsAllDestinations() {
        assertEquals(R.string.nav_today, AttendXRoutes.titleResForRoute(AttendXRoutes.TODAY))
        assertEquals(R.string.nav_subjects, AttendXRoutes.titleResForRoute(AttendXRoutes.SUBJECTS))
        assertEquals(R.string.nav_timetable, AttendXRoutes.titleResForRoute(AttendXRoutes.TIMETABLE))
        assertEquals(R.string.nav_calendar, AttendXRoutes.titleResForRoute(AttendXRoutes.CALENDAR))
        assertEquals(R.string.nav_analytics, AttendXRoutes.titleResForRoute(AttendXRoutes.ANALYTICS))
        assertEquals(R.string.nav_settings, AttendXRoutes.titleResForRoute(AttendXRoutes.SETTINGS))
        assertEquals(R.string.app_name, AttendXRoutes.titleResForRoute(null))
    }

    @Test
    fun domainLayerMarker_usesExpectedPackage() {
        assertEquals("io.github.ksvxydv.attendx.domain", DomainLayer.PACKAGE_NAME)
    }
}
