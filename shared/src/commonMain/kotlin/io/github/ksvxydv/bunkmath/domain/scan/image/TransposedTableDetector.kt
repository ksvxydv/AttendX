package io.github.ksvxydv.bunkmath.domain.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.CellGrid
import io.github.ksvxydv.bunkmath.domain.scan.ChartMetadata
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.engine.CellBlockParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.DocumentVocabulary
import io.github.ksvxydv.bunkmath.domain.scan.engine.GridBuilder
import io.github.ksvxydv.bunkmath.domain.scan.engine.HeaderTimeParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.ParsedLegend
import io.github.ksvxydv.bunkmath.domain.scan.engine.PositionedBlock
import io.github.ksvxydv.bunkmath.domain.scan.engine.RawBlockSegment
import io.github.ksvxydv.bunkmath.domain.scan.engine.RawCellDraft
import io.github.ksvxydv.bunkmath.domain.scan.engine.SlotAssembler
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import kotlin.math.abs

/**
 * Pure-Kotlin detector and parser for **transposed** timetables where Days of the Week appear
 * horizontally across the top header row and Time ranges appear vertically down the left column.
 *
 * Always caps emitted slots at [Confidence.AMBER] with [ScanFlag.NO_RULING_LINES_FALLBACK] so
 * transposed heuristic clustering is visibly reviewed before import.
 */
object TransposedTableDetector {

    private val TIME_TOKEN_REGEX = Regex("""\d{1,2}[:.]\d{2}""")

    /** Returns `true` when [page] appears to have Days across the top row and Times down the left column. */
    fun isTransposed(page: PageGeometry): Boolean {
        val dayHeaders = findTopDayColumns(page.words)
        if (dayHeaders.size < 3) return false
        val timeRows = findLeftTimeRows(page.words, maxTimeX = dayHeaders.first().second - 8.0)
        return timeRows.size >= 3
    }

    /**
     * Attempts to parse a transposed timetable [page] into a [ScanResult], returning `null` if
     * the page does not match a transposed Days-as-Columns layout.
     */
    fun tryParse(
        page: PageGeometry,
        legend: ParsedLegend = ParsedLegend(emptyMap(), emptyMap()),
        defaultLabUnits: Int = 1,
    ): ScanResult? {
        val dayHeaders = findTopDayColumns(page.words)
        if (dayHeaders.size < 3) return null
        val timeColumnRight = dayHeaders.first().second - 6.0
        val timeRows = findLeftTimeRows(page.words, maxTimeX = timeColumnRight)
        if (timeRows.size < 3) return null

        val headerBottomY = dayHeaders.maxOf { it.word.y1 } + 4.0

        // Compute X boundaries for each day column from midpoint between adjacent day headers.
        val dayColBounds = mutableListOf<Triple<Triple<Int, String, Double>, Double, Double>>()
        for (i in dayHeaders.indices) {
            val h = dayHeaders[i]
            val x0 = if (i == 0) timeColumnRight else (dayHeaders[i - 1].word.cx + h.word.cx) / 2.0
            val x1 = if (i == dayHeaders.lastIndex) page.width else (h.word.cx + dayHeaders[i + 1].word.cx) / 2.0
            dayColBounds.add(Triple(Triple(h.dayOfWeek, h.dayLabel, h.word.cx), x0, x1))
        }

        // Compute Y boundaries for each time row from midpoint between adjacent time rows.
        val rowBands = mutableListOf<Triple<Pair<Int, Int>, Double, Double>>()
        val rawTimeHeaders = timeRows.mapIndexed { idx, row -> (idx + 1) to row.text }
        val (resolvedTimes, timeWarnings) = HeaderTimeParser.resolveSequence(rawTimeHeaders)
        for (i in timeRows.indices) {
            val r = timeRows[i]
            val y0 = if (i == 0) maxOf(headerBottomY, r.y0 - 4.0) else (timeRows[i - 1].cy + r.cy) / 2.0
            val y1 = if (i == timeRows.lastIndex) page.height else (r.cy + timeRows[i + 1].cy) / 2.0
            val res = resolvedTimes[i]
            rowBands.add(Triple(res.startMinutes to res.endMinutes, y0, y1))
        }

        val allSegments = mutableListOf<RawBlockSegment>()
        data class CellCandidate(
            val dayOfWeek: Int,
            val dayLabel: String,
            val rowIdx: Int,
            val startTime: String,
            val endTime: String,
            val draft: RawCellDraft,
            val segments: List<RawBlockSegment>,
        )
        val candidates = mutableListOf<CellCandidate>()

        for ((dayInfo, x0, x1) in dayColBounds) {
            val (dayOfWeek, dayLabel, _) = dayInfo
            for ((rIdx, band) in rowBands.withIndex()) {
                val (range, y0, y1) = band
                val cellWords = page.words.filter { w ->
                    w.cx >= x0 && w.cx < x1 && w.cy >= y0 && w.cy < y1
                }
                if (cellWords.isEmpty()) continue
                val lines = GridBuilder.joinWordsAsLines(cellWords, yTolerance = 4.5)
                if (lines.isEmpty()) continue

                val (_, segs) = CellBlockParser.splitCellLinesIntoSegments(lines)
                val startStr = HeaderTimeParser.formatMinutes(range.first)
                val endStr = HeaderTimeParser.formatMinutes(range.second)
                val draft = RawCellDraft(
                    dayOfWeek = dayOfWeek,
                    dayLabel = dayLabel,
                    columnIndex = rIdx + 1,
                    cellRef = "$dayLabel/row${rIdx + 1}",
                    page = page.pageNumber,
                    pageWidth = page.width,
                    pageHeight = page.height,
                    x0 = x0,
                    y0 = y0,
                    x1 = x1,
                    y1 = y1,
                    lines = lines,
                    preBreakLineCount = lines.size,
                    continuationLines = emptyList(),
                )
                candidates.add(CellCandidate(dayOfWeek, dayLabel, rIdx + 1, startStr, endStr, draft, segs))
                allSegments.addAll(segs)
            }
        }

        val vocabulary = CellBlockParser.discoverVocabulary(allSegments, legend)
        val tableFlags = setOf(ScanFlag.NO_RULING_LINES_FALLBACK)
        val positioned = mutableListOf<PositionedBlock>()

        for (c in candidates) {
            if (c.segments.isNotEmpty()) {
                for (seg in c.segments) {
                    CellBlockParser.parseSegment(
                        segment = seg,
                        cell = c.draft,
                        startTime = c.startTime,
                        endTime = c.endTime,
                        vocabulary = vocabulary,
                        legend = legend,
                        tableFlags = tableFlags,
                    )?.let { positioned.add(it) }
                }
            } else {
                CellBlockParser.parseCodelessCell(
                    lines = c.draft.lines,
                    cell = c.draft,
                    startTime = c.startTime,
                    endTime = c.endTime,
                    legend = legend,
                    tableFlags = tableFlags,
                )?.let { positioned.add(it) }
            }
        }

        val columns = resolvedTimes.mapIndexed { i, h ->
            ColumnModel(
                index = i + 1,
                kind = ColumnKind.SLOT,
                startTime = h.startTime,
                endTime = h.endTime,
                startTimeMinutes = h.startMinutes,
                endTimeMinutes = h.endMinutes,
                x0 = 0.0,
                x1 = 0.0,
                headerText = h.headerText,
                warnings = h.warnings,
            )
        }
        val extraWarnings = timeWarnings + listOf(
            ScanWarning(
                flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                message = "Detected transposed timetable (days across top, times down left) — please verify.",
                severity = Confidence.AMBER,
            ),
        )
        val cellGrid = CellGrid(
            pageCount = 1,
            columns = columns,
            rows = emptyList(),
            facultyByInitials = legend.facultyByInitials,
            legendByCourse = legend.courses,
            headerWarnings = extraWarnings,
        )

        val assembled = SlotAssembler.assemble(
            hourlyBlocks = positioned,
            cellGrid = cellGrid,
            legend = legend,
            vocabulary = DocumentVocabulary(
                sections = vocabulary.sections,
                batches = vocabulary.batches,
                batchPrefixes = vocabulary.batchPrefixes,
                isSingleSection = vocabulary.isSingleSection,
            ),
            defaultLabUnits = defaultLabUnits,
            extraWarnings = extraWarnings,
        )

        return assembled.copy(
            metadata = ChartMetadata(
                chartTitle = "Transposed Timetable",
                isSingleSection = vocabulary.isSingleSection,
                pageCount = 1,
                sourceKind = "transposed_table",
            ),
        )
    }

    private data class DayHeaderHit(
        val dayOfWeek: Int,
        val dayLabel: String,
        val word: GeoWord,
    ) {
        val second: Double get() = word.x0
    }

    private data class TimeRowHit(
        val text: String,
        val y0: Double,
        val cy: Double,
    )

    private fun findTopDayColumns(words: List<GeoWord>): List<DayHeaderHit> {
        val dayWords = words.mapNotNull { w ->
            val detected = GridBuilder.detectDayLabel(listOf(w)) ?: return@mapNotNull null
            DayHeaderHit(detected.first, detected.second, w)
        }
        if (dayWords.size < 3) return emptyList()

        // Find the horizontal band containing the most distinct day labels.
        val bands = mutableListOf<MutableList<DayHeaderHit>>()
        for (hit in dayWords.sortedBy { it.word.cy }) {
            val last = bands.lastOrNull()
            if (last == null || abs(hit.word.cy - last.first().word.cy) > 18.0) {
                bands.add(mutableListOf(hit))
            } else {
                last.add(hit)
            }
        }
        val bestBand = bands.maxByOrNull { band -> band.map { it.dayOfWeek }.distinct().size }
            ?: return emptyList()
        val distinctDays = bestBand.distinctBy { it.dayOfWeek }.sortedBy { it.word.x0 }
        return if (distinctDays.size >= 3) distinctDays else emptyList()
    }

    private fun findLeftTimeRows(words: List<GeoWord>, maxTimeX: Double): List<TimeRowHit> {
        val timeWords = words.filter { w ->
            w.x0 <= maxTimeX && TIME_TOKEN_REGEX.containsMatchIn(w.text)
        }
        if (timeWords.size < 3) return emptyList()

        // Cluster vertically into row headers (tolerance 18pt for stacked 2-line times).
        val sorted = timeWords.sortedWith(compareBy({ it.y0 }, { it.x0 }))
        val rows = mutableListOf<MutableList<GeoWord>>()
        for (w in sorted) {
            val last = rows.lastOrNull()
            if (last == null || abs(w.cy - last.first().cy) > 18.0) {
                rows.add(mutableListOf(w))
            } else {
                last.add(w)
            }
        }
        return rows.mapNotNull { row ->
            val text = GridBuilder.joinWordsAsLines(row, yTolerance = 4.5).joinToString(" ")
            val range = HeaderTimeParser.parseRangeMinutes(text)
            if (range != null) {
                TimeRowHit(
                    text = text,
                    y0 = row.minOf { it.y0 },
                    cy = row.map { it.cy }.average(),
                )
            } else {
                null
            }
        }
    }
}
