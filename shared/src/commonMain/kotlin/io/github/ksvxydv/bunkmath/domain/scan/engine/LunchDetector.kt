package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord

/** Bounds of a candidate data column used during lunch detection. */
data class ColumnSpan(
    val index: Int, // 1-based data column index
    val x0: Double,
    val x1: Double,
) {
    val width: Double get() = (x1 - x0).coerceAtLeast(0.0)
    val midX: Double get() = (x0 + x1) / 2.0
}

/**
 * Pure-Kotlin geometry-driven lunch column detector.
 *
 * Never hardcodes lunch hours (handles `12:00-13:00`, `13:00-14:00`, or any swapped column).
 * Detection priority:
 * 1. Interior column with **no horizontal day-row separators crossing its midpoint** between
 *    `headerBottom` and `tableBottom` (breaking ties by vertical lunch/break text or narrow width).
 * 2. Fallback when horizontal rules are absent/incomplete: interior column containing lunch/break
 *    text (including split/vertical letters like `"nch Bre ak"`) or significantly narrower width
 *    with zero course-code tokens.
 */
object LunchDetector {

    private val LUNCH_TEXT_KEYWORDS = listOf("lunch", "recess", "break")
    private val COURSE_CODE_HINT = Regex("""[A-Z]{2,4}\d{4,5}""")

    /**
     * Returns the 1-based [ColumnSpan.index] of the lunch column, or `null` when no column
     * matches lunch geometry or vertical text signals.
     */
    fun detectLunchColumnIndex(
        columns: List<ColumnSpan>,
        horizontalSegments: List<GeoSegment>,
        headerBottom: Double,
        tableBottom: Double,
        bodyWords: List<GeoWord>,
        hasReliableRules: Boolean,
    ): Int? {
        if (columns.size < 3) return null

        val interiorColumns = columns.subList(1, columns.size - 1)
        val widths = columns.map { it.width }.sorted()
        val medianWidth = widths[widths.size / 2].coerceAtLeast(1.0)

        // Precompute interior horizontal row divider segments strictly inside the body.
        val topCheck = headerBottom + 5.0
        val bottomCheck = tableBottom - 5.0
        val interiorHRules = horizontalSegments.map { it.normalized() }.filter { seg ->
            seg.cyOrY() in topCheck..bottomCheck && seg.dx >= 15.0
        }

        // Only evaluate rule-crossing when we actually have at least 2 distinct interior row dividers.
        val ruleYs = GridBuilder.snapValues(interiorHRules.map { it.cyOrY() }, tolerance = 3.5)
        val canUseRuleAbsence = hasReliableRules && ruleYs.size >= 2

        if (canUseRuleAbsence) {
            val uncrossed = interiorColumns.filter { col ->
                val mid = col.midX
                interiorHRules.none { seg ->
                    seg.x0 <= mid && mid <= seg.x1
                }
            }
            if (uncrossed.size == 1) {
                return uncrossed.single().index
            }
            if (uncrossed.size > 1) {
                // Disambiguate using lunch/break text, then absence of course codes, then narrowest width.
                return uncrossed
                    .sortedWith(
                        compareByDescending<ColumnSpan> { hasLunchText(it, bodyWords) }
                            .thenByDescending { !hasCourseCodeText(it, bodyWords) }
                            .thenBy { it.width },
                    )
                    .first()
                    .index
            }
        }

        // Also inspect header words for explicit "LUNCH"/"BREAK"/"RECESS" labels (handles 30m/1h/2h breaks).
        val textHits = interiorColumns.filter { col ->
            hasLunchText(col, bodyWords) && !hasCourseCodeText(col, bodyWords)
        }
        if (textHits.isNotEmpty()) {
            return textHits.minByOrNull { it.width }?.index
        }

        val narrowNoCourses = interiorColumns.filter { col ->
            col.width < medianWidth * 0.72 &&
                !hasCourseCodeText(col, bodyWords) &&
                !hasSubstantialBodyText(col, bodyWords)
        }
        if (narrowNoCourses.size == 1) {
            return narrowNoCourses.single().index
        }

        return null
    }

    private fun hasSubstantialBodyText(col: ColumnSpan, bodyWords: List<GeoWord>): Boolean {
        val count = bodyWords.count { w -> w.cx >= col.x0 && w.cx < col.x1 && w.text.isNotBlank() }
        return count >= 3
    }

    private fun hasLunchText(col: ColumnSpan, bodyWords: List<GeoWord>): Boolean {
        val letters = bodyWords
            .filter { it.cx >= col.x0 && it.cx < col.x1 }
            .sortedWith(compareBy({ it.y0 }, { it.x0 }))
            .joinToString("") { it.text }
            .lowercase()
            .filter { it.isLetter() }
        return LUNCH_TEXT_KEYWORDS.any { letters.contains(it) }
    }

    private fun hasCourseCodeText(col: ColumnSpan, bodyWords: List<GeoWord>): Boolean =
        bodyWords.any { w ->
            w.cx >= col.x0 && w.cx < col.x1 && COURSE_CODE_HINT.containsMatchIn(w.text.uppercase())
        }

    private fun GeoSegment.cyOrY(): Double = (y0 + y1) / 2.0
}
