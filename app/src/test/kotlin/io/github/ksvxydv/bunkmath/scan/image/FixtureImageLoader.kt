package io.github.ksvxydv.bunkmath.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import java.io.File
import javax.imageio.ImageIO

internal object FixtureImageLoader {

    fun loadFixtureImage(relativeName: String): GrayscaleImage {
        val candidates = listOf(
            File("src/test/resources/fixtures/mnnit/images/$relativeName"),
            File("app/src/test/resources/fixtures/mnnit/images/$relativeName"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Missing image fixture $relativeName (run python3 tools/render_image_fixtures.py). Searched from ${File(".").absolutePath}")
        val buffered = ImageIO.read(file)
            ?: error("ImageIO failed to decode ${file.absolutePath}")
        val w = buffered.width
        val h = buffered.height
        val argb = IntArray(w * h)
        buffered.getRGB(0, 0, w, h, argb, 0, w)
        return GrayscaleImage.fromArgb(w, h, argb)
    }

    /** Creates a synthetic clean ruled timetable grid image for deterministic JVM unit tests. */
    fun makeSyntheticGrid(
        width: Int = 1200,
        height: Int = 900,
        rows: Int = 6,
        cols: Int = 8,
        lunchCol: Int = 4,
        background: Int = 250,
        lineLuma: Int = 20,
        lineWidth: Int = 2,
        populateCells: Boolean = true,
    ): GrayscaleImage {
        val luma = ByteArray(width * height) { background.toByte() }
        val x0 = 80
        val x1 = width - 80
        val y0 = 100
        val y1 = height - 160
        val cellW = (x1 - x0) / cols
        val cellH = (y1 - y0) / rows

        fun drawHLine(y: Int, startX: Int, endX: Int) {
            for (dy in 0 until lineWidth) {
                val yy = (y + dy).coerceIn(0, height - 1)
                val rowOff = yy * width
                for (x in startX.coerceIn(0, width - 1)..endX.coerceIn(0, width - 1)) {
                    luma[rowOff + x] = lineLuma.toByte()
                }
            }
        }

        fun drawVLine(x: Int, startY: Int, endY: Int) {
            for (y in startY.coerceIn(0, height - 1)..endY.coerceIn(0, height - 1)) {
                val rowOff = y * width
                for (dx in 0 until lineWidth) {
                    val xx = (x + dx).coerceIn(0, width - 1)
                    luma[rowOff + xx] = lineLuma.toByte()
                }
            }
        }

        val colXs = (0..cols).map { x0 + it * cellW }
        val rowYs = (0..rows).map { y0 + it * cellH }
        val realX1 = colXs.last()
        val realY1 = rowYs.last()

        for (x in colXs) drawVLine(x, y0, realY1)
        for ((rIdx, y) in rowYs.withIndex()) {
            val isInternalDayRule = rIdx in 2 until rows
            if (isInternalDayRule && lunchCol in 1 until cols) {
                drawHLine(y, x0, colXs[lunchCol])
                drawHLine(y, colXs[lunchCol + 1], realX1)
            } else {
                drawHLine(y, x0, realX1)
            }
        }

        if (populateCells) {
            // Paint crisp fake text strokes (character-width vertical stems, 14px tall) in header,
            // day col, and alternating data cells so ink density & Laplacian sharpness resemble text.
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (c == lunchCol && r > 0) continue
                    val shouldFill = r == 0 || c == 0 || ((r + c) % 2 == 0)
                    if (!shouldFill) continue
                    val cx0 = colXs[c] + 20
                    val cx1 = minOf(colXs[c + 1] - 20, cx0 + 70)
                    val cy0 = rowYs[r] + (cellH / 2) - 7
                    val cy1 = cy0 + 14
                    for (y in cy0 until cy1) {
                        val rowOff = y * width
                        for (x in cx0 until cx1) {
                            if ((x / 4) % 2 == 0) {
                                luma[rowOff + x] = 15.toByte()
                            }
                        }
                    }
                }
            }
        }

        return GrayscaleImage(width, height, luma)
    }

    /** Applies a separable box-blur approximation (3 passes approximates Gaussian blur). */
    fun boxBlur(src: GrayscaleImage, radius: Int, passes: Int = 3): GrayscaleImage {
        var cur = src
        repeat(passes) {
            val w = cur.width
            val h = cur.height
            val tmp = ByteArray(w * h)
            val out = ByteArray(w * h)
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    var sum = 0
                    var cnt = 0
                    for (dx in -radius..radius) {
                        val xx = (x + dx).coerceIn(0, w - 1)
                        sum += cur.luma[rowOff + xx].toInt() and 0xFF
                        cnt++
                    }
                    tmp[rowOff + x] = (sum / cnt).toByte()
                }
            }
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    var sum = 0
                    var cnt = 0
                    for (dy in -radius..radius) {
                        val yy = (y + dy).coerceIn(0, h - 1)
                        sum += tmp[yy * w + x].toInt() and 0xFF
                        cnt++
                    }
                    out[rowOff + x] = (sum / cnt).toByte()
                }
            }
            cur = GrayscaleImage(w, h, out)
        }
        return cur
    }

    /** Compresses contrast linearly into `[low, high]` to simulate washed-out exposure. */
    fun washOut(src: GrayscaleImage, low: Int = 185, high: Int = 225): GrayscaleImage {
        val out = ByteArray(src.luma.size)
        val range = (high - low).toDouble()
        for (i in src.luma.indices) {
            val v = (src.luma[i].toInt() and 0xFF) / 255.0
            out[i] = (low + v * range).toInt().coerceIn(0, 255).toByte()
        }
        return GrayscaleImage(src.width, src.height, out)
    }

    /** Simulates uneven lighting across the image (diagonal shadow falloff). */
    fun applyUnevenLighting(src: GrayscaleImage, minGain: Double = 0.52): GrayscaleImage {
        val w = src.width
        val h = src.height
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val ny = y.toDouble() / h.toDouble()
            for (x in 0 until w) {
                val nx = x.toDouble() / w.toDouble()
                val gain = 1.0 - (1.0 - minGain) * ((nx + ny) * 0.5)
                val v = (src.luma[rowOff + x].toInt() and 0xFF) * gain
                out[rowOff + x] = v.toInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayscaleImage(w, h, out)
    }
}
