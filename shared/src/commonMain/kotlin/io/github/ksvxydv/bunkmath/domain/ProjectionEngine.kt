package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot

/** Semester-end attendance projection result using exact Long integer arithmetic. */
data class ProjectionSummary(
    val currentPresentUnits: Long,
    val currentAbsentUnits: Long,
    val remainingScheduledUnits: Long,
    val projectedTotalUnits: Long,
    val requiredPresentUnits: Long,
    val maxPossiblePresentUnits: Long,
    val targetPercent: Int,
    val canAchieveTarget: Boolean,
    val mustAttendRemainingUnits: Long,
    val canSkipRemainingUnits: Long,
    val maxPossiblePercentageHundredths: Int?,
)

/** Projects semester-end attendance feasibility using current counts and remaining scheduled units. */
object ProjectionEngine {

    /**
     * Projects target feasibility from [currentSummary] and [remainingScheduledUnits].
     *
     * Formulas:
     * - `E = P + A + remainingScheduledUnits`
     * - `requiredP = (T * E + 99L) / 100L`
     * - `maxPossibleP = P + remainingScheduledUnits`
     */
    fun project(
        currentSummary: AttendanceSummary,
        remainingScheduledUnits: Long,
    ): ProjectionSummary {
        require(remainingScheduledUnits >= 0L) {
            "remainingScheduledUnits must be >= 0, got $remainingScheduledUnits"
        }

        val p = currentSummary.presentUnits
        val a = currentSummary.absentUnits
        val t = currentSummary.targetPercent.toLong()
        val projectedTotal = p + a + remainingScheduledUnits

        if (projectedTotal == 0L) {
            return ProjectionSummary(
                currentPresentUnits = 0L,
                currentAbsentUnits = 0L,
                remainingScheduledUnits = 0L,
                projectedTotalUnits = 0L,
                requiredPresentUnits = 0L,
                maxPossiblePresentUnits = 0L,
                targetPercent = currentSummary.targetPercent,
                canAchieveTarget = true,
                mustAttendRemainingUnits = 0L,
                canSkipRemainingUnits = 0L,
                maxPossiblePercentageHundredths = null,
            )
        }

        val requiredP = (t * projectedTotal + 99L) / 100L
        val maxPossibleP = p + remainingScheduledUnits
        val canAchieveTarget = maxPossibleP >= requiredP
        val mustAttendRemaining = maxOf(0L, requiredP - p)
        val canSkipRemaining = if (canAchieveTarget) maxPossibleP - requiredP else 0L
        val maxHundredths = ((maxPossibleP * 10000L) / projectedTotal).toInt()

        return ProjectionSummary(
            currentPresentUnits = p,
            currentAbsentUnits = a,
            remainingScheduledUnits = remainingScheduledUnits,
            projectedTotalUnits = projectedTotal,
            requiredPresentUnits = requiredP,
            maxPossiblePresentUnits = maxPossibleP,
            targetPercent = currentSummary.targetPercent,
            canAchieveTarget = canAchieveTarget,
            mustAttendRemainingUnits = mustAttendRemaining,
            canSkipRemainingUnits = canSkipRemaining,
            maxPossiblePercentageHundredths = maxHundredths,
        )
    }

    /**
     * Computes a full semester-end [ProjectionSummary] for [subject] starting from [fromEpochDay]
     * through [semester.endDateEpochDay], excluding [holidays] and already-recorded occurrences.
     */
    fun projectForSubject(
        subject: Subject,
        semester: Semester,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        fromEpochDay: Long,
    ): ProjectionSummary {
        val subjectRecords = records.filter { it.subjectId == subject.id }
        val subjectSlots = slots.filter { it.subjectId == subject.id }
        val semesterHolidays = holidays.filter { it.semesterId == semester.id }

        val currentSummary = AttendanceCalculator.calculateForSubject(
            subject = subject,
            semester = semester,
            baselines = baselines,
            records = subjectRecords,
        )

        val remainingUnits = TimetableExpander.remainingScheduledUnits(
            slots = subjectSlots,
            holidays = semesterHolidays,
            existingRecords = subjectRecords,
            fromEpochDay = fromEpochDay,
            toEpochDay = semester.endDateEpochDay,
        )

        return project(
            currentSummary = currentSummary,
            remainingScheduledUnits = remainingUnits,
        )
    }
}
