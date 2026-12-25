package io.github.ksvxydv.bunkmath.data.scan.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.github.ksvxydv.bunkmath.domain.scan.image.ColorImage
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * Android bitmap & `PdfRenderer` helpers bridging between [Bitmap] and the pure-Kotlin
 * [GrayscaleImage] contract used by `ImageQualityGate` and `ImageGridDetector`.
 */
object AndroidBitmapGrayscale {

    /** Converts an Android [Bitmap] into an 8-bit ITU-R BT.601 [GrayscaleImage]. */
    fun fromBitmap(bitmap: Bitmap): GrayscaleImage {
        val w = bitmap.width
        val h = bitmap.height
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        return GrayscaleImage.fromArgb(w, h, argb)
    }

    /** Decodes a local PNG/JPEG/WebP file cleanly as packed ARGB [ColorImage]. */
    fun decodeFileToColorImage(file: File): ColorImage? {
        if (!file.isFile) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            val w = bitmap.width
            val h = bitmap.height
            val argb = IntArray(w * h)
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            ColorImage(w, h, argb)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Encodes a local image file OR a single rasterized PDF page as a **lossless PNG** byte array
     * strictly under [maxRawBytes] (downscaling gracefully if needed so base64 JSON stays below
     * Worker v2's `MAX_BODY_BYTES`). **Never encodes or transmits raw PDF bytes.**
     */
    fun encodeImageFileAsLosslessPng(file: File, maxRawBytes: Int = 820_000, maxEdgePx: Int = 1800): ByteArray? {
        if (!file.isFile) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            compressBitmapToPngWithinLimit(raw, maxRawBytes = maxRawBytes, initialMaxEdgePx = maxEdgePx)
        } finally {
            raw.recycle()
        }
    }

    /** Rasterizes a single 0-based PDF page locally to lossless PNG under [maxRawBytes]. */
    fun renderPdfPageAsLosslessPng(
        pdfFile: File,
        pageIndex: Int,
        dpi: Int = 180,
        maxRawBytes: Int = 820_000,
        maxEdgePx: Int = 1800,
    ): ByteArray? {
        if (!pdfFile.isFile || pageIndex < 0) return null
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (pageIndex >= renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    val rawScale = dpi.toFloat() / 72f
                    val rawW = (page.width * rawScale).roundToInt().coerceAtLeast(1)
                    val rawH = (page.height * rawScale).roundToInt().coerceAtLeast(1)
                    val longest = maxOf(rawW, rawH)
                    val clampFactor = if (longest > maxEdgePx) maxEdgePx.toFloat() / longest.toFloat() else 1f
                    val targetW = (rawW * clampFactor).roundToInt().coerceAtLeast(1)
                    val targetH = (rawH * clampFactor).roundToInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        compressBitmapToPngWithinLimit(bitmap, maxRawBytes = maxRawBytes, initialMaxEdgePx = maxEdgePx)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun compressBitmapToPngWithinLimit(
        source: Bitmap,
        maxRawBytes: Int,
        initialMaxEdgePx: Int,
    ): ByteArray? {
        var edgeCap = initialMaxEdgePx
        repeat(5) {
            val longest = maxOf(source.width, source.height)
            val scaled = if (longest > edgeCap) {
                val ratio = edgeCap.toFloat() / longest.toFloat()
                val nw = (source.width * ratio).roundToInt().coerceAtLeast(1)
                val nh = (source.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, nw, nh, true)
            } else {
                source
            }
            val bytes = try {
                val baos = ByteArrayOutputStream()
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, baos)) null else baos.toByteArray()
            } finally {
                if (scaled !== source) scaled.recycle()
            }
            if (bytes != null && bytes.size <= maxRawBytes) return bytes
            edgeCap = (edgeCap * 0.78f).roundToInt().coerceAtLeast(640)
        }
        return null
    }

    /** Decodes a local PNG/image file cleanly as `ARGB_8888` [GrayscaleImage]. */
    fun decodeFileToGrayscale(file: File): GrayscaleImage? {
        if (!file.isFile) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            fromBitmap(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Converts a [GrayscaleImage] crop into an upscaled, white-padded `ARGB_8888` [Bitmap]
     * using bilinear filtering so ML Kit OCR reads small timetable text cleanly.
     */
    fun toPaddedUpscaledBitmap(
        image: GrayscaleImage,
        upscaleFactor: Int = 2,
        paddingPx: Int = 12,
    ): Bitmap {
        val scale = upscaleFactor.coerceIn(1, 4)
        val pad = paddingPx.coerceAtLeast(0)
        val argb = IntArray(image.luma.size)
        for (i in image.luma.indices) {
            val y = image.luma[i].toInt() and 0xFF
            argb[i] = Color.argb(255, y, y, y)
        }
        val raw = Bitmap.createBitmap(argb, image.width, image.height, Bitmap.Config.ARGB_8888)
        val scaledW = image.width * scale
        val scaledH = image.height * scale
        val out = Bitmap.createBitmap(
            scaledW + pad * 2,
            scaledH + pad * 2,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(
            raw,
            Rect(0, 0, image.width, image.height),
            Rect(pad, pad, pad + scaledW, pad + scaledH),
            paint,
        )
        raw.recycle()
        return out
    }

    /**
     * Renders a single 0-based page from [pdfFile] using platform [PdfRenderer] at [dpi]
     * (default 200 dpi), capped at [maxEdgePx] for OOM safety on huge posters.
     */
    fun renderPdfPageToGrayscale(
        pdfFile: File,
        pageIndex: Int,
        dpi: Int = 200,
        maxEdgePx: Int = 2600,
    ): GrayscaleImage? {
        if (!pdfFile.isFile || pageIndex < 0) return null
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (pageIndex >= renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    val rawScale = dpi.toFloat() / 72f
                    val rawW = (page.width * rawScale).roundToInt().coerceAtLeast(1)
                    val rawH = (page.height * rawScale).roundToInt().coerceAtLeast(1)
                    val longest = maxOf(rawW, rawH)
                    val clampFactor = if (longest > maxEdgePx) maxEdgePx.toFloat() / longest.toFloat() else 1f
                    val targetW = (rawW * clampFactor).roundToInt().coerceAtLeast(1)
                    val targetH = (rawH * clampFactor).roundToInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        fromBitmap(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }
}
