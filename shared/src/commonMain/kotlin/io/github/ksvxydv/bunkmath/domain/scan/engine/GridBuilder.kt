package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import kotlin.math.abs

/** Vertical band enclosing a timetable's column header row. */
data class HeaderBand(
    val y0: Double,
    val y1: Double,
    val words: List<GeoWord>,
)

/** A horizontal row band inside a table or continuation page. */
data class RawRowBand(
    val y0: Double,
    val y1: Double,
    val dayOfWeek: Int?,
    val dayLabel: String?,
)

/** Extracted geometry for a single timetable main page. */
data class RawMainTable(
    val page: PageGeometryRef,
    val headerBand: HeaderBand,
    val topLine: Double,
    val tableBottom: Double,
    val builtColumns: BuiltColumns,
    val rows: List<RawRowBand>,
    val bodyWords: List<GeoWord>,
    val legendRegion: LegendRegion?,
)

/** Lightweight wrapper holding the original page geometry and its filtered axis-aligned rules. */
data class PageGeometryRef(
    val pageNumber: Int,
    val width: Double,
    val height: Double,
    val words: List<GeoWord>,
    val segments: List<GeoSegment>,
    val verticalSegments: List<GeoSegment>,
    val horizontalSegments: List<GeoSegment>,
)

/** Extracted continuation table band and optional legend region below it. */
data class RawContinuationPage(
    val page: PageGeometryRef,
    val topLine: Double,
    val tableBottom: Double,
    val rows: List<RawRowBand>,
    val legendRegion: LegendRegion?,
)

/** Non-table legend/faculty region belonging to a chart. */
data class LegendRegion(
    val pageNumber: Int,
    val words: List<GeoWord>,
    val verticalSegments: List<GeoSegment>,
    val horizontalSegments: List<GeoSegment>,
)

/** Multi-page partition for a single timetable chart. */
data class ChartPartition(
    val mainTable: RawMainTable,
    val continuations: List<RawContinuationPage>,
    val legendRegions: List<LegendRegion>,
)

/**
 * Pure-Kotlin geometry builder that filters/snaps axis-aligned ruling lines, groups words into
 * reading-order lines, locates header bands and day rows dynamically, and partitions multi-page
 * documents into charts, continuation pages, and legend regions.
 */
object GridBuilder {

    const val DEFAULT_SNAP_TOLERANCE: Double = 2.0
    const val DEFAULT_CONTINUATION_ALIGN_TOLERANCE: Double = 3.0
    private const val MIN_SEGMENT_LENGTH: Double = 15.0
    private const val AXIS_TOLERANCE: Double = 3.5
    private const val MIN_HEADER_TIME_TOKENS: Int = 6

    private val TIME_TOKEN_REGEX = Regex("""\d{1,2}:\d{2}""")

    private val DAY_PREFIXES = listOf(
        "mon" to (1 to "mon"),
        "tue" to (2 to "tue"),
        "wed" to (3 to "wed"),
        "thu" to (4 to "thu"),
        "fri" to (5 to "fri"),
        "sat" to (6 to "sat"),
        "sun" to (7 to "sun"),
    )

    /**
     * Clusters sorted numeric coordinates within [tolerance] points and returns each cluster mean.
     */
    fun snapValues(values: List<Double>, tolerance: Double = DEFAULT_SNAP_TOLERANCE): List<Double> {
        if (values.isEmpty()) return emptyList()
        val sorted = values.sorted()
        val clusters = mutableListOf<MutableList<Double>>()
        for (v in sorted) {
            val last = clusters.lastOrNull()
            if (last == null || v - last.last() > tolerance) {
                clusters.add(mutableListOf(v))
            } else {
                last.add(v)
            }
        }
        return clusters.map { cluster -> cluster.sum() / cluster.size }
    }

    /**
     * Groups [words] into reading-order horizontal lines sharing vertical baseline within [yTolerance].
     */
    fun groupWordsIntoLines(words: List<GeoWord>, yTolerance: Double = 4.0): List<List<GeoWord>> {
        if (words.isEmpty()) return emptyList()
        val sorted = words.sortedWith(compareBy({ it.y0 }, { it.x0 }))
        val lines = mutableListOf<MutableList<GeoWord>>()
        for (word in sorted) {
            val lastLine = lines.lastOrNull()
            if (lastLine == null || abs(word.y0 - lastLine.first().y0) > yTolerance) {
                lines.add(mutableListOf(word))
            } else {
                lastLine.add(word)
            }
        }
        return lines.map { line -> line.sortedBy { it.x0 } }
    }

    /** Joins [words] into reading-order line strings separated by single spaces. */
    fun joinWordsAsLines(words: List<GeoWord>, yTolerance: Double = 4.0): List<String> =
        groupWordsIntoLines(words, yTolerance)
            .map { line ->
                line.joinToString(" ") { it.text.trim() }
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            }
            .filter { it.isNotEmpty() }

    /**
     * Detects a day-of-week `(dayOfWeek 1..7, lowercase 3-letter label)` by concatenating letters
     * in the day column (so wrapped `"Wednesda\ny"` resolves cleanly to `3 to "wed"`).
     */
    fun detectDayLabel(dayColumnWords: List<GeoWord>): Pair<Int, String>? {
        val letters = dayColumnWords
            .sortedWith(compareBy({ (it.y0 / 4.0).toInt() }, { it.x0 }))
            .joinToString("") { it.text }
            .filter { it.isLetter() }
            .lowercase()
        if (letters.length < 3) return null
        return DAY_PREFIXES.firstOrNull { (prefix, _) -> letters.startsWith(prefix) }?.second
    }

    /** Wraps raw page geometry with normalized, axis-aligned vertical and horizontal segments. */
    fun preparePage(page: io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry): PageGeometryRef {
        val normalized = page.segments.map { it.normalized() }
        val vSegs = normalized.filter { seg ->
            seg.dx <= AXIS_TOLERANCE && seg.dy >= MIN_SEGMENT_LENGTH && seg.dx <= seg.dy * 0.15
        }
        val hSegs = normalized.filter { seg ->
            seg.dy <= AXIS_TOLERANCE && seg.dx >= MIN_SEGMENT_LENGTH && seg.dy <= seg.dx * 0.15
        }
        return PageGeometryRef(
            pageNumber = page.pageNumber,
            width = page.width,
            height = page.height,
            words = page.words,
            segments = normalized,
            verticalSegments = vSegs,
            horizontalSegments = hSegs,
        )
    }

    /**
     * Locates the table header band containing at least [MIN_HEADER_TIME_TOKENS] time tokens.
     * Uses horizontal rules enclosing the band when available; otherwise infers Y-bounds from the
     * time-token words themselves (allowing wrapped header lines like `12:00-` / `13:00` / `Hrs.`).
     */
    fun findHeaderBand(page: PageGeometryRef): HeaderBand? {
        val timeWords = page.words.filter { TIME_TOKEN_REGEX.containsMatchIn(it.text) }
        if (timeWords.size < MIN_HEADER_TIME_TOKENS) return null

        // Group time words into horizontal bands within 18pt so wrapped start/end times join one header.
        val bands = mutableListOf<MutableList<GeoWord>>()
        for (w in timeWords.sortedBy { it.cy }) {
            val last = bands.lastOrNull()
            if (last == null || w.cy - last.first().cy > 18.0) {
                bands.add(mutableListOf(w))
            } else {
                last.add(w)
            }
        }
        val bestBand = bands.maxByOrNull { it.size } ?: return null
        if (bestBand.size < MIN_HEADER_TIME_TOKENS) return null

        val rawMinY = bestBand.minOf { it.y0 }
        val rawMaxY = bestBand.maxOf { it.y1 }

        // Look for long horizontal rules bracketing the header band.
        val wideHRules = snapValues(
            page.horizontalSegments
                .filter { it.dx >= page.width * 0.5 }
                .map { (it.y0 + it.y1) / 2.0 },
            tolerance = 3.2,
        )

        val topRule = wideHRules.lastOrNull { it <= rawMinY + 5.0 && rawMinY - it <= 12.0 }
        val bottomRule = wideHRules.firstOrNull { it >= rawMaxY - 4.0 && it - rawMaxY <= 24.0 }

        val bandY0 = topRule ?: (rawMinY - 2.0)
        val bandY1 = bottomRule ?: (rawMaxY + 14.0)

        val headerWords = page.words.filter { w -> w.cy >= bandY0 - 1.0 && w.cy <= bandY1 + 1.0 }
        return HeaderBand(y0 = bandY0, y1 = bandY1, words = headerWords)
    }

    /**
     * Partitions a multi-page document into [ChartPartition] entries:
     * - A page with a time-slot header band starts a new chart.
     * - A page without a time header whose top vertical rules align within [alignTolerance] points
     *   of the preceding chart's column edges is a continuation page.
     * - Trailing non-table regions below each table's `tableBottom` and on legend-only pages feed
     *   [LegendParser].
     */
    fun partitionDocument(
        pages: List<io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry>,
        alignTolerance: Double = DEFAULT_CONTINUATION_ALIGN_TOLERANCE,
    ): List<ChartPartition> {
        val charts = mutableListOf<MutableChartBuilder>()

        for (rawPage in pages) {
            val page = preparePage(rawPage)
            val header = findHeaderBand(page)

            if (header != null) {
                val mainTable = buildMainTable(page, header)
                val builder = MutableChartBuilder(mainTable)
                mainTable.legendRegion?.let { builder.legendRegions.add(it) }
                charts.add(builder)
            } else if (charts.isNotEmpty()) {
                val current = charts.last()
                val continuation = tryBuildContinuationPage(
                    page = page,
                    chartColumns = current.mainTable.builtColumns,
                    alignTolerance = alignTolerance,
                )
                if (continuation != null) {
                    current.continuations.add(continuation)
                    continuation.legendRegion?.let { current.legendRegions.add(it) }
                } else {
                    // Trailing legend-only page belonging to the current chart.
                    val region = buildLegendRegion(
                        page = page,
                        yStart = 0.0,
                        yEnd = page.height,
                        ignoreTopTitleBanner = true,
                    )
                    if (region != null) {
                        current.legendRegions.add(region)
                    }
                }
            }
        }

        return charts.map { ChartPartition(it.mainTable, it.continuations, it.legendRegions) }
    }

    private class MutableChartBuilder(
        val mainTable: RawMainTable,
        val continuations: MutableList<RawContinuationPage> = mutableListOf(),
        val legendRegions: MutableList<LegendRegion> = mutableListOf(),
    )

    private fun buildMainTable(page: PageGeometryRef, header: HeaderBand): RawMainTable {
        val headerMidY = (header.y0 + header.y1) / 2.0

        // Vertical rules that overlap the header band and span meaningfully down the table.
        val headerVSegs = page.verticalSegments.filter { seg ->
            seg.y0 <= headerMidY + 8.0 && seg.y1 >= header.y1 + 20.0
        }
        val maxSpan = headerVSegs.maxOfOrNull { it.dy } ?: 0.0
        val spanningVSegs = headerVSegs.filter { it.dy >= maxSpan * 0.6 }
        val spanningXs = snapValues(spanningVSegs.map { (it.x0 + it.x1) / 2.0 }, tolerance = 2.5)

        val topLine: Double
        val tableBottom: Double
        if (spanningVSegs.size >= 6) {
            topLine = minOf(header.y0, spanningVSegs.minOf { it.y0 })
            tableBottom = spanningVSegs.maxOf { it.y1 }
        } else {
            // Rule-less fallback: infer vertical extent from horizontal rules or day-label words.
            val dayWords = page.words.filter { w ->
                w.y0 >= header.y1 - 2.0 && w.x0 < page.width * 0.15 &&
                    detectDayLabel(listOf(w)) != null
            }
            topLine = header.y0
            val wideHRules = snapValues(
                page.horizontalSegments
                    .filter { it.dx >= page.width * 0.45 && (it.y0 + it.y1) / 2.0 > header.y1 + 10.0 }
                    .map { (it.y0 + it.y1) / 2.0 },
                tolerance = 3.2,
            )
            tableBottom = wideHRules.maxOrNull()
                ?: dayWords.maxOfOrNull { it.y1 + 48.0 }
                ?: page.height
        }

        val bodyWords = page.words.filter { w -> w.cy > header.y1 && w.cy <= tableBottom + 1.0 }
        val dayWordHints = bodyWords.filter { w -> w.x0 < page.width * 0.15 }

        val builtColumns = ColumnModelBuilder.build(
            headerWords = header.words,
            bodyWords = bodyWords,
            spanningVerticalXs = spanningXs,
            horizontalSegments = page.horizontalSegments,
            headerBottom = header.y1,
            tableBottom = tableBottom,
            pageWidth = page.width,
            dayWords = dayWordHints,
        )

        val rows = buildRowBands(
            page = page,
            dayX0 = builtColumns.dayColumnX0,
            dayX1 = builtColumns.dayColumnX1,
            bodyTop = header.y1,
            bodyBottom = tableBottom,
            requireDayLabel = false,
            fallbackToDayWords = builtColumns.usedRulelessFallback,
        )

        val legendRegion = buildLegendRegion(
            page = page,
            yStart = tableBottom + 3.0,
            yEnd = page.height,
            ignoreTopTitleBanner = false,
        )

        return RawMainTable(
            page = page,
            headerBand = header,
            topLine = topLine,
            tableBottom = tableBottom,
            builtColumns = builtColumns,
            rows = rows,
            bodyWords = bodyWords,
            legendRegion = legendRegion,
        )
    }

    private fun tryBuildContinuationPage(
        page: PageGeometryRef,
        chartColumns: BuiltColumns,
        alignTolerance: Double,
    ): RawContinuationPage? {
        val expectedEdges = buildList {
            add(chartColumns.dayColumnX0)
            add(chartColumns.dayColumnX1)
            chartColumns.columns.forEach { add(it.x1) }
        }
        if (expectedEdges.size < 4) return null

        // Candidate continuation rules live near the top of the page (upper 45%).
        val topVSegs = page.verticalSegments.filter { seg -> seg.y0 <= page.height * 0.35 }
        if (topVSegs.isEmpty()) return null

        // Group topVSegs by matching y0 cluster so a legend table below doesn't merge into the continuation block.
        val topYAnchor = topVSegs.minOf { it.y0 }
        val alignedVSegs = topVSegs.filter { seg ->
            abs(seg.y0 - topYAnchor) <= 6.0 &&
                expectedEdges.any { edge -> abs(((seg.x0 + seg.x1) / 2.0) - edge) <= alignTolerance + 1e-6 }
        }

        val matchedEdgeCount = expectedEdges.count { edge ->
            alignedVSegs.any { seg -> abs(((seg.x0 + seg.x1) / 2.0) - edge) <= alignTolerance + 1e-6 }
        }

        // Require at least 60% of column edges (and >= 6 edges) to align within alignTolerance.
        if (matchedEdgeCount < 6 || matchedEdgeCount < expectedEdges.size * 0.6) return null

        val topLine = alignedVSegs.minOf { it.y0 }
        val tableBottom = alignedVSegs.maxOf { it.y1 }

        val rows = buildRowBands(
            page = page,
            dayX0 = chartColumns.dayColumnX0,
            dayX1 = chartColumns.dayColumnX1,
            bodyTop = topLine,
            bodyBottom = tableBottom,
            requireDayLabel = false,
            fallbackToDayWords = false,
        )

        val legendRegion = buildLegendRegion(
            page = page,
            yStart = tableBottom + 3.0,
            yEnd = page.height,
            ignoreTopTitleBanner = false,
        )

        return RawContinuationPage(
            page = page,
            topLine = topLine,
            tableBottom = tableBottom,
            rows = rows,
            legendRegion = legendRegion,
        )
    }

    private fun buildRowBands(
        page: PageGeometryRef,
        dayX0: Double,
        dayX1: Double,
        bodyTop: Double,
        bodyBottom: Double,
        requireDayLabel: Boolean,
        fallbackToDayWords: Boolean,
    ): List<RawRowBand> {
        val dayMidX = (dayX0 + dayX1) / 2.0

        // Horizontal rules spanning the left day column within [bodyTop .. bodyBottom].
        val dayHRuleYs = page.horizontalSegments
            .filter { seg ->
                val y = (seg.y0 + seg.y1) / 2.0
                y >= bodyTop - 3.0 && y <= bodyBottom + 3.0 &&
                    seg.x0 <= dayMidX && seg.x1 >= dayX1 - 3.0
            }
            .map { (it.y0 + it.y1) / 2.0 }

        val snappedYs = snapValues(dayHRuleYs, tolerance = 3.2)

        val ys = if (snappedYs.size >= 2) {
            snappedYs
        } else if (fallbackToDayWords) {
            // Infer row bands directly from day-label Y positions when horizontal rules are absent.
            val dayWords = page.words
                .filter { w -> w.cy > bodyTop && w.cy <= bodyBottom + 2.0 && w.cx >= dayX0 - 4.0 && w.cx < dayX1 + 4.0 }
                .sortedBy { it.y0 }
            val anchors = mutableListOf<Double>()
            for (w in dayWords) {
                if (detectDayLabel(listOf(w)) != null) {
                    if (anchors.isEmpty() || w.y0 - anchors.last() > 15.0) {
                        anchors.add(w.y0 - 2.0)
                    }
                }
            }
            if (anchors.isEmpty()) emptyList() else anchors + (bodyBottom + 2.0)
        } else {
            listOf(bodyTop, bodyBottom)
        }

        if (ys.size < 2) return emptyList()

        val bands = mutableListOf<RawRowBand>()
        for (i in 0 until ys.size - 1) {
            val y0 = ys[i]
            val y1 = ys[i + 1]
            if (y1 - y0 < 6.0) continue

            val dayWords = page.words.filter { w ->
                w.cx >= dayX0 - 2.0 && w.cx <= dayX1 + 2.0 &&
                    w.cy >= y0 && w.cy < y1
            }
            val dayInfo = detectDayLabel(dayWords)
            if (requireDayLabel && dayInfo == null) continue

            bands.add(
                RawRowBand(
                    y0 = y0,
                    y1 = y1,
                    dayOfWeek = dayInfo?.first,
                    dayLabel = dayInfo?.second,
                ),
            )
        }
        return bands
    }

    private fun buildLegendRegion(
        page: PageGeometryRef,
        yStart: Double,
        yEnd: Double,
        ignoreTopTitleBanner: Boolean,
    ): LegendRegion? {
        var words = page.words.filter { w -> w.cy >= yStart && w.cy <= yEnd }
        if (ignoreTopTitleBanner) {
            // Skip page-header banners (e.g. university name / "Time Table [Odd Semester ...]")
            // by filtering out lines above the first horizontal rule or above the first course-code/faculty token.
            val courseLineY = words.firstOrNull {
                Regex("""^[A-Z]{2,4}\d{5}\b""").containsMatchIn(it.text)
            }?.y0
            if (courseLineY != null) {
                words = words.filter { it.y0 >= courseLineY - 6.0 }
            }
        }
        if (words.isEmpty()) return null
        val vSegs = page.verticalSegments.filter { it.y1 >= yStart && it.y0 <= yEnd }
        val hSegs = page.horizontalSegments.filter { it.y1 >= yStart && it.y0 <= yEnd }
        return LegendRegion(
            pageNumber = page.pageNumber,
            words = words,
            verticalSegments = vSegs,
            horizontalSegments = hSegs,
        )
    }
}
