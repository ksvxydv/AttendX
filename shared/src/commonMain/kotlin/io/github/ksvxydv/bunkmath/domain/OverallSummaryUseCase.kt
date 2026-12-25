package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline

/**
 * Pure-domain calculator for the overall semester attendance summary across Today, Analytics,
 * and the Glance home screen widget.
 *
 * Excludes archived subjects (and subjects from other semesters) and restricts counted attendance
 * records to the exact inclusive semester date bounds so every surface agrees identically.
 */
object OverallSummaryUseCase {

    fun calculate(
        semester: Semester,
        subjects: List<Subject>,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
    ): AttendanceSummary {
        val activeSubjectIds = subjects
            .asSequence()
            .filter { !it.isArchived && it.semesterId == semester.id }
            .map { it.id }
            .toSet()

        return calculateForActiveSubjectIds(
            activeSubjectIds = activeSubjectIds,
            semester = semester,
            baselines = baselines,
            records = records,
        )
    }

    fun calculateForActiveSubjectIds(
        activeSubjectIds: Set<String>,
        semester: Semester,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
    ): AttendanceSummary {
        if (activeSubjectIds.isEmpty()) {
            return AttendanceCalculator.calculate(
                baselines = emptyList(),
                records = emptyList(),
                excusedPolicy = semester.excusedPolicy,
                targetPercent = semester.defaultTargetPercent,
            )
        }

        val activeBaselines = baselines.filter { it.subjectId in activeSubjectIds }
        val activeRecords = AttendanceCalculator.recordsInSemester(semester, records)
            .filter { it.subjectId in activeSubjectIds }

        return AttendanceCalculator.calculate(
            baselines = activeBaselines,
            records = activeRecords,
            excusedPolicy = semester.excusedPolicy,
            targetPercent = semester.defaultTargetPercent,
        )
    }
}
