package io.github.ksvxydv.bunkmath.domain.scan.geometry

import io.github.ksvxydv.bunkmath.domain.scan.engine.BuiltColumns
import io.github.ksvxydv.bunkmath.domain.scan.engine.ColumnModelBuilder
import io.github.ksvxydv.bunkmath.domain.scan.engine.GridBuilder
import io.github.ksvxydv.bunkmath.domain.scan.engine.PageGeometryRef
import kotlin.math.abs

/** Per-page classification driving vector vs. image/OCR routing. */
enum class PdfPageKind {
    /** Native digital timetable chart with sufficient visible text, time headers, and columns. */
    VECTOR_TIMETABLE,

    /** Native digital continuation or course/faculty legend page belonging to a vector timetable. */
    VECTOR_AUXILIARY,

    /** Page-sized raster image with predominantly invisible OCR text (`RenderingMode.NEITHER`). */
    OCR_OVERLAY,

    /** Page-sized raster image with very little visible text. */
    SCANNED_IMAGE,

    /** Digital text layer with corrupted/unmapped glyphs or non-timetable garbled content. */
    GARBLED_TEXT,
}

/** Classification result and measured signals for a single PDF page. */
data class ClassifiedPdfPage(
    val page: ExtractedPdfPage,
    val kind: PdfPageKind,
    val timeHeaderHits: Int,
    val detectedColumnCount: Int,
    val alignsWithPrecedingTable: Boolean,
    val hasLegendContent: Boolean,
    val reason: String,
)

/** Document-level routing decision produced by [PdfPageClassifier]. */
sealed interface PdfRoutingDecision {
    /** All pages are usable native vector pages (offline, zero quota). */
    data class OfflineVector(
        val pages: List<PageGeometry>,
        val classifications: List<ClassifiedPdfPage>,
    ) : PdfRoutingDecision

    /** One or more pages require raster/OCR fallback via the image path. */
    data class ImageFallback(
        val imagePageIndices: List<Int>,
        val classifications: List<ClassifiedPdfPage>,
        val reason: String,
    ) : PdfRoutingDecision
}

/**
 * Pure-Kotlin per-page PDF classifier and document router.
 *
 * Keeps multi-page vector PDFs (including continuation and legend-only pages such as MNNIT pages
 * 2, 4, and 7) on the offline vector path while routing scanned, OCR-overlay, and garbled-text
 * pages to the image path.
 */
object PdfPageClassifier {

    const val MIN_VECTOR_VISIBLE_CHARS: Int = 150
    const val MIN_TIME_HEADER_HITS: Int = 4
    const val MIN_DETECTED_COLUMNS: Int = 6
    const val MIN_IMAGE_COVERAGE_RATIO: Double = 0.60
    const val MIN_INVISIBLE_TEXT_RATIO: Double = 0.50
    const val MIN_INVISIBLE_CHARS_FOR_OCR_OVERLAY: Int = 10
    const val MAX_GARBLED_CHAR_RATIO: Double = 0.15
    private const val MAX_SYMBOL_NOISE_RATIO: Double = 0.25
    private const val CONTINUATION_ALIGN_TOLERANCE_PT: Double = GridBuilder.DEFAULT_CONTINUATION_ALIGN_TOLERANCE

    private val TIME_TOKEN_REGEX = Regex("""\d{1,2}:\d{2}""")
    private val COURSE_CODE_REGEX = Regex("""^[A-Z]{2,5}\d{4,6}\b""")
    private val LEGEND_CREDITS_REGEX = Regex("""\(\s*\d+\s*[LTP]\b""", RegexOption.IGNORE_CASE)
    private val LEGEND_HEADER_KEYWORDS = listOf("legend", "faculty", "instructor", "course", "subject", "initials")
    private val FACULTY_TITLE_REGEX = Regex("""^(Dr|Prof|Mr|Ms|Mrs)\.?$""", RegexOption.IGNORE_CASE)
    private val FACULTY_KEY_REGEX = Regex("""^[A-Z]{2,5}:?$""")

    /**
     * Classifies every page in [document] in reading order (tracking preceding `VECTOR_TIMETABLE`
     * column edges so aligned continuation pages classify as [PdfPageKind.VECTOR_AUXILIARY]) and
     * returns a document-level [PdfRoutingDecision].
     */
    fun classifyDocument(document: PdfDocumentGeometry): PdfRoutingDecision {
        if (document.pages.isEmpty()) {
            return PdfRoutingDecision.ImageFallback(
                imagePageIndices = emptyList(),
                classifications = emptyList(),
                reason = "PDF contains no pages.",
            )
        }

        val classifications = ArrayList<ClassifiedPdfPage>(document.pages.size)
        var lastTimetableColumns: BuiltColumns? = null

        for (extracted in document.pages) {
            val classified = classifyPage(
                extracted = extracted,
                precedingTimetableColumns = lastTimetableColumns,
            )
            classifications.add(classified)
            if (classified.kind == PdfPageKind.VECTOR_TIMETABLE) {
                lastTimetableColumns = buildColumnsForPage(extracted.geometry)
            }
        }

        val fallbackIndices = classifications.mapIndexedNotNull { index, item ->
            if (item.kind.requiresImagePath()) index else null
        }

        if (fallbackIndices.isNotEmpty()) {
            val kinds = fallbackIndices
                .map { classifications[it].kind.name }
                .distinct()
                .joinToString(", ")
            return PdfRoutingDecision.ImageFallback(
                imagePageIndices = fallbackIndices,
                classifications = classifications,
                reason = "Page(s) ${fallbackIndices.map { it + 1 }.joinToString(", ")} require image/OCR path ($kinds).",
            )
        }

        val hasVectorTimetable = classifications.any { it.kind == PdfPageKind.VECTOR_TIMETABLE }
        if (!hasVectorTimetable) {
            return PdfRoutingDecision.ImageFallback(
                imagePageIndices = classifications.indices.toList(),
                classifications = classifications,
                reason = "No vector timetable page detected.",
            )
        }

        return PdfRoutingDecision.OfflineVector(
            pages = document.pages.map { it.geometry },
            classifications = classifications,
        )
    }

    /** Classifies a single extracted page, optionally referencing the preceding timetable columns. */
    fun classifyPage(
        extracted: ExtractedPdfPage,
        precedingTimetableColumns: BuiltColumns? = null,
    ): ClassifiedPdfPage {
        val meta = extracted.metadata
        val geo = extracted.geometry
        val pageRef = GridBuilder.preparePage(geo)

        val timeHeaderHits = countBestHeaderTimeHits(pageRef)
        val detectedColumns = if (timeHeaderHits >= MIN_TIME_HEADER_HITS) {
            countColumns(pageRef)
        } else {
            0
        }
        val alignsWithPreceding = precedingTimetableColumns != null &&
            alignsVerticallyWithTable(pageRef, precedingTimetableColumns)
        val hasLegend = hasLegendOrFacultyContent(geo)

        // 1. OCR overlay: page-sized raster image underneath predominantly invisible text.
        if (meta.imageCoverageRatio >= MIN_IMAGE_COVERAGE_RATIO &&
            meta.invisibleTextRatio >= MIN_INVISIBLE_TEXT_RATIO &&
            meta.invisibleCharCount >= MIN_INVISIBLE_CHARS_FOR_OCR_OVERLAY
        ) {
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.OCR_OVERLAY,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = "Image coverage ${(meta.imageCoverageRatio * 100).toInt()}% with ${(meta.invisibleTextRatio * 100).toInt()}% invisible text.",
            )
        }

        // 2. Scanned image: page-sized raster image with very few visible chars.
        if (meta.imageCoverageRatio >= MIN_IMAGE_COVERAGE_RATIO &&
            meta.visibleCharCount < MIN_VECTOR_VISIBLE_CHARS
        ) {
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.SCANNED_IMAGE,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = "Image coverage ${(meta.imageCoverageRatio * 100).toInt()}% with only ${meta.visibleCharCount} visible chars.",
            )
        }

        // 3. Corrupted / unmapped text layer.
        if (meta.visibleCharCount > 0 && meta.garbledTextRatio >= MAX_GARBLED_CHAR_RATIO) {
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.GARBLED_TEXT,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = "Garbled/unmapped glyph ratio ${(meta.garbledTextRatio * 100).toInt()}% exceeds threshold.",
            )
        }

        // 4. Native vector timetable page.
        if (meta.visibleCharCount >= MIN_VECTOR_VISIBLE_CHARS &&
            timeHeaderHits >= MIN_TIME_HEADER_HITS &&
            detectedColumns >= MIN_DETECTED_COLUMNS
        ) {
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.VECTOR_TIMETABLE,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = "Vector timetable (${meta.visibleCharCount} chars, $timeHeaderHits time hits, $detectedColumns columns).",
            )
        }

        // 5. Native vector auxiliary (continuation or legend/faculty) page.
        if (meta.visibleCharCount > 0 && (alignsWithPreceding || hasLegend)) {
            val reason = when {
                alignsWithPreceding && hasLegend -> "Continuation rules aligned with preceding table plus legend text."
                alignsWithPreceding -> "Continuation vertical rules align with preceding timetable."
                else -> "Contains course/faculty legend text."
            }
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.VECTOR_AUXILIARY,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = reason,
            )
        }

        // 6. Non-auxiliary visible text with no valid timetable headers/columns -> garbled or unreadable text layer.
        val symbolNoiseRatio = computeSymbolNoiseRatio(geo.words)
        if (meta.visibleCharCount > 0 && (symbolNoiseRatio >= MAX_SYMBOL_NOISE_RATIO || timeHeaderHits < MIN_TIME_HEADER_HITS || detectedColumns < MIN_DETECTED_COLUMNS)) {
            return ClassifiedPdfPage(
                page = extracted,
                kind = PdfPageKind.GARBLED_TEXT,
                timeHeaderHits = timeHeaderHits,
                detectedColumnCount = detectedColumns,
                alignsWithPrecedingTable = alignsWithPreceding,
                hasLegendContent = hasLegend,
                reason = "Visible text fails timetable/legend checks (timeHits=$timeHeaderHits, cols=$detectedColumns, symbolNoise=${(symbolNoiseRatio * 100).toInt()}%).",
            )
        }

        return ClassifiedPdfPage(
            page = extracted,
            kind = PdfPageKind.SCANNED_IMAGE,
            timeHeaderHits = timeHeaderHits,
            detectedColumnCount = detectedColumns,
            alignsWithPrecedingTable = alignsWithPreceding,
            hasLegendContent = hasLegend,
            reason = "Insufficient visible text or vector structure (${meta.visibleCharCount} chars).",
        )
    }

    private fun PdfPageKind.requiresImagePath(): Boolean = when (this) {
        PdfPageKind.OCR_OVERLAY,
        PdfPageKind.SCANNED_IMAGE,
        PdfPageKind.GARBLED_TEXT,
        -> true
        PdfPageKind.VECTOR_TIMETABLE,
        PdfPageKind.VECTOR_AUXILIARY,
        -> false
    }

    private fun countBestHeaderTimeHits(page: PageGeometryRef): Int {
        val timeWords = page.words.filter { TIME_TOKEN_REGEX.containsMatchIn(it.text) }
        if (timeWords.isEmpty()) return 0

        val bands = mutableListOf<MutableList<GeoWord>>()
        for (w in timeWords.sortedBy { it.cy }) {
            val last = bands.lastOrNull()
            if (last == null || w.cy - last.first().cy > 18.0) {
                bands.add(mutableListOf(w))
            } else {
                last.add(w)
            }
        }
        return bands.maxOfOrNull { it.size } ?: 0
    }

    private fun countColumns(page: PageGeometryRef): Int {
        val built = buildColumnsForPage(
            PageGeometry(
                pageNumber = page.pageNumber,
                width = page.width,
                height = page.height,
                words = page.words,
                segments = page.segments,
            ),
        )
        if (built != null) return built.columns.size

        // Fallback estimate when header has 4..5 time tokens (below GridBuilder's 6-token threshold).
        val timeWords = page.words.filter { TIME_TOKEN_REGEX.containsMatchIn(it.text) }
        if (timeWords.isEmpty()) return 0
        val bestBand = timeWords
            .sortedBy { it.cy }
            .fold(mutableListOf<MutableList<GeoWord>>()) { acc, w ->
                val last = acc.lastOrNull()
                if (last == null || w.cy - last.first().cy > 18.0) acc.add(mutableListOf(w)) else last.add(w)
                acc
            }
            .maxByOrNull { it.size }
            ?: return 0
        val headerMidY = bestBand.map { it.cy }.average()
        val headerBottom = bestBand.maxOf { it.y1 }
        val spanningVSegs = page.verticalSegments.filter { seg ->
            seg.y0 <= headerMidY + 8.0 && seg.y1 >= headerBottom + 20.0
        }
        val xs = GridBuilder.snapValues(spanningVSegs.map { (it.x0 + it.x1) / 2.0 }, tolerance = 2.5)
        return (xs.size - 2).coerceAtLeast(0)
    }

    private fun buildColumnsForPage(geo: PageGeometry): BuiltColumns? {
        val page = GridBuilder.preparePage(geo)
        val header = GridBuilder.findHeaderBand(page) ?: return null
        val headerMidY = (header.y0 + header.y1) / 2.0
        val headerVSegs = page.verticalSegments.filter { seg ->
            seg.y0 <= headerMidY + 8.0 && seg.y1 >= header.y1 + 20.0
        }
        val maxSpan = headerVSegs.maxOfOrNull { it.dy } ?: 0.0
        val spanningVSegs = headerVSegs.filter { it.dy >= maxSpan * 0.6 }
        val spanningXs = GridBuilder.snapValues(spanningVSegs.map { (it.x0 + it.x1) / 2.0 }, tolerance = 2.5)
        val tableBottom = if (spanningVSegs.size >= 8) {
            spanningVSegs.maxOf { it.y1 }
        } else {
            geo.height
        }
        val bodyWords = page.words.filter { w -> w.cy > header.y1 && w.cy <= tableBottom + 1.0 }
        val dayWords = bodyWords.filter { w -> w.x0 < page.width * 0.15 }
        return ColumnModelBuilder.build(
            headerWords = header.words,
            bodyWords = bodyWords,
            spanningVerticalXs = spanningXs,
            horizontalSegments = page.horizontalSegments,
            headerBottom = header.y1,
            tableBottom = tableBottom,
            pageWidth = page.width,
            dayWords = dayWords,
        )
    }

    private fun alignsVerticallyWithTable(
        page: PageGeometryRef,
        chartColumns: BuiltColumns,
    ): Boolean {
        val expectedEdges = buildList {
            add(chartColumns.dayColumnX0)
            add(chartColumns.dayColumnX1)
            chartColumns.columns.forEach { add(it.x1) }
        }
        if (expectedEdges.size < 4) return false

        val topVSegs = page.verticalSegments.filter { seg -> seg.y0 <= page.height * 0.35 }
        if (topVSegs.isEmpty()) return false

        val topYAnchor = topVSegs.minOf { it.y0 }
        val alignedVSegs = topVSegs.filter { seg ->
            abs(seg.y0 - topYAnchor) <= 6.0 &&
                expectedEdges.any { edge ->
                    abs(((seg.x0 + seg.x1) / 2.0) - edge) <= CONTINUATION_ALIGN_TOLERANCE_PT + 1e-6
                }
        }
        val matchedEdgeCount = expectedEdges.count { edge ->
            alignedVSegs.any { seg ->
                abs(((seg.x0 + seg.x1) / 2.0) - edge) <= CONTINUATION_ALIGN_TOLERANCE_PT + 1e-6
            }
        }
        return matchedEdgeCount >= 6 && matchedEdgeCount >= expectedEdges.size * 0.6
    }

    private fun hasLegendOrFacultyContent(geo: PageGeometry): Boolean {
        val words = geo.words
        if (words.isEmpty()) return false

        val hasCourseCode = words.any { COURSE_CODE_REGEX.containsMatchIn(it.text.trim()) }
        val hasCreditSpec = words.any { LEGEND_CREDITS_REGEX.containsMatchIn(it.text.trim()) }
        val hasKeyword = words.any { w ->
            val lower = w.text.trim().lowercase().trimEnd(':', '.', ',', ';')
            lower in LEGEND_HEADER_KEYWORDS
        }
        val facultyTitleCount = words.count { FACULTY_TITLE_REGEX.matches(it.text.trim()) }
        val lines = GridBuilder.groupWordsIntoLines(words, yTolerance = 4.0)
        val colonKeyLines = lines.count { line ->
            val first = line.firstOrNull()?.text?.trim() ?: return@count false
            FACULTY_KEY_REGEX.matches(first) && (first.endsWith(":") || line.getOrNull(1)?.text?.trim() == ":")
        }

        return hasCourseCode ||
            hasCreditSpec ||
            facultyTitleCount >= 2 ||
            colonKeyLines >= 2 ||
            (hasKeyword && (facultyTitleCount >= 1 || colonKeyLines >= 1))
    }

    private fun computeSymbolNoiseRatio(words: List<GeoWord>): Double {
        var total = 0
        var noisy = 0
        for (w in words) {
            for (c in w.text) {
                if (c.isWhitespace()) continue
                total += 1
                val isNormalPunct = c in ".,:;!?-–—()[]{}/&+'\"@"
                if (!c.isLetterOrDigit() && !isNormalPunct) {
                    noisy += 1
                }
            }
        }
        return if (total == 0) 0.0 else noisy.toDouble() / total.toDouble()
    }
}
