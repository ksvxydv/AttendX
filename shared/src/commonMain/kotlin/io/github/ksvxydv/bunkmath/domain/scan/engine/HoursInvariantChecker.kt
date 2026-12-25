package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning

/** Validation output from [HoursInvariantChecker]. */
data class ValidationOutcome(
    val blocks: List<PositionedBlock>,
    val warnings: List<ScanWarning>,
    val hoursMismatchMessages: List<String>,
    val legendMismatchCount: Int,
)

/**
 * Validates parsed hourly blocks against the coordinate-parsed legend WITHOUT ever inventing,
 * deleting, or shifting class slots.
 *
 * Checks:
 * (a) Cell instructor vs. legend `(course, section)` instructor -> marks offending block
 *     [ScanFlag.LEGEND_MISMATCH] (`RED`).
 * (b) Counted weekly hourly totals per `(section, course, type)` vs. legend `(nL, mP, kT)` ->
 *     emits structured [ScanFlag.HOURS_MISMATCH] warnings.
 */
object HoursInvariantChecker {

    fun validate(
        blocks: List<PositionedBlock>,
        legend: ParsedLegend,
    ): ValidationOutcome {
        val warnings = mutableListOf<ScanWarning>()
        val hoursMismatchMessages = mutableListOf<String>()
        var legendMismatchCount = 0

        // (a) Instructor vs. legend (course, section) check.
        val validatedBlocks = blocks.map { pos ->
            val b = pos.block
            if (b.courseCode.isBlank()) return@map pos
            val legendCourse = legend.courses[b.courseCode]
            val sec = b.section
            val cellInst = b.instructor
            val expectedInst = if (legendCourse != null && sec != null) {
                legendCourse.instructorBySection[sec]
            } else {
                null
            }

            if (expectedInst != null && cellInst != null && !expectedInst.equals(cellInst, ignoreCase = true)) {
                legendMismatchCount++
                val warn = ScanWarning(
                    flag = ScanFlag.LEGEND_MISMATCH,
                    message = "LEGEND_MISMATCH ${pos.cellRef} ${b.courseCode} ($sec): cell instructor '$cellInst' vs legend '$expectedInst'",
                    severity = Confidence.RED,
                    cellRef = pos.cellRef,
                )
                warnings.add(warn)
                pos.copy(
                    block = b.copy(
                        flags = b.flags + ScanFlag.LEGEND_MISMATCH,
                        confidence = Confidence.RED,
                    ),
                )
            } else {
                pos
            }
        }

        // (b) Counted weekly hourly totals per (section, course, type) vs. legend targets.
        // Sum actual duration hour-blocks so both hourly and merged multi-hour slots validate identically.
        val counted = LinkedHashMap<Triple<String?, String, ComponentType>, Int>()
        for (pos in validatedBlocks) {
            if (pos.block.courseCode.isBlank()) continue
            val type = pos.block.componentType ?: continue
            val key = Triple(pos.block.section, pos.block.courseCode, type)
            val startMinutes = TimetableImportMapper.parseTimeToMinutes(pos.startTime, allow2400 = false)
            val endMinutes = TimetableImportMapper.parseTimeToMinutes(pos.endTime, allow2400 = true)
            val hourBlocks = if (startMinutes != null && endMinutes != null && endMinutes > startMinutes) {
                maxOf(1, (endMinutes - startMinutes) / 60)
            } else {
                1
            }
            counted[key] = (counted[key] ?: 0) + hourBlocks
        }

        for ((key, countedHours) in counted) {
            val (section, courseCode, type) = key
            val legendHours = legend.courses[courseCode]?.hoursByType?.get(type) ?: continue
            if (countedHours != legendHours) {
                val typeCode = when (type) {
                    ComponentType.LECTURE -> "L"
                    ComponentType.TUTORIAL -> "T"
                    ComponentType.LAB -> "P"
                }
                val prefix = section?.let { "$it " } ?: ""
                val msg = "$prefix$courseCode($typeCode): counted ${countedHours}h vs legend $legendHours"
                hoursMismatchMessages.add(msg)
                warnings.add(
                    ScanWarning(
                        flag = ScanFlag.HOURS_MISMATCH,
                        message = msg,
                        severity = Confidence.AMBER,
                    ),
                )
            }
        }

        return ValidationOutcome(
            blocks = validatedBlocks,
            warnings = warnings,
            hoursMismatchMessages = hoursMismatchMessages,
            legendMismatchCount = legendMismatchCount,
        )
    }
}
