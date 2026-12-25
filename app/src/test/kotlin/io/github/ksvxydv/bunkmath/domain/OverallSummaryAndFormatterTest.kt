package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class OverallSummaryAndFormatterTest {

    private val startDay = LocalDate.of(2026, 8, 1).toEpochDay()
    private val endDay = LocalDate.of(2026, 12, 15).toEpochDay()
    private val semester = Semester(
        id = "sem-1",
        name = "Fall 2026",
        startDateEpochDay = startDay,
        endDateEpochDay = endDay,
        defaultTargetPercent = 75,
        isActive = true,
    )

    @Test
    fun overallSummaryUseCase_excludesArchivedSubjectsAndOutOfBoundsRecords() {
        val active = Subject(
            id = "sub-active",
            semesterId = semester.id,
            name = "Algorithms",
            colorArgb = 0xFF111215,
            isArchived = false,
        )
        val archived = Subject(
            id = "sub-archived",
            semesterId = semester.id,
            name = "Old Elective",
            colorArgb = 0xFF3F4652,
            isArchived = true,
        )

        val baselines = listOf(
            SubjectBaseline(active.id, ComponentType.LECTURE, attendedUnits = 1, totalUnits = 2),
            // Would inflate overall % if included!
            SubjectBaseline(archived.id, ComponentType.LECTURE, attendedUnits = 20, totalUnits = 20),
        )
        val records = listOf(
            // In bounds: active -> now 2/3 (66.66%)
            AttendanceRecord(
                id = "r1",
                subjectId = active.id,
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = startDay + 5,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ),
            // Out of bounds (before semester start): must be excluded
            AttendanceRecord(
                id = "r-before",
                subjectId = active.id,
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = startDay - 1,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 10,
            ),
            // Out of bounds (after semester end): must be excluded
            AttendanceRecord(
                id = "r-after",
                subjectId = active.id,
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = endDay + 1,
                status = AttendanceStatus.ABSENT,
                unitsSnapshot = 10,
            ),
            // Archived subject: must be excluded
            AttendanceRecord(
                id = "r-archived",
                subjectId = archived.id,
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = startDay + 6,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 5,
            ),
        )

        val summary = OverallSummaryUseCase.calculate(
            semester = semester,
            subjects = listOf(active, archived),
            baselines = baselines,
            records = records,
        )

        assertEquals(2L, summary.presentUnits)
        assertEquals(3L, summary.totalCountedUnits)
        assertEquals(6666, summary.percentageHundredths)
        assertEquals("66.6%", PercentFormatter.format(summary.percentageHundredths))
    }

    @Test
    fun percentFormatter_matchesBunkMathFormattersExactly() {
        val cases = listOf(null, 0, 5000, 6666, 7500, 7549, 8000, 10_000)
        for (value in cases) {
            assertEquals(
                PercentFormatter.format(value),
                BunkMathFormatters.formatPercentFromHundredths(value),
            )
        }
    }
}
