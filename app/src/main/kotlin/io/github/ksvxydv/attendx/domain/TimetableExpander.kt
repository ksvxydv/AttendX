package io.github.ksvxydv.attendx.domain

import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.ScheduledOccurrence
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import java.time.LocalDate

/** Expands recurring timetable slots over calendar date ranges while excluding holidays. */
object TimetableExpander {

    private val slotComparator = compareBy<TimetableSlot>(
        { it.startTimeMinutes },
        { it.endTimeMinutes },
        { it.id },
    )

    /**
     * Expands active [slots] across `[fromEpochDay, toEpochDay]` (inclusive), skipping any date
     * covered by [holidays]. Results are sorted chronologically by date and slot start time.
     */
    fun expand(
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        fromEpochDay: Long,
        toEpochDay: Long,
    ): List<ScheduledOccurrence> {
        if (toEpochDay < fromEpochDay || slots.isEmpty()) return emptyList()

        val slotsByDayOfWeek = slots.groupBy { it.dayOfWeek }
        val occurrences = mutableListOf<ScheduledOccurrence>()

        for (epochDay in fromEpochDay..toEpochDay) {
            if (isHoliday(epochDay, holidays)) continue

            val dayOfWeek = LocalDate.ofEpochDay(epochDay).dayOfWeek.value
            val candidates = slotsByDayOfWeek[dayOfWeek] ?: continue

            val activeForDay = candidates.filter { slot ->
                slot.effectiveFromEpochDay <= epochDay &&
                    (slot.effectiveToEpochDay == null || epochDay <= slot.effectiveToEpochDay)
            }.sortedWith(slotComparator)

            for (slot in activeForDay) {
                occurrences.add(ScheduledOccurrence(epochDay = epochDay, slot = slot))
            }
        }

        return occurrences
    }

    /**
     * Sums scheduled `units` across `[fromEpochDay, toEpochDay]` excluding [holidays] and any
     * slot occurrences already recorded in [existingRecords] (so marked or cancelled classes are
     * never double-counted in remaining projections).
     */
    fun remainingScheduledUnits(
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        existingRecords: List<AttendanceRecord>,
        fromEpochDay: Long,
        toEpochDay: Long,
    ): Long {
        if (toEpochDay < fromEpochDay || slots.isEmpty()) return 0L

        val recordedSlotDays = HashSet<Pair<String, Long>>(existingRecords.size)
        for (record in existingRecords) {
            val slotId = record.slotId ?: continue
            recordedSlotDays.add(slotId to record.dateEpochDay)
        }

        var remainingUnits = 0L
        for (occurrence in expand(slots, holidays, fromEpochDay, toEpochDay)) {
            if ((occurrence.slot.id to occurrence.epochDay) !in recordedSlotDays) {
                remainingUnits += occurrence.slot.units.toLong()
            }
        }
        return remainingUnits
    }

    /** Returns true if [epochDay] falls inside any range in [holidays]. */
    fun isHoliday(epochDay: Long, holidays: List<Holiday>): Boolean =
        holidays.any { it.contains(epochDay) }
}
