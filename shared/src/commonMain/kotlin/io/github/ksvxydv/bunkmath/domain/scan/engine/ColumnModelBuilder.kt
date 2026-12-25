package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord

/** Result of constructing column geometry, time ranges, and lunch classification. */
data class BuiltColumns(
    val dayColumnX0: Double,
    val dayColumnX1: Double,
    val columns: List<ColumnModel>,
    val warnings: List<ScanWarning>,
    val usedRulelessFallback: Boolean,
)

/**
 * Builds [ColumnModel] definitions from vertical header-spanning ruling lines, with a rule-less
 * fallback that clusters header time-token X-positions and flags the table [Confidence.AMBER]
 * ([ScanFlag.NO_RULING_LINES_FALLBACK]).
 */
object ColumnModelBuilder {

    private val TIME_START_TOKEN = Regex("""^\d{1,2}:\d{2}""")
    private val DASH_ONLY_TOKEN = Regex("""^[–—−-]+$""")

    fun build(
        headerWords: List<GeoWord>,
        bodyWords: List<GeoWord>,
        spanningVerticalXs: List<Double>,
        horizontalSegments: List<GeoSegment>,
        headerBottom: Double,
        tableBottom: Double,
        pageWidth: Double,
        dayWords: List<GeoWord> = emptyList(),
    ): BuiltColumns {
        val warnings = ArrayList<ScanWarning>()
        val hasEnoughVerticalRules = spanningVerticalXs.size >= 6

        val usedRulelessFallback: Boolean
        val dayX0: Double
        val dayX1: Double
        val spans: List<ColumnSpan>

        if (hasEnoughVerticalRules) {
            usedRulelessFallback = false
            dayX0 = spanningVerticalXs[0]
            dayX1 = spanningVerticalXs[1]
            spans = (1 until spanningVerticalXs.size - 1).map { i ->
                ColumnSpan(
                    index = i,
                    x0 = spanningVerticalXs[i],
                    x1 = spanningVerticalXs[i + 1],
                )
            }
        } else {
            usedRulelessFallback = true
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                    message = "Missing or incomplete vertical ruling lines; columns inferred from header time-token X clustering.",
                    severity = Confidence.AMBER,
                ),
            )
            val clustered = clusterHeaderTimeColumns(
                headerWords = headerWords,
                bodyWords = bodyWords,
                dayWords = dayWords,
                pageWidth = pageWidth,
            )
            dayX0 = clustered.first
            dayX1 = clustered.second
            spans = clustered.third
        }

        // Assign wrapped header fragments to columns by word center-X (with tiny outer slack on table edges).
        val rawHeaders = spans.mapIndexed { idx, span ->
            val leftBound = if (idx == 0) span.x0 - 2.0 else span.x0
            val rightBound = if (idx == spans.lastIndex) span.x1 + 4.0 else span.x1
            val cellHeaderWords = headerWords
                .filter { w -> w.cx >= leftBound && w.cx < rightBound }
                .sortedWith(compareBy({ (it.y0 / 4.0).toInt() }, { it.x0 }))
            val text = GridBuilder.joinWordsAsLines(cellHeaderWords, yTolerance = 4.5).joinToString(" ")
            span.index to text
        }

        // Detect lunch column BEFORE resolving header sequence so 2-hour/30-min lunch columns
        // with blank or "LUNCH" headers never shift post-lunch column times or trigger false HEADER_GAP.
        val lunchColIndex = LunchDetector.detectLunchColumnIndex(
            columns = spans,
            horizontalSegments = horizontalSegments,
            headerBottom = headerBottom,
            tableBottom = tableBottom,
            bodyWords = bodyWords,
            hasReliableRules = !usedRulelessFallback,
        )

        val lunchIndices = setOfNotNull(lunchColIndex)
        val (resolvedHeaders, seqWarnings) = HeaderTimeParser.resolveSequence(
            rawHeaders = rawHeaders,
            lunchColumnIndices = lunchIndices,
        )
        warnings.addAll(seqWarnings)

        val fallbackWarning = if (usedRulelessFallback) {
            listOf(
                ScanWarning(
                    flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                    message = "Column boundaries inferred without vertical ruling lines.",
                    severity = Confidence.AMBER,
                ),
            )
        } else {
            emptyList()
        }

        val models = spans.zip(resolvedHeaders).map { (span, header) ->
            val kind = if (span.index == lunchColIndex) ColumnKind.LUNCH else ColumnKind.SLOT
            ColumnModel(
                index = span.index,
                kind = kind,
                startTime = header.startTime,
                endTime = header.endTime,
                startTimeMinutes = header.startMinutes,
                endTimeMinutes = header.endMinutes,
                x0 = span.x0,
                x1 = span.x1,
                headerText = header.headerText,
                warnings = header.warnings + fallbackWarning,
            )
        }

        return BuiltColumns(
            dayColumnX0 = dayX0,
            dayColumnX1 = dayX1,
            columns = models,
            warnings = warnings,
            usedRulelessFallback = usedRulelessFallback,
        )
    }

    /**
     * Rule-less column inference: groups header words into column anchors starting at each
     * time-range start token (keeping split end-times like `14:00 – 15:00` or wrapped
     * `12:00-` / `13:00` attached to their own column), then splits adjacent anchors cleanly
     * while avoiding cutting through body words whenever possible.
     */
    private fun clusterHeaderTimeColumns(
        headerWords: List<GeoWord>,
        bodyWords: List<GeoWord>,
        dayWords: List<GeoWord>,
        pageWidth: Double,
    ): Triple<Double, Double, List<ColumnSpan>> {
        if (headerWords.isEmpty()) {
            return Triple(0.0, 60.0, emptyList())
        }

        // First sort by x0 (tie-break by y0 so wrapped lines at the same x0 stay together).
        val sortedByX = headerWords.sortedWith(compareBy({ it.x0 }, { it.y0 }))

        // Identify column anchor words: top-row time tokens that are NOT the end-time of a preceding open range.
        val minTopY = sortedByX.minOf { it.y0 }
        val topLineWords = sortedByX
            .filter { it.y0 <= minTopY + 7.0 }
            .sortedBy { it.x0 }

        val anchorStarts = mutableListOf<Double>()
        var expectEndTime = false
        for (word in topLineWords) {
            val t = word.text.trim()
            val hasTime = TIME_START_TOKEN.containsMatchIn(t)
            val isFullRange = t.contains("-") || t.contains("–") || t.contains("—")
            val isOpenRange = t.endsWith("-") || t.endsWith("–") || t.endsWith("—")
            val isLeadingDash = t.startsWith("-") || t.startsWith("–") || t.startsWith("—")
            val isDashOnly = DASH_ONLY_TOKEN.matches(t)

            when {
                isDashOnly -> {
                    expectEndTime = true
                }
                isLeadingDash && hasTime -> {
                    // Continuation end-time token like "-16:00" or "-17:00Hrs"
                    expectEndTime = false
                }
                expectEndTime && hasTime && !isFullRange -> {
                    // Continuation end-time token following standalone dash like "14:00 – 15:00"
                    expectEndTime = false
                }
                hasTime -> {
                    anchorStarts.add(word.x0)
                    expectEndTime = isOpenRange
                }
                else -> {
                    // e.g. "Hrs."
                    expectEndTime = false
                }
            }
        }

        // Fallback if topLineWords missed anchors (e.g. heavily jittered y0)
        if (anchorStarts.size < 4) {
            anchorStarts.clear()
            for (w in sortedByX) {
                if (TIME_START_TOKEN.containsMatchIn(w.text) && !w.text.startsWith("-")) {
                    if (anchorStarts.isEmpty() || w.x0 - anchorStarts.last() > 20.0) {
                        anchorStarts.add(w.x0)
                    }
                }
            }
        }

        val uniqueAnchors = anchorStarts.sorted()
        val firstAnchorX = uniqueAnchors.firstOrNull() ?: sortedByX.first().x0
        val dayX0 = (dayWords.minOfOrNull { it.x0 } ?: 0.0) - 4.0
        val dayMaxX = dayWords.maxOfOrNull { it.x1 } ?: (firstAnchorX - 4.0)
        val dayX1 = (minOf(firstAnchorX - 2.0, (dayMaxX + firstAnchorX) / 2.0)).coerceAtLeast(dayX0 + 10.0)

        // Compute left boundary of each column using the left-edge of the column header anchor
        // (slightly inset left by ~4pt since printed headers are left-padded inside their cells).
        val leftEdges = ArrayList<Double>(uniqueAnchors.size + 1)
        leftEdges.add(dayX1)
        for (i in 1 until uniqueAnchors.size) {
            val prevAnchor = uniqueAnchors[i - 1]
            val nextAnchor = uniqueAnchors[i]
            val naturalLeft = (nextAnchor - 4.5).coerceAtLeast(prevAnchor + 15.0)
            // Keep boundary strictly inside open whitespace if a body word straddles naturalLeft.
            val adjusted = nudgeOutOfBodyWords(
                proposedX = naturalLeft,
                minX = prevAnchor + 15.0,
                maxX = nextAnchor - 0.5,
                bodyWords = bodyWords,
            )
            leftEdges.add(adjusted)
        }
        val rightEdge = maxOf(
            pageWidth,
            headerWords.maxOf { it.x1 } + 10.0,
            bodyWords.maxOfOrNull { it.x1 }?.plus(10.0) ?: 0.0,
        )
        leftEdges.add(rightEdge)

        val spans = (0 until leftEdges.size - 1).map { i ->
            ColumnSpan(
                index = i + 1,
                x0 = leftEdges[i],
                x1 = leftEdges[i + 1],
            )
        }
        return Triple(dayX0, dayX1, spans)
    }

    private fun nudgeOutOfBodyWords(
        proposedX: Double,
        minX: Double,
        maxX: Double,
        bodyWords: List<GeoWord>,
    ): Double {
        val crossing = bodyWords.filter { w -> w.x0 < proposedX && w.x1 > proposedX }
        if (crossing.isEmpty()) return proposedX
        val candidateLeft = crossing.minOf { it.x0 } - 1.0
        if (candidateLeft >= minX && candidateLeft <= maxX) {
            val stillCrossing = bodyWords.any { w -> w.x0 < candidateLeft && w.x1 > candidateLeft }
            if (!stillCrossing) return candidateLeft
        }
        return proposedX
    }
}
