package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TimetableExpanderTest {

    @Test
    fun expand_respectsDayOfWeekEffectiveWindowAndChronologicalOrder() {
        val monday = LocalDate.of(2026, 1, 5) // ISO Monday = 1
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        val mondayEpoch = monday.toEpochDay()
        val tuesdayEpoch = mondayEpoch + 1
        val nextMondayEpoch = mondayEpoch + 7

        val lateMondayLecture = TimetableSlot(
            id = "slot-late",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 600,
            endTimeMinutes = 660,
            effectiveFromEpochDay = mondayEpoch,
            effectiveToEpochDay = mondayEpoch + 6, // closed before next Monday
        )
        val earlyMondayLab = TimetableSlot(
            id = "slot-early",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 660,
            effectiveFromEpochDay = mondayEpoch,
            effectiveToEpochDay = null,
        )
        val tuesdayTutorial = TimetableSlot(
            id = "slot-tue",
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = DayOfWeek.TUESDAY.value,
            startTimeMinutes = 720,
            endTimeMinutes = 780,
            effectiveFromEpochDay = tuesdayEpoch,
            effectiveToEpochDay = null,
        )

        val occurrences = TimetableExpander.expand(
            slots = listOf(lateMondayLecture, earlyMondayLab, tuesdayTutorial),
            holidays = emptyList(),
            fromEpochDay = mondayEpoch,
            toEpochDay = nextMondayEpoch,
        )

        assertEquals(
            listOf(
                mondayEpoch to "slot-early",
                mondayEpoch to "slot-late",
                tuesdayEpoch to "slot-tue",
                nextMondayEpoch to "slot-early",
            ),
            occurrences.map { it.epochDay to it.slot.id },
        )
    }

    @Test
    fun expand_excludesSingleDayAndMultiDayHolidays() {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val wednesday = monday + 2
        val friday = monday + 4
        val nextMonday = monday + 7

        val slots = listOf(
            TimetableSlot(
                id = "mon-slot",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = monday,
            ),
            TimetableSlot(
                id = "wed-slot",
                subjectId = "sub-1",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 720,
                effectiveFromEpochDay = monday,
            ),
            TimetableSlot(
                id = "fri-slot",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.FRIDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = monday,
            ),
        )

        val holidays = listOf(
            Holiday(
                id = "hol-single",
                semesterId = "sem-1",
                startDateEpochDay = monday,
                endDateEpochDay = monday,
                label = "Founders Day",
            ),
            Holiday(
                id = "hol-range",
                semesterId = "sem-1",
                startDateEpochDay = wednesday,
                endDateEpochDay = friday,
                label = "Mid-Term Break",
            ),
        )

        val occurrences = TimetableExpander.expand(
            slots = slots,
            holidays = holidays,
            fromEpochDay = monday,
            toEpochDay = nextMonday,
        )

        assertEquals(1, occurrences.size)
        assertEquals(nextMonday, occurrences.single().epochDay)
        assertEquals("mon-slot", occurrences.single().slot.id)
    }

    @Test
    fun expand_invertedRangeOrEmptySlots_returnsEmpty() {
        val day = LocalDate.of(2026, 1, 5).toEpochDay()
        val slot = TimetableSlot(
            id = "s1",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = 1,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = day,
        )

        assertTrue(TimetableExpander.expand(listOf(slot), emptyList(), day + 1, day).isEmpty())
        assertTrue(TimetableExpander.expand(emptyList(), emptyList(), day, day + 7).isEmpty())
    }

    @Test
    fun remainingScheduledUnits_excludesHolidaysAndAlreadyRecordedSlotDays_respectsWeightedLabs() {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val wednesday = monday + 2
        val nextMonday = monday + 7

        val monLecture = TimetableSlot(
            id = "mon-lec",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = monday,
        )
        val wedLab = TimetableSlot(
            id = "wed-lab",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 600,
            endTimeMinutes = 720,
            effectiveFromEpochDay = monday,
        )

        val holidays = listOf(
            Holiday(
                id = "h1",
                semesterId = "sem-1",
                startDateEpochDay = nextMonday,
                endDateEpochDay = nextMonday,
                label = "Public Holiday",
            ),
        )

        // Monday lecture already marked PRESENT; Wednesday lab NOT marked -> 2 units remaining.
        // Next Monday is a holiday -> 0 units.
        val existingRecords = listOf(
            AttendanceRecord(
                id = "r1",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = "mon-lec",
                dateEpochDay = monday,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ),
            // Extra class with slotId = null should not block scheduled slots
            AttendanceRecord(
                id = "r2",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = wednesday,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ),
        )

        val remaining = TimetableExpander.remainingScheduledUnits(
            slots = listOf(monLecture, wedLab),
            holidays = holidays,
            existingRecords = existingRecords,
            fromEpochDay = monday,
            toEpochDay = nextMonday,
        )

        assertEquals(2L, remaining)
    }

    @Test
    fun expand_sameDayClosedSlot_producesZeroOccurrences() {
        val day = LocalDate.of(2026, 1, 5).toEpochDay()
        val closedSameDaySlot = TimetableSlot(
            id = "closed-same-day",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = day,
            effectiveToEpochDay = day - 1L,
        )

        val occurrences = TimetableExpander.expand(
            slots = listOf(closedSameDaySlot),
            holidays = emptyList(),
            fromEpochDay = day,
            toEpochDay = day + 14,
        )

        assertTrue(occurrences.isEmpty())
    }
}
