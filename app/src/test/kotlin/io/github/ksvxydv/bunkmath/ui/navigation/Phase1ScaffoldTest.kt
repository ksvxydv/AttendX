package io.github.ksvxydv.bunkmath.ui.navigation

import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.domain.DomainLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase1ScaffoldTest {

    @Test
    fun topLevelTabs_matchExpectedOrderAndRoutes() {
        val routes = TopLevelTab.entries.map { it.route }
        assertEquals(
            listOf(
                BunkMathRoutes.TODAY,
                BunkMathRoutes.SUBJECTS,
                BunkMathRoutes.TIMETABLE,
                BunkMathRoutes.CALENDAR,
                BunkMathRoutes.ANALYTICS,
            ),
            routes,
        )
    }

    @Test
    fun titleResForRoute_mapsAllDestinations() {
        assertEquals(R.string.nav_today, BunkMathRoutes.titleResForRoute(BunkMathRoutes.TODAY))
        assertEquals(R.string.nav_subjects, BunkMathRoutes.titleResForRoute(BunkMathRoutes.SUBJECTS))
        assertEquals(R.string.nav_timetable, BunkMathRoutes.titleResForRoute(BunkMathRoutes.TIMETABLE))
        assertEquals(R.string.nav_calendar, BunkMathRoutes.titleResForRoute(BunkMathRoutes.CALENDAR))
        assertEquals(R.string.nav_analytics, BunkMathRoutes.titleResForRoute(BunkMathRoutes.ANALYTICS))
        assertEquals(R.string.nav_settings, BunkMathRoutes.titleResForRoute(BunkMathRoutes.SETTINGS))
        assertEquals(R.string.app_name, BunkMathRoutes.titleResForRoute(null))
    }

    @Test
    fun domainLayerMarker_usesExpectedPackage() {
        assertEquals("io.github.ksvxydv.bunkmath.domain", DomainLayer.PACKAGE_NAME)
    }
}
