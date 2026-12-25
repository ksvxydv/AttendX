package io.github.ksvxydv.bunkmath.domain.scan.image

/**
 * Pure-Kotlin packed ARGB image representation used by the secondary borderless/card grid
 * detector (zero Android/OpenCV imports).
 */
data class ColorImage(
    val width: Int,
    val height: Int,
    val argb: IntArray,
) {
    init {
        require(width > 0) { "Image width must be positive, got $width" }
        require(height > 0) { "Image height must be positive, got $height" }
        require(argb.size == width * height) {
            "Expected ARGB buffer of size ${width * height}, got ${argb.size}"
        }
    }

    /** Returns the packed ARGB pixel at `(x, y)`. */
    fun argbAt(x: Int, y: Int): Int = argb[y * width + x]

    /** Converts this color image to ITU-R BT.601 8-bit grayscale. */
    fun toGrayscale(): GrayscaleImage = GrayscaleImage.fromArgb(width, height, argb)

    /** Returns a cropped sub-image clamped to `[0, width] x [0, height]`. */
    fun crop(x0: Int, y0: Int, x1: Int, y1: Int): ColorImage {
        val cx0 = x0.coerceIn(0, width - 1)
        val cy0 = y0.coerceIn(0, height - 1)
        val cx1 = x1.coerceIn(cx0 + 1, width)
        val cy1 = y1.coerceIn(cy0 + 1, height)
        val outW = cx1 - cx0
        val outH = cy1 - cy0
        val out = IntArray(outW * outH)
        for (y in 0 until outH) {
            val srcStart = (cy0 + y) * width + cx0
            argb.copyInto(out, destinationOffset = y * outW, startIndex = srcStart, endIndex = srcStart + outW)
        }
        return ColorImage(outW, outH, out)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ColorImage) return false
        return width == other.width && height == other.height && argb.contentEquals(other.argb)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + argb.contentHashCode()
        return result
    }
}
