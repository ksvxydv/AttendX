package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceCalculatorTest {

    @Test
    fun zeroClasses_returnsNoClassesAndNullPercentage() {
        val summary = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = emptyList(),
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 75,
        )

        assertEquals(0L, summary.presentUnits)
        assertEquals(0L, summary.absentUnits)
        assertEquals(0L, summary.totalCountedUnits)
        assertNull(summary.percentageHundredths)
        assertNull(summary.percentage)
        assertEquals(AttendanceStanding.NoClasses, summary.standing)
        assertTrue(summary.isOnTrack)
    }

    @Test
    fun cancelledAndExcludedExcusedOnly_treatedAsZeroCountedClasses() {
        val records = listOf(
            record(status = AttendanceStatus.CANCELLED, units = 2),
            record(status = AttendanceStatus.EXCUSED, units = 1),
        )
        val summary = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 75,
        )

        assertEquals(0L, summary.totalCountedUnits)
        assertEquals(1L, summary.excusedUnits)
        assertEquals(2L, summary.cancelledUnits)
        assertEquals(AttendanceStanding.NoClasses, summary.standing)
    }

    @Test
    fun exact75PercentBoundary_isSafeWithZeroSkipMargin() {
        val summary = AttendanceCalculator.calculateFromCounts(
            presentUnits = 3L,
            absentUnits = 1L,
            targetPercent = 75,
        )

        assertEquals(7500, summary.percentageHundredths)
        assertEquals(75.0, summary.percentage!!, 0.0001)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), summary.standing)
        assertTrue(summary.isOnTrack)
    }

    @Test
    fun seventyFourPointNineNineVsSeventyFivePointZeroZero_distinguishesMustAttendFromSafe() {
        val justBelow = AttendanceCalculator.calculateFromCounts(
            presentUnits = 7499L,
            absentUnits = 2501L,
            targetPercent = 75,
        )
        assertEquals(7499, justBelow.percentageHundredths)
        assertEquals(AttendanceStanding.MustAttend(mustAttendUnits = 4L), justBelow.standing)
        assertFalse(justBelow.isOnTrack)

        val exactThreshold = AttendanceCalculator.calculateFromCounts(
            presentUnits = 7500L,
            absentUnits = 2500L,
            targetPercent = 75,
        )
        assertEquals(7500, exactThreshold.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), exactThreshold.standing)
        assertTrue(exactThreshold.isOnTrack)
    }

    @Test
    fun aboveTarget_calculatesExactCanSkipUnits() {
        // 8 present, 2 absent -> 80%; at 75% target, floor(800/75) - 10 = 10 - 10 = 0
        val eightOfTen = AttendanceCalculator.calculateFromCounts(
            presentUnits = 8L,
            absentUnits = 2L,
            targetPercent = 75,
        )
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), eightOfTen.standing)

        // 9 present, 2 absent -> floor(900/75) - 11 = 12 - 11 = 1 (9/12 = 75%)
        val nineOfEleven = AttendanceCalculator.calculateFromCounts(
            presentUnits = 9L,
            absentUnits = 2L,
            targetPercent = 75,
        )
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 1L), nineOfEleven.standing)
    }

    @Test
    fun target100Percent_withZeroAbsent_isSafeZero() {
        val summary = AttendanceCalculator.calculateFromCounts(
            presentUnits = 12L,
            absentUnits = 0L,
            targetPercent = 100,
        )

        assertEquals(10000, summary.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), summary.standing)
        assertTrue(summary.isOnTrack)
    }

    @Test
    fun target100Percent_withPositiveAbsent_isImpossibleToRecover() {
        val summary = AttendanceCalculator.calculateFromCounts(
            presentUnits = 99L,
            absentUnits = 1L,
            targetPercent = 100,
        )

        assertEquals(9900, summary.percentageHundredths)
        assertEquals(AttendanceStanding.ImpossibleToRecover, summary.standing)
        assertFalse(summary.isOnTrack)
    }

    @Test
    fun weightedLabsUnits2_countedProperlyAlongsideLectures() {
        val records = listOf(
            record(componentType = ComponentType.LAB, status = AttendanceStatus.PRESENT, units = 2),
            record(componentType = ComponentType.LECTURE, status = AttendanceStatus.PRESENT, units = 1),
            record(componentType = ComponentType.LECTURE, status = AttendanceStatus.ABSENT, units = 1),
        )

        val summary = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 75,
        )

        assertEquals(3L, summary.presentUnits)
        assertEquals(1L, summary.absentUnits)
        assertEquals(4L, summary.totalCountedUnits)
        assertEquals(7500, summary.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), summary.standing)
    }

    @Test
    fun baselines_combinedWithRecordsAcrossComponents() {
        val baselines = listOf(
            SubjectBaseline(
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                attendedUnits = 8,
                totalUnits = 10,
            ),
            SubjectBaseline(
                subjectId = "sub-1",
                componentType = ComponentType.LAB,
                attendedUnits = 4,
                totalUnits = 6,
            ),
        )
        val records = listOf(
            record(subjectId = "sub-1", componentType = ComponentType.LECTURE, status = AttendanceStatus.PRESENT, units = 2),
            record(subjectId = "sub-1", componentType = ComponentType.LAB, status = AttendanceStatus.PRESENT, units = 2),
        )

        // Baseline: P=12, A=4. Records: P+=4 -> P=16, A=4 -> 16/20 = 80%
        // canSkip at 75%: (1600 / 75) - 20 = 21 - 20 = 1
        val summary = AttendanceCalculator.calculate(
            baselines = baselines,
            records = records,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 75,
        )

        assertEquals(16L, summary.presentUnits)
        assertEquals(4L, summary.absentUnits)
        assertEquals(20L, summary.totalCountedUnits)
        assertEquals(8000, summary.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 1L), summary.standing)
    }

    @Test
    fun allThreeExcusedPolicies_applyRetroactivelyWithoutDataChange() {
        val records = listOf(
            record(status = AttendanceStatus.PRESENT, units = 6),
            record(status = AttendanceStatus.ABSENT, units = 2),
            record(status = AttendanceStatus.EXCUSED, units = 2),
            record(status = AttendanceStatus.CANCELLED, units = 3),
        )

        val asPresent = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
            targetPercent = 75,
        )
        assertEquals(8L, asPresent.presentUnits)
        assertEquals(2L, asPresent.absentUnits)
        assertEquals(8000, asPresent.percentageHundredths)
        assertEquals(2L, asPresent.excusedUnits)
        assertEquals(3L, asPresent.cancelledUnits)

        val asAbsent = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.COUNT_AS_ABSENT,
            targetPercent = 75,
        )
        assertEquals(6L, asAbsent.presentUnits)
        assertEquals(4L, asAbsent.absentUnits)
        assertEquals(6000, asAbsent.percentageHundredths)
        assertEquals(AttendanceStanding.MustAttend(mustAttendUnits = 6L), asAbsent.standing)

        val excluded = AttendanceCalculator.calculate(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 75,
        )
        assertEquals(6L, excluded.presentUnits)
        assertEquals(2L, excluded.absentUnits)
        assertEquals(7500, excluded.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(canSkipUnits = 0L), excluded.standing)
    }

    @Test
    fun calculateForSubject_usesTargetOverrideWhenPresentOtherwiseSemesterDefault() {
        val semester = Semester(
            id = "sem-1",
            name = "Fall",
            startDateEpochDay = 20000L,
            endDateEpochDay = 20100L,
            defaultTargetPercent = 75,
            excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
        )
        val subjectWithOverride = Subject(
            id = "sub-override",
            semesterId = "sem-1",
            name = "Algorithms",
            colorArgb = 0xFF0000FF,
            targetPercentOverride = 85,
        )
        val subjectDefault = Subject(
            id = "sub-default",
            semesterId = "sem-1",
            name = "OS",
            colorArgb = 0xFF00FF00,
            targetPercentOverride = null,
        )

        val records = listOf(
            record(subjectId = "sub-override", status = AttendanceStatus.PRESENT, units = 8),
            record(subjectId = "sub-override", status = AttendanceStatus.ABSENT, units = 2),
            record(subjectId = "sub-default", status = AttendanceStatus.PRESENT, units = 8),
            record(subjectId = "sub-default", status = AttendanceStatus.ABSENT, units = 2),
        )

        val overrideSummary = AttendanceCalculator.calculateForSubject(
            subject = subjectWithOverride,
            semester = semester,
            baselines = emptyList(),
            records = records,
        )
        assertEquals(85, overrideSummary.targetPercent)
        // 8/10 = 80% < 85% -> deficit = 850 - 800 = 50, step = 15 -> ceil(50/15) = 4
        assertEquals(AttendanceStanding.MustAttend(4L), overrideSummary.standing)

        val defaultSummary = AttendanceCalculator.calculateForSubject(
            subject = subjectDefault,
            semester = semester,
            baselines = emptyList(),
            records = records,
        )
        assertEquals(75, defaultSummary.targetPercent)
        assertEquals(AttendanceStanding.Safe(0L), defaultSummary.standing)
    }

    private fun record(
        id: String = "rec-${counter++}",
        subjectId: String = "sub-1",
        componentType: ComponentType = ComponentType.LECTURE,
        status: AttendanceStatus,
        units: Int = 1,
    ) = AttendanceRecord(
        id = id,
        subjectId = subjectId,
        componentType = componentType,
        slotId = null,
        dateEpochDay = 20000L,
        status = status,
        unitsSnapshot = units,
    )

    private var counter = 0
}
