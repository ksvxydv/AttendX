package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AttendanceReportFormatterTest {

    private val generatedDay = LocalDate.of(2026, 12, 22).toEpochDay()

    @Test
    fun format_excludesArchivedSubjects_andMarksSafeVsLowStatus() {
        val semester = Semester(
            id = "sem-1",
            name = "Odd 2026-27",
            startDateEpochDay = generatedDay - 90,
            endDateEpochDay = generatedDay + 30,
            defaultTargetPercent = 75,
            isActive = true,
        )
        val subjects = listOf(
            Subject("s-os", "sem-1", "Operating Systems", "CS302", 0xFF38BDF8),
            Subject("s-cn", "sem-1", "Computer Networks", null, 0xFF34D399),
            Subject("s-arch", "sem-1", "Old Elective", "CS199", 0xFF6366F1, isArchived = true),
        )
        val baselines = listOf(
            SubjectBaseline("s-os", ComponentType.LECTURE, attendedUnits = 16, totalUnits = 20), // 80% Safe
            SubjectBaseline("s-cn", ComponentType.LECTURE, attendedUnits = 6, totalUnits = 10),  // 60% Low
            SubjectBaseline("s-arch", ComponentType.LECTURE, attendedUnits = 1, totalUnits = 20), // Excluded
        )

        val report = AttendanceReportFormatter.format(
            semester = semester,
            subjects = subjects,
            baselines = baselines,
            records = emptyList(),
            generatedEpochDay = generatedDay,
        )

        assertEquals("Odd 2026-27", report.semesterName)
        assertEquals("22 Dec 2026", report.generatedDateLabel)
        // Overall ignores archived: 22/30 = 73.33% -> "73.3%"
        assertEquals("22 / 30", report.overallAttendedOverTotal)
        assertEquals("73.3%", report.overallPercentageLabel)
        assertEquals("75%", report.targetPercentLabel)

        assertEquals(2, report.rows.size)
        val cnRow = report.rows[0] // sorted alphabetically
        assertEquals("—", cnRow.code)
        assertEquals("Computer Networks", cnRow.name)
        assertEquals("6/10", cnRow.attendedOverTotal)
        assertEquals("60%", cnRow.percentageLabel)
        assertEquals("Low", cnRow.statusLabel)
        assertFalse(cnRow.isOnTrack)

        val osRow = report.rows[1]
        assertEquals("CS302", osRow.code)
        assertEquals("Operating Systems", osRow.name)
        assertEquals("16/20", osRow.attendedOverTotal)
        assertEquals("80%", osRow.percentageLabel)
        assertEquals("Safe", osRow.statusLabel)
        assertTrue(osRow.isOnTrack)
    }

    @Test
    fun format_emptySemesterAndNullSemester_returnCleanPlaceholders() {
        val noSem = AttendanceReportFormatter.format(
            semester = null,
            subjects = emptyList(),
            baselines = emptyList(),
            records = emptyList(),
            generatedEpochDay = generatedDay,
        )
        assertEquals("No Active Semester", noSem.semesterName)
        assertEquals("--%", noSem.overallPercentageLabel)
        assertEquals("0 / 0", noSem.overallAttendedOverTotal)
        assertTrue(noSem.rows.isEmpty())

        val emptySem = AttendanceReportFormatter.format(
            semester = Semester("sem-empty", "Spring 2027", generatedDay, generatedDay + 90),
            subjects = emptyList(),
            baselines = emptyList(),
            records = emptyList(),
            generatedEpochDay = generatedDay,
        )
        assertEquals("Spring 2027", emptySem.semesterName)
        assertEquals("--%", emptySem.overallPercentageLabel)
        assertEquals("75%", emptySem.targetPercentLabel)
        assertTrue(emptySem.rows.isEmpty())
    }
}
