package io.github.ksvxydv.bunkmath.platform.alarm

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class NextClassEndFinderTest {

    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 9, 7) // Monday
    private val mondayDay = monday.toEpochDay()
    private val semester = Semester(
        id = "sem-1",
        name = "Fall 2026",
        startDateEpochDay = mondayDay,
        endDateEpochDay = mondayDay + 60L,
    )

    @Test
    fun findNext_selectsSingleEarliestUpcomingEndAndSkipsPastOrMarked() {
        val slotPast = TimetableSlot(
            id = "slot-past",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 8 * 60,
            endTimeMinutes = 9 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val slotMarked = TimetableSlot(
            id = "slot-marked",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val slotLong = TimetableSlot(
            id = "slot-long",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 11 * 60,
            endTimeMinutes = 14 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val slotEarlierEnd = TimetableSlot(
            id = "slot-earlier-end",
            subjectId = "sub-2",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 11 * 60 + 30,
            endTimeMinutes = 12 * 60 + 30,
            effectiveFromEpochDay = mondayDay,
        )

        val nowMillis = monday.atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val markedRecord = AttendanceRecord(
            id = "rec-1",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            slotId = slotMarked.id,
            dateEpochDay = mondayDay,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val next = NextClassEndFinder.findNext(
            semester = semester,
            slots = listOf(slotPast, slotMarked, slotLong, slotEarlierEnd),
            holidays = emptyList(),
            records = listOf(markedRecord),
            nowMillis = nowMillis,
            zoneId = zone,
        )

        assertNotNull(next)
        assertEquals(slotEarlierEnd.id, next!!.occurrence.slot.id)
        assertEquals(
            monday.atTime(12, 30).atZone(zone).toInstant().toEpochMilli(),
            next.triggerAtMillis,
        )
    }

    @Test
    fun findNext_skipsHolidaysAndHandlesEndOfDay1440() {
        val tuesday = monday.plusDays(1)
        val wednesday = monday.plusDays(2)
        val tuesdaySlot = TimetableSlot(
            id = "slot-tue",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = tuesday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val wednesdayLateSlot = TimetableSlot(
            id = "slot-wed",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = wednesday.dayOfWeek.value,
            startTimeMinutes = 23 * 60,
            endTimeMinutes = 1440,
            effectiveFromEpochDay = mondayDay,
        )
        val tuesdayHoliday = Holiday(
            id = "hol-1",
            semesterId = semester.id,
            startDateEpochDay = tuesday.toEpochDay(),
            endDateEpochDay = tuesday.toEpochDay(),
            label = "Break",
        )

        val nowMillis = monday.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val next = NextClassEndFinder.findNext(
            semester = semester,
            slots = listOf(tuesdaySlot, wednesdayLateSlot),
            holidays = listOf(tuesdayHoliday),
            records = emptyList(),
            nowMillis = nowMillis,
            zoneId = zone,
        )

        assertNotNull(next)
        assertEquals(wednesdayLateSlot.id, next!!.occurrence.slot.id)
        assertEquals(
            wednesday.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            next.triggerAtMillis,
        )
    }

    @Test
    fun findNext_returnsNullAfterSemesterEnd() {
        val slot = TimetableSlot(
            id = "slot-1",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val afterEnd = LocalDate.ofEpochDay(semester.endDateEpochDay + 1L)
            .atTime(8, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        val next = NextClassEndFinder.findNext(
            semester = semester,
            slots = listOf(slot),
            holidays = emptyList(),
            records = emptyList(),
            nowMillis = afterEnd,
            zoneId = zone,
        )
        assertNull(next)
    }

    @Test
    fun findRecentlyEndedUnmarked_returnsOnlyUnmarkedWithinGraceWindow() {
        val tooOld = TimetableSlot(
            id = "slot-old",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 8 * 60,
            endTimeMinutes = 9 * 60, // ended 75m ago
            effectiveFromEpochDay = mondayDay,
        )
        val inGraceUnmarked = TimetableSlot(
            id = "slot-grace",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60, // ended 15m ago
            effectiveFromEpochDay = mondayDay,
        )
        val inGraceMarked = TimetableSlot(
            id = "slot-marked",
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60 + 5, // ended 10m ago, already marked
            effectiveFromEpochDay = mondayDay,
        )
        val future = TimetableSlot(
            id = "slot-future",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 11 * 60,
            endTimeMinutes = 13 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val markedRecord = AttendanceRecord(
            id = "rec-marked",
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            slotId = inGraceMarked.id,
            dateEpochDay = mondayDay,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val nowMillis = monday.atTime(10, 15).atZone(zone).toInstant().toEpochMilli()
        val missed = NextClassEndFinder.findRecentlyEndedUnmarked(
            semester = semester,
            slots = listOf(tooOld, inGraceUnmarked, inGraceMarked, future),
            holidays = emptyList(),
            records = listOf(markedRecord),
            nowMillis = nowMillis,
            zoneId = zone,
            graceWindowMillis = NextClassEndFinder.DEFAULT_GRACE_WINDOW_MILLIS,
        )

        assertEquals(listOf("slot-grace"), missed.map { it.slot.id })
    }
}
