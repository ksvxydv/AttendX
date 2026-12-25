package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ProjectionEngineTest {

    @Test
    fun project_zeroRecordedAndZeroRemaining_handlesEmptyGracefully() {
        val current = AttendanceCalculator.calculateFromCounts(0L, 0L, targetPercent = 75)
        val projection = ProjectionEngine.project(current, remainingScheduledUnits = 0L)

        assertEquals(0L, projection.projectedTotalUnits)
        assertEquals(0L, projection.requiredPresentUnits)
        assertEquals(0L, projection.maxPossiblePresentUnits)
        assertTrue(projection.canAchieveTarget)
        assertEquals(0L, projection.mustAttendRemainingUnits)
        assertEquals(0L, projection.canSkipRemainingUnits)
        assertNull(projection.maxPossiblePercentageHundredths)
    }

    @Test
    fun project_usesExactCeilingForRequiredPresentUnits() {
        // P = 60, A = 20, remaining = 21 -> E = 101
        // requiredP = (75 * 101 + 99) / 100 = 7674 / 100 = 76 (75/101 = 74.25% < 75%)
        val current = AttendanceCalculator.calculateFromCounts(60L, 20L, targetPercent = 75)
        val projection = ProjectionEngine.project(current, remainingScheduledUnits = 21L)

        assertEquals(101L, projection.projectedTotalUnits)
        assertEquals(76L, projection.requiredPresentUnits)
        assertEquals(81L, projection.maxPossiblePresentUnits)
        assertTrue(projection.canAchieveTarget)
        assertEquals(16L, projection.mustAttendRemainingUnits)
        assertEquals(5L, projection.canSkipRemainingUnits)
    }

    @Test
    fun project_behindTargetButRecoverableVsImpossible() {
        val behind = AttendanceCalculator.calculateFromCounts(10L, 10L, targetPercent = 75)

        // Recoverable: remaining = 20 -> E = 40, requiredP = 30, maxPossibleP = 30
        val recoverable = ProjectionEngine.project(behind, remainingScheduledUnits = 20L)
        assertTrue(recoverable.canAchieveTarget)
        assertEquals(30L, recoverable.requiredPresentUnits)
        assertEquals(20L, recoverable.mustAttendRemainingUnits)
        assertEquals(0L, recoverable.canSkipRemainingUnits)

        // Impossible: remaining = 19 -> E = 39, requiredP = (75*39 + 99)/100 = 30, maxPossibleP = 29
        val impossible = ProjectionEngine.project(behind, remainingScheduledUnits = 19L)
        assertFalse(impossible.canAchieveTarget)
        assertEquals(30L, impossible.requiredPresentUnits)
        assertEquals(29L, impossible.maxPossiblePresentUnits)
        assertEquals(20L, impossible.mustAttendRemainingUnits)
        assertEquals(0L, impossible.canSkipRemainingUnits)
        assertEquals(7435, impossible.maxPossiblePercentageHundredths)
    }

    @Test
    fun project_target100Percent_achievableOnlyWhenZeroAbsent() {
        val perfect = AttendanceCalculator.calculateFromCounts(5L, 0L, targetPercent = 100)
        val projPerfect = ProjectionEngine.project(perfect, remainingScheduledUnits = 10L)
        assertTrue(projPerfect.canAchieveTarget)
        assertEquals(15L, projPerfect.requiredPresentUnits)
        assertEquals(10L, projPerfect.mustAttendRemainingUnits)
        assertEquals(0L, projPerfect.canSkipRemainingUnits)

        val missedOne = AttendanceCalculator.calculateFromCounts(5L, 1L, targetPercent = 100)
        val projMissed = ProjectionEngine.project(missedOne, remainingScheduledUnits = 10L)
        assertFalse(projMissed.canAchieveTarget)
        assertEquals(16L, projMissed.requiredPresentUnits)
        assertEquals(15L, projMissed.maxPossiblePresentUnits)
    }

    @Test
    fun projectForSubject_integratesBaselinesExcusedPolicyWeightedLabsAndHolidays() {
        val week1Mon = LocalDate.of(2026, 2, 2).toEpochDay() // Monday
        val week1Wed = week1Mon + 2
        val week2Mon = week1Mon + 7
        val week2Wed = week2Mon + 2

        val semester = Semester(
            id = "sem-1",
            name = "Spring",
            startDateEpochDay = week1Mon,
            endDateEpochDay = week2Wed,
            defaultTargetPercent = 75,
            excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
        )
        val subject = Subject(
            id = "sub-lab",
            semesterId = "sem-1",
            name = "Physics",
            colorArgb = 0xFF112233,
            targetPercentOverride = 80,
        )
        // Baseline: 4 attended / 6 total -> P=4, A=2
        val baselines = listOf(
            SubjectBaseline(
                subjectId = "sub-lab",
                componentType = ComponentType.LECTURE,
                attendedUnits = 4,
                totalUnits = 6,
            ),
        )
        // Week 1 Monday already marked EXCUSED (counts as present -> P=5, A=2)
        val records = listOf(
            AttendanceRecord(
                id = "r1",
                subjectId = "sub-lab",
                componentType = ComponentType.LECTURE,
                slotId = "slot-mon",
                dateEpochDay = week1Mon,
                status = AttendanceStatus.EXCUSED,
                unitsSnapshot = 1,
            ),
        )
        val slots = listOf(
            TimetableSlot(
                id = "slot-mon",
                subjectId = "sub-lab",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = week1Mon,
            ),
            TimetableSlot(
                id = "slot-wed-lab",
                subjectId = "sub-lab",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 720,
                effectiveFromEpochDay = week1Mon,
            ),
        )
        // Holiday on Week 2 Monday cancels that lecture (1 unit), leaving Week 1 Wed Lab (2) + Week 2 Wed Lab (2) = 4 remaining units
        val holidays = listOf(
            Holiday(
                id = "hol-1",
                semesterId = "sem-1",
                startDateEpochDay = week2Mon,
                endDateEpochDay = week2Mon,
                label = "Holiday",
            ),
        )

        val projection = ProjectionEngine.projectForSubject(
            subject = subject,
            semester = semester,
            baselines = baselines,
            records = records,
            slots = slots,
            holidays = holidays,
            fromEpochDay = week1Mon,
        )

        // P=5, A=2, remaining=4 -> E=11, T=80 -> requiredP = (80*11 + 99)/100 = 979/100 = 9
        // maxPossibleP = 5 + 4 = 9 -> achievable, mustAttend = 4, canSkip = 0
        assertEquals(5L, projection.currentPresentUnits)
        assertEquals(2L, projection.currentAbsentUnits)
        assertEquals(4L, projection.remainingScheduledUnits)
        assertEquals(11L, projection.projectedTotalUnits)
        assertEquals(9L, projection.requiredPresentUnits)
        assertEquals(9L, projection.maxPossiblePresentUnits)
        assertTrue(projection.canAchieveTarget)
        assertEquals(4L, projection.mustAttendRemainingUnits)
        assertEquals(0L, projection.canSkipRemainingUnits)
    }
}
