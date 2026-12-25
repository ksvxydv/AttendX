package io.github.ksvxydv.bunkmath.platform.widget

import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.domain.AttendanceCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.OverallSummaryUseCase
import io.github.ksvxydv.bunkmath.domain.PercentFormatter
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Single remaining class displayed inside the home screen Glance widget. */
data class WidgetRemainingClass(
    val subjectName: String,
    val componentLabel: String,
    val timeRange: String,
    val roomNumber: String?,
    val subjectPercentText: String = "--%",
    val isSubjectOnTrack: Boolean = true,
)

/** Read-only snapshot rendered by [AttendanceWidget], backed by shared domain calculators. */
data class WidgetSnapshot(
    val hasActiveSemester: Boolean,
    val semesterName: String,
    val percentageText: String,
    val standingText: String,
    val isOnTrack: Boolean,
    val isTodayHoliday: Boolean,
    val holidayLabel: String?,
    val remainingCount: Int,
    val remainingClasses: List<WidgetRemainingClass>,
    val attendedUnits: Long = 0L,
    val totalCountedUnits: Long = 0L,
    val targetPercent: Int = 75,
    val compactStandingText: String = "No classes logged yet",
)

/** Pure formatting and theme-resolution helpers for [AttendanceWidget]. */
object WidgetFormatters {
    fun resolveIsDark(themeMode: ThemeMode, systemIsDark: Boolean): Boolean = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemIsDark
    }

    fun formatSemesterBadge(semesterName: String): String {
        val trimmed = semesterName.trim()
        return if (trimmed.isEmpty()) "BUNKMATH" else trimmed.uppercase(Locale.US)
    }

    fun remainingHeaderText(snapshot: WidgetSnapshot): String = when {
        snapshot.isTodayHoliday -> "HOLIDAY · ${snapshot.holidayLabel?.takeIf { it.isNotBlank() } ?: "DAY OFF"}"
        snapshot.remainingCount == 1 -> "UP NEXT · 1 LEFT"
        snapshot.remainingCount > 1 -> "UP NEXT · ${snapshot.remainingCount} LEFT"
        else -> "TODAY · ALL CLEAR"
    }

    fun footerHeadline(snapshot: WidgetSnapshot): String = when {
        !snapshot.hasActiveSemester -> "No active semester"
        snapshot.totalCountedUnits == 0L -> "No classes logged yet"
        else -> "${snapshot.attendedUnits} / ${snapshot.totalCountedUnits} units"
    }

    fun footerSubtitle(snapshot: WidgetSnapshot): String = when {
        !snapshot.hasActiveSemester -> "Set up BunkMath to track attendance"
        snapshot.isTodayHoliday -> {
            val label = snapshot.holidayLabel?.takeIf { it.isNotBlank() } ?: "No classes today"
            "Holiday · $label"
        }
        snapshot.totalCountedUnits == 0L -> "Target ${snapshot.targetPercent}% · Open Today to mark"
        else -> "Target ${snapshot.targetPercent}% · ${snapshot.compactStandingText}"
    }

    fun formatCompactTimeRange(startMinutes: Int, endMinutes: Int): String =
        "${formatTime(startMinutes)}–${formatTime(endMinutes)}"

    private fun formatTime(minutesFromMidnight: Int): String {
        val safe = minutesFromMidnight.coerceIn(0, 1440)
        val hour24 = (safe / 60) % 24
        val minute = safe % 60
        val suffix = if (hour24 < 12) "a" else "p"
        val hour12 = when (hour24 % 12) {
            0 -> 12
            else -> hour24 % 12
        }
        return if (minute == 0) {
            String.format(Locale.US, "%d%s", hour12, suffix)
        } else {
            String.format(Locale.US, "%d:%02d%s", hour12, minute, suffix)
        }
    }
}

/**
 * Loads the latest widget state directly from Room via [AttendanceSnapshotReader] and computes all
 * metrics through [AttendanceCalculator], [OverallSummaryUseCase], and [TimetableExpander].
 */
@Singleton
class WidgetSnapshotLoader @Inject constructor(
    private val snapshotReader: AttendanceSnapshotReader,
    private val clock: EpochClock,
) {
    suspend fun load(zoneId: ZoneId = ZoneId.systemDefault()): WidgetSnapshot {
        val semester = snapshotReader.getActiveSemester()
            ?: return WidgetSnapshot(
                hasActiveSemester = false,
                semesterName = "BunkMath",
                percentageText = PercentFormatter.format(null),
                standingText = "Set up a semester",
                isOnTrack = true,
                isTodayHoliday = false,
                holidayLabel = null,
                remainingCount = 0,
                remainingClasses = emptyList(),
                compactStandingText = "Set up a semester",
            )

        val subjects = snapshotReader.getSubjects(semester.id)
        val baselines = snapshotReader.getBaselines(semester.id)
        val slots = snapshotReader.getActiveSlots(semester.id)
        val records = snapshotReader.getRecordsBySemester(semester.id)
        val holidays = snapshotReader.getHolidays(semester.id)

        val summary = OverallSummaryUseCase.calculate(
            semester = semester,
            subjects = subjects,
            baselines = baselines,
            records = records,
        )

        val percentageText = PercentFormatter.format(
            hundredths = summary.percentageHundredths,
            placeholder = "--%",
        )

        val standingText = when (val standing = summary.standing) {
            AttendanceStanding.NoClasses -> "No classes counted yet"
            is AttendanceStanding.Safe -> if (standing.canSkipUnits > 0L) {
                "Safe · Can skip ${standing.canSkipUnits}"
            } else {
                "On target (${summary.targetPercent}%)"
            }
            is AttendanceStanding.MustAttend -> "Attend next ${standing.mustAttendUnits}"
            AttendanceStanding.ImpossibleToRecover -> "Target ${summary.targetPercent}% out of reach"
        }

        val compactStandingText = when (val standing = summary.standing) {
            AttendanceStanding.NoClasses -> "No classes logged yet"
            is AttendanceStanding.Safe -> if (standing.canSkipUnits > 0L) {
                "Safe (+${standing.canSkipUnits})"
            } else {
                "On track"
            }
            is AttendanceStanding.MustAttend -> "Attend next ${standing.mustAttendUnits}"
            AttendanceStanding.ImpossibleToRecover -> "Out of reach"
        }

        val nowZoned = Instant.ofEpochMilli(clock.nowMillis()).atZone(zoneId)
        val todayEpochDay = nowZoned.toLocalDate().toEpochDay()
        val nowMinutes = nowZoned.hour * 60 + nowZoned.minute

        val todayHoliday = holidays.firstOrNull { it.contains(todayEpochDay) }
        val subjectMap = subjects.associateBy { it.id }
        val todayRecordedSlotIds = records
            .filter { it.dateEpochDay == todayEpochDay && it.slotId != null }
            .mapNotNull { it.slotId }
            .toSet()

        val inSemesterToday = semester.containsEpochDay(todayEpochDay)
        val remainingOccurrences = if (!inSemesterToday || todayHoliday != null) {
            emptyList()
        } else {
            TimetableExpander.expand(
                slots = slots,
                holidays = holidays,
                fromEpochDay = todayEpochDay,
                toEpochDay = todayEpochDay,
            ).filter { occurrence ->
                occurrence.slot.id !in todayRecordedSlotIds &&
                    occurrence.slot.endTimeMinutes > nowMinutes
            }
        }

        val subjectSummaryCache = mutableMapOf<String, AttendanceSummary>()
        val remainingClasses = remainingOccurrences.take(MAX_CLASSES_SHOWN).mapNotNull { occurrence ->
            val subject = subjectMap[occurrence.slot.subjectId] ?: return@mapNotNull null
            if (subject.isArchived) return@mapNotNull null
            val subjectSummary = subjectSummaryCache.getOrPut(subject.id) {
                AttendanceCalculator.calculateForSubject(
                    subject = subject,
                    semester = semester,
                    baselines = baselines,
                    records = records,
                )
            }
            val componentLabel = when (occurrence.slot.componentType) {
                ComponentType.LECTURE -> "L"
                ComponentType.TUTORIAL -> "T"
                ComponentType.LAB -> "P"
            }
            WidgetRemainingClass(
                subjectName = subject.name,
                componentLabel = componentLabel,
                timeRange = WidgetFormatters.formatCompactTimeRange(
                    startMinutes = occurrence.slot.startTimeMinutes,
                    endMinutes = occurrence.slot.endTimeMinutes,
                ),
                roomNumber = occurrence.slot.roomNumber?.takeIf { it.isNotBlank() },
                subjectPercentText = PercentFormatter.format(
                    hundredths = subjectSummary.percentageHundredths,
                    placeholder = "--%",
                ),
                isSubjectOnTrack = subjectSummary.isOnTrack,
            )
        }

        return WidgetSnapshot(
            hasActiveSemester = true,
            semesterName = semester.name,
            percentageText = percentageText,
            standingText = standingText,
            isOnTrack = summary.isOnTrack,
            isTodayHoliday = todayHoliday != null,
            holidayLabel = todayHoliday?.label,
            remainingCount = remainingOccurrences.size,
            remainingClasses = remainingClasses,
            attendedUnits = summary.presentUnits,
            totalCountedUnits = summary.totalCountedUnits,
            targetPercent = summary.targetPercent,
            compactStandingText = compactStandingText,
        )
    }

    companion object {
        private const val MAX_CLASSES_SHOWN = 3
    }
}
