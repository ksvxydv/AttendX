package io.github.ksvxydv.bunkmath.domain.scan.geometry

import kotlin.math.abs

/**
 * Pure-Kotlin positioned word extracted from a vector PDF page (or OCR layer).
 *
 * Uses top-down PDF point coordinates (`x0 <= x1`, `y0 <= y1`, origin at page top-left),
 * matching the exported fixture geometry (`page_1..7.json`) and future Phase 5 PDF adapters.
 */
data class GeoWord(
    val text: String,
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
) {
    /** Horizontal center coordinate in points. */
    val cx: Double get() = (x0 + x1) / 2.0

    /** Vertical center coordinate in points. */
    val cy: Double get() = (y0 + y1) / 2.0

    /** Bounding box width in points. */
    val width: Double get() = (x1 - x0).coerceAtLeast(0.0)

    /** Bounding box height in points. */
    val height: Double get() = (y1 - y0).coerceAtLeast(0.0)
}

/**
 * Pure-Kotlin vector ruling segment in top-down PDF point coordinates.
 */
data class GeoSegment(
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
) {
    /** Returns the normalized segment with `x0 <= x1` and `y0 <= y1`. */
    fun normalized(): GeoSegment = GeoSegment(
        x0 = minOf(x0, x1),
        y0 = minOf(y0, y1),
        x1 = maxOf(x0, x1),
        y1 = maxOf(y0, y1),
    )

    /** Horizontal span of the segment in points. */
    val dx: Double get() = abs(x1 - x0)

    /** Vertical span of the segment in points. */
    val dy: Double get() = abs(y1 - y0)

    /** Length along the dominant axis in points. */
    val length: Double get() = maxOf(dx, dy)

    /** True when the segment is vertical within [axisTolerance] points. */
    fun isVertical(axisTolerance: Double = 1.0): Boolean = dx <= axisTolerance && dy >= axisTolerance

    /** True when the segment is horizontal within [axisTolerance] points. */
    fun isHorizontal(axisTolerance: Double = 1.0): Boolean = dy <= axisTolerance && dx >= axisTolerance
}

/**
 * Immutable page-level geometry input contract for the deterministic timetable parsing engine.
 *
 * Phase 5's PdfBox-Android adapter produces this contract directly so the core engine remains
 * 100% pure Kotlin and library-agnostic.
 */
data class PageGeometry(
    val pageNumber: Int,
    val width: Double,
    val height: Double,
    val words: List<GeoWord>,
    val segments: List<GeoSegment>,
)
