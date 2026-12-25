package io.github.ksvxydv.bunkmath.domain.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.CellEntry
import io.github.ksvxydv.bunkmath.domain.scan.CellGrid
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.ParsedBlock
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.engine.ChartParseResult
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.DocumentVocabulary
import io.github.ksvxydv.bunkmath.domain.scan.engine.ParsedLegend
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import kotlin.math.max

/** Stage callbacks emitted during on-device image processing. */
enum class ImagePipelineStage {
    CHECKING_QUALITY,
    DETECTING_GRID,
    READING_CELLS,
    VALIDATING_TIMETABLE,
}

/** Structured outcome of running the full pure-Kotlin + OCR image pipeline on one image. */
sealed interface ImagePipelineResult {
    data class QualityRejected(
        val report: ImageQualityReport,
    ) : ImagePipelineResult

    data class GridNotFound(
        val grid: DetectedImageGrid,
        val qualityReport: ImageQualityReport,
    ) : ImagePipelineResult

    data class Success(
        val qualityReport: ImageQualityReport,
        val grid: DetectedImageGrid,
        val pageGeometry: PageGeometry,
        val chart: ChartParseResult,
        /** Cells whose OCR failed or produced unparseable text and were explicitly flagged `RED`. */
        val redFlaggedCells: List<RedFlaggedCell>,
        /** Final safe [ScanResult] with `RED` placeholders attached and grid-confidence capped. */
        val scanResult: ScanResult,
        val ocrCellCount: Int,
        val failedOcrCellCount: Int,
    ) : ImagePipelineResult
}

/** A non-empty data cell that could not be parsed cleanly on-device and is held as `RED`. */
data class RedFlaggedCell(
    val cellRef: String,
    val dayOfWeek: Int?,
    val dayLabel: String?,
    val columnIndex: Int,
    val rect: PixelRect,
    val rawText: String,
    val reason: String,
)

/**
 * Pure-Kotlin orchestrator connecting:
 * `ImageQualityGate -> ImageGridDetector -> CellOcrSource -> PageGeometry -> DeterministicTimetableParser`
 *
 * Non-negotiable safety invariant: **`silentWrongCount = 0`**.
 * - Rejected images never enter OCR.
 * - Weak/partial/skewed grids cap all emitted slots at `AMBER` (never silent `GREEN`).
 * - Non-empty cell crops whose OCR fails, yields unparseable text, or fails legend checks are
 *   surfaced explicitly as `RED` (never dropped silently and never marked `GREEN`).
 */
object ImageTimetablePipeline {

    private const val DEFAULT_CROP_UPSCALE = 2
    private const val DEFAULT_CROP_PADDING_PX = 12
    private const val MIN_LEGEND_REGION_HEIGHT_PX = 48

    suspend fun process(
        image: GrayscaleImage,
        ocrSource: CellOcrSource,
        pageNumber: Int = 1,
        selectedSection: String? = null,
        selectedBatch: String? = null,
        defaultLabUnits: Int = 1,
        cropUpscaleFactor: Int = DEFAULT_CROP_UPSCALE,
        colorImage: ColorImage? = null,
        onStage: (ImagePipelineStage) -> Unit = {},
    ): ImagePipelineResult {
        onStage(ImagePipelineStage.CHECKING_QUALITY)
        val quality = ImageQualityGate.evaluate(image)
        if (!quality.accepted) {
            return ImagePipelineResult.QualityRejected(quality)
        }

        onStage(ImagePipelineStage.DETECTING_GRID)
        val ruledGrid = ImageGridDetector.detect(image)
        val grid = if (ruledGrid.tableBounds == null || ruledGrid.confidence == Confidence.RED) {
            colorImage?.let { BorderlessCardGridDetector.detect(it) } ?: ruledGrid
        } else {
            ruledGrid
        }
        if (grid.tableBounds == null || grid.confidence == Confidence.RED) {
            return ImagePipelineResult.GridNotFound(grid = grid, qualityReport = quality)
        }

        onStage(ImagePipelineStage.READING_CELLS)
        val scale = grid.pxToPtScale
        val pageWords = ArrayList<GeoWord>(256)
        val cellOcrByCoord = HashMap<Pair<Int, Int>, CellOcrResult>()
        var ocrCalls = 0
        var ocrFailures = 0

        // Run OCR on header cells, day label cells, and non-empty data cells ONLY (skipping empty
        // and lunch cells deterministically by ink density & geometry).
        val targetCells = grid.cells.filter { cell ->
            !cell.isEmpty && !cell.isLunchColumn
        }

        for (cell in targetCells) {
            // Trim 2px inside ruling lines so OCR never hallucinates '|' or '_' from grid borders.
            val insetX = if (cell.rect.width > 12) 2 else 0
            val insetY = if (cell.rect.height > 12) 2 else 0
            val x0 = cell.rect.x0 + insetX
            val y0 = cell.rect.y0 + insetY
            val x1 = cell.rect.x1 - insetX
            val y1 = cell.rect.y1 - insetY
            if (x1 <= x0 || y1 <= y0) continue

            val crop = image.crop(x0, y0, x1, y1)
            val result = ocrSource.recognizeCrop(
                crop = crop,
                upscaleFactor = cropUpscaleFactor,
                paddingPx = DEFAULT_CROP_PADDING_PX,
            )
            ocrCalls++
            if (result.failed) {
                ocrFailures++
            }
            cellOcrByCoord[cell.rowIndex to cell.colIndex] = result

            // Map crop-local words back to canonical page-space coordinates.
            for (ow in result.words) {
                val cleaned = ow.text.trim()
                if (cleaned.isEmpty()) continue
                val wx0 = (x0 + ow.x0).coerceIn(cell.rect.x0.toDouble(), cell.rect.x1.toDouble())
                val wy0 = (y0 + ow.y0).coerceIn(cell.rect.y0.toDouble(), cell.rect.y1.toDouble())
                val wx1 = (x0 + ow.x1).coerceIn(wx0 + 0.5, cell.rect.x1.toDouble())
                val wy1 = (y0 + ow.y1).coerceIn(wy0 + 0.5, cell.rect.y1.toDouble())
                pageWords.add(
                    GeoWord(
                        text = cleaned,
                        x0 = wx0 * scale,
                        y0 = wy0 * scale,
                        x1 = wx1 * scale,
                        y1 = wy1 * scale,
                    ),
                )
            }
        }

        // Also OCR the region below the table (faculty/course legend) if present.
        val tableBottom = grid.tableBounds.y1
        val legendHeight = image.height - tableBottom
        if (legendHeight >= MIN_LEGEND_REGION_HEIGHT_PX) {
            val legendRegion = image.crop(0, tableBottom, image.width, image.height)
            val legendOcr = ocrSource.recognizeRegion(
                region = legendRegion,
                paddingPx = DEFAULT_CROP_PADDING_PX,
            )
            if (!legendOcr.failed) {
                for (ow in legendOcr.words) {
                    val cleaned = ow.text.trim()
                    if (cleaned.isEmpty()) continue
                    pageWords.add(
                        GeoWord(
                            text = cleaned,
                            x0 = ow.x0 * scale,
                            y0 = (tableBottom + ow.y0) * scale,
                            x1 = max(ow.x0 + 0.5, ow.x1) * scale,
                            y1 = (tableBottom + max(ow.y0 + 0.5, ow.y1)) * scale,
                        ),
                    )
                }
            }
        }

        onStage(ImagePipelineStage.VALIDATING_TIMETABLE)
        val pageGeometry = PageGeometry(
            pageNumber = pageNumber,
            width = grid.pageWidth,
            height = grid.pageHeight,
            words = pageWords,
            segments = grid.segments,
        )

        val charts = DeterministicTimetableParser.parseCharts(
            pages = listOf(pageGeometry),
            selectedSection = selectedSection,
            selectedBatch = selectedBatch,
            defaultLabUnits = defaultLabUnits,
        )
        val chart = charts.firstOrNull()
        if (chart == null || chart.scanResult.slots.isEmpty()) {
            val transposed = if (TransposedTableDetector.isTransposed(pageGeometry)) {
                TransposedTableDetector.tryParse(
                    page = pageGeometry,
                    defaultLabUnits = defaultLabUnits,
                )
            } else {
                null
            }
            if (transposed != null && transposed.slots.isNotEmpty()) {
                val safeSlots = transposed.slots.map { slot ->
                    if (slot.confidence == Confidence.GREEN) {
                        slot.copy(
                            confidence = Confidence.AMBER,
                            flags = slot.flags + ScanFlag.NO_RULING_LINES_FALLBACK,
                        )
                    } else {
                        slot
                    }
                }
                val combinedWarnings = (transposed.warnings + grid.warnings)
                    .distinctBy { Triple(it.flag, it.cellRef, it.message) }
                val finalTransposed = transposed.copy(
                    slots = safeSlots,
                    warnings = combinedWarnings,
                )
                val transposedChart = ChartParseResult(
                    pdfPages = listOf(pageNumber),
                    columns = finalTransposed.cellGrid?.columns.orEmpty(),
                    legend = ParsedLegend(emptyMap(), emptyMap()),
                    vocabulary = DocumentVocabulary(
                        sections = emptySet(),
                        batches = emptySet(),
                        batchPrefixes = emptySet(),
                        isSingleSection = finalTransposed.metadata.isSingleSection,
                    ),
                    hourlyBlocks = emptyList(),
                    filteredHourlyBlocks = emptyList(),
                    scanResult = finalTransposed,
                    headerWarnings = finalTransposed.cellGrid?.headerWarnings.orEmpty(),
                    hoursMismatchMessages = emptyList(),
                    legendMismatchCount = 0,
                    usedRulelessFallback = true,
                )
                return ImagePipelineResult.Success(
                    qualityReport = quality,
                    grid = grid,
                    pageGeometry = pageGeometry,
                    chart = transposedChart,
                    redFlaggedCells = emptyList(),
                    scanResult = finalTransposed,
                    ocrCellCount = ocrCalls,
                    failedOcrCellCount = ocrFailures,
                )
            }
        }
        if (chart == null) {
            return ImagePipelineResult.GridNotFound(
                grid = grid.copy(
                    confidence = Confidence.RED,
                    warnings = grid.warnings + ScanWarning(
                        flag = ScanFlag.HEADER_TIME_ANOMALY,
                        message = "Could not read time headers from the detected table grid.",
                        severity = Confidence.RED,
                    ),
                ),
                qualityReport = quality,
            )
        }

        // Identify non-empty data cells that failed OCR or produced no parseable block.
        val parsedCellRefs = chart.hourlyBlocks
            .mapNotNull { it.block.provenance?.cellRef }
            .toSet()

        val rowDayInfo = chart.scanResult.cellGrid?.rows
            ?.associateBy { row ->
                val midY = (row.y0 + row.y1) / 2.0
                grid.rowBounds.zipWithNext().indexOfFirst { (ry0, ry1) ->
                    midY >= ry0 * scale && midY <= ry1 * scale
                }
            }
            .orEmpty()

        val redCells = mutableListOf<RedFlaggedCell>()
        val extraWarnings = ArrayList<ScanWarning>(grid.warnings)
        val extraRedSlots = ArrayList<ParsedSlot>()

        for (cell in grid.nonEmptyDataCells) {
            val ocr = cellOcrByCoord[cell.rowIndex to cell.colIndex]
            val dayRow = rowDayInfo[cell.rowIndex]
            val dayLabel = dayRow?.dayLabel
            val dayOfWeek = dayRow?.dayOfWeek
            // Map grid column index (excluding day col 0) to 0-based ColumnModel index.
            val dataColIdx = (cell.colIndex - 1).coerceAtLeast(0)
            val expectedCellRef = if (dayLabel != null) "$dayLabel/col$dataColIdx" else "r${cell.rowIndex}/c${cell.colIndex}"
            val rawText = ocr?.rawText?.trim().orEmpty()

            val parsedFromCell = parsedCellRefs.any { ref ->
                ref == expectedCellRef || ref.startsWith("$expectedCellRef+")
            }
            if (ocr == null || ocr.failed) {
                val reason = ocr?.errorMessage ?: "On-device OCR failed on this non-empty cell."
                redCells.add(
                    RedFlaggedCell(
                        cellRef = expectedCellRef,
                        dayOfWeek = dayOfWeek,
                        dayLabel = dayLabel,
                        columnIndex = dataColIdx,
                        rect = cell.rect,
                        rawText = rawText,
                        reason = reason,
                    ),
                )
                extraWarnings.add(
                    ScanWarning(
                        flag = ScanFlag.OCR_DEGRADED,
                        message = "Cell $expectedCellRef could not be read: $reason",
                        severity = Confidence.RED,
                        cellRef = expectedCellRef,
                    ),
                )
                if (dayOfWeek != null && dataColIdx < chart.columns.size) {
                    val col = chart.columns[dataColIdx]
                    extraRedSlots.add(
                        buildRedPlaceholderSlot(
                            pageNumber = pageNumber,
                            cell = cell,
                            image = image,
                            cellRef = expectedCellRef,
                            dayOfWeek = dayOfWeek,
                            startTime = col.startTime,
                            endTime = col.endTime,
                            rawText = rawText.ifEmpty { "[Unreadable cell]" },
                        ),
                    )
                }
            } else if (rawText.isNotEmpty() && !parsedFromCell && !SubjectNameNormalizer.isNonAcademicActivity(rawText)) {
                val reason = "OCR text did not match a valid timetable entry: \"$rawText\""
                redCells.add(
                    RedFlaggedCell(
                        cellRef = expectedCellRef,
                        dayOfWeek = dayOfWeek,
                        dayLabel = dayLabel,
                        columnIndex = dataColIdx,
                        rect = cell.rect,
                        rawText = rawText,
                        reason = reason,
                    ),
                )
                extraWarnings.add(
                    ScanWarning(
                        flag = ScanFlag.OCR_DEGRADED,
                        message = "Unparsed cell $expectedCellRef flagged for review: $rawText",
                        severity = Confidence.RED,
                        cellRef = expectedCellRef,
                    ),
                )
                if (dayOfWeek != null && dataColIdx < chart.columns.size) {
                    val col = chart.columns[dataColIdx]
                    extraRedSlots.add(
                        buildRedPlaceholderSlot(
                            pageNumber = pageNumber,
                            cell = cell,
                            image = image,
                            cellRef = expectedCellRef,
                            dayOfWeek = dayOfWeek,
                            startTime = col.startTime,
                            endTime = col.endTime,
                            rawText = rawText,
                        ),
                    )
                }
            }
        }

        // Enforce strict safety invariant (`silentWrongCount = 0`):
        // - If grid confidence is AMBER, no parsed slot may stay GREEN.
        // - On single-page OCR images, orphan course codes missing section/room/instructor metadata
        //   (e.g., clipped at the bottom of a screenshot or spanning a page break) are NEVER GREEN.
        // - On multi-section charts, any slot missing section & batch is NEVER GREEN.
        // - Any slot with LEGEND_MISMATCH or UNKNOWN_COMPONENT_TYPE is forced RED.
        val isMultiSection = !chart.vocabulary.isSingleSection
        val hasLegendData = chart.legend.courses.isNotEmpty() || chart.legend.facultyByInitials.isNotEmpty()
        fun enforceSafeConfidence(
            baseConfidence: Confidence,
            baseFlags: Set<ScanFlag>,
            section: String?,
            batch: String?,
            room: String?,
            instructor: String?,
        ): Pair<Confidence, Set<ScanFlag>> {
            var conf = baseConfidence
            var flags = baseFlags
            if (grid.confidence != Confidence.GREEN && conf == Confidence.GREEN) {
                conf = Confidence.AMBER
                flags = flags + ScanFlag.OCR_DEGRADED
            }
            val missingAllTail = section.isNullOrBlank() &&
                batch.isNullOrBlank() &&
                room.isNullOrBlank() &&
                instructor.isNullOrBlank()
            if (conf == Confidence.GREEN && (missingAllTail || (isMultiSection && section.isNullOrBlank() && batch.isNullOrBlank()))) {
                conf = Confidence.AMBER
                flags = flags + ScanFlag.SECTION_MISSING
            }
            // Without a legend table on the scanned image, instructor/room separation cannot be
            // verified deterministically — cap at AMBER so unverified parses are never silent GREEN.
            if (conf == Confidence.GREEN && (!hasLegendData || instructor.isNullOrBlank())) {
                conf = Confidence.AMBER
                flags = flags + ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY
            }
            if (ScanFlag.LEGEND_MISMATCH in flags || ScanFlag.UNKNOWN_COMPONENT_TYPE in flags) {
                conf = Confidence.RED
            }
            return conf to flags
        }

        val downgradedSlots = chart.scanResult.slots.map { slot ->
            val (conf, flags) = enforceSafeConfidence(
                baseConfidence = slot.confidence,
                baseFlags = slot.flags,
                section = slot.section,
                batch = slot.batch,
                room = slot.room,
                instructor = slot.instructor,
            )
            slot.copy(confidence = conf, flags = flags)
        }

        val finalScanResult = chart.scanResult.copy(
            slots = downgradedSlots + extraRedSlots,
            warnings = (chart.headerWarnings + chart.scanResult.warnings + extraWarnings)
                .distinctBy { Triple(it.flag, it.cellRef, it.message) },
        )

        val downgradedHourly = chart.hourlyBlocks.map { pb ->
            val b = pb.block
            val (conf, flags) = enforceSafeConfidence(
                baseConfidence = b.confidence,
                baseFlags = b.flags,
                section = b.section,
                batch = b.batch,
                room = b.room,
                instructor = b.instructor,
            )
            pb.copy(block = b.copy(confidence = conf, flags = flags))
        }

        val finalChart = chart.copy(
            hourlyBlocks = downgradedHourly,
            scanResult = finalScanResult,
        )

        return ImagePipelineResult.Success(
            qualityReport = quality,
            grid = grid,
            pageGeometry = pageGeometry,
            chart = finalChart,
            redFlaggedCells = redCells,
            scanResult = finalScanResult,
            ocrCellCount = ocrCalls,
            failedOcrCellCount = ocrFailures,
        )
    }

    private fun buildRedPlaceholderSlot(
        pageNumber: Int,
        cell: DetectedCellCrop,
        image: GrayscaleImage,
        cellRef: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        rawText: String,
    ): ParsedSlot {
        val bbox = NormalizedBBox(
            x0 = (cell.rect.x0.toFloat() / image.width.toFloat()).coerceIn(0f, 1f),
            y0 = (cell.rect.y0.toFloat() / image.height.toFloat()).coerceIn(0f, 1f),
            x1 = (cell.rect.x1.toFloat() / image.width.toFloat()).coerceIn(0f, 1f),
            y1 = (cell.rect.y1.toFloat() / image.height.toFloat()).coerceIn(0f, 1f),
        )
        return ParsedSlot(
            subjectName = rawText.lineSequence().firstOrNull()?.take(48)?.trim().orEmpty().ifEmpty { "Unparsed cell" },
            componentTypeRaw = "",
            componentType = null,
            dayOfWeek = dayOfWeek,
            startTime = startTime,
            endTime = endTime,
            confidence = Confidence.RED,
            flags = setOf(ScanFlag.OCR_DEGRADED, ScanFlag.UNKNOWN_COMPONENT_TYPE),
            provenance = Provenance(
                page = pageNumber,
                cellRef = cellRef,
                bbox = bbox,
                rawText = rawText,
            ),
        )
    }
}
