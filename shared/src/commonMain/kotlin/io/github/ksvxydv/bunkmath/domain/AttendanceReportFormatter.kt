package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline

/** One active-subject row in a shareable monochrome attendance report. */
data class AttendanceReportRow(
    val code: String,
    val name: String,
    val attendedOverTotal: String,
    val percentageLabel: String,
    val statusLabel: String,
    val isOnTrack: Boolean,
)

/** Structured, renderer-agnostic summary for PDF / PNG monochrome attendance reports. */
data class AttendanceReportData(
    val semesterName: String,
    val generatedDateLabel: String,
    val overallPercentageLabel: String,
    val overallAttendedOverTotal: String,
    val targetPercentLabel: String,
    val rows: List<AttendanceReportRow>,
)

/**
 * Pure-Kotlin report data formatter reusing [OverallSummaryUseCase], [AttendanceCalculator],
 * and [PercentFormatter]. Strictly excludes archived subjects from the table.
 */
object AttendanceReportFormatter {

    fun format(
        semester: Semester?,
        subjects: List<Subject>,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        generatedEpochDay: Long,
    ): AttendanceReportData {
        val dateLabel = EpochDayCalendar.formatDayMonthYear(generatedEpochDay)
        if (semester == null) {
            return AttendanceReportData(
                semesterName = "No Active Semester",
                generatedDateLabel = dateLabel,
                overallPercentageLabel = "--%",
                overallAttendedOverTotal = "0 / 0",
                targetPercentLabel = "--%",
                rows = emptyList(),
            )
        }

        val activeSubjects = subjects
            .filter { !it.isArchived }
            .sortedBy { it.name.lowercase() }

        val overall = OverallSummaryUseCase.calculate(
            semester = semester,
            subjects = activeSubjects,
            baselines = baselines,
            records = records,
        )

        val rows = activeSubjects.map { subject ->
            val summary = AttendanceCalculator.calculateForSubject(
                subject = subject,
                semester = semester,
                baselines = baselines,
                records = records,
            )
            AttendanceReportRow(
                code = subject.code?.trim()?.ifEmpty { null } ?: "—",
                name = subject.name.trim(),
                attendedOverTotal = "${summary.presentUnits}/${summary.totalCountedUnits}",
                percentageLabel = PercentFormatter.format(summary.percentageHundredths),
                statusLabel = if (summary.isOnTrack) "Safe" else "Low",
                isOnTrack = summary.isOnTrack,
            )
        }

        return AttendanceReportData(
            semesterName = semester.name,
            generatedDateLabel = dateLabel,
            overallPercentageLabel = PercentFormatter.format(overall.percentageHundredths),
            overallAttendedOverTotal = "${overall.presentUnits} / ${overall.totalCountedUnits}",
            targetPercentLabel = "${overall.targetPercent}%",
            rows = rows,
        )
    }
}
