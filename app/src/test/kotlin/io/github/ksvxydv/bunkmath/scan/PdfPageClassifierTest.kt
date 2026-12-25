package io.github.ksvxydv.bunkmath.scan

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PdfPageClassifierTest {

    private lateinit var source: PdfBoxGeometrySource

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        PDFBoxResourceLoader.init(context)
        source = PdfBoxGeometrySource(context)
    }

    @Test
    fun scannedImageOnlyPdf_routesToImageFallbackAsScannedImage() = runTest {
        val pdfBytes = createImagePdf(invisibleOcrText = null)
        val extraction = source.extract(ByteArrayInputStream(pdfBytes))
        assertTrue("Expected Success but got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document

        val meta = doc.pages.single().metadata
        assertTrue("Expected image coverage >= 0.60, got ${meta.imageCoverageRatio}", meta.imageCoverageRatio >= 0.60)
        assertEquals(0, meta.visibleCharCount)

        val decision = PdfPageClassifier.classifyDocument(doc)
        assertTrue("Expected ImageFallback but got $decision", decision is PdfRoutingDecision.ImageFallback)
        val fallback = decision as PdfRoutingDecision.ImageFallback
        assertEquals(listOf(0), fallback.imagePageIndices)
        assertEquals(PdfPageKind.SCANNED_IMAGE, fallback.classifications.single().kind)
    }

    @Test
    fun invisibleTextOcrOverlayPdf_routesToImageFallbackAsOcrOverlayAndRetainsHints() = runTest {
        val pdfBytes = createImagePdf(invisibleOcrText = "Monday 08:00-09:00 Algorithms Room 101")
        val extraction = source.extract(ByteArrayInputStream(pdfBytes))
        assertTrue("Expected Success but got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document

        val meta = doc.pages.single().metadata
        assertTrue("Expected image coverage >= 0.60, got ${meta.imageCoverageRatio}", meta.imageCoverageRatio >= 0.60)
        assertEquals(0, meta.visibleCharCount)
        assertTrue("Expected invisible chars > 0", meta.invisibleCharCount > 0)
        assertEquals(1.0, meta.invisibleTextRatio, 1e-6)
        assertTrue("Expected invisible hint words retained", meta.invisibleWords.isNotEmpty())
        assertTrue("Visible geometry words must exclude hidden OCR text", doc.pages.single().geometry.words.isEmpty())

        val decision = PdfPageClassifier.classifyDocument(doc)
        assertTrue("Expected ImageFallback but got $decision", decision is PdfRoutingDecision.ImageFallback)
        val fallback = decision as PdfRoutingDecision.ImageFallback
        assertEquals(listOf(0), fallback.imagePageIndices)
        assertEquals(PdfPageKind.OCR_OVERLAY, fallback.classifications.single().kind)
    }

    @Test
    fun garbledTextPdf_routesToImageFallbackAsGarbledText() = runTest {
        val pdfBytes = ByteArrayOutputStream().use { out ->
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.LETTER)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 10f)
                    cs.newLineAtOffset(40f, 700f)
                    // Heavy symbol/garbage noise with no valid timetable header or legend vocabulary
                    cs.showText("~~~###$$$%%%^^^***|||<<<>>>~~~###$$$%%%^^^***")
                    cs.newLineAtOffset(0f, -14f)
                    cs.showText("<<<>>>===~~~###$$$%%%^^^***|||\\\\~~~###$$$")
                    cs.newLineAtOffset(0f, -14f)
                    cs.showText("^^^***~~~###$$$%%%<<<>>>===~~~###$$$%%%")
                    cs.endText()
                }
                doc.save(out)
            }
            out.toByteArray()
        }

        val extraction = source.extract(ByteArrayInputStream(pdfBytes))
        assertTrue("Expected Success but got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document

        val decision = PdfPageClassifier.classifyDocument(doc)
        assertTrue("Expected ImageFallback but got $decision", decision is PdfRoutingDecision.ImageFallback)
        val fallback = decision as PdfRoutingDecision.ImageFallback
        assertEquals(listOf(0), fallback.imagePageIndices)
        assertEquals(PdfPageKind.GARBLED_TEXT, fallback.classifications.single().kind)
    }

    @Test
    fun pdfExceeding12Pages_failsWithStructuredTooManyPagesError() = runTest {
        val pdfBytes = ByteArrayOutputStream().use { out ->
            PDDocument().use { doc ->
                repeat(13) {
                    doc.addPage(PDPage(PDRectangle.LETTER))
                }
                doc.save(out)
            }
            out.toByteArray()
        }

        val extraction = source.extract(ByteArrayInputStream(pdfBytes))
        assertTrue("Expected Failure but got $extraction", extraction is PdfExtractionResult.Failure)
        val failure = extraction as PdfExtractionResult.Failure
        assertEquals(PdfErrorKind.TOO_MANY_PAGES, failure.kind)
        assertEquals(PdfGeometrySource.MAX_PAGES.toLong(), failure.limit)
        assertEquals(13L, failure.actual)
    }

    @Test
    fun pdfStreamExceeding25Mb_failsWithStructuredFileTooLargeErrorWithoutBuffering() = runTest {
        val oversizedLength = PdfGeometrySource.MAX_FILE_BYTES + 4096L
        val syntheticLargeStream = object : InputStream() {
            private var remaining = oversizedLength
            private val header = "%PDF-1.4\n".toByteArray()
            private var headerPos = 0

            override fun read(): Int {
                if (remaining <= 0L) return -1
                remaining -= 1L
                return if (headerPos < header.size) header[headerPos++].toInt() else ' '.code
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0L) return -1
                val toRead = minOf(len.toLong(), remaining).toInt()
                var written = 0
                while (written < toRead && headerPos < header.size) {
                    b[off + written] = header[headerPos++]
                    written += 1
                }
                if (written < toRead) {
                    b.fill(' '.code.toByte(), off + written, off + toRead)
                }
                remaining -= toRead.toLong()
                return toRead
            }
        }

        val extraction = source.extract(syntheticLargeStream)
        assertTrue("Expected Failure but got $extraction", extraction is PdfExtractionResult.Failure)
        val failure = extraction as PdfExtractionResult.Failure
        assertEquals(PdfErrorKind.FILE_TOO_LARGE, failure.kind)
        assertEquals(PdfGeometrySource.MAX_FILE_BYTES, failure.limit)
        assertTrue((failure.actual ?: 0L) > PdfGeometrySource.MAX_FILE_BYTES)
    }

    private fun createImagePdf(invisibleOcrText: String?): ByteArray {
        val pngBytes = buildMinimalSolidPng(width = 16, height = 16)
        return ByteArrayOutputStream().use { out ->
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.LETTER)
                doc.addPage(page)
                val pdImage = PDImageXObject.createFromByteArray(doc, pngBytes, "scan.png")
                PDPageContentStream(doc, page).use { cs ->
                    cs.drawImage(
                        pdImage,
                        0f,
                        0f,
                        page.mediaBox.width,
                        page.mediaBox.height,
                    )
                    if (invisibleOcrText != null) {
                        cs.beginText()
                        cs.setRenderingMode(RenderingMode.NEITHER)
                        cs.setFont(PDType1Font.HELVETICA, 12f)
                        cs.newLineAtOffset(40f, 700f)
                        cs.showText(invisibleOcrText)
                        cs.endText()
                    }
                }
                doc.save(out)
            }
            out.toByteArray()
        }
    }

    /** Generates a valid uncompressed-palette-free 8-bit RGB PNG using only JDK APIs (zero java.awt). */
    private fun buildMinimalSolidPng(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream().apply {
            writeIntBE(width)
            writeIntBE(height)
            write(8) // bit depth
            write(2) // color type RGB
            write(0) // compression
            write(0) // filter
            write(0) // interlace
        }.toByteArray()
        writePngChunk(out, "IHDR", ihdr)

        val raw = ByteArrayOutputStream()
        repeat(height) {
            raw.write(0) // filter byte None
            repeat(width) {
                raw.write(240)
                raw.write(240)
                raw.write(240)
            }
        }
        val deflater = Deflater()
        deflater.setInput(raw.toByteArray())
        deflater.finish()
        val idat = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            idat.write(buf, 0, count)
        }
        deflater.end()
        writePngChunk(out, "IDAT", idat.toByteArray())
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeIntBE(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.writeIntBE(data.size)
        out.write(typeBytes)
        out.write(data)
        val crc = java.util.zip.CRC32()
        crc.update(typeBytes)
        crc.update(data)
        out.writeIntBE(crc.value.toInt())
    }
}
