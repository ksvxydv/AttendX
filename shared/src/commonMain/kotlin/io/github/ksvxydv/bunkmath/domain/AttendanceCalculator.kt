package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline

/** Target-standing status derived from exact Long integer arithmetic. */
sealed interface AttendanceStanding {
    data object NoClasses : AttendanceStanding
    data class Safe(val canSkipUnits: Long) : AttendanceStanding
    data class MustAttend(val mustAttendUnits: Long) : AttendanceStanding
    data object ImpossibleToRecover : AttendanceStanding
}

/**
 * Aggregated attendance metrics for a subject, component, or semester.
 *
 * [percentageHundredths] uses exact integer division (`(P * 10000L) / (P + A)`) so boundary
 * checks such as 74.99% (7499) vs 75.00% (7500) never suffer from floating-point rounding drift.
 */
data class AttendanceSummary(
    val presentUnits: Long,
    val absentUnits: Long,
    val totalCountedUnits: Long,
    val excusedUnits: Long,
    val cancelledUnits: Long,
    val targetPercent: Int,
    val percentageHundredths: Int?,
    val percentage: Double?,
    val standing: AttendanceStanding,
) {
    val isOnTrack: Boolean
        get() = standing is AttendanceStanding.Safe || standing is AttendanceStanding.NoClasses
}

/** Pure-Kotlin attendance calculator using exact Long integer arithmetic. */
object AttendanceCalculator {

    /**
     * Computes an [AttendanceSummary] from [baselines] and [records] under [excusedPolicy] and [targetPercent].
     */
    fun calculate(
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        excusedPolicy: ExcusedPolicy,
        targetPercent: Int,
    ): AttendanceSummary {
        var presentUnits = 0L
        var absentUnits = 0L
        var excusedUnits = 0L
        var cancelledUnits = 0L

        for (baseline in baselines) {
            presentUnits += baseline.attendedUnits.toLong()
            absentUnits += baseline.missedUnits.toLong()
        }

        for (record in records) {
            val units = record.unitsSnapshot.toLong()
            when (record.status) {
                AttendanceStatus.PRESENT -> presentUnits += units
                AttendanceStatus.ABSENT -> absentUnits += units
                AttendanceStatus.CANCELLED -> cancelledUnits += units
                AttendanceStatus.EXCUSED -> {
                    excusedUnits += units
                    when (excusedPolicy) {
                        ExcusedPolicy.COUNT_AS_PRESENT -> presentUnits += units
                        ExcusedPolicy.COUNT_AS_ABSENT -> absentUnits += units
                        ExcusedPolicy.EXCLUDE -> Unit
                    }
                }
            }
        }

        return calculateFromCounts(
            presentUnits = presentUnits,
            absentUnits = absentUnits,
            excusedUnits = excusedUnits,
            cancelledUnits = cancelledUnits,
            targetPercent = targetPercent,
        )
    }

    /**
     * Filters [records] to the exact inclusive date bounds of [semester].
     */
    fun recordsInSemester(
        semester: Semester,
        records: List<AttendanceRecord>,
    ): List<AttendanceRecord> = records.filter { semester.containsEpochDay(it.dateEpochDay) }

    /**
     * Computes an [AttendanceSummary] for a single [subject] using its target override or semester
     * default, restricted to records within [semester]'s inclusive date bounds.
     */
    fun calculateForSubject(
        subject: Subject,
        semester: Semester,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
    ): AttendanceSummary = calculate(
        baselines = baselines.filter { it.subjectId == subject.id },
        records = recordsInSemester(semester, records).filter { it.subjectId == subject.id },
        excusedPolicy = semester.excusedPolicy,
        targetPercent = subject.effectiveTargetPercent(semester),
    )

    /**
     * Evaluates attendance standing directly from counted [presentUnits] (`P`) and [absentUnits] (`A`).
     */
    fun calculateFromCounts(
        presentUnits: Long,
        absentUnits: Long,
        excusedUnits: Long = 0L,
        cancelledUnits: Long = 0L,
        targetPercent: Int,
    ): AttendanceSummary {
        require(targetPercent in 1..100) {
            "targetPercent must be in 1..100, got $targetPercent"
        }
        require(presentUnits >= 0L) { "presentUnits must be >= 0, got $presentUnits" }
        require(absentUnits >= 0L) { "absentUnits must be >= 0, got $absentUnits" }

        val totalCounted = presentUnits + absentUnits
        if (totalCounted == 0L) {
            return AttendanceSummary(
                presentUnits = 0L,
                absentUnits = 0L,
                totalCountedUnits = 0L,
                excusedUnits = excusedUnits,
                cancelledUnits = cancelledUnits,
                targetPercent = targetPercent,
                percentageHundredths = null,
                percentage = null,
                standing = AttendanceStanding.NoClasses,
            )
        }

        val target = targetPercent.toLong()
        val standing = when {
            targetPercent == 100 -> {
                if (absentUnits == 0L) {
                    AttendanceStanding.Safe(canSkipUnits = 0L)
                } else {
                    AttendanceStanding.ImpossibleToRecover
                }
            }
            (presentUnits * 100L) >= (target * totalCounted) -> {
                val canSkip = ((presentUnits * 100L) / target) - totalCounted
                AttendanceStanding.Safe(canSkipUnits = canSkip)
            }
            else -> {
                val deficit = (target * totalCounted) - (presentUnits * 100L)
                val step = 100L - target
                val mustAttend = (deficit + step - 1L) / step
                AttendanceStanding.MustAttend(mustAttendUnits = mustAttend)
            }
        }

        val hundredths = ((presentUnits * 10000L) / totalCounted).toInt()
        val percentage = (presentUnits.toDouble() * 100.0) / totalCounted.toDouble()

        return AttendanceSummary(
            presentUnits = presentUnits,
            absentUnits = absentUnits,
            totalCountedUnits = totalCounted,
            excusedUnits = excusedUnits,
            cancelledUnits = cancelledUnits,
            targetPercent = targetPercent,
            percentageHundredths = hundredths,
            percentage = percentage,
            standing = standing,
        )
    }
}
