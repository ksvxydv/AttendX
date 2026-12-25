package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy

/** Summary marker for a single calendar date cell in the month grid. */
enum class CalendarDayTone {
    NONE,
    HOLIDAY,
    ALL_ATTENDED,
    HAS_ABSENT,
    CANCELLED,
    UNMARKED,
}

/**
 * Pure-Kotlin calculator for calendar day cell tones.
 *
 * Excludes records belonging to archived/inactive subjects and resolves [AttendanceStatus.EXCUSED]
 * using the exact same [ExcusedPolicy] semantics as [AttendanceCalculator].
 */
object DayToneCalculator {

    fun compute(
        activeSubjectIds: Set<String>,
        dayRecords: List<AttendanceRecord>,
        excusedPolicy: ExcusedPolicy,
        isHoliday: Boolean,
        scheduledCount: Int,
    ): CalendarDayTone {
        if (isHoliday) return CalendarDayTone.HOLIDAY

        val activeRecords = dayRecords.filter { it.subjectId in activeSubjectIds }
        val recordedScheduledCount = activeRecords.count { it.slotId != null }

        var hasEffectivePresent = false
        var hasEffectiveAbsent = false
        for (record in activeRecords) {
            when (record.status) {
                AttendanceStatus.PRESENT -> hasEffectivePresent = true
                AttendanceStatus.ABSENT -> hasEffectiveAbsent = true
                AttendanceStatus.CANCELLED -> Unit
                AttendanceStatus.EXCUSED -> when (excusedPolicy) {
                    ExcusedPolicy.COUNT_AS_PRESENT -> hasEffectivePresent = true
                    ExcusedPolicy.COUNT_AS_ABSENT -> hasEffectiveAbsent = true
                    ExcusedPolicy.EXCLUDE -> Unit
                }
            }
        }

        return when {
            hasEffectiveAbsent -> CalendarDayTone.HAS_ABSENT
            hasEffectivePresent -> CalendarDayTone.ALL_ATTENDED
            activeRecords.isNotEmpty() &&
                activeRecords.all { it.status == AttendanceStatus.CANCELLED } &&
                (scheduledCount == 0 || recordedScheduledCount >= scheduledCount) ->
                CalendarDayTone.CANCELLED
            scheduledCount > 0 && recordedScheduledCount < scheduledCount ->
                CalendarDayTone.UNMARKED
            else -> CalendarDayTone.NONE
        }
    }
}
