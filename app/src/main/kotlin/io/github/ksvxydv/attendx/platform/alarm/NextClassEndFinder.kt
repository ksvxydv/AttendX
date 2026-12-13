package io.github.ksvxydv.attendx.platform.alarm

import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.ScheduledOccurrence
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Result describing the single next upcoming class-end alarm to schedule. */
data class UpcomingClassAlarm(
    val occurrence: ScheduledOccurrence,
    val triggerAtMillis: Long,
)

/**
 * Pure scheduling helper that uses [TimetableExpander] to find the single earliest upcoming
 * unmarked class-end timestamp within the active semester bounds.
 */
object NextClassEndFinder {

    private const val SEARCH_HORIZON_DAYS = 60L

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

        var best: UpcomingClassAlarm? = null
        for (occurrence in occurrences) {
            if ((occurrence.slot.id to occurrence.epochDay) in recordedSlotDays) continue

            val endMillis = occurrenceEndMillis(
                epochDay = occurrence.epochDay,
                endTimeMinutes = occurrence.slot.endTimeMinutes,
                zoneId = zoneId,
            )
            if (endMillis <= nowMillis) continue

            if (best == null || endMillis < best.triggerAtMillis) {
                best = UpcomingClassAlarm(
                    occurrence = occurrence,
                    triggerAtMillis = endMillis,
                )
            }
        }
        return best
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
