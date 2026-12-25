package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import kotlin.math.abs

/**
 * Result of a read-only "What-If" attendance simulation reusing [AttendanceCalculator].
 */
data class WhatIfSimulationResult(
    val current: AttendanceSummary,
    val simulated: AttendanceSummary,
    val attendClasses: Int,
    val skipClasses: Int,
    val unitsPerClass: Int,
    val deltaHundredths: Int?,
    val deltaFormatted: String,
    val bufferRemainingUnits: Long,
    val recoveryNeededUnits: Long,
    val isPossibleToRecover: Boolean,
)

/**
 * Pure-Kotlin "What-If" skip / recovery simulator honoring `excusedPolicy`, class `units`,
 * and custom target percentages via exact Long integer arithmetic in [AttendanceCalculator].
 */
object AttendanceSimulator {

    /**
     * Simulates attending [attendClasses] and skipping [skipClasses] upcoming sessions, each
     * worth [unitsPerClass] units, starting from [current].
     */
    fun simulate(
        current: AttendanceSummary,
        attendClasses: Int = 0,
        skipClasses: Int = 0,
        unitsPerClass: Int = 1,
    ): WhatIfSimulationResult {
        require(attendClasses >= 0) { "attendClasses must be >= 0, got $attendClasses" }
        require(skipClasses >= 0) { "skipClasses must be >= 0, got $skipClasses" }
        require(unitsPerClass >= 1) { "unitsPerClass must be >= 1, got $unitsPerClass" }

        val addedPresent = attendClasses.toLong() * unitsPerClass.toLong()
        val addedAbsent = skipClasses.toLong() * unitsPerClass.toLong()

        val simulated = AttendanceCalculator.calculateFromCounts(
            presentUnits = current.presentUnits + addedPresent,
            absentUnits = current.absentUnits + addedAbsent,
            excusedUnits = current.excusedUnits,
            cancelledUnits = current.cancelledUnits,
            targetPercent = current.targetPercent,
        )

        val deltaHundredths = if (
            current.percentageHundredths != null && simulated.percentageHundredths != null
        ) {
            simulated.percentageHundredths - current.percentageHundredths
        } else {
            null
        }

        val bufferRemaining = when (val standing = simulated.standing) {
            is AttendanceStanding.Safe -> standing.canSkipUnits
            else -> 0L
        }
        val recoveryNeeded = when (val standing = simulated.standing) {
            is AttendanceStanding.MustAttend -> standing.mustAttendUnits
            else -> 0L
        }
        val isPossibleToRecover = simulated.standing !is AttendanceStanding.ImpossibleToRecover

        return WhatIfSimulationResult(
            current = current,
            simulated = simulated,
            attendClasses = attendClasses,
            skipClasses = skipClasses,
            unitsPerClass = unitsPerClass,
            deltaHundredths = deltaHundredths,
            deltaFormatted = formatDelta(deltaHundredths),
            bufferRemainingUnits = bufferRemaining,
            recoveryNeededUnits = recoveryNeeded,
            isPossibleToRecover = isPossibleToRecover,
        )
    }

    /**
     * Convenience entry point that computes [current] directly from [baselines] and [records]
     * under [excusedPolicy] and [targetPercent] before applying the simulated attend/skip deltas.
     */
    fun simulateFromRecords(
        baselines: List<SubjectBaseline>,
        records: List<AttendanceRecord>,
        excusedPolicy: ExcusedPolicy,
        targetPercent: Int,
        attendClasses: Int = 0,
        skipClasses: Int = 0,
        unitsPerClass: Int = 1,
    ): WhatIfSimulationResult {
        val current = AttendanceCalculator.calculate(
            baselines = baselines,
            records = records,
            excusedPolicy = excusedPolicy,
            targetPercent = targetPercent,
        )
        return simulate(
            current = current,
            attendClasses = attendClasses,
            skipClasses = skipClasses,
            unitsPerClass = unitsPerClass,
        )
    }

    /** Formats a signed percentage delta in hundredths (e.g. `+420` -> `"+4.2%"`, `0` -> `"0.0%"`). */
    fun formatDelta(deltaHundredths: Int?): String {
        if (deltaHundredths == null) return "—"
        if (deltaHundredths == 0) return "0.0%"
        val sign = if (deltaHundredths > 0) "+" else "-"
        val tenths = abs(deltaHundredths) / 10
        val whole = tenths / 10
        val frac = tenths % 10
        return "$sign$whole.$frac%"
    }
}
