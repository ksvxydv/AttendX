package io.github.ksvxydv.bunkmath.domain.scan

/**
 * Page-normalized bounding box in `[0f, 1f]` coordinates relative to page width and height.
 */
data class NormalizedBBox(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
)

/**
 * Exact source location and verbatim text for a parsed block or draft slot, enabling
 * source-cell highlighting and user auditability in Review.
 */
data class Provenance(
    val page: Int,
    val cellRef: String,
    val bbox: NormalizedBBox? = null,
    val rawText: String = "",
)
