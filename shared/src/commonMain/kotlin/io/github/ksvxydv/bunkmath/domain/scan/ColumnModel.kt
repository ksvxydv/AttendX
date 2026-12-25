package io.github.ksvxydv.bunkmath.domain.scan

/** Semantic role of a timetable table column. */
enum class ColumnKind {
    SLOT,
    LUNCH,
}

/**
 * Detected column geometry and resolved time span for a timetable grid column.
 */
data class ColumnModel(
    val index: Int,
    val kind: ColumnKind,
    val startTime: String = "",
    val endTime: String = "",
    val startTimeMinutes: Int? = null,
    val endTimeMinutes: Int? = null,
    val x0: Double,
    val x1: Double,
    val headerText: String,
    val warnings: List<ScanWarning> = emptyList(),
)
