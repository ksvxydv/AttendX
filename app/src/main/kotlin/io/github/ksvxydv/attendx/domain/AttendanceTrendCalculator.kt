package io.github.ksvxydv.attendx.domain

import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.SubjectBaseline
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Time-bucket granularity for attendance trend charts. */
enum class TrendGranularity {
    WEEKLY,
    MONTHLY,
}

/**
 * Single chronological bucket along a subject's cumulative attendance trend.
 *
 * [cumulativeSummary] is computed via [AttendanceCalculator] using the subject's baselines and
 * all records up through [endEpochDay], guaranteeing exact parity with dashboard percentages.
 */
data class AttendanceTrendPoint(
    val bucketIndex: Int,
    val label: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val cumulativeSummary: AttendanceSummary,
    val periodPresentUnits: Long,
    val periodAbsentUnits: Long,
) {
    /** Exact cumulative percentage in `0.0..100.0` for chart plotting, or `null` when uncounted. */
    val cumulativePercent: Double?
        get() = cumulativeSummary.percentageHundredths?.let { it / 100.0 }
}

/**
 * Pure-Kotlin builder for weekly and monthly attendance trend series.
 *
 * Never duplicates attendance formulas: all cumulative and period calculations delegate directly
 * to [AttendanceCalculator].
 */
object AttendanceTrendCalculator {

    private val weekLabelFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)
    private val monthLabelFormatter = DateTimeFormatter.ofPattern("MMM yy", Locale.US)

    /**
     * Builds chronological [AttendanceTrendPoint] buckets for [subject] in [semester].
     *
     * Returns an empty list when the subject has zero counted attendance records (for example,
     * 0 logged classes or only cancelled/excluded records), so callers can render a clean empty
     * state without plotting empty or synthetic points.
     */
    fun buildForSubject(
        subject: Subject,
        semester: Semester,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        granularity: TrendGranularity,
    ): List<AttendanceTrendPoint> {
        val subjectBaselines = baselines.filter { it.subjectId == subject.id }
        val subjectRecords = records.filter { it.subjectId == subject.id }
        if (subjectRecords.isEmpty()) return emptyList()

        val targetPercent = subject.effectiveTargetPercent(semester)
        val sortedRecords = subjectRecords.sortedBy { it.dateEpochDay }

        val grouped = linkedMapOf<BucketKey, MutableList<AttendanceRecord>>()
        for (record in sortedRecords) {
            val key = bucketKeyFor(record.dateEpochDay, granularity)
            grouped.getOrPut(key) { mutableListOf() }.add(record)
        }

        val points = mutableListOf<AttendanceTrendPoint>()
        val accumulatedRecords = mutableListOf<AttendanceRecord>()

        for ((key, bucketRecords) in grouped) {
            accumulatedRecords.addAll(bucketRecords)

            val periodSummary = AttendanceCalculator.calculate(
                baselines = emptyList(),
                records = bucketRecords,
                excusedPolicy = semester.excusedPolicy,
                targetPercent = targetPercent,
            )

            // Skip buckets whose only entries were CANCELLED or EXCLUDE-d EXCUSED unless
            // cumulative counted units already exist from prior periods/baselines.
            val hasCountedActivityInBucket = periodSummary.totalCountedUnits > 0L
            if (!hasCountedActivityInBucket) continue

            val cumulativeSummary = AttendanceCalculator.calculate(
                baselines = subjectBaselines,
                records = accumulatedRecords,
                excusedPolicy = semester.excusedPolicy,
                targetPercent = targetPercent,
            )

            if (cumulativeSummary.percentageHundredths == null) continue

            points.add(
                AttendanceTrendPoint(
                    bucketIndex = points.size,
                    label = key.label,
                    startEpochDay = key.startEpochDay,
                    endEpochDay = key.endEpochDay,
                    cumulativeSummary = cumulativeSummary,
                    periodPresentUnits = periodSummary.presentUnits,
                    periodAbsentUnits = periodSummary.absentUnits,
                ),
            )
        }

        return points
    }

    private data class BucketKey(
        val startEpochDay: Long,
        val endEpochDay: Long,
        val label: String,
    )

    private fun bucketKeyFor(
        epochDay: Long,
        granularity: TrendGranularity,
    ): BucketKey {
        val date = LocalDate.ofEpochDay(epochDay)
        return when (granularity) {
            TrendGranularity.WEEKLY -> {
                val weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val weekEnd = weekStart.plusDays(6L)
                BucketKey(
                    startEpochDay = weekStart.toEpochDay(),
                    endEpochDay = weekEnd.toEpochDay(),
                    label = weekStart.format(weekLabelFormatter),
                )
            }
            TrendGranularity.MONTHLY -> {
                val ym = YearMonth.from(date)
                BucketKey(
                    startEpochDay = ym.atDay(1).toEpochDay(),
                    endEpochDay = ym.atEndOfMonth().toEpochDay(),
                    label = ym.format(monthLabelFormatter),
                )
            }
        }
    }
}
