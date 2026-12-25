package io.github.ksvxydv.bunkmath.data.ai

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfDocumentGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.max

/** Result of preparing a single user-selected timetable image or PDF for scanning. */
sealed interface MediaPrepResult {
    data class Success(
        val mimeType: String,
        val base64Data: String,
    ) : MediaPrepResult

    /** Streamed PDF result produced without loading the file into a `ByteArray` or Base64 string. */
    data class StreamedPdf(
        val tempFilePath: String?,
        val sizeBytes: Long,
        val pageCount: Int,
        val documentGeometry: PdfDocumentGeometry,
        val routingDecision: PdfRoutingDecision,
    ) : MediaPrepResult

    data class Error(
        val message: String,
        val errorKind: PdfErrorKind? = null,
    ) : MediaPrepResult
}

/** Encoded image payload retained solely for local preprocessing interfaces. */
@kotlinx.serialization.Serializable
data class ScanMediaPayload(
    val mimeType: String,
    val base64Data: String,
)

/** Result of preparing 1–4 timetable images or a streamed PDF. */
sealed interface MediaPrepListResult {
    data class Success(val files: List<ScanMediaPayload>) : MediaPrepListResult
    data class ImagesReady(val images: List<PreparedImageFile>) : MediaPrepListResult
    data class PdfReady(val pdf: MediaPrepResult.StreamedPdf) : MediaPrepListResult
    data class Error(
        val message: String,
        val errorKind: PdfErrorKind? = null,
    ) : MediaPrepListResult
}

/** Structured result of streaming and classifying a PDF directly via `ContentResolver.openInputStream`. */
sealed interface PdfStreamPrepResult {
    data class Success(
        val tempFile: File?,
        val sizeBytes: Long,
        val pageCount: Int,
        val documentGeometry: PdfDocumentGeometry,
        val routingDecision: PdfRoutingDecision,
    ) : PdfStreamPrepResult

    data class Error(
        val kind: PdfErrorKind,
        val message: String,
        val limit: Long? = null,
        val actual: Long? = null,
    ) : PdfStreamPrepResult
}

/** Losslessly prepared local image file ready for on-device quality gating, grid detection, and OCR. */
data class PreparedImageFile(
    val sourceUri: String,
    val tempFilePath: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
)

/** Result of preparing 1–4 images losslessly as local PNG files for on-device OCR. */
sealed interface PreparedImagesResult {
    data class Success(val images: List<PreparedImageFile>) : PreparedImagesResult
    data class Error(val message: String) : PreparedImagesResult
}

/** Preprocesses images losslessly (PNG, EXIF-oriented) and streams PDFs directly through [PdfGeometrySource]. */
interface TimetableMediaPreprocessor {
    suspend fun prepare(uriString: String, explicitMimeType: String? = null): MediaPrepResult

    suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult

    /**
     * Decodes 1–4 images with EXIF orientation applied and persists lossless PNG files inside
     * app cache so the on-device image pipeline never passes through lossy JPEG or Base64.
     */
    suspend fun prepareImagesLossless(inputs: List<Pair<Uri, String?>>): PreparedImagesResult =
        PreparedImagesResult.Error("On-device lossless image preparation is not configured.")

    /** Streams a PDF URI on `Dispatchers.Default` with hard caps (max 12 pages, max 25 MB). */
    suspend fun preparePdfStream(
        uri: Uri,
        explicitMimeType: String? = null,
        writeTempFile: Boolean = false,
    ): PdfStreamPrepResult = PdfStreamPrepResult.Error(
        kind = PdfErrorKind.IO_ERROR,
        message = "PDF streaming is not configured.",
    )

    /** Deletes temporary camera capture files created inside app cache; no-op for external URIs. */
    fun cleanupTempCapture(uriString: String?) {}

    /** Deletes all temporary camera capture files in [uriStrings]. */
    fun cleanupTempCaptures(uriStrings: Collection<String>) {
        uriStrings.forEach { cleanupTempCapture(it) }
    }
}

@Singleton
class AndroidMediaPreprocessor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val pdfGeometrySource: PdfGeometrySource,
) : TimetableMediaPreprocessor {

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun prepare(
        uriString: String,
        explicitMimeType: String?,
    ): MediaPrepResult = prepareSingle(
        uriString = uriString,
        explicitMimeType = explicitMimeType,
        maxEdgePx = MAX_IMAGE_EDGE_PX,
    )

    override suspend fun prepareAll(
        inputs: List<Pair<Uri, String?>>,
    ): MediaPrepListResult = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        if (inputs.isEmpty()) {
            return@withContext MediaPrepListResult.Error("Please select at least one timetable image or PDF.")
        }
        if (inputs.size > MAX_FILES_PER_SCAN) {
            return@withContext MediaPrepListResult.Error(
                "You can select up to $MAX_FILES_PER_SCAN timetable screenshots at once.",
            )
        }

        // Route single PDF inputs through the streaming geometry adapter (zero Base64, zero full-file ByteArray).
        if (inputs.size == 1) {
            val (onlyUri, onlyMime) = inputs.first()
            val resolvedMime = resolveMimeType(context.contentResolver, onlyUri, onlyMime)
            if (resolvedMime == MIME_PDF) {
                return@withContext when (
                    val pdfResult = preparePdfStream(
                        uri = onlyUri,
                        explicitMimeType = onlyMime,
                        writeTempFile = true,
                    )
                ) {
                    is PdfStreamPrepResult.Error -> MediaPrepListResult.Error(
                        message = pdfResult.message,
                        errorKind = pdfResult.kind,
                    )
                    is PdfStreamPrepResult.Success -> MediaPrepListResult.PdfReady(
                        MediaPrepResult.StreamedPdf(
                            tempFilePath = pdfResult.tempFile?.absolutePath,
                            sizeBytes = pdfResult.sizeBytes,
                            pageCount = pdfResult.pageCount,
                            documentGeometry = pdfResult.documentGeometry,
                            routingDecision = pdfResult.routingDecision,
                        ),
                    )
                }
            }
        }

        // Prepare 1–4 images losslessly as local PNG files (zero lossy JPEG, zero Base64 bloat).
        return@withContext when (val prepared = prepareImagesLossless(inputs)) {
            is PreparedImagesResult.Error -> MediaPrepListResult.Error(message = prepared.message)
            is PreparedImagesResult.Success -> MediaPrepListResult.ImagesReady(prepared.images)
        }
    }

    override suspend fun prepareImagesLossless(
        inputs: List<Pair<Uri, String?>>,
    ): PreparedImagesResult = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        if (inputs.isEmpty()) {
            return@withContext PreparedImagesResult.Error("Please select at least one timetable image.")
        }
        if (inputs.size > MAX_FILES_PER_SCAN) {
            return@withContext PreparedImagesResult.Error(
                "You can select up to $MAX_FILES_PER_SCAN timetable screenshots at once.",
            )
        }
        val resolver = context.contentResolver
        val prepared = ArrayList<PreparedImageFile>(inputs.size)
        for ((uri, explicitMime) in inputs) {
            coroutineContext.ensureActive()
            val resolvedMime = resolveMimeType(resolver, uri, explicitMime)
                ?: return@withContext PreparedImagesResult.Error("Could not determine file type.")
            if (resolvedMime == MIME_PDF) {
                prepared.forEach { runCatching { File(it.tempFilePath).delete() } }
                return@withContext PreparedImagesResult.Error("Please scan PDF files one at a time.")
            }
            if (!resolvedMime.startsWith("image/")) {
                prepared.forEach { runCatching { File(it.tempFilePath).delete() } }
                return@withContext PreparedImagesResult.Error("Unsupported file format. Please choose an image or PDF.")
            }
            when (val result = persistLosslessImage(resolver, uri, MAX_IMAGE_EDGE_PX)) {
                is PreparedImagesResult.Error -> {
                    prepared.forEach { runCatching { File(it.tempFilePath).delete() } }
                    return@withContext result
                }
                is PreparedImagesResult.Success -> prepared.addAll(result.images)
            }
        }
        PreparedImagesResult.Success(prepared)
    }

    private suspend fun prepareSingle(
        uriString: String,
        explicitMimeType: String?,
        maxEdgePx: Int,
    ): MediaPrepResult = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            ?: return@withContext MediaPrepResult.Error("Invalid file location.")

        val resolver = context.contentResolver
        val resolvedMime = resolveMimeType(resolver, uri, explicitMimeType)
            ?: return@withContext MediaPrepResult.Error("Could not determine file type.")

        when {
            resolvedMime.startsWith("image/") -> processImage(resolver, uri, maxEdgePx)
            resolvedMime == MIME_PDF -> processPdf(resolver, uri)
            else -> MediaPrepResult.Error("Unsupported file format. Please choose an image or PDF.")
        }
    }

    override fun cleanupTempCapture(uriString: String?) {
        val target = uriString?.takeIf { it.isNotBlank() } ?: return
        cleanupScope.launch {
            deleteTempCaptureFile(context, target)
        }
    }

    private fun resolveMimeType(
        resolver: ContentResolver,
        uri: Uri,
        explicitMimeType: String?,
    ): String? {
        val direct = explicitMimeType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: resolver.getType(uri)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (direct != null && direct != "application/octet-stream") {
            return direct
        }
        val extension = MimeTypeMap.getFileExtensionFromUrl(uri.toString())
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return direct
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.lowercase() ?: direct
    }

    private suspend fun processImage(
        resolver: ContentResolver,
        uri: Uri,
        maxEdgePx: Int,
    ): MediaPrepResult {
        var transformed: Bitmap? = null
        return try {
            transformed = decodeOrientedBitmap(resolver, uri, maxEdgePx)
                ?: return MediaPrepResult.Error("Could not decode the selected image.")

            coroutineContext.ensureActive()
            val output = ByteArrayOutputStream(128 * 1024)
            val compressed = transformed.compress(Bitmap.CompressFormat.PNG, 100, output)
            transformed.recycle()
            transformed = null

            if (!compressed) {
                return MediaPrepResult.Error("Failed to encode timetable image losslessly.")
            }
            val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            MediaPrepResult.Success(mimeType = MIME_PNG, base64Data = encoded)
        } catch (_: SecurityException) {
            MediaPrepResult.Error("Permission to read the selected image was denied.")
        } catch (_: IOException) {
            MediaPrepResult.Error("Failed to read the selected image.")
        } catch (_: OutOfMemoryError) {
            MediaPrepResult.Error("Image is too large to process on this device.")
        } finally {
            transformed?.recycle()
        }
    }

    private suspend fun persistLosslessImage(
        resolver: ContentResolver,
        uri: Uri,
        maxEdgePx: Int,
    ): PreparedImagesResult {
        var transformed: Bitmap? = null
        var tempFile: File? = null
        return try {
            transformed = decodeOrientedBitmap(resolver, uri, maxEdgePx)
                ?: return PreparedImagesResult.Error("Could not decode the selected image.")

            coroutineContext.ensureActive()
            val capturesDir = File(context.cacheDir, CAPTURES_DIR_NAME).apply { mkdirs() }
            val target = File.createTempFile("timetable_img_", ".png", capturesDir)
            tempFile = target
            val compressed = target.outputStream().buffered().use { out ->
                transformed.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val outW = transformed.width
            val outH = transformed.height
            transformed.recycle()
            transformed = null

            if (!compressed) {
                target.delete()
                return PreparedImagesResult.Error("Failed to save timetable image losslessly.")
            }
            PreparedImagesResult.Success(
                listOf(
                    PreparedImageFile(
                        sourceUri = uri.toString(),
                        tempFilePath = target.absolutePath,
                        width = outW,
                        height = outH,
                        mimeType = MIME_PNG,
                    ),
                ),
            )
        } catch (_: SecurityException) {
            tempFile?.delete()
            PreparedImagesResult.Error("Permission to read the selected image was denied.")
        } catch (_: IOException) {
            tempFile?.delete()
            PreparedImagesResult.Error("Failed to read the selected image.")
        } catch (_: OutOfMemoryError) {
            tempFile?.delete()
            PreparedImagesResult.Error("Image is too large to process on this device.")
        } finally {
            transformed?.recycle()
        }
    }

    private suspend fun decodeOrientedBitmap(
        resolver: ContentResolver,
        uri: Uri,
        maxEdgePx: Int,
    ): Bitmap? {
        var decoded: Bitmap? = null
        try {
            coroutineContext.ensureActive()
            val orientation = readExifOrientation(resolver, uri)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = resolver.openInputStream(uri) ?: return null
            boundsStream.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            coroutineContext.ensureActive()
            val initialSampleSize = calculateInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxEdgePx = maxEdgePx,
            )
            decoded = decodeWithOomRetry(resolver, uri, initialSampleSize) ?: return null

            coroutineContext.ensureActive()
            val transformed = transformBitmapSinglePass(decoded, orientation, maxEdgePx)
            if (transformed !== decoded) {
                decoded.recycle()
                decoded = null
            }
            return transformed
        } catch (t: Throwable) {
            decoded?.recycle()
            throw t
        }
    }

    private fun decodeWithOomRetry(
        resolver: ContentResolver,
        uri: Uri,
        initialSampleSize: Int,
    ): Bitmap? {
        var sampleSize = initialSampleSize.coerceAtLeast(1)
        repeat(2) { attempt ->
            try {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                return resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }
            } catch (oom: OutOfMemoryError) {
                if (attempt == 1) throw oom
                sampleSize *= 2
            }
        }
        return null
    }

    private fun readExifOrientation(resolver: ContentResolver, uri: Uri): Int =
        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    /**
     * Combines EXIF orientation correction and max-edge downscaling into a single [Matrix]
     * transformation so 12MP-50MP photos never allocate an intermediate full-resolution rotated bitmap.
     */
    private fun transformBitmapSinglePass(
        bitmap: Bitmap,
        orientation: Int,
        maxEdgePx: Int,
    ): Bitmap {
        val matrix = Matrix()
        var needsTransform = false

        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> {
                matrix.postRotate(90f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_ROTATE_180 -> {
                matrix.postRotate(180f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> {
                matrix.postRotate(270f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.postScale(1f, -1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
        }

        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxEdgePx) {
            val scale = maxEdgePx.toFloat() / longest.toFloat()
            matrix.postScale(scale, scale)
            needsTransform = true
        }

        if (!needsTransform) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    override suspend fun preparePdfStream(
        uri: Uri,
        explicitMimeType: String?,
        writeTempFile: Boolean,
    ): PdfStreamPrepResult = withContext(Dispatchers.Default) {
        coroutineContext.ensureActive()
        val resolver = context.contentResolver
        processPdfStream(resolver = resolver, uri = uri, writeTempFile = writeTempFile)
    }

    private suspend fun processPdf(resolver: ContentResolver, uri: Uri): MediaPrepResult =
        when (val result = processPdfStream(resolver = resolver, uri = uri, writeTempFile = true)) {
            is PdfStreamPrepResult.Error -> MediaPrepResult.Error(
                message = result.message,
                errorKind = result.kind,
            )
            is PdfStreamPrepResult.Success -> MediaPrepResult.StreamedPdf(
                tempFilePath = result.tempFile?.absolutePath,
                sizeBytes = result.sizeBytes,
                pageCount = result.pageCount,
                documentGeometry = result.documentGeometry,
                routingDecision = result.routingDecision,
            )
        }

    private suspend fun processPdfStream(
        resolver: ContentResolver,
        uri: Uri,
        writeTempFile: Boolean,
    ): PdfStreamPrepResult = withContext(Dispatchers.Default) {
        var tempFile: File? = null
        try {
            coroutineContext.ensureActive()
            val reportedSize = queryReportedSize(resolver, uri)
            if (reportedSize != null && reportedSize > MAX_PDF_BYTES) {
                return@withContext PdfStreamPrepResult.Error(
                    kind = PdfErrorKind.FILE_TOO_LARGE,
                    message = "PDF exceeds the ${MAX_PDF_BYTES / (1024L * 1024L)} MB limit. Please upload a smaller file.",
                    limit = MAX_PDF_BYTES,
                    actual = reportedSize,
                )
            }
            if (reportedSize == 0L) {
                return@withContext PdfStreamPrepResult.Error(
                    kind = PdfErrorKind.EMPTY_FILE,
                    message = "Selected PDF file is empty.",
                )
            }

            val streamedBytes: Long
            val extraction: PdfExtractionResult
            if (writeTempFile) {
                val capturesDir = File(context.cacheDir, CAPTURES_DIR_NAME).apply { mkdirs() }
                val target = File.createTempFile("timetable_pdf_", ".pdf", capturesDir)
                tempFile = target

                streamedBytes = resolver.openInputStream(uri)?.use { input ->
                    copyStreamWithLimit(input, target, MAX_PDF_BYTES)
                } ?: run {
                    target.delete()
                    tempFile = null
                    return@withContext PdfStreamPrepResult.Error(
                        kind = PdfErrorKind.IO_ERROR,
                        message = "Unable to open the selected PDF.",
                    )
                }

                if (streamedBytes < 0L) {
                    val actualEstimate = -streamedBytes
                    target.delete()
                    tempFile = null
                    return@withContext PdfStreamPrepResult.Error(
                        kind = PdfErrorKind.FILE_TOO_LARGE,
                        message = "PDF exceeds the ${MAX_PDF_BYTES / (1024L * 1024L)} MB limit. Please upload a smaller file.",
                        limit = MAX_PDF_BYTES,
                        actual = actualEstimate,
                    )
                }

                if (streamedBytes == 0L) {
                    target.delete()
                    tempFile = null
                    return@withContext PdfStreamPrepResult.Error(
                        kind = PdfErrorKind.EMPTY_FILE,
                        message = "Selected PDF file is empty.",
                    )
                }

                extraction = target.inputStream().buffered().use { stream ->
                    pdfGeometrySource.extract(
                        inputStream = stream,
                        maxPages = MAX_PDF_PAGES,
                        maxBytes = MAX_PDF_BYTES,
                    )
                }
            } else {
                streamedBytes = reportedSize ?: -1L
                extraction = resolver.openInputStream(uri)?.buffered()?.use { stream ->
                    pdfGeometrySource.extract(
                        inputStream = stream,
                        maxPages = MAX_PDF_PAGES,
                        maxBytes = MAX_PDF_BYTES,
                    )
                } ?: return@withContext PdfStreamPrepResult.Error(
                    kind = PdfErrorKind.IO_ERROR,
                    message = "Unable to open the selected PDF.",
                )
            }

            when (extraction) {
                is PdfExtractionResult.Failure -> {
                    tempFile?.delete()
                    tempFile = null
                    PdfStreamPrepResult.Error(
                        kind = extraction.kind,
                        message = extraction.message,
                        limit = extraction.limit,
                        actual = extraction.actual,
                    )
                }
                is PdfExtractionResult.Success -> {
                    val routing = PdfPageClassifier.classifyDocument(extraction.document)
                    PdfStreamPrepResult.Success(
                        tempFile = tempFile,
                        sizeBytes = if (streamedBytes >= 0L) streamedBytes else 0L,
                        pageCount = extraction.document.pageCount,
                        documentGeometry = extraction.document,
                        routingDecision = routing,
                    )
                }
            }
        } catch (_: SecurityException) {
            tempFile?.delete()
            PdfStreamPrepResult.Error(
                kind = PdfErrorKind.IO_ERROR,
                message = "Permission to read the selected PDF was denied.",
            )
        } catch (_: IOException) {
            tempFile?.delete()
            PdfStreamPrepResult.Error(
                kind = PdfErrorKind.IO_ERROR,
                message = "Failed to read the selected PDF.",
            )
        } catch (_: OutOfMemoryError) {
            tempFile?.delete()
            PdfStreamPrepResult.Error(
                kind = PdfErrorKind.OUT_OF_MEMORY,
                message = "PDF is too large to process on this device.",
            )
        }
    }

    /**
     * Streams [input] into [target] in fixed 8 KiB chunks without allocating a full-file buffer.
     * Returns the total bytes written, or a negative value (`-bytesSeen`) if [maxBytes] is exceeded.
     */
    private suspend fun copyStreamWithLimit(
        input: java.io.InputStream,
        target: File,
        maxBytes: Long,
    ): Long {
        val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        target.outputStream().buffered().use { output ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(chunk)
                if (read <= 0) break
                total += read.toLong()
                if (total > maxBytes) {
                    return -total
                }
                output.write(chunk, 0, read)
            }
        }
        return total
    }

    private fun queryReportedSize(resolver: ContentResolver, uri: Uri): Long? {
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val size = cursor.getLong(idx)
                        if (size >= 0L) return size
                    }
                }
            }
        }
        return runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                fd.length.takeIf { it >= 0L }
            }
        }.getOrNull()
    }

    companion object {
        const val MAX_FILES_PER_SCAN: Int = 4
        /** Upper bound solely for OOM safety on 12MP–50MP photos; screenshots remain at native resolution. */
        const val MAX_IMAGE_EDGE_PX: Int = 4096
        const val MAX_PDF_PAGES: Int = PdfGeometrySource.MAX_PAGES
        const val MAX_PDF_BYTES: Long = PdfGeometrySource.MAX_FILE_BYTES
        const val MIME_PNG: String = "image/png"
        const val MIME_PDF: String = "application/pdf"
        const val CAPTURES_DIR_NAME: String = "scanner_captures"
        const val STALE_CAPTURE_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L

        internal fun calculateInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
            var sampleSize = 1
            var longest = max(width, height)
            while (longest / 2 >= maxEdgePx) {
                sampleSize *= 2
                longest /= 2
            }
            return sampleSize.coerceAtLeast(1)
        }

        /**
         * Deletes a temporary camera capture file inside `cacheDir/scanner_captures`.
         * Never deletes files outside the app's private capture cache directory.
         */
        fun deleteTempCaptureFile(context: Context, uriString: String?): Boolean {
            val raw = uriString?.takeIf { it.isNotBlank() } ?: return false
            val parsed = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
            val capturesDir = File(context.cacheDir, CAPTURES_DIR_NAME)
            val capturesRoot = runCatching { capturesDir.canonicalFile }.getOrNull() ?: return false

            val targetFile = when (parsed.scheme) {
                ContentResolver.SCHEME_CONTENT -> {
                    val expectedAuthority = "${context.packageName}.fileprovider"
                    if (parsed.authority != expectedAuthority) return false
                    val segments = parsed.pathSegments
                    if (segments.size != 2 || segments[0] != CAPTURES_DIR_NAME) return false
                    val fileName = segments[1]
                    if (fileName.isBlank() || fileName.contains('/') || fileName.contains("..")) return false
                    File(capturesDir, fileName)
                }
                ContentResolver.SCHEME_FILE -> {
                    val path = parsed.path ?: return false
                    File(path)
                }
                else -> return false
            }

            val canonicalTarget = runCatching { targetFile.canonicalFile }.getOrNull() ?: return false
            if (canonicalTarget.parentFile != capturesRoot || !canonicalTarget.exists()) {
                return false
            }
            return canonicalTarget.delete()
        }

        /** Removes orphaned camera capture files older than [maxAgeMs] from app cache. */
        fun cleanupStaleTempCaptures(
            context: Context,
            maxAgeMs: Long = STALE_CAPTURE_MAX_AGE_MS,
            nowMillis: Long = System.currentTimeMillis(),
        ) {
            val capturesDir = File(context.cacheDir, CAPTURES_DIR_NAME)
            if (!capturesDir.isDirectory) return
            val cutoff = nowMillis - maxAgeMs
            capturesDir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() <= cutoff) {
                    runCatching { file.delete() }
                }
            }
        }
    }
}
