package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AttendanceTrendCalculatorTest {

    private val semStart = LocalDate.of(2026, 11, 2).toEpochDay() // Monday
    private val semester = Semester(
        id = "sem-1",
        name = "Fall 2026",
        startDateEpochDay = semStart,
        endDateEpochDay = semStart + 60L,
        defaultTargetPercent = 75,
        excusedPolicy = ExcusedPolicy.EXCLUDE,
    )
    private val subject = Subject(
        id = "sub-1",
        semesterId = "sem-1",
        name = "Algorithms",
        colorArgb = 0xFF00506E,
    )

    @Test
    fun buildForSubject_zeroLoggedClasses_returnsEmpty() {
        val baselines = listOf(
            SubjectBaseline(
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                attendedUnits = 4,
                totalUnits = 5,
            ),
        )
        val weekly = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester,
            baselines = baselines,
            records = emptyList(),
            granularity = TrendGranularity.WEEKLY,
        )
        assertTrue(weekly.isEmpty())

        // Cancelled-only records also produce no counted trend points
        val cancelledOnly = listOf(
            AttendanceRecord(
                id = "r1",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s1",
                dateEpochDay = semStart,
                status = AttendanceStatus.CANCELLED,
                unitsSnapshot = 1,
            ),
        )
        val monthlyCancelled = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester,
            baselines = emptyList(),
            records = cancelledOnly,
            granularity = TrendGranularity.MONTHLY,
        )
        assertTrue(monthlyCancelled.isEmpty())
    }

    @Test
    fun buildForSubject_weeklyBuckets_computeCumulativeSummariesWithBaselinesAndWeightedUnits() {
        val baselines = listOf(
            SubjectBaseline(
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                attendedUnits = 2,
                totalUnits = 2,
            ),
        )
        val records = listOf(
            // Week 1 (Nov 2): Lab ABSENT (2u) -> cumulative P=2, A=2 => 50.00%
            AttendanceRecord(
                id = "r1",
                subjectId = "sub-1",
                componentType = ComponentType.LAB,
                slotId = "s-lab",
                dateEpochDay = LocalDate.of(2026, 11, 4).toEpochDay(),
                status = AttendanceStatus.ABSENT,
                unitsSnapshot = 2,
            ),
            // Week 2 (Nov 9): 2 Lectures PRESENT (2u) -> cumulative P=4, A=2 => 66.66%
            AttendanceRecord(
                id = "r2",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s-lec",
                dateEpochDay = LocalDate.of(2026, 11, 9).toEpochDay(),
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ),
            AttendanceRecord(
                id = "r3",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s-lec",
                dateEpochDay = LocalDate.of(2026, 11, 11).toEpochDay(),
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ),
            // Week 3 (Nov 16): Cancelled only -> skipped from points
            AttendanceRecord(
                id = "r4",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s-lec",
                dateEpochDay = LocalDate.of(2026, 11, 16).toEpochDay(),
                status = AttendanceStatus.CANCELLED,
                unitsSnapshot = 1,
            ),
            // Week 4 (Dec 7): Lab PRESENT (2u) -> cumulative P=6, A=2 => 75.00%
            AttendanceRecord(
                id = "r5",
                subjectId = "sub-1",
                componentType = ComponentType.LAB,
                slotId = "s-lab",
                dateEpochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 2,
            ),
        )

        val weekly = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester,
            baselines = baselines,
            records = records,
            granularity = TrendGranularity.WEEKLY,
        )

        assertEquals(3, weekly.size)
        assertEquals("2 Nov", weekly[0].label)
        assertEquals(5000, weekly[0].cumulativeSummary.percentageHundredths)
        assertEquals(0L, weekly[0].periodPresentUnits)
        assertEquals(2L, weekly[0].periodAbsentUnits)

        assertEquals("9 Nov", weekly[1].label)
        assertEquals(6666, weekly[1].cumulativeSummary.percentageHundredths)
        assertEquals(2L, weekly[1].periodPresentUnits)
        assertEquals(0L, weekly[1].periodAbsentUnits)

        assertEquals("7 Dec", weekly[2].label)
        assertEquals(7500, weekly[2].cumulativeSummary.percentageHundredths)

        val monthly = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester,
            baselines = baselines,
            records = records,
            granularity = TrendGranularity.MONTHLY,
        )
        assertEquals(2, monthly.size)
        assertEquals("Nov 26", monthly[0].label)
        assertEquals(6666, monthly[0].cumulativeSummary.percentageHundredths)
        assertEquals("Dec 26", monthly[1].label)
        assertEquals(7500, monthly[1].cumulativeSummary.percentageHundredths)
    }

    @Test
    fun buildForSubject_excusedPolicyCountAsPresent_updatesTrendRetroactively() {
        val records = listOf(
            AttendanceRecord(
                id = "r1",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s1",
                dateEpochDay = LocalDate.of(2026, 11, 2).toEpochDay(),
                status = AttendanceStatus.ABSENT,
                unitsSnapshot = 1,
            ),
            AttendanceRecord(
                id = "r2",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "s1",
                dateEpochDay = LocalDate.of(2026, 11, 3).toEpochDay(),
                status = AttendanceStatus.EXCUSED,
                unitsSnapshot = 1,
            ),
        )

        val excluded = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester.copy(excusedPolicy = ExcusedPolicy.EXCLUDE),
            baselines = emptyList(),
            records = records,
            granularity = TrendGranularity.WEEKLY,
        )
        assertEquals(1, excluded.size)
        assertEquals(0, excluded[0].cumulativeSummary.percentageHundredths)

        val countedAsPresent = AttendanceTrendCalculator.buildForSubject(
            subject = subject,
            semester = semester.copy(excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT),
            baselines = emptyList(),
            records = records,
            granularity = TrendGranularity.WEEKLY,
        )
        assertEquals(1, countedAsPresent.size)
        assertEquals(5000, countedAsPresent[0].cumulativeSummary.percentageHundredths)
    }
}
