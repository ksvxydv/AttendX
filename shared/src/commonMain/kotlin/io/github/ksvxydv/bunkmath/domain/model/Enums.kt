package io.github.ksvxydv.bunkmath.domain.model

/**
 * Class delivery type with its default attendance count weight.
 * Lecture, Tutorial, and Practical each default to 1 class.
 */
enum class ComponentType(val defaultUnits: Int) {
    LECTURE(defaultUnits = 1),
    TUTORIAL(defaultUnits = 1),
    LAB(defaultUnits = 1),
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
