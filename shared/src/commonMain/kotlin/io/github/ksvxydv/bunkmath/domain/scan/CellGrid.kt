package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType

/** Course legend row parsed from the timetable chart legend/key block. */
data class LegendCourseEntry(
    val courseCode: String,
    val name: String? = null,
    val hoursByType: Map<ComponentType, Int> = emptyMap(),
    val instructorBySection: Map<String, String> = emptyMap(),
)

/** Single grid cell in a timetable day row with page-normalized bounds and parsed blocks. */
data class CellEntry(
    val dayOfWeek: Int,
    val dayLabel: String,
    val columnIndex: Int,
    val cellRef: String,
    val page: Int,
    val bbox: NormalizedBBox? = null,
    val rawText: String = "",
    val lines: List<String> = emptyList(),
    val blocks: List<ParsedBlock> = emptyList(),
)

/** Single day row in the normalized timetable grid. */
data class DayRow(
    val dayOfWeek: Int,
    val dayLabel: String,
    val page: Int,
    val y0: Double,
    val y1: Double,
    val cells: List<CellEntry>,
)

/**
 * Page-normalized timetable table geometry, day rows, per-cell text/blocks, and legend/faculty maps
 * shared across vector PDF and image-OCR pipelines.
 */
data class CellGrid(
    val pageCount: Int,
    val columns: List<ColumnModel>,
    val rows: List<DayRow>,
    val facultyByInitials: Map<String, String> = emptyMap(),
    val legendByCourse: Map<String, LegendCourseEntry> = emptyMap(),
    val headerWarnings: List<ScanWarning> = emptyList(),
)
