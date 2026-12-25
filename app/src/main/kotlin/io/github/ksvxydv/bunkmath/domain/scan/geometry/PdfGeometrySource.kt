package io.github.ksvxydv.bunkmath.domain.scan.geometry

import java.io.InputStream

/**
 * JVM/Android abstraction over an on-device PDF geometry extractor backed by `java.io.InputStream`.
 *
 * The pure-Kotlin models (`PdfErrorKind`, `PdfPageMetadata`, `ExtractedPdfPage`,
 * `PdfDocumentGeometry`, `PdfExtractionResult`, `PdfGeometryLimits`) live in `:shared` so iOS
 * Phase 2 can add a `PDFKit` extractor producing the exact same geometry structures.
 *
 * Implementations (such as `PdfBoxGeometrySource` in `data/scan/pdf/`) must:
 * - stream input without loading the entire PDF into a `ByteArray`,
 * - enforce [maxPages] and [maxBytes] hard limits,
 * - emit top-down normalized coordinates (`x0 <= x1`, `y0 <= y1`, origin at visual top-left)
 *   adjusted for page `CropBox` and `rotation` (`0`, `90`, `180`, `270`).
 */
interface PdfGeometrySource {
    suspend fun extract(
        inputStream: InputStream,
        maxPages: Int = MAX_PAGES,
        maxBytes: Long = MAX_FILE_BYTES,
    ): PdfExtractionResult

    companion object {
        const val MAX_PAGES: Int = PdfGeometryLimits.MAX_PAGES
        const val MAX_FILE_BYTES: Long = PdfGeometryLimits.MAX_FILE_BYTES
    }
}
