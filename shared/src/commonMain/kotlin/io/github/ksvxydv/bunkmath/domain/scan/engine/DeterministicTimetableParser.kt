package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.scan.CellEntry
import io.github.ksvxydv.bunkmath.domain.scan.CellGrid
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.DayRow
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry

/** Full deterministic parse output for a single chart inside a multi-page PDF document. */
data class ChartParseResult(
    val pdfPages: List<Int>,
    val columns: List<ColumnModel>,
    val legend: ParsedLegend,
    val vocabulary: DocumentVocabulary,
    /** Unmerged, validated hourly blocks across the entire chart (used for golden scorecard checks). */
    val hourlyBlocks: List<PositionedBlock>,
    /** Filtered hourly blocks after applying [SectionFilter] (equals [hourlyBlocks] when unfiltered). */
    val filteredHourlyBlocks: List<PositionedBlock>,
    /** Final assembled [ScanResult] with contiguous labs merged and faculty initials expanded. */
    val scanResult: ScanResult,
    val headerWarnings: List<ScanWarning>,
    val hoursMismatchMessages: List<String>,
    val legendMismatchCount: Int,
    val usedRulelessFallback: Boolean,
)

/**
 * Pure-Kotlin orchestrator running the complete deterministic timetable parsing pipeline on
 * exported [PageGeometry] inputs:
 *
 * `GridBuilder -> ColumnModelBuilder/HeaderTimeParser/LunchDetector -> PageStitcher ->
 *  LegendParser -> CellBlockParser (2-pass vocabulary) -> HoursInvariantChecker ->
 *  SectionFilter -> SlotAssembler`
 */
object DeterministicTimetableParser {

    // A document-wide ceiling on cell visits and word checks, including empty cells.
    private const val MAX_CELL_SCAN_WORK = 1_000_000L

    /**
     * Parses every timetable chart found in [pages], or returns an empty list if the document
     * exceeds the cell extraction work budget.
     */
    fun parseCharts(
        pages: List<PageGeometry>,
        selectedSection: String? = null,
        selectedBatch: String? = null,
        defaultLabUnits: Int = 1,
    ): List<ChartParseResult> {
        val partitions = GridBuilder.partitionDocument(pages)
        if (!fitsCellScanBudget(partitions)) return emptyList()
        return partitions.map { partition ->
            parseSingleChart(
                partition = partition,
                selectedSection = selectedSection,
                selectedBatch = selectedBatch,
                defaultLabUnits = defaultLabUnits,
            )
        }
    }

    private fun fitsCellScanBudget(partitions: List<ChartPartition>): Boolean {
        var remaining = MAX_CELL_SCAN_WORK

        fun charge(rows: Int, columns: Int, words: Int): Boolean {
            val cells = rows.toLong() * columns
            val workPerCell = words.toLong() + 1
            // Check before multiplying so even oversized geometry cannot overflow the estimate.
            if (cells > remaining / workPerCell) return false
            remaining -= cells * workPerCell
            return true
        }

        for (partition in partitions) {
            val main = partition.mainTable
            val labeledRows = main.rows.count { it.dayOfWeek != null && it.dayLabel != null }
            val columns = main.builtColumns.columns.size
            if (!charge(labeledRows, columns, main.page.words.size)) return false
            if (labeledRows == 0 || columns == 0) continue

            // Only rows before the first labeled row are stitched onto the last main row.
            for (continuation in partition.continuations) {
                val firstLabeled = continuation.rows.indexOfFirst { it.dayLabel != null }
                val rows = if (firstLabeled < 0) continuation.rows.size else firstLabeled
                if (!charge(rows, columns, continuation.page.words.size)) return false
                // Account for visiting a continuation page even when it has no eligible row.
                if (!charge(1, columns, 0)) return false
            }
        }
        return true
    }

    /**
     * Convenience entry point returning the assembled [ScanResult] for the first chart (or an
     * empty [ScanResult] when no timetable header band is detected or the work budget is exceeded).
     */
    fun parse(
        pages: List<PageGeometry>,
        selectedSection: String? = null,
        selectedBatch: String? = null,
        defaultLabUnits: Int = 1,
    ): ScanResult =
        parseCharts(
            pages = pages,
            selectedSection = selectedSection,
            selectedBatch = selectedBatch,
            defaultLabUnits = defaultLabUnits,
        ).firstOrNull()?.scanResult ?: ScanResult()

    private fun parseSingleChart(
        partition: ChartPartition,
        selectedSection: String?,
        selectedBatch: String?,
        defaultLabUnits: Int,
    ): ChartParseResult {
        val main = partition.mainTable
        val columns = main.builtColumns.columns
        val usedFallback = main.builtColumns.usedRulelessFallback
        val tableFlags = if (usedFallback) setOf(ScanFlag.NO_RULING_LINES_FALLBACK) else emptySet()

        val pdfPages = buildList {
            add(main.page.pageNumber)
            partition.continuations.forEach { add(it.page.pageNumber) }
            partition.legendRegions.forEach { r ->
                if (r.pageNumber !in this) add(r.pageNumber)
            }
        }.sorted()

        // 1. Parse coordinate-based legend and faculty dictionary.
        val legend = LegendParser.parse(partition.legendRegions)

        // 2. Identify labeled day rows on main page and stitch aligned continuation rows onto the last day row.
        val labeledRows = main.rows.filter { it.dayOfWeek != null && it.dayLabel != null }
        val lastLabeledRow = labeledRows.lastOrNull()

        data class StitchedCellEntry(
            val draft: RawCellDraft,
            val column: ColumnModel,
            val segments: List<RawBlockSegment>,
        )

        val stitchedCells = mutableListOf<StitchedCellEntry>()
        val allSegments = mutableListOf<RawBlockSegment>()

        val slotColumns = columns.filter { it.kind == ColumnKind.SLOT }

        for (row in labeledRows) {
            val dayOfWeek = row.dayOfWeek!!
            val dayLabel = row.dayLabel!!
            val isLastDayRow = (row === lastLabeledRow)

            for ((colPos, col) in columns.withIndex()) {
                if (col.kind == ColumnKind.LUNCH) continue
                val isFirstDataCol = (colPos == 0)
                val isLastDataCol = (colPos == columns.lastIndex)

                val preLines = PageStitcher.extractCellLines(
                    words = main.page.words,
                    x0 = col.x0,
                    y0 = row.y0,
                    x1 = col.x1,
                    y1 = row.y1,
                    isFirstDataColumn = isFirstDataCol,
                    isLastDataColumn = isLastDataCol,
                )

                val postLines = if (isLastDayRow && partition.continuations.isNotEmpty()) {
                    PageStitcher.collectContinuationLinesForColumn(
                        continuations = partition.continuations,
                        colX0 = col.x0,
                        colX1 = col.x1,
                        isFirstDataColumn = isFirstDataCol,
                        isLastDataColumn = isLastDataCol,
                    )
                } else {
                    emptyList()
                }

                if (preLines.isEmpty() && postLines.isEmpty()) continue

                val segments = PageStitcher.stitchColumnLines(
                    preLines = preLines,
                    postLines = postLines,
                    splitIntoSegments = CellBlockParser::splitCellLinesIntoSegments,
                )

                val draft = RawCellDraft(
                    dayOfWeek = dayOfWeek,
                    dayLabel = dayLabel,
                    columnIndex = col.index,
                    cellRef = "$dayLabel/col${col.index}",
                    page = main.page.pageNumber,
                    pageWidth = main.page.width,
                    pageHeight = main.page.height,
                    x0 = col.x0,
                    y0 = row.y0,
                    x1 = col.x1,
                    y1 = row.y1,
                    lines = preLines,
                    preBreakLineCount = preLines.size,
                    continuationLines = postLines,
                )

                stitchedCells.add(StitchedCellEntry(draft, col, segments))
                allSegments.addAll(segments)
            }
        }

        // Also inspect any slot column warning? Note: HEADER_GAP is surfaced in headerWarnings on the chart/column model,
        // without degrading individual unrelated cells unless desired. Keep column warnings accessible on CellGrid.
        // 3. Pass 1: discover section & batch vocabulary strictly from this document.
        val vocabulary = CellBlockParser.discoverVocabulary(allSegments, legend)

        // 4. Pass 2: parse every stitched block using discovered vocabulary & coordinate-parsed legend.
        val parsedBlocks = mutableListOf<PositionedBlock>()
        val cellEntriesByDay = LinkedHashMap<Int, MutableList<CellEntry>>()
        for (entry in stitchedCells) {
            val blockList = mutableListOf<io.github.ksvxydv.bunkmath.domain.scan.ParsedBlock>()
            if (entry.segments.isNotEmpty()) {
                for (seg in entry.segments) {
                    val parsed = CellBlockParser.parseSegment(
                        segment = seg,
                        cell = entry.draft,
                        startTime = entry.column.startTime,
                        endTime = entry.column.endTime,
                        vocabulary = vocabulary,
                        legend = legend,
                        tableFlags = tableFlags,
                    )
                    if (parsed != null) {
                        parsedBlocks.add(parsed)
                        blockList.add(parsed.block)
                    }
                }
            } else if (entry.draft.lines.isNotEmpty() && vocabulary.sections.isEmpty()) {
                // Code-less timetable cell fallback (e.g. pastel web-card timetables like CSA/CSD).
                val codeless = CellBlockParser.parseCodelessCell(
                    lines = entry.draft.lines + entry.draft.continuationLines,
                    cell = entry.draft,
                    startTime = entry.column.startTime,
                    endTime = entry.column.endTime,
                    legend = legend,
                    tableFlags = tableFlags,
                )
                if (codeless != null) {
                    parsedBlocks.add(codeless)
                    blockList.add(codeless.block)
                }
            }
            val bbox = if (entry.draft.pageWidth > 0 && entry.draft.pageHeight > 0) {
                NormalizedBBox(
                    x0 = (entry.draft.x0 / entry.draft.pageWidth).toFloat().coerceIn(0f, 1f),
                    y0 = (entry.draft.y0 / entry.draft.pageHeight).toFloat().coerceIn(0f, 1f),
                    x1 = (entry.draft.x1 / entry.draft.pageWidth).toFloat().coerceIn(0f, 1f),
                    y1 = (entry.draft.y1 / entry.draft.pageHeight).toFloat().coerceIn(0f, 1f),
                )
            } else {
                null
            }
            val allTextLines = entry.draft.lines + entry.draft.continuationLines
            cellEntriesByDay.getOrPut(entry.draft.dayOfWeek) { mutableListOf() }.add(
                CellEntry(
                    dayOfWeek = entry.draft.dayOfWeek,
                    dayLabel = entry.draft.dayLabel,
                    columnIndex = entry.draft.columnIndex,
                    cellRef = entry.draft.cellRef,
                    page = entry.draft.page,
                    bbox = bbox,
                    rawText = allTextLines.joinToString("\n"),
                    lines = allTextLines,
                    blocks = blockList,
                ),
            )
        }

        // 5. Validate instructor vs. legend and weekly hours invariants (never invent/shift slots).
        val validation = HoursInvariantChecker.validate(parsedBlocks, legend)

        // 6. Apply section/batch filter if requested.
        val filteredBlocks = SectionFilter.filter(
            blocks = validation.blocks,
            selectedSection = selectedSection,
            selectedBatch = selectedBatch,
            isSingleSectionChart = vocabulary.isSingleSection,
        )

        // 7. Build CellGrid and assemble final ScanResult (merging contiguous labs + expanding faculty).
        val dayRows = labeledRows.map { row ->
            DayRow(
                dayOfWeek = row.dayOfWeek!!,
                dayLabel = row.dayLabel!!,
                page = main.page.pageNumber,
                y0 = row.y0,
                y1 = row.y1,
                cells = cellEntriesByDay[row.dayOfWeek].orEmpty(),
            )
        }

        val headerWarnings = main.builtColumns.warnings
        val cellGrid = CellGrid(
            pageCount = pdfPages.size,
            columns = columns,
            rows = dayRows,
            facultyByInitials = legend.facultyByInitials,
            legendByCourse = legend.courses,
            headerWarnings = headerWarnings,
        )

        val scanResult = SlotAssembler.assemble(
            hourlyBlocks = filteredBlocks,
            cellGrid = cellGrid,
            legend = legend,
            vocabulary = vocabulary,
            defaultLabUnits = defaultLabUnits,
            extraWarnings = validation.warnings,
        )

        // Sanity: make sure slotColumns are referenced cleanly.
        check(slotColumns.size <= columns.size)

        return ChartParseResult(
            pdfPages = pdfPages,
            columns = columns,
            legend = legend,
            vocabulary = vocabulary,
            hourlyBlocks = validation.blocks,
            filteredHourlyBlocks = filteredBlocks,
            scanResult = scanResult,
            headerWarnings = headerWarnings,
            hoursMismatchMessages = validation.hoursMismatchMessages,
            legendMismatchCount = validation.legendMismatchCount,
            usedRulelessFallback = usedFallback,
        )
    }
}
