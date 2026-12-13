package io.github.ksvxydv.attendx.domain.model

/**
 * Class delivery type with its default attendance weight in units.
 * Lectures and Tutorials carry 1 unit; Labs carry 2 units.
 */
enum class ComponentType(val defaultUnits: Int) {
    LECTURE(defaultUnits = 1),
    TUTORIAL(defaultUnits = 1),
    LAB(defaultUnits = 2),
}

/**
 * Persisted attendance status for a class occurrence.
 * `UNMARKED` is intentionally absent so un-marked slots are never stored.
 */
enum class AttendanceStatus {
    PRESENT,
    ABSENT,
    CANCELLED,
    EXCUSED,
}

/**
 * Semester-level policy controlling how `EXCUSED` records affect attendance math.
 */
enum class ExcusedPolicy {
    COUNT_AS_PRESENT,
    COUNT_AS_ABSENT,
    EXCLUDE,
}
