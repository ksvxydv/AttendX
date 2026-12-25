package io.github.ksvxydv.bunkmath.data.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.image.ColorImage
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction for decoding lossless local images and rendering PDF pages at 200 dpi. */
interface LocalImageRasterizer {
    fun decodeImageFile(path: String): GrayscaleImage?
    fun decodeColorImageFile(path: String): ColorImage? = null
    fun renderPdfPage(pdfPath: String, pageIndex: Int, dpi: Int = DEFAULT_PDF_RENDER_DPI): GrayscaleImage?
    fun encodeImageFileAsLosslessPng(path: String, maxRawBytes: Int = DEFAULT_MAX_PNG_BYTES): ByteArray? = null
    fun renderPdfPageAsLosslessPng(pdfPath: String, pageIndex: Int, maxRawBytes: Int = DEFAULT_MAX_PNG_BYTES): ByteArray? = null

    companion object {
        const val DEFAULT_PDF_RENDER_DPI: Int = 200
        const val DEFAULT_MAX_PNG_BYTES: Int = 820_000
    }
}

/** Platform implementation backed by `BitmapFactory` and `PdfRenderer`. */
@Singleton
class AndroidImageRasterizer @Inject constructor() : LocalImageRasterizer {
    override fun decodeImageFile(path: String): GrayscaleImage? =
        AndroidBitmapGrayscale.decodeFileToGrayscale(File(path))

    override fun decodeColorImageFile(path: String): ColorImage? =
        AndroidBitmapGrayscale.decodeFileToColorImage(File(path))

    override fun renderPdfPage(pdfPath: String, pageIndex: Int, dpi: Int): GrayscaleImage? =
        AndroidBitmapGrayscale.renderPdfPageToGrayscale(File(pdfPath), pageIndex = pageIndex, dpi = dpi)

    override fun encodeImageFileAsLosslessPng(path: String, maxRawBytes: Int): ByteArray? =
        AndroidBitmapGrayscale.encodeImageFileAsLosslessPng(File(path), maxRawBytes = maxRawBytes)

    override fun renderPdfPageAsLosslessPng(pdfPath: String, pageIndex: Int, maxRawBytes: Int): ByteArray? =
        AndroidBitmapGrayscale.renderPdfPageAsLosslessPng(File(pdfPath), pageIndex = pageIndex, maxRawBytes = maxRawBytes)
}
