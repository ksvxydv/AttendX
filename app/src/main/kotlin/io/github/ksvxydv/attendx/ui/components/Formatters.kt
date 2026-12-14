package io.github.ksvxydv.attendx.ui.components

import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Display formatting helpers for dates, times, percentages, and domain enums. */
object AttendXFormatters {

    private val shortDateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    private val weekdayDateFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    fun formatEpochDay(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(shortDateFormatter)

    fun formatWeekdayDate(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(weekdayDateFormatter)

    fun formatYearMonth(yearMonth: YearMonth): String =
        yearMonth.format(monthYearFormatter)

    fun formatDayOfWeekShort(dayOfWeek: Int): String =
        DayOfWeek.of(dayOfWeek).getDisplayName(TextStyle.SHORT, Locale.getDefault())

    fun formatDayOfWeekFull(dayOfWeek: Int): String =
        DayOfWeek.of(dayOfWeek).getDisplayName(TextStyle.FULL, Locale.getDefault())

    fun formatTimeMinutes(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1440)
        val hours = clamped / 60
        val mins = clamped % 60
        return String.format(Locale.getDefault(), "%02d:%02d", hours, mins)
    }

    fun formatTimeRange(startMinutes: Int, endMinutes: Int): String =
        "${formatTimeMinutes(startMinutes)} – ${formatTimeMinutes(endMinutes)}"

    /** Formats exact integer hundredths (`0..10000`) from `AttendanceSummary.percentageHundredths`. */
    fun formatPercentFromHundredths(hundredths: Int?): String {
        if (hundredths == null) return "--%"
        val whole = hundredths / 100
        val tenths = (hundredths % 100) / 10
        return if (tenths == 0) "$whole%" else "$whole.$tenths%"
    }

    fun componentLabel(type: ComponentType): String = when (type) {
        ComponentType.LECTURE -> "Lecture"
        ComponentType.TUTORIAL -> "Tutorial"
        ComponentType.LAB -> "Practical"
    }

    fun componentShortLabel(type: ComponentType): String = when (type) {
        ComponentType.LECTURE -> "L"
        ComponentType.TUTORIAL -> "T"
        ComponentType.LAB -> "P"
    }

    fun statusLabel(status: AttendanceStatus): String = when (status) {
        AttendanceStatus.PRESENT -> "Present"
        AttendanceStatus.ABSENT -> "Absent"
        AttendanceStatus.CANCELLED -> "Cancelled"
        AttendanceStatus.EXCUSED -> "Excused"
    }

    fun excusedPolicyLabel(policy: ExcusedPolicy): String = when (policy) {
        ExcusedPolicy.EXCLUDE -> "Exclude from total"
        ExcusedPolicy.COUNT_AS_PRESENT -> "Count as Present"
        ExcusedPolicy.COUNT_AS_ABSENT -> "Count as Absent"
    }

    fun excusedPolicyDescription(policy: ExcusedPolicy): String = when (policy) {
        ExcusedPolicy.EXCLUDE -> "Medical/duty leave does not affect your percentage."
        ExcusedPolicy.COUNT_AS_PRESENT -> "Medical/duty leave adds to attended classes."
        ExcusedPolicy.COUNT_AS_ABSENT -> "Medical/duty leave counts against attendance."
    }

    fun epochDayToUtcMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun utcMillisToEpochDay(millis: Long): Long =
        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
}
