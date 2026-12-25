package io.github.ksvxydv.bunkmath.domain.scan.image

/**
 * Pure-Kotlin 8-bit grayscale image representation (`0 = black`, `255 = white`).
 *
 * Keeps all quality-gate math, adaptive thresholding, ruling-line projection, and ink-density
 * checks 100% JVM-testable with zero Android dependencies.
 */
data class GrayscaleImage(
    val width: Int,
    val height: Int,
    val luma: ByteArray,
) {
    init {
        require(width > 0) { "Image width must be positive, got $width" }
        require(height > 0) { "Image height must be positive, got $height" }
        require(luma.size == width * height) {
            "Expected luma buffer of size ${width * height}, got ${luma.size}"
        }
    }

    /** Returns the unsigned luminance value (`0..255`) at `(x, y)`. */
    fun lumaAt(x: Int, y: Int): Int = luma[y * width + x].toInt() and 0xFF

    /** Returns a cropped sub-image clamped to `[0, width] x [0, height]`. */
    fun crop(x0: Int, y0: Int, x1: Int, y1: Int): GrayscaleImage {
        val cx0 = x0.coerceIn(0, width - 1)
        val cy0 = y0.coerceIn(0, height - 1)
        val cx1 = x1.coerceIn(cx0 + 1, width)
        val cy1 = y1.coerceIn(cy0 + 1, height)
        val outW = cx1 - cx0
        val outH = cy1 - cy0
        val out = ByteArray(outW * outH)
        for (y in 0 until outH) {
            val srcStart = (cy0 + y) * width + cx0
            luma.copyInto(out, destinationOffset = y * outW, startIndex = srcStart, endIndex = srcStart + outW)
        }
        return GrayscaleImage(outW, outH, out)
    }

    /**
     * Returns an integral image (`(width + 1) x (height + 1)`) of pixel luminance values for
     * O(1) rectangular sum queries during adaptive thresholding.
     */
    fun buildIntegralImage(): LongArray {
        val stride = width + 1
        val integral = LongArray(stride * (height + 1))
        for (y in 1..height) {
            var rowSum = 0L
            val imgRowOffset = (y - 1) * width
            val prevOffset = (y - 1) * stride
            val currOffset = y * stride
            for (x in 1..width) {
                rowSum += luma[imgRowOffset + (x - 1)].toInt() and 0xFF
                integral[currOffset + x] = integral[prevOffset + x] + rowSum
            }
        }
        return integral
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GrayscaleImage) return false
        return width == other.width && height == other.height && luma.contentEquals(other.luma)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + luma.contentHashCode()
        return result
    }

    companion object {
        /** Converts packed ARGB pixels to ITU-R BT.601 grayscale [GrayscaleImage]. */
        fun fromArgb(width: Int, height: Int, argb: IntArray): GrayscaleImage {
            require(argb.size == width * height) {
                "Expected ARGB buffer of size ${width * height}, got ${argb.size}"
            }
            val luma = ByteArray(width * height)
            for (i in argb.indices) {
                val px = argb[i]
                val a = (px ushr 24) and 0xFF
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                // Composite transparent pixels over white paper background.
                val effR = if (a < 255) (r * a + 255 * (255 - a)) / 255 else r
                val effG = if (a < 255) (g * a + 255 * (255 - a)) / 255 else g
                val effB = if (a < 255) (b * a + 255 * (255 - a)) / 255 else b
                val y = ((77 * effR + 150 * effG + 29 * effB) shr 8).coerceIn(0, 255)
                luma[i] = y.toByte()
            }
            return GrayscaleImage(width, height, luma)
        }
    }
}
