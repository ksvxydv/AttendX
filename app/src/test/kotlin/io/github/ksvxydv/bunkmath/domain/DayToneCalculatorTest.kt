package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class DayToneCalculatorTest {

    private val activeIds = setOf("sub-1", "sub-2")

    @Test
    fun archivedAbsentRecord_isIgnored() {
        val tone = DayToneCalculator.compute(
            activeSubjectIds = activeIds,
            dayRecords = listOf(record("sub-archived", AttendanceStatus.ABSENT)),
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            isHoliday = false,
            scheduledCount = 0,
        )
        assertEquals(CalendarDayTone.NONE, tone)
    }

    @Test
    fun archivedAbsentAlongsideActivePresent_showsAllAttended() {
        val tone = DayToneCalculator.compute(
            activeSubjectIds = activeIds,
            dayRecords = listOf(
                record("sub-archived", AttendanceStatus.ABSENT),
                record("sub-1", AttendanceStatus.PRESENT),
            ),
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            isHoliday = false,
            scheduledCount = 1,
        )
        assertEquals(CalendarDayTone.ALL_ATTENDED, tone)
    }

    @Test
    fun excusedRecord_respectsAllExcusedPolicies() {
        val excused = listOf(record("sub-1", AttendanceStatus.EXCUSED, slotId = "slot-1"))

        assertEquals(
            CalendarDayTone.NONE,
            DayToneCalculator.compute(activeIds, excused, ExcusedPolicy.EXCLUDE, isHoliday = false, scheduledCount = 1),
        )
        assertEquals(
            CalendarDayTone.HAS_ABSENT,
            DayToneCalculator.compute(activeIds, excused, ExcusedPolicy.COUNT_AS_ABSENT, isHoliday = false, scheduledCount = 1),
        )
        assertEquals(
            CalendarDayTone.ALL_ATTENDED,
            DayToneCalculator.compute(activeIds, excused, ExcusedPolicy.COUNT_AS_PRESENT, isHoliday = false, scheduledCount = 1),
        )
    }

    @Test
    fun excusedWithUnmarkedRemainingSlotUnderExclude_showsUnmarked() {
        val excused = listOf(record("sub-1", AttendanceStatus.EXCUSED, slotId = "slot-1"))
        val tone = DayToneCalculator.compute(
            activeSubjectIds = activeIds,
            dayRecords = excused,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            isHoliday = false,
            scheduledCount = 2,
        )
        assertEquals(CalendarDayTone.UNMARKED, tone)
    }

    @Test
    fun activePresentAbsentMixedCancelledHoliday_tonesAreAccurate() {
        assertEquals(
            CalendarDayTone.HOLIDAY,
            DayToneCalculator.compute(activeIds, listOf(record("sub-1", AttendanceStatus.ABSENT)), ExcusedPolicy.EXCLUDE, isHoliday = true, scheduledCount = 1),
        )
        assertEquals(
            CalendarDayTone.HAS_ABSENT,
            DayToneCalculator.compute(
                activeIds,
                listOf(record("sub-1", AttendanceStatus.PRESENT), record("sub-2", AttendanceStatus.ABSENT)),
                ExcusedPolicy.EXCLUDE,
                isHoliday = false,
                scheduledCount = 2,
            ),
        )
        assertEquals(
            CalendarDayTone.CANCELLED,
            DayToneCalculator.compute(
                activeIds,
                listOf(record("sub-1", AttendanceStatus.CANCELLED, slotId = "s1")),
                ExcusedPolicy.EXCLUDE,
                isHoliday = false,
                scheduledCount = 1,
            ),
        )
        assertEquals(
            CalendarDayTone.UNMARKED,
            DayToneCalculator.compute(activeIds, emptyList(), ExcusedPolicy.EXCLUDE, isHoliday = false, scheduledCount = 1),
        )
        assertEquals(
            CalendarDayTone.NONE,
            DayToneCalculator.compute(activeIds, emptyList(), ExcusedPolicy.EXCLUDE, isHoliday = false, scheduledCount = 0),
        )
    }

    private fun record(
        subjectId: String,
        status: AttendanceStatus,
        slotId: String? = null,
    ) = AttendanceRecord(
        id = "$subjectId-$status-${slotId ?: "extra"}",
        subjectId = subjectId,
        componentType = ComponentType.LECTURE,
        slotId = slotId,
        dateEpochDay = 20_800L,
        status = status,
        unitsSnapshot = 1,
    )
}
