package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class LeavePlannerTest {

    @Test
    fun leaveRange_spanningWeekdaysWeekendAndHoliday_excludesHolidayAndFlagsRisk() {
        // Mon 2026-12-21 through Tue 2026-12-29 (includes Sat/Sun 26-27 + Holiday Fri 25)
        val mon = LocalDate.of(2026, 12, 21).toEpochDay()
        val friHoliday = LocalDate.of(2026, 12, 25).toEpochDay()
        val tueNext = LocalDate.of(2026, 12, 29).toEpochDay()

        val semester = Semester(
            id = "sem-1",
            name = "Odd 2026",
            startDateEpochDay = mon - 60,
            endDateEpochDay = mon + 60,
            defaultTargetPercent = 75,
            isActive = true,
        )
        val subSafe = Subject(
            id = "sub-safe",
            semesterId = "sem-1",
            name = "Safe Course",
            code = "CS101",
            colorArgb = 0xFF34D399,
        )
        val subRisk = Subject(
            id = "sub-risk",
            semesterId = "sem-1",
            name = "Borderline Course",
            code = "CS102",
            colorArgb = 0xFF38BDF8,
        )
        val subArchived = Subject(
            id = "sub-arch",
            semesterId = "sem-1",
            name = "Archived Course",
            code = "CS100",
            colorArgb = 0xFF6366F1,
            isArchived = true,
        )

        val baselines = listOf(
            // Safe: 18/20 = 90%; missing 2 units -> 18/22 = 81.81% (STAYS_SAFE)
            SubjectBaseline("sub-safe", ComponentType.LECTURE, attendedUnits = 18, totalUnits = 20),
            // Risk: 6/8 = 75%; missing 2 lab units (1x Fri excluded + 1x Mon 28 included = 2 units)
            // -> 6/10 = 60.00% (DROPS_BELOW_TARGET)
            SubjectBaseline("sub-risk", ComponentType.LECTURE, attendedUnits = 6, totalUnits = 8),
        )
        val slots = listOf(
            // Safe: Mon (21 + 28) = 2 classes, 2 units
            TimetableSlot("s1", "sub-safe", ComponentType.LECTURE, 1, DayOfWeek.MONDAY.value, 540, 600, effectiveFromEpochDay = mon - 60),
            // Risk: Mon (21 + 28) = 2 classes, 2 units (1 unit each) + Fri holiday (excluded)
            TimetableSlot("s2", "sub-risk", ComponentType.LECTURE, 1, DayOfWeek.MONDAY.value, 600, 660, effectiveFromEpochDay = mon - 60),
            TimetableSlot("s3", "sub-risk", ComponentType.LAB, 2, DayOfWeek.FRIDAY.value, 840, 960, effectiveFromEpochDay = mon - 60),
            // Archived slot must be ignored
            TimetableSlot("s4", "sub-arch", ComponentType.LECTURE, 1, DayOfWeek.TUESDAY.value, 540, 600, effectiveFromEpochDay = mon - 60),
        )
        val holidays = listOf(
            Holiday("h1", "sem-1", friHoliday, friHoliday, "Winter Break"),
        )

        val result = LeavePlanner.plan(
            semester = semester,
            subjects = listOf(subSafe, subRisk, subArchived),
            baselines = baselines,
            records = emptyList<AttendanceRecord>(),
            slots = slots,
            holidays = holidays,
            fromEpochDay = mon,
            toEpochDay = tueNext,
        )

        assertEquals(1, result.excludedHolidayDays)
        assertEquals(4, result.totalMissedClassesCount)
        assertEquals(4L, result.totalMissedUnits)
        assertEquals(2, result.subjectImpacts.size)
        assertEquals(1, result.safeCount)
        assertEquals(1, result.dropsBelowTargetCount)
        assertEquals(1, result.belowTargetCount)

        // Overall: 24/28 = 85.71% -> 24/32 = 75.00%
        assertEquals(7500, result.overallSimulation.simulated.percentageHundredths)
        assertTrue(result.overallSimulation.simulated.isOnTrack)

        val riskImpact = result.subjectImpacts.first { it.subject.id == "sub-risk" }
        assertEquals(2, riskImpact.missedClassesCount)
        assertEquals(2L, riskImpact.missedUnits)
        assertEquals(LeaveImpactStatus.DROPS_BELOW_TARGET, riskImpact.impactStatus)
        assertEquals(6000, riskImpact.simulation.simulated.percentageHundredths)
        assertFalse(riskImpact.simulation.simulated.isOnTrack)

        val safeImpact = result.subjectImpacts.first { it.subject.id == "sub-safe" }
        assertEquals(2, safeImpact.missedClassesCount)
        assertEquals(2L, safeImpact.missedUnits)
        assertEquals(LeaveImpactStatus.STAYS_SAFE, safeImpact.impactStatus)
        assertEquals(8181, safeImpact.simulation.simulated.percentageHundredths)
    }

    @Test
    fun leaveRange_invertedDates_returnsZeroMissedClassesSafely() {
        val day = LocalDate.of(2026, 12, 22).toEpochDay()
        val semester = Semester("sem-1", "Odd 2026", day - 10, day + 10)
        val result = LeavePlanner.plan(
            semester = semester,
            subjects = emptyList(),
            baselines = emptyList(),
            records = emptyList(),
            slots = emptyList(),
            holidays = emptyList(),
            fromEpochDay = day + 3,
            toEpochDay = day,
        )
        assertEquals(0, result.excludedHolidayDays)
        assertEquals(0, result.totalMissedClassesCount)
        assertEquals(0L, result.totalMissedUnits)
    }
}
