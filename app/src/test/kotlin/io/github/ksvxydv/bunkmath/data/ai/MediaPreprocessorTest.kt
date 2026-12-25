package io.github.ksvxydv.bunkmath.data.ai

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class MediaPreprocessorTest {

    @Test
    fun prepare_encodesValidPngImageLosslesslyAsPngBase64() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File.createTempFile("sample_chart", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
            ByteArrayOutputStream().use { out ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                tempFile.writeBytes(out.toByteArray())
            }
            bitmap.recycle()

            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val result = preprocessor.prepare(Uri.fromFile(tempFile).toString(), "image/png")

            assertTrue("Expected Success but got $result", result is MediaPrepResult.Success)
            val success = result as MediaPrepResult.Success
            assertEquals(AndroidMediaPreprocessor.MIME_PNG, success.mimeType)
            assertTrue(success.base64Data.isNotBlank())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun prepare_streamsValidPdfWithoutBase64Encoding() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pdfFile = File.createTempFile("mnnit_stream", ".pdf", context.cacheDir)
        var createdTempPath: String? = null
        try {
            val resource = javaClass.classLoader
                ?.getResourceAsStream("fixtures/mnnit/mnnit_odd_2026_27.pdf")
                ?: error("Missing fixtures/mnnit/mnnit_odd_2026_27.pdf")
            resource.use { input ->
                pdfFile.outputStream().use { output -> input.copyTo(output) }
            }

            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val result = preprocessor.prepare(Uri.fromFile(pdfFile).toString(), "application/pdf")

            assertTrue("Expected StreamedPdf but got $result", result is MediaPrepResult.StreamedPdf)
            val streamed = result as MediaPrepResult.StreamedPdf
            createdTempPath = streamed.tempFilePath
            assertEquals(7, streamed.pageCount)
            assertTrue(streamed.routingDecision is PdfRoutingDecision.OfflineVector)
            assertTrue(streamed.sizeBytes > 0L)
        } finally {
            pdfFile.delete()
            createdTempPath?.let { File(it).delete() }
        }
    }

    @Test
    fun prepare_preservesCrispResolutionAndAppliesExifOrientationLosslessly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File.createTempFile("large_camera", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(3200, 2400, Bitmap.Config.ARGB_8888)
            tempFile.outputStream().use { out ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
            }
            bitmap.recycle()

            ExifInterface(tempFile.absolutePath).apply {
                setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_ROTATE_90.toString(),
                )
                saveAttributes()
            }

            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val result = preprocessor.prepare(Uri.fromFile(tempFile).toString(), "image/jpeg")

            assertTrue("Expected Success but got $result", result is MediaPrepResult.Success)
            val success = result as MediaPrepResult.Success
            assertEquals(AndroidMediaPreprocessor.MIME_PNG, success.mimeType)
            val decodedBytes = android.util.Base64.decode(success.base64Data, android.util.Base64.DEFAULT)
            // Verify PNG magic signature (0x89 0x50 0x4E 0x47).
            assertEquals(0x89.toByte(), decodedBytes[0])
            assertEquals(0x50.toByte(), decodedBytes[1])
            assertEquals(0x4E.toByte(), decodedBytes[2])
            assertEquals(0x47.toByte(), decodedBytes[3])
            val outBitmap = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
            try {
                val maxEdge = maxOf(outBitmap.width, outBitmap.height)
                assertTrue("Expected maxEdge <= ${AndroidMediaPreprocessor.MAX_IMAGE_EDGE_PX}, got $maxEdge", maxEdge <= AndroidMediaPreprocessor.MAX_IMAGE_EDGE_PX)
            } finally {
                outBitmap.recycle()
            }
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun prepareImagesLossless_persistsPngFilesWithoutBase64OrJpeg() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File.createTempFile("crisp_chart", ".png", context.cacheDir)
        var savedPath: String? = null
        try {
            val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
            tempFile.outputStream().use { out ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            bitmap.recycle()

            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val result = preprocessor.prepareImagesLossless(listOf(Uri.fromFile(tempFile) to "image/png"))
            assertTrue("Expected Success but got $result", result is PreparedImagesResult.Success)
            val img = (result as PreparedImagesResult.Success).images.single()
            savedPath = img.tempFilePath
            assertEquals(AndroidMediaPreprocessor.MIME_PNG, img.mimeType)
            assertEquals(1600, img.width)
            assertEquals(1200, img.height)
            assertTrue(File(img.tempFilePath).isFile)
        } finally {
            tempFile.delete()
            savedPath?.let { File(it).delete() }
        }
    }

    @Test
    fun deleteTempCaptureFile_deletesOnlyScannerCapturesInCacheDir() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val capturesDir = File(context.cacheDir, AndroidMediaPreprocessor.CAPTURES_DIR_NAME).apply { mkdirs() }
        val captureFile = File(capturesDir, "timetable_test_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val outsideFile = File(context.cacheDir, "keep_me.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        try {
            val providerUri = "content://${context.packageName}.fileprovider/scanner_captures/${captureFile.name}"
            assertTrue(AndroidMediaPreprocessor.deleteTempCaptureFile(context, providerUri))
            assertFalse(captureFile.exists())

            assertFalse(AndroidMediaPreprocessor.deleteTempCaptureFile(context, Uri.fromFile(outsideFile).toString()))
            assertTrue(outsideFile.exists())

            assertFalse(
                AndroidMediaPreprocessor.deleteTempCaptureFile(
                    context,
                    "content://media/external/images/media/42",
                ),
            )
        } finally {
            captureFile.delete()
            outsideFile.delete()
        }
    }

    @Test
    fun cleanupStaleTempCaptures_removesExpiredFilesAndKeepsFreshOnes() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val capturesDir = File(context.cacheDir, AndroidMediaPreprocessor.CAPTURES_DIR_NAME).apply { mkdirs() }
        val staleFile = File(capturesDir, "stale.jpg").apply { writeBytes(byteArrayOf(1)) }
        val freshFile = File(capturesDir, "fresh.jpg").apply { writeBytes(byteArrayOf(2)) }
        try {
            val now = 10_000_000L
            staleFile.setLastModified(now - 7_200_000L)
            freshFile.setLastModified(now - 60_000L)

            AndroidMediaPreprocessor.cleanupStaleTempCaptures(
                context = context,
                maxAgeMs = 3_600_000L,
                nowMillis = now,
            )

            assertFalse(staleFile.exists())
            assertTrue(freshFile.exists())
        } finally {
            staleFile.delete()
            freshFile.delete()
        }
    }

    @Test
    fun prepareAll_preparesMultipleScreenshotsLosslesslyAsLocalPngFiles() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file1 = File.createTempFile("page1", ".png", context.cacheDir)
        val file2 = File.createTempFile("page2", ".png", context.cacheDir)
        val createdPaths = mutableListOf<String>()
        try {
            val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
            file1.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            file2.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()

            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val result = preprocessor.prepareAll(
                listOf(
                    Uri.fromFile(file1) to "image/png",
                    Uri.fromFile(file2) to "image/png",
                ),
            )

            assertTrue("Expected ImagesReady but got $result", result is MediaPrepListResult.ImagesReady)
            val images = (result as MediaPrepListResult.ImagesReady).images
            createdPaths.addAll(images.map { it.tempFilePath })
            assertEquals(2, images.size)
            assertTrue(images.all { it.mimeType == AndroidMediaPreprocessor.MIME_PNG && File(it.tempFilePath).isFile })
            images.forEach { img ->
                val bytes = File(img.tempFilePath).readBytes()
                assertEquals(0x89.toByte(), bytes[0])
                assertEquals(0x50.toByte(), bytes[1])
                assertEquals(0x4E.toByte(), bytes[2])
                assertEquals(0x47.toByte(), bytes[3])
            }
        } finally {
            file1.delete()
            file2.delete()
            createdPaths.forEach { File(it).delete() }
        }
    }

    @Test
    fun prepareAll_rejectsMoreThanFourFilesOversizedPdfAndOverTwelvePages() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dummyFiles = (1..5).map { idx ->
            File.createTempFile("extra_$idx", ".png", context.cacheDir)
        }
        val oversizedPdf = File.createTempFile("too_big", ".pdf", context.cacheDir)
        val tooManyPagesPdf = File.createTempFile("too_many_pages", ".pdf", context.cacheDir)
        try {
            val preprocessor = AndroidMediaPreprocessor(context, PdfBoxGeometrySource(context))
            val tooManyResult = preprocessor.prepareAll(dummyFiles.map { Uri.fromFile(it) to "image/png" })
            assertTrue(tooManyResult is MediaPrepListResult.Error)
            assertTrue((tooManyResult as MediaPrepListResult.Error).message.contains("4"))

            // > 25 MB PDF must fail cleanly before parsing.
            java.io.RandomAccessFile(oversizedPdf, "rw").use { raf ->
                raf.setLength(AndroidMediaPreprocessor.MAX_PDF_BYTES + 1024L)
            }
            val tooLargeResult = preprocessor.prepareAll(
                listOf(Uri.fromFile(oversizedPdf) to "application/pdf"),
            )
            assertTrue("Expected Error but got $tooLargeResult", tooLargeResult is MediaPrepListResult.Error)
            val tooLargeErr = tooLargeResult as MediaPrepListResult.Error
            assertEquals(PdfErrorKind.FILE_TOO_LARGE, tooLargeErr.errorKind)
            assertTrue(tooLargeErr.message.contains("25 MB"))

            // 13-page PDF must fail cleanly with TOO_MANY_PAGES.
            PDDocument().use { doc ->
                repeat(13) { doc.addPage(PDPage(PDRectangle.LETTER)) }
                doc.save(tooManyPagesPdf)
            }
            val tooManyPagesResult = preprocessor.prepareAll(
                listOf(Uri.fromFile(tooManyPagesPdf) to "application/pdf"),
            )
            assertTrue("Expected Error but got $tooManyPagesResult", tooManyPagesResult is MediaPrepListResult.Error)
            val tooManyPagesErr = tooManyPagesResult as MediaPrepListResult.Error
            assertEquals(PdfErrorKind.TOO_MANY_PAGES, tooManyPagesErr.errorKind)
            assertTrue(tooManyPagesErr.message.contains("12"))
        } finally {
            dummyFiles.forEach { it.delete() }
            oversizedPdf.delete()
            tooManyPagesPdf.delete()
        }
    }
}
