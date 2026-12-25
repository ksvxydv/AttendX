package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot

/** Standing transition caused by taking leave over a selected date range. */
enum class LeaveImpactStatus {
    NO_CLASSES_IN_RANGE,
    STAYS_SAFE,
    DROPS_BELOW_TARGET,
    STAYS_BELOW_TARGET,
}

/** Read-only leave impact for a single active subject. */
data class SubjectLeaveImpact(
    val subject: Subject,
    val missedClassesCount: Int,
    val missedUnits: Long,
    val simulation: WhatIfSimulationResult,
    val impactStatus: LeaveImpactStatus,
)

/** Read-only leave simulation across all active subjects for `[fromEpochDay, toEpochDay]`. */
data class LeavePlanResult(
    val fromEpochDay: Long,
    val toEpochDay: Long,
    val excludedHolidayDays: Int,
    val totalMissedClassesCount: Int,
    val totalMissedUnits: Long,
    val overallSimulation: WhatIfSimulationResult,
    val subjectImpacts: List<SubjectLeaveImpact>,
) {
    val safeCount: Int
        get() = subjectImpacts.count { it.impactStatus == LeaveImpactStatus.STAYS_SAFE }

    val dropsBelowTargetCount: Int
        get() = subjectImpacts.count { it.impactStatus == LeaveImpactStatus.DROPS_BELOW_TARGET }

    val belowTargetCount: Int
        get() = subjectImpacts.count {
            it.impactStatus == LeaveImpactStatus.DROPS_BELOW_TARGET ||
                it.impactStatus == LeaveImpactStatus.STAYS_BELOW_TARGET
        }
}

/**
 * Pure-Kotlin, read-only Leave Planner that expands the active weekly timetable over a date
 * range (excluding existing holidays/breaks) and feeds missed units into [AttendanceSimulator].
 */
object LeavePlanner {

    fun plan(
        semester: Semester,
        subjects: List<Subject>,
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        slots: List<TimetableSlot>,
        holidays: List<Holiday>,
        fromEpochDay: Long,
        toEpochDay: Long,
    ): LeavePlanResult {
        val activeSubjects = subjects.filter { !it.isArchived }
        val activeSubjectIds = activeSubjects.mapTo(HashSet()) { it.id }
        val semesterHolidays = holidays.filter { it.semesterId == semester.id }

        val overallCurrent = OverallSummaryUseCase.calculate(
            semester = semester,
            subjects = activeSubjects,
            baselines = baselines,
            records = records,
        )

        if (toEpochDay < fromEpochDay) {
            return LeavePlanResult(
                fromEpochDay = fromEpochDay,
                toEpochDay = toEpochDay,
                excludedHolidayDays = 0,
                totalMissedClassesCount = 0,
                totalMissedUnits = 0L,
                overallSimulation = AttendanceSimulator.simulate(overallCurrent),
                subjectImpacts = activeSubjects.map { subject ->
                    val current = AttendanceCalculator.calculateForSubject(
                        subject = subject,
                        semester = semester,
                        baselines = baselines,
                        records = records,
                    )
                    SubjectLeaveImpact(
                        subject = subject,
                        missedClassesCount = 0,
                        missedUnits = 0L,
                        simulation = AttendanceSimulator.simulate(current),
                        impactStatus = LeaveImpactStatus.NO_CLASSES_IN_RANGE,
                    )
                },
            )
        }

        val excludedHolidayDays = (fromEpochDay..toEpochDay).count { day ->
            TimetableExpander.isHoliday(day, semesterHolidays)
        }

        val activeSlots = slots.filter { it.subjectId in activeSubjectIds }
        val occurrences = TimetableExpander.expand(
            slots = activeSlots,
            holidays = semesterHolidays,
            fromEpochDay = fromEpochDay,
            toEpochDay = toEpochDay,
        )

        val occurrencesBySubject = occurrences.groupBy { it.slot.subjectId }
        val totalMissedClasses = occurrences.size
        val totalMissedUnits = occurrences.sumOf { it.slot.units.toLong() }

        val overallSimulation = AttendanceSimulator.simulate(
            current = overallCurrent,
            attendClasses = 0,
            skipClasses = totalMissedUnits.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            unitsPerClass = 1,
        )

        val subjectImpacts = activeSubjects.map { subject ->
            val subjectOccurrences = occurrencesBySubject[subject.id].orEmpty()
            val missedClasses = subjectOccurrences.size
            val missedUnits = subjectOccurrences.sumOf { it.slot.units.toLong() }
            val current = AttendanceCalculator.calculateForSubject(
                subject = subject,
                semester = semester,
                baselines = baselines,
                records = records,
            )
            val simulation = AttendanceSimulator.simulate(
                current = current,
                attendClasses = 0,
                skipClasses = missedUnits.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                unitsPerClass = 1,
            )

            val impactStatus = when {
                missedUnits == 0L -> LeaveImpactStatus.NO_CLASSES_IN_RANGE
                simulation.simulated.isOnTrack -> LeaveImpactStatus.STAYS_SAFE
                current.isOnTrack && !simulation.simulated.isOnTrack ->
                    LeaveImpactStatus.DROPS_BELOW_TARGET
                else -> LeaveImpactStatus.STAYS_BELOW_TARGET
            }

            SubjectLeaveImpact(
                subject = subject,
                missedClassesCount = missedClasses,
                missedUnits = missedUnits,
                simulation = simulation,
                impactStatus = impactStatus,
            )
        }.sortedWith(
            compareBy<SubjectLeaveImpact>(
                {
                    when (it.impactStatus) {
                        LeaveImpactStatus.DROPS_BELOW_TARGET -> 0
                        LeaveImpactStatus.STAYS_BELOW_TARGET -> 1
                        LeaveImpactStatus.STAYS_SAFE -> 2
                        LeaveImpactStatus.NO_CLASSES_IN_RANGE -> 3
                    }
                },
                { it.subject.name },
            ),
        )

        return LeavePlanResult(
            fromEpochDay = fromEpochDay,
            toEpochDay = toEpochDay,
            excludedHolidayDays = excludedHolidayDays,
            totalMissedClassesCount = totalMissedClasses,
            totalMissedUnits = totalMissedUnits,
            overallSimulation = overallSimulation,
            subjectImpacts = subjectImpacts,
        )
    }
}
