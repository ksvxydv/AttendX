package io.github.ksvxydv.bunkmath.domain.scan.geometry

/** Structured failure categories returned by PDF geometry extractors and streaming. */
enum class PdfErrorKind {
    EMPTY_FILE,
    FILE_TOO_LARGE,
    TOO_MANY_PAGES,
    CORRUPT_OR_ENCRYPTED,
    IO_ERROR,
    OUT_OF_MEMORY,
    TOO_COMPLEX,
}

/**
 * Per-page extraction metadata used by [PdfPageClassifier] to distinguish native vector timetables
 * from scanned images, invisible OCR overlays, and garbled text layers.
 */
data class PdfPageMetadata(
    val pageNumber: Int,
    val width: Double,
    val height: Double,
    val rotationDegrees: Int,
    val totalCharCount: Int,
    val visibleCharCount: Int,
    val invisibleCharCount: Int,
    val garbledCharCount: Int,
    val imageCoverageRatio: Double,
    val imageCount: Int,
    val segmentCount: Int,
    /** Hidden OCR words (`RenderingMode.NEITHER`) retained only as optional hints on image pages. */
    val invisibleWords: List<GeoWord> = emptyList(),
) {
    /** Fraction of all extracted characters rendered with invisible mode (`RenderingMode.NEITHER`). */
    val invisibleTextRatio: Double
        get() = if (totalCharCount == 0) 0.0 else invisibleCharCount.toDouble() / totalCharCount.toDouble()

    /** Fraction of visible characters that appear corrupted, replacement, control, or unmapped. */
    val garbledTextRatio: Double
        get() = if (visibleCharCount == 0) 0.0 else garbledCharCount.toDouble() / visibleCharCount.toDouble()
}

/** Combined pure-Kotlin geometry and metadata for a single PDF page. */
data class ExtractedPdfPage(
    val geometry: PageGeometry,
    val metadata: PdfPageMetadata,
)

/** Document-level extraction output from platform PDF geometry extractors. */
data class PdfDocumentGeometry(
    val pageCount: Int,
    val pages: List<ExtractedPdfPage>,
)

/** Result of extracting geometry and classification metadata from a PDF stream. */
sealed interface PdfExtractionResult {
    data class Success(val document: PdfDocumentGeometry) : PdfExtractionResult

    data class Failure(
        val kind: PdfErrorKind,
        val message: String,
        val limit: Long? = null,
        val actual: Long? = null,
    ) : PdfExtractionResult
}

/** Shared cross-platform PDF safety limits enforced by both Android PdfBox and future iOS PDFKit. */
object PdfGeometryLimits {
    const val MAX_PAGES: Int = 12
    const val MAX_FILE_BYTES: Long = 25L * 1024L * 1024L
}
