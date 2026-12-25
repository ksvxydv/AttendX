package io.github.ksvxydv.bunkmath.platform.alarm

import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.ScheduledOccurrence
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Result describing all upcoming class occurrences ending at the earliest alarm timestamp. */
data class UpcomingClassAlarm(
    val occurrences: List<ScheduledOccurrence>,
    val triggerAtMillis: Long,
) {
    /** Primary occurrence for single-slot display and backward-compatible callers. */
    val occurrence: ScheduledOccurrence
        get() = occurrences.first()
}

/**
 * Pure scheduling helper that uses [TimetableExpander] to find all earliest upcoming
 * unmarked class-end occurrences sharing the minimum end timestamp within active semester bounds.
 */
object NextClassEndFinder {

    private const val SEARCH_HORIZON_DAYS = 60L
    const val DEFAULT_GRACE_WINDOW_MILLIS = 30L * 60L * 1_000L

    /**
     * Returns unmarked occurrences that ended at or before [nowMillis] within [graceWindowMillis],
     * used to recover reminders delayed or skipped by Doze/inexact alarms on reschedule.
     */
    fun findRecentlyEndedUnmarked(
        semester: Semester,
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        records: List<AttendanceRecord>,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        graceWindowMillis: Long = DEFAULT_GRACE_WINDOW_MILLIS,
    ): List<ScheduledOccurrence> {
        if (slots.isEmpty() || graceWindowMillis <= 0L) return emptyList()

        val windowStartMillis = nowMillis - graceWindowMillis
        val fromDay = Instant.ofEpochMilli(windowStartMillis).atZone(zoneId).toLocalDate().toEpochDay()
        val toDay = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
        val boundedFrom = maxOf(fromDay, semester.startDateEpochDay)
        val boundedTo = minOf(toDay, semester.endDateEpochDay)
        if (boundedTo < boundedFrom) return emptyList()

        val recordedSlotDays = HashSet<Pair<String, Long>>(records.size)
        for (record in records) {
            val slotId = record.slotId ?: continue
            recordedSlotDays.add(slotId to record.dateEpochDay)
        }

        return TimetableExpander.expand(
            slots = slots,
            holidays = holidays,
            fromEpochDay = boundedFrom,
            toEpochDay = boundedTo,
        ).filter { occurrence ->
            if ((occurrence.slot.id to occurrence.epochDay) in recordedSlotDays) return@filter false
            val endMillis = occurrenceEndMillis(
                epochDay = occurrence.epochDay,
                endTimeMinutes = occurrence.slot.endTimeMinutes,
                zoneId = zoneId,
            )
            endMillis in windowStartMillis..nowMillis
        }
    }

    fun findNext(
        semester: Semester,
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        records: List<AttendanceRecord>,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UpcomingClassAlarm? {
        if (slots.isEmpty()) return null

        val todayEpochDay = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
        val fromEpochDay = maxOf(todayEpochDay, semester.startDateEpochDay)
        val toEpochDay = minOf(semester.endDateEpochDay, todayEpochDay + SEARCH_HORIZON_DAYS)
        if (toEpochDay < fromEpochDay) return null

        val recordedSlotDays = HashSet<Pair<String, Long>>(records.size)
        for (record in records) {
            val slotId = record.slotId ?: continue
            recordedSlotDays.add(slotId to record.dateEpochDay)
        }

        val occurrences = TimetableExpander.expand(
            slots = slots,
            holidays = holidays,
            fromEpochDay = fromEpochDay,
            toEpochDay = toEpochDay,
        )

        var bestMillis = Long.MAX_VALUE
        val bestOccurrences = mutableListOf<ScheduledOccurrence>()
        for (occurrence in occurrences) {
            if ((occurrence.slot.id to occurrence.epochDay) in recordedSlotDays) continue

            val endMillis = occurrenceEndMillis(
                epochDay = occurrence.epochDay,
                endTimeMinutes = occurrence.slot.endTimeMinutes,
                zoneId = zoneId,
            )
            if (endMillis <= nowMillis) continue

            when {
                endMillis < bestMillis -> {
                    bestMillis = endMillis
                    bestOccurrences.clear()
                    bestOccurrences.add(occurrence)
                }
                endMillis == bestMillis -> {
                    bestOccurrences.add(occurrence)
                }
            }
        }
        return if (bestOccurrences.isEmpty()) {
            null
        } else {
            UpcomingClassAlarm(
                occurrences = bestOccurrences,
                triggerAtMillis = bestMillis,
            )
        }
    }

    fun occurrenceEndMillis(
        epochDay: Long,
        endTimeMinutes: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val date = LocalDate.ofEpochDay(epochDay)
        val endDateTime = if (endTimeMinutes == 1440) {
            date.plusDays(1).atStartOfDay(zoneId)
        } else {
            date.atTime(endTimeMinutes / 60, endTimeMinutes % 60).atZone(zoneId)
        }
        return endDateTime.toInstant().toEpochMilli()
    }
}
