package io.github.ksvxydv.bunkmath.data.scan.pdf

import android.content.Context
import android.graphics.Path
import android.graphics.PointF
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.domain.scan.geometry.ExtractedPdfPage
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfDocumentGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * On-device `PdfBox-Android` implementation of [PdfGeometrySource].
 *
 * Uses `MemoryUsageSetting.setupTempFileOnly()` on `Dispatchers.Default` with zero full-file
 * `ByteArray` buffering, extracts positioned glyphs via a [PDFTextStripper] subclass (tracking
 * `RenderingMode.NEITHER` for invisible OCR layers and unmapped/garbled characters), and extracts
 * stroked axis-aligned ruling lines, thin filled border rectangles, and embedded image coverage
 * via a [PDFGraphicsStreamEngine] subclass.
 */
@Singleton
class PdfBoxGeometrySource private constructor(
    private val appContext: Context?,
    private val tempDir: File?,
) : PdfGeometrySource {

    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        appContext = context.applicationContext,
        tempDir = File(context.cacheDir, PDFBOX_TEMP_DIR_NAME),
    )

    /** Secondary constructor for pure-JVM unit tests where Android `Context` is unavailable. */
    constructor(tempDir: File? = null) : this(
        appContext = null,
        tempDir = tempDir,
    )

    override suspend fun extract(
        inputStream: InputStream,
        maxPages: Int,
        maxBytes: Long,
    ): PdfExtractionResult = withContext(Dispatchers.Default) {
        coroutineContext.ensureActive()
        ensureResourceLoaderInitialized()

        val boundedStream = BoundedInputStream(inputStream, maxBytes)
        val memoryUsage = buildMemoryUsageSetting()

        try {
            PDDocument.load(boundedStream, memoryUsage).use { document ->
                if (boundedStream.bytesRead == 0L) {
                    return@withContext PdfExtractionResult.Failure(
                        kind = PdfErrorKind.EMPTY_FILE,
                        message = "Selected PDF file is empty.",
                    )
                }

                val pageCount = document.numberOfPages
                if (pageCount <= 0) {
                    return@withContext PdfExtractionResult.Failure(
                        kind = PdfErrorKind.EMPTY_FILE,
                        message = "Selected PDF contains no readable pages.",
                    )
                }
                if (pageCount > maxPages) {
                    return@withContext PdfExtractionResult.Failure(
                        kind = PdfErrorKind.TOO_MANY_PAGES,
                        message = "PDF has $pageCount pages, exceeding the $maxPages-page limit.",
                        limit = maxPages.toLong(),
                        actual = pageCount.toLong(),
                    )
                }

                val extractedPages = ArrayList<ExtractedPdfPage>(pageCount)
                for (index in 0 until pageCount) {
                    coroutineContext.ensureActive()
                    val pageNumber = index + 1
                    val pdPage = document.getPage(index)
                    val transformer = PageCoordTransformer.fromPage(pdPage)

                    val wordExtractor = PositionedWordExtractor(transformer)
                    val textResult = wordExtractor.extract(document, pageNumber)

                    val graphicsExtractor = RulingAndImageExtractor(pdPage, transformer)
                    graphicsExtractor.processPage(pdPage)
                    val segments = graphicsExtractor.segments
                    val imageCoverage = graphicsExtractor.computeImageCoverageRatio()

                    val geometry = PageGeometry(
                        pageNumber = pageNumber,
                        width = round2(transformer.visualWidth),
                        height = round2(transformer.visualHeight),
                        words = textResult.visibleWords,
                        segments = segments,
                    )
                    val metadata = PdfPageMetadata(
                        pageNumber = pageNumber,
                        width = round2(transformer.visualWidth),
                        height = round2(transformer.visualHeight),
                        rotationDegrees = transformer.rotationDegrees,
                        totalCharCount = textResult.totalCharCount,
                        visibleCharCount = textResult.visibleCharCount,
                        invisibleCharCount = textResult.invisibleCharCount,
                        garbledCharCount = textResult.garbledCharCount,
                        imageCoverageRatio = imageCoverage,
                        imageCount = graphicsExtractor.imageCount,
                        segmentCount = segments.size,
                        invisibleWords = textResult.invisibleWords,
                    )
                    extractedPages.add(ExtractedPdfPage(geometry = geometry, metadata = metadata))
                }

                PdfExtractionResult.Success(
                    PdfDocumentGeometry(
                        pageCount = pageCount,
                        pages = extractedPages,
                    ),
                )
            }
        } catch (e: PdfSizeLimitExceededException) {
            PdfExtractionResult.Failure(
                kind = PdfErrorKind.FILE_TOO_LARGE,
                message = "PDF exceeds the ${formatMb(maxBytes)} MB limit.",
                limit = maxBytes,
                actual = e.bytesRead,
            )
        } catch (_: InvalidPasswordException) {
            PdfExtractionResult.Failure(
                kind = PdfErrorKind.CORRUPT_OR_ENCRYPTED,
                message = "This PDF is password-protected. Please unlock it and try again.",
            )
        } catch (e: IOException) {
            if (boundedStream.exceededLimit) {
                PdfExtractionResult.Failure(
                    kind = PdfErrorKind.FILE_TOO_LARGE,
                    message = "PDF exceeds the ${formatMb(maxBytes)} MB limit.",
                    limit = maxBytes,
                    actual = boundedStream.bytesRead,
                )
            } else if (boundedStream.bytesRead == 0L) {
                PdfExtractionResult.Failure(
                    kind = PdfErrorKind.EMPTY_FILE,
                    message = "Selected PDF file is empty.",
                )
            } else {
                PdfExtractionResult.Failure(
                    kind = PdfErrorKind.CORRUPT_OR_ENCRYPTED,
                    message = e.message?.takeIf { it.isNotBlank() }
                        ?.let { "Could not read PDF: $it" }
                        ?: "Selected PDF is corrupted or unsupported.",
                )
            }
        } catch (_: OutOfMemoryError) {
            PdfExtractionResult.Failure(
                kind = PdfErrorKind.OUT_OF_MEMORY,
                message = "PDF is too large to process on this device.",
            )
        }
    }

    private fun ensureResourceLoaderInitialized() {
        val ctx = appContext ?: return
        if (resourceLoaderReady.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(ctx)
        }
    }

    private fun buildMemoryUsageSetting(): MemoryUsageSetting {
        val setting = MemoryUsageSetting.setupTempFileOnly()
        val dir = tempDir
        if (dir != null && (dir.exists() || dir.mkdirs())) {
            setting.setTempDir(dir)
        }
        return setting
    }

    companion object {
        const val PDFBOX_TEMP_DIR_NAME: String = "pdfbox_scratch"
        private const val THIN_RECT_MAX_THICKNESS_PT: Double = 3.5
        private const val MIN_SEGMENT_LENGTH_PT: Double = 1.0
        private const val MIN_FILLED_RECT_LENGTH_PT: Double = 3.0
        private const val AXIS_ALIGN_TOLERANCE_PT: Double = 1.0
        private const val WHITE_FILL_LUMINANCE_THRESHOLD: Double = 0.96
        private const val COVERAGE_GRID_SIZE: Int = 50
        private const val MAX_WORD_GAP_HEIGHT_FACTOR: Double = 0.22
        private const val MIN_WORD_GAP_PT: Double = 1.2
        private const val SAME_LINE_Y_FACTOR: Double = 0.45

        private val resourceLoaderReady = AtomicBoolean(false)

        private fun round2(v: Double): Double = (v * 100.0).roundToLong() / 100.0

        private fun formatMb(bytes: Long): String {
            val mb = bytes / (1024L * 1024L)
            return mb.toString()
        }
    }

    private class PdfSizeLimitExceededException(val bytesRead: Long) : IOException("PDF exceeds byte limit")

    /**
     * Wraps an [InputStream] to count bytes streamed into PDFBox and abort immediately if the
     * stream exceeds [maxBytes], avoiding any full-file `ByteArray` buffering.
     */
    private class BoundedInputStream(
        source: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(source) {
        var bytesRead: Long = 0L
            private set
        var exceededLimit: Boolean = false
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) {
                bytesRead += 1L
                checkLimit()
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) {
                bytesRead += count.toLong()
                checkLimit()
            }
            return count
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0L) {
                bytesRead += skipped
                checkLimit()
            }
            return skipped
        }

        private fun checkLimit() {
            if (bytesRead > maxBytes) {
                exceededLimit = true
                throw PdfSizeLimitExceededException(bytesRead)
            }
        }
    }

    /**
     * Normalizes raw PDF user-space coordinates (bottom-left origin, Y up) into visual top-down
     * coordinates (`0..visualWidth`, `0..visualHeight`, Y down) accounting for `CropBox` origin
     * and page `rotation` (`0`, `90`, `180`, `270` degrees clockwise).
     */
    private class PageCoordTransformer(
        val cropBox: PDRectangle,
        val mediaBox: PDRectangle,
        val rotationDegrees: Int,
    ) {
        private val cbX0 = cropBox.lowerLeftX.toDouble()
        private val cbY0 = cropBox.lowerLeftY.toDouble()
        private val cbW = cropBox.width.toDouble()
        private val cbH = cropBox.height.toDouble()

        val visualWidth: Double
            get() = if (rotationDegrees == 90 || rotationDegrees == 270) cbH else cbW

        val visualHeight: Double
            get() = if (rotationDegrees == 90 || rotationDegrees == 270) cbW else cbH

        /**
         * Normalizes raw PDF user-space coordinates (bottom-left origin, Y up) into visual top-down
         * coordinates (`0..visualWidth`, `0..visualHeight`, Y down) accounting for `CropBox` origin
         * and page `rotation` (`0`, `90`, `180`, `270` degrees clockwise).
         *
         * Both [PositionedWordExtractor] (via `text.textMatrix`) and [RulingAndImageExtractor]
         * call this single transform so words and ruling segments are guaranteed to share the
         * exact same top-down coordinate space for every rotation and CropBox offset.
         */
        fun toTopDown(px: Double, py: Double): Pair<Double, Double> {
            val lx = px - cbX0
            val ly = py - cbY0
            return when (rotationDegrees) {
                90 -> ly to lx
                180 -> (cbW - lx) to ly
                270 -> (cbH - ly) to (cbW - lx)
                else -> lx to (cbH - ly)
            }
        }

        companion object {
            fun fromPage(page: PDPage): PageCoordTransformer {
                val media = page.mediaBox ?: PDRectangle.LETTER
                val crop = page.cropBox ?: media
                val rot = ((page.rotation % 360) + 360) % 360
                val normalizedRot = when {
                    rot in 45..134 -> 90
                    rot in 135..224 -> 180
                    rot in 225..314 -> 270
                    else -> 0
                }
                return PageCoordTransformer(crop, media, normalizedRot)
            }
        }
    }

    private data class RawGlyph(
        val text: String,
        val x0: Double,
        val y0: Double,
        val x1: Double,
        val y1: Double,
        val baselineY: Double,
        val height: Double,
        val spaceWidth: Double,
        val isInvisible: Boolean,
        val isGarbled: Boolean,
    )

    private data class TextExtractionResult(
        val visibleWords: List<GeoWord>,
        val invisibleWords: List<GeoWord>,
        val totalCharCount: Int,
        val visibleCharCount: Int,
        val invisibleCharCount: Int,
        val garbledCharCount: Int,
    )

    /**
     * [PDFTextStripper] subclass that records positioned glyphs directly from PDFBox's text
     * stream engine, capturing `RenderingMode.NEITHER` for invisible OCR text and detecting
     * unmapped/corrupt glyphs.
     */
    private class PositionedWordExtractor(
        private val transformer: PageCoordTransformer,
    ) : PDFTextStripper() {

        private val visibleGlyphs = mutableListOf<RawGlyph>()
        private val invisibleGlyphs = mutableListOf<RawGlyph>()
        private var totalChars = 0
        private var visibleChars = 0
        private var invisibleChars = 0
        private var garbledChars = 0

        init {
            sortByPosition = true
        }

        fun extract(document: PDDocument, pageNumber: Int): TextExtractionResult {
            visibleGlyphs.clear()
            invisibleGlyphs.clear()
            totalChars = 0
            visibleChars = 0
            invisibleChars = 0
            garbledChars = 0

            startPage = pageNumber
            endPage = pageNumber
            // Discard stripped string; we collect positioned glyphs in processTextPosition.
            writeText(document, NullWriter)

            return TextExtractionResult(
                visibleWords = groupGlyphsIntoWords(visibleGlyphs),
                invisibleWords = groupGlyphsIntoWords(invisibleGlyphs),
                totalCharCount = totalChars,
                visibleCharCount = visibleChars,
                invisibleCharCount = invisibleChars,
                garbledCharCount = garbledChars,
            )
        }

        override fun processTextPosition(text: TextPosition) {
            val rawUnicode = text.unicode
            val isInvisible = graphicsState?.textState?.renderingMode == RenderingMode.NEITHER

            // Detect empty/unmapped glyph outputs as garbled characters.
            if (rawUnicode.isNullOrEmpty()) {
                totalChars += 1
                if (isInvisible) {
                    invisibleChars += 1
                } else {
                    visibleChars += 1
                    garbledChars += 1
                }
                return
            }

            // Transform the glyph directly from PDF user space (via textMatrix) through the exact
            // same CropBox + rotation + Y-flip transform used for ruling segments.
            val tm = text.textMatrix
            val rawW = abs(text.widthDirAdj.toDouble())
            val rawH = abs(text.heightDir.toDouble()).coerceAtLeast(abs(text.fontSizeInPt.toDouble()) * 0.7)

            val ox = tm.translateX.toDouble()
            val oy = tm.translateY.toDouble()
            val advLen = hypot(tm.scaleX.toDouble(), tm.shearY.toDouble())
            val ux = if (advLen > 1e-6) tm.scaleX.toDouble() / advLen else 1.0
            val uy = if (advLen > 1e-6) tm.shearY.toDouble() / advLen else 0.0
            // Perpendicular "up" unit vector in PDF user space (90 degrees CCW from baseline).
            val vx = -uy
            val vy = ux

            val c0 = transformer.toTopDown(ox, oy)
            val c1 = transformer.toTopDown(ox + ux * rawW, oy + uy * rawW)
            val c2 = transformer.toTopDown(ox + ux * rawW + vx * rawH, oy + uy * rawW + vy * rawH)
            val c3 = transformer.toTopDown(ox + vx * rawH, oy + vy * rawH)

            val x0 = minOf(c0.first, c1.first, c2.first, c3.first)
            val x1 = maxOf(c0.first, c1.first, c2.first, c3.first)
            val y0 = minOf(c0.second, c1.second, c2.second, c3.second)
            val y1 = maxOf(c0.second, c1.second, c2.second, c3.second)
            val baselineY = maxOf(c0.second, c1.second)

            // Skip glyphs entirely outside the visible crop box.
            if (x1 < -1.0 || y1 < -1.0 || x0 > transformer.visualWidth + 1.0 || y0 > transformer.visualHeight + 1.0) {
                return
            }

            val nonWhitespaceLen = rawUnicode.count { !it.isWhitespace() }
            val hasGarbledChar = isGarbledUnicode(rawUnicode)
            if (nonWhitespaceLen > 0) {
                totalChars += nonWhitespaceLen
                if (isInvisible) {
                    invisibleChars += nonWhitespaceLen
                } else {
                    visibleChars += nonWhitespaceLen
                    if (hasGarbledChar) {
                        garbledChars += rawUnicode.count { !it.isWhitespace() && isGarbledChar(it) }
                            .coerceAtLeast(1)
                    }
                }
            }

            val spaceWidth = abs(text.widthOfSpace.toDouble()).takeIf { it > 0.5 }
                ?: (rawH * 0.35).coerceAtLeast(2.0)

            val glyph = RawGlyph(
                text = rawUnicode,
                x0 = x0,
                y0 = y0,
                x1 = x1,
                y1 = y1,
                baselineY = baselineY,
                height = (y1 - y0).coerceAtLeast(1.0),
                spaceWidth = spaceWidth,
                isInvisible = isInvisible,
                isGarbled = hasGarbledChar,
            )

            if (isInvisible) {
                invisibleGlyphs.add(glyph)
            } else {
                visibleGlyphs.add(glyph)
            }
        }

        private fun groupGlyphsIntoWords(glyphs: List<RawGlyph>): List<GeoWord> {
            if (glyphs.isEmpty()) return emptyList()

            // Sort glyphs into horizontal lines by baseline Y, then left-to-right X.
            val byY = glyphs.sortedWith(compareBy({ it.baselineY }, { it.x0 }))
            val lines = mutableListOf<MutableList<RawGlyph>>()
            for (g in byY) {
                val targetLine = lines.lastOrNull()
                val sameLineTol = if (targetLine != null) {
                    max(2.0, min(targetLine.first().height, g.height) * SAME_LINE_Y_FACTOR)
                } else {
                    0.0
                }
                if (targetLine == null || abs(g.baselineY - targetLine.first().baselineY) > sameLineTol) {
                    lines.add(mutableListOf(g))
                } else {
                    targetLine.add(g)
                }
            }

            val words = mutableListOf<GeoWord>()
            for (line in lines) {
                line.sortBy { it.x0 }
                val currentText = StringBuilder()
                var wx0 = 0.0
                var wy0 = 0.0
                var wx1 = 0.0
                var wy1 = 0.0
                var prevGlyph: RawGlyph? = null

                fun flushWord() {
                    val text = currentText.toString().trim()
                    if (text.isNotEmpty()) {
                        words.add(
                            GeoWord(
                                text = text,
                                x0 = round2(wx0),
                                y0 = round2(wy0),
                                x1 = round2(wx1),
                                y1 = round2(wy1),
                            ),
                        )
                    }
                    currentText.clear()
                    prevGlyph = null
                }

                for (g in line) {
                    if (g.text.isBlank()) {
                        flushWord()
                        continue
                    }

                    // Split glyphs containing internal whitespace (e.g. ligature or multi-char TextPosition).
                    if (g.text.any { it.isWhitespace() }) {
                        val trimmed = g.text.trim()
                        if (g.text.first().isWhitespace()) flushWord()
                        if (trimmed.isNotEmpty()) {
                            val parts = trimmed.split(Regex("""\s+"""))
                            if (parts.size == 1) {
                                appendGlyph(g, parts[0], currentText, prevGlyph) { newStart, x0, y0, x1, y1 ->
                                    if (newStart) {
                                        wx0 = x0; wy0 = y0; wx1 = x1; wy1 = y1
                                    } else {
                                        wx0 = min(wx0, x0); wy0 = min(wy0, y0)
                                        wx1 = max(wx1, x1); wy1 = max(wy1, y1)
                                    }
                                }
                                prevGlyph = g
                            } else {
                                flushWord()
                                val partWidth = (g.x1 - g.x0) / trimmed.length.coerceAtLeast(1)
                                var cursor = 0
                                for (part in parts) {
                                    val idx = trimmed.indexOf(part, cursor)
                                    val px0 = g.x0 + idx * partWidth
                                    val px1 = px0 + part.length * partWidth
                                    words.add(
                                        GeoWord(
                                            text = part,
                                            x0 = round2(px0),
                                            y0 = round2(g.y0),
                                            x1 = round2(px1),
                                            y1 = round2(g.y1),
                                        ),
                                    )
                                    cursor = idx + part.length
                                }
                            }
                        }
                        if (g.text.last().isWhitespace()) flushWord()
                        continue
                    }

                    val prev = prevGlyph
                    if (prev != null) {
                        val gap = g.x0 - prev.x1
                        val refHeight = min(prev.height, g.height)
                        val splitThreshold = max(
                            MIN_WORD_GAP_PT,
                            min(prev.spaceWidth * 0.48, refHeight * MAX_WORD_GAP_HEIGHT_FACTOR),
                        )
                        // Start a new word on horizontal gap or backward jump (e.g., overlapping columns).
                        if (gap > splitThreshold || gap < -refHeight * 0.5) {
                            flushWord()
                        }
                    }

                    appendGlyph(g, g.text, currentText, prevGlyph) { newStart, x0, y0, x1, y1 ->
                        if (newStart) {
                            wx0 = x0; wy0 = y0; wx1 = x1; wy1 = y1
                        } else {
                            wx0 = min(wx0, x0); wy0 = min(wy0, y0)
                            wx1 = max(wx1, x1); wy1 = max(wy1, y1)
                        }
                    }
                    prevGlyph = g
                }
                flushWord()
            }

            return words.sortedWith(compareBy({ (it.y0 / 2.0).toInt() }, { it.x0 }))
        }

        private inline fun appendGlyph(
            g: RawGlyph,
            chunk: String,
            sb: StringBuilder,
            prev: RawGlyph?,
            updateBounds: (isNew: Boolean, x0: Double, y0: Double, x1: Double, y1: Double) -> Unit,
        ) {
            val isNew = sb.isEmpty() || prev == null
            sb.append(chunk)
            updateBounds(isNew, g.x0, g.y0, g.x1, g.y1)
        }

        private fun isGarbledUnicode(text: String): Boolean {
            if (text.contains("(cid:")) return true
            return text.any { isGarbledChar(it) }
        }

        private fun isGarbledChar(c: Char): Boolean =
            c == '\uFFFD' ||
                c in '\uE000'..'\uF8FF' ||
                (c.code < 0x20 && c != '\t' && c != '\n' && c != '\r') ||
                c == '\u007F'
    }

    private object NullWriter : java.io.Writer() {
        override fun write(cbuf: CharArray, off: Int, len: Int) {}
        override fun flush() {}
        override fun close() {}
    }

    /**
     * [PDFGraphicsStreamEngine] subclass that captures:
     * - stroked axis-aligned line segments (`strokePath` / `fillAndStrokePath`),
     * - thin axis-aligned filled rectangles (`fillPath` / `fillAndStrokePath`, thickness `<= 3.5 pt`),
     *   emitting each thin rectangle's centerline segment (handles Skia/Google Docs PDF table borders),
     * - embedded XObject / inline image bounding boxes (`drawImage`) relative to visual page area.
     *
     * Note: PDFBox's `appendRectangle` / `moveTo` / `lineTo` operators already pass points
     * transformed by the Current Transformation Matrix (`CTM`). We then apply CropBox offset,
     * page rotation, and Y-flip so every coordinate shares the exact same top-down space as [GeoWord]s.
     */
    private class RulingAndImageExtractor(
        page: PDPage,
        private val transformer: PageCoordTransformer,
    ) : PDFGraphicsStreamEngine(page) {

        private val _segments = mutableListOf<GeoSegment>()
        private val seenSegments = HashSet<String>()

        private var pathStart: Pair<Double, Double>? = null
        private var currentPointUser: PointF? = null
        private var currentPointTopDown: Pair<Double, Double>? = null
        private val pendingLines = mutableListOf<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
        private val pendingRects = mutableListOf<List<Pair<Double, Double>>>()

        private val imageCoverageGrid = BooleanArray(COVERAGE_GRID_SIZE * COVERAGE_GRID_SIZE)
        var imageCount: Int = 0
            private set

        val segments: List<GeoSegment>
            get() = _segments

        fun computeImageCoverageRatio(): Double {
            if (imageCount == 0) return 0.0
            var covered = 0
            for (cell in imageCoverageGrid) {
                if (cell) covered += 1
            }
            return (covered.toDouble() / imageCoverageGrid.size.toDouble()).coerceIn(0.0, 1.0)
        }

        override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {
            pendingRects.add(
                listOf(
                    transformer.toTopDown(p0.x.toDouble(), p0.y.toDouble()),
                    transformer.toTopDown(p1.x.toDouble(), p1.y.toDouble()),
                    transformer.toTopDown(p2.x.toDouble(), p2.y.toDouble()),
                    transformer.toTopDown(p3.x.toDouble(), p3.y.toDouble()),
                ),
            )
        }

        override fun moveTo(x: Float, y: Float) {
            val pt = transformer.toTopDown(x.toDouble(), y.toDouble())
            pathStart = pt
            currentPointTopDown = pt
            currentPointUser = PointF(x, y)
        }

        override fun lineTo(x: Float, y: Float) {
            val next = transformer.toTopDown(x.toDouble(), y.toDouble())
            currentPointTopDown?.let { prev ->
                pendingLines.add(prev to next)
            }
            currentPointTopDown = next
            currentPointUser = PointF(x, y)
        }

        override fun curveTo(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            x3: Float,
            y3: Float,
        ) {
            // Curves are not table rulings, but advance current point cleanly.
            val next = transformer.toTopDown(x3.toDouble(), y3.toDouble())
            currentPointTopDown = next
            currentPointUser = PointF(x3, y3)
        }

        override fun getCurrentPoint(): PointF? = currentPointUser

        override fun closePath() {
            val start = pathStart
            val current = currentPointTopDown
            if (start != null && current != null) {
                if (abs(start.first - current.first) > 0.01 || abs(start.second - current.second) > 0.01) {
                    pendingLines.add(current to start)
                }
                currentPointTopDown = start
            }
        }

        override fun endPath() {
            clearPendingPath()
        }

        override fun strokePath() {
            if (!isNearWhiteStroke()) {
                for ((a, b) in pendingLines) {
                    addAxisAlignedSegment(a.first, a.second, b.first, b.second)
                }
                for (rect in pendingRects) {
                    for (i in rect.indices) {
                        val a = rect[i]
                        val b = rect[(i + 1) % rect.size]
                        addAxisAlignedSegment(a.first, a.second, b.first, b.second)
                    }
                }
            }
            clearPendingPath()
        }

        override fun fillPath(windingRule: Path.FillType) {
            if (!isNearWhiteFill()) {
                emitThinFilledRectCenterlines()
            }
            clearPendingPath()
        }

        override fun fillAndStrokePath(windingRule: Path.FillType) {
            if (!isNearWhiteFill()) {
                emitThinFilledRectCenterlines()
            }
            if (!isNearWhiteStroke()) {
                for ((a, b) in pendingLines) {
                    addAxisAlignedSegment(a.first, a.second, b.first, b.second)
                }
                for (rect in pendingRects) {
                    for (i in rect.indices) {
                        val a = rect[i]
                        val b = rect[(i + 1) % rect.size]
                        addAxisAlignedSegment(a.first, a.second, b.first, b.second)
                    }
                }
            }
            clearPendingPath()
        }

        override fun clip(windingRule: Path.FillType) {
            // Do not clear pending path; PDFBox calls endPath() immediately after clip().
        }

        override fun shadingFill(shadingName: COSName?) {
            // No table ruling segments produced by shadings.
        }

        override fun drawImage(pdImage: PDImage?) {
            val ctm = graphicsState?.currentTransformationMatrix ?: return
            // Transform the unit square [0,1]x[0,1] through the CTM, then into top-down visual coordinates.
            val corners = listOf(
                0f to 0f,
                1f to 0f,
                1f to 1f,
                0f to 1f,
            ).map { (ux, uy) ->
                val p = ctm.transformPoint(ux, uy)
                transformer.toTopDown(p.x.toDouble(), p.y.toDouble())
            }

            val pageW = transformer.visualWidth
            val pageH = transformer.visualHeight
            if (pageW <= 0.0 || pageH <= 0.0) return

            val x0 = corners.minOf { it.first }.coerceIn(0.0, pageW)
            val x1 = corners.maxOf { it.first }.coerceIn(0.0, pageW)
            val y0 = corners.minOf { it.second }.coerceIn(0.0, pageH)
            val y1 = corners.maxOf { it.second }.coerceIn(0.0, pageH)

            if (x1 <= x0 || y1 <= y0) return
            imageCount += 1

            val gx0 = floor((x0 / pageW) * COVERAGE_GRID_SIZE).toInt().coerceIn(0, COVERAGE_GRID_SIZE - 1)
            val gx1 = (ceil((x1 / pageW) * COVERAGE_GRID_SIZE).toInt() - 1).coerceIn(gx0, COVERAGE_GRID_SIZE - 1)
            val gy0 = floor((y0 / pageH) * COVERAGE_GRID_SIZE).toInt().coerceIn(0, COVERAGE_GRID_SIZE - 1)
            val gy1 = (ceil((y1 / pageH) * COVERAGE_GRID_SIZE).toInt() - 1).coerceIn(gy0, COVERAGE_GRID_SIZE - 1)

            for (gy in gy0..gy1) {
                val rowOffset = gy * COVERAGE_GRID_SIZE
                for (gx in gx0..gx1) {
                    imageCoverageGrid[rowOffset + gx] = true
                }
            }
        }

        private fun emitThinFilledRectCenterlines() {
            // 1. Explicit rectangle operators (`re`)
            for (rect in pendingRects) {
                val x0 = rect.minOf { it.first }
                val x1 = rect.maxOf { it.first }
                val y0 = rect.minOf { it.second }
                val y1 = rect.maxOf { it.second }
                maybeEmitThinRect(x0, y0, x1, y1)
            }

            // 2. Closed 4-line axis-aligned rectangular subpaths (common in Skia / Google Docs PDFs)
            if (pendingLines.size == 4) {
                val allX = pendingLines.flatMap { listOf(it.first.first, it.second.first) }
                val allY = pendingLines.flatMap { listOf(it.first.second, it.second.second) }
                val x0 = allX.min()
                val x1 = allX.max()
                val y0 = allY.min()
                val y1 = allY.max()
                val allAxisAligned = pendingLines.all { (a, b) ->
                    abs(a.first - b.first) <= AXIS_ALIGN_TOLERANCE_PT ||
                        abs(a.second - b.second) <= AXIS_ALIGN_TOLERANCE_PT
                }
                if (allAxisAligned) {
                    maybeEmitThinRect(x0, y0, x1, y1)
                }
            }
        }

        private fun maybeEmitThinRect(x0: Double, y0: Double, x1: Double, y1: Double) {
            val w = x1 - x0
            val h = y1 - y0
            val thin = min(w, h)
            val span = max(w, h)
            if (thin <= THIN_RECT_MAX_THICKNESS_PT && span >= MIN_FILLED_RECT_LENGTH_PT) {
                if (w < h) {
                    val cx = (x0 + x1) / 2.0
                    addAxisAlignedSegment(cx, y0, cx, y1)
                } else {
                    val cy = (y0 + y1) / 2.0
                    addAxisAlignedSegment(x0, cy, x1, cy)
                }
            }
        }

        private fun addAxisAlignedSegment(ax: Double, ay: Double, bx: Double, by: Double) {
            val x0 = min(ax, bx)
            val x1 = max(ax, bx)
            val y0 = min(ay, by)
            val y1 = max(ay, by)
            val dx = x1 - x0
            val dy = y1 - y0

            val isVertical = dx <= AXIS_ALIGN_TOLERANCE_PT && dy >= MIN_SEGMENT_LENGTH_PT
            val isHorizontal = dy <= AXIS_ALIGN_TOLERANCE_PT && dx >= MIN_SEGMENT_LENGTH_PT
            if (!isVertical && !isHorizontal) return

            val rx0 = round2(x0)
            val ry0 = round2(y0)
            val rx1 = round2(x1)
            val ry1 = round2(y1)
            val key = "$rx0,$ry0,$rx1,$ry1"
            if (seenSegments.add(key)) {
                _segments.add(GeoSegment(rx0, ry0, rx1, ry1))
            }
        }

        private fun isNearWhiteFill(): Boolean {
            val color = runCatching { graphicsState?.nonStrokingColor }.getOrNull() ?: return false
            return luminanceOf(color.components) > WHITE_FILL_LUMINANCE_THRESHOLD
        }

        private fun isNearWhiteStroke(): Boolean {
            val color = runCatching { graphicsState?.strokingColor }.getOrNull() ?: return false
            return luminanceOf(color.components) > WHITE_FILL_LUMINANCE_THRESHOLD
        }

        private fun luminanceOf(components: FloatArray?): Double {
            if (components == null || components.isEmpty()) return 0.0
            return when (components.size) {
                1 -> components[0].toDouble()
                3 -> 0.2126 * components[0] + 0.7152 * components[1] + 0.0722 * components[2]
                4 -> {
                    // CMYK approximation
                    val c = components[0].toDouble()
                    val m = components[1].toDouble()
                    val y = components[2].toDouble()
                    val k = components[3].toDouble()
                    val r = (1.0 - c) * (1.0 - k)
                    val g = (1.0 - m) * (1.0 - k)
                    val b = (1.0 - y) * (1.0 - k)
                    0.2126 * r + 0.7152 * g + 0.0722 * b
                }
                else -> 0.0
            }
        }

        private fun clearPendingPath() {
            pendingLines.clear()
            pendingRects.clear()
            pathStart = null
            currentPointTopDown = null
            currentPointUser = null
        }
    }
}
