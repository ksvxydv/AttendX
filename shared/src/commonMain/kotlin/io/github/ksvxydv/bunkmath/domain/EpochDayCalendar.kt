package io.github.ksvxydv.bunkmath.domain

/**
 * Pure-Kotlin proleptic Gregorian civil-date helper operating on Unix epoch days
 * (1970-01-01 = 0) with zero JVM or `java.time` dependencies.
 *
 * Uses Howard Hinnant's exact `civil_from_days` / `days_from_civil` integer algorithms and
 * fixed English (`Locale.US` / `Locale.ENGLISH`) month and weekday abbreviations so output is
 * identical on Android and Kotlin/Native iOS.
 */
object EpochDayCalendar {

    data class CivilDate(
        val year: Int,
        val month: Int, // 1..12
        val day: Int,   // 1..31
    )

    private val SHORT_MONTHS = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    private val SHORT_WEEKDAYS = arrayOf(
        "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun",
    )

    /** Converts a Unix epoch day (`1970-01-01 = 0`) to a proleptic Gregorian [CivilDate]. */
    fun fromEpochDay(epochDay: Long): CivilDate {
        val z = epochDay + 719_468L
        val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L                                 // [0, 146096]
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L // [0, 399]
        var y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)         // [0, 365]
        val mp = (5L * doy + 2L) / 153L                              // [0, 11]
        val d = doy - (153L * mp + 2L) / 5L + 1L                     // [1, 31]
        val m = mp + (if (mp < 10L) 3L else -9L)                     // [1, 12]
        if (m <= 2L) y += 1L
        return CivilDate(year = y.toInt(), month = m.toInt(), day = d.toInt())
    }

    /** Converts a proleptic Gregorian `(year, month, day)` to a Unix epoch day (`1970-01-01 = 0`). */
    fun toEpochDay(year: Int, month: Int, day: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L                                     // [0, 399]
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L // [0, 365]
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy           // [0, 146096]
        return era * 146_097L + doe - 719_468L
    }

    /** Returns ISO day-of-week `1..7` (`Monday = 1 .. Sunday = 7`) for [epochDay]. */
    fun dayOfWeek(epochDay: Long): Int {
        // 1970-01-01 (epochDay 0) was Thursday (ISO 4).
        val zeroBased = (((epochDay + 3L) % 7L) + 7L) % 7L
        return zeroBased.toInt() + 1
    }

    /** Returns the epoch day of the Monday on or before [epochDay]. */
    fun startOfWeekEpochDay(epochDay: Long): Long {
        val dow = dayOfWeek(epochDay)
        return epochDay - (dow - 1).toLong()
    }

    /** Returns `true` if [year] is a proleptic Gregorian leap year. */
    fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    /** Returns the number of days in [month] (`1..12`) of [year]. */
    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> throw IllegalArgumentException("Invalid month: $month")
    }

    /** Formats [epochDay] as `"d MMM yyyy"` (e.g. `"22 Dec 2026"`). */
    fun formatDayMonthYear(epochDay: Long): String {
        val date = fromEpochDay(epochDay)
        return "${date.day} ${SHORT_MONTHS[date.month - 1]} ${date.year}"
    }

    /** Formats [epochDay] as `"d MMM"` (e.g. `"2 Nov"`). */
    fun formatDayMonth(epochDay: Long): String {
        val date = fromEpochDay(epochDay)
        return "${date.day} ${SHORT_MONTHS[date.month - 1]}"
    }

    /** Formats `(year, month)` as `"MMM yy"` (e.g. `"Nov 26"`). */
    fun formatMonthYear(year: Int, month: Int): String {
        val yy = ((year % 100) + 100) % 100
        return "${SHORT_MONTHS[month - 1]} ${yy.toString().padStart(2, '0')}"
    }

    /** Returns English 3-letter weekday abbreviation for ISO day-of-week `1..7`. */
    fun shortWeekdayName(isoDayOfWeek: Int): String =
        SHORT_WEEKDAYS[(isoDayOfWeek - 1).coerceIn(0, 6)]

    /** Formats `(hour, minute)` as zero-padded `HH:mm`. */
    fun formatTwoDigitTime(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
