package io.github.ksvxydv.attendx.platform.widget

import io.github.ksvxydv.attendx.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.attendx.data.repository.EpochClock
import io.github.ksvxydv.attendx.domain.AttendanceCalculator
import io.github.ksvxydv.attendx.domain.AttendanceStanding
import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.domain.model.ComponentType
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
)

/**
 * Loads the latest widget state directly from Room via [AttendanceSnapshotReader] and computes all
 * metrics through [AttendanceCalculator] and [TimetableExpander].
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
                semesterName = "AttendX",
                percentageText = "--",
                standingText = "Set up a semester",
                isOnTrack = true,
                isTodayHoliday = false,
                holidayLabel = null,
                remainingCount = 0,
                remainingClasses = emptyList(),
            )

        val subjects = snapshotReader.getSubjects(semester.id)
        val baselines = snapshotReader.getBaselines(semester.id)
        val slots = snapshotReader.getActiveSlots(semester.id)
        val records = snapshotReader.getRecordsBySemester(semester.id)
        val holidays = snapshotReader.getHolidays(semester.id)

        val summary = AttendanceCalculator.calculate(
            baselines = baselines,
            records = records,
            excusedPolicy = semester.excusedPolicy,
            targetPercent = semester.defaultTargetPercent,
        )

        val percentageText = summary.percentageHundredths?.let { hundredths ->
            val whole = hundredths / 100
            val tenths = (hundredths % 100) / 10
            "$whole.$tenths%"
        } ?: "--"

        val standingText = when (val standing = summary.standing) {
            AttendanceStanding.NoClasses -> "No classes counted yet"
            is AttendanceStanding.Safe -> if (standing.canSkipUnits > 0L) {
                "Safe · Can skip ${standing.canSkipUnits}u"
            } else {
                "On target (${summary.targetPercent}%)"
            }
            is AttendanceStanding.MustAttend -> "Attend next ${standing.mustAttendUnits}u"
            AttendanceStanding.ImpossibleToRecover -> "Target ${summary.targetPercent}% out of reach"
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

        val inSemesterToday = todayEpochDay in semester.startDateEpochDay..semester.endDateEpochDay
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

        val remainingClasses = remainingOccurrences.take(MAX_CLASSES_SHOWN).mapNotNull { occurrence ->
            val subject = subjectMap[occurrence.slot.subjectId] ?: return@mapNotNull null
            if (subject.isArchived) return@mapNotNull null
            val componentLabel = when (occurrence.slot.componentType) {
                ComponentType.LECTURE -> "Lec"
                ComponentType.TUTORIAL -> "Tut"
                ComponentType.LAB -> "Lab"
            }
            WidgetRemainingClass(
                subjectName = subject.name,
                componentLabel = componentLabel,
                timeRange = "${formatTime(occurrence.slot.startTimeMinutes)}–${formatTime(occurrence.slot.endTimeMinutes)}",
                roomNumber = occurrence.slot.roomNumber?.takeIf { it.isNotBlank() },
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
        )
    }

    companion object {
        private const val MAX_CLASSES_SHOWN = 3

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
}
