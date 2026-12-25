package io.github.ksvxydv.bunkmath.domain.scan.image

/** Positioned word emitted by an on-device OCR engine in crop-local pixel coordinates. */
data class OcrWord(
    val text: String,
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
)

/** Result of running OCR over a single cell crop or legend region. */
data class CellOcrResult(
    val words: List<OcrWord>,
    val rawText: String,
    val confidence: Float? = null,
    val failed: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Pure-Kotlin interface abstracting on-device OCR (implemented by `MlKitOcrSource` in `data/`).
 */
interface CellOcrSource {
    /**
     * Recognizes text inside a single cell crop. Implementations should upscale by
     * [upscaleFactor] (2x–3x) with clean white [paddingPx] padding before running OCR.
     */
    suspend fun recognizeCrop(
        crop: GrayscaleImage,
        upscaleFactor: Int = 2,
        paddingPx: Int = 12,
    ): CellOcrResult

    /** Recognizes text inside a larger page region (e.g., faculty/course legend). */
    suspend fun recognizeRegion(
        region: GrayscaleImage,
        paddingPx: Int = 12,
    ): CellOcrResult = recognizeCrop(
        crop = region,
        upscaleFactor = 1,
        paddingPx = paddingPx,
    )

    /** Releases underlying native/Play Services OCR resources when done. */
    fun close() {}
}
