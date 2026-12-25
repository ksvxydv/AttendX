package io.github.ksvxydv.bunkmath.domain.scan.image

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Structured rejection reasons emitted by [ImageQualityGate]. */
enum class ImageQualityRejectionReason(val userMessage: String) {
    UNREADABLE_RESOLUTION("Image resolution is too low to read timetable text clearly."),
    TOO_BLURRY("Image is too blurry. Please retake or pick a sharper screenshot."),
    LOW_CONTRAST("Image contrast is too low or washed out. Please improve lighting and retake."),
    TEXT_TOO_SMALL("Timetable text appears too small to read reliably. Zoom in or use a clearer image."),
}

/** Measured quality signals produced by [ImageQualityGate]. */
data class ImageQualityMetrics(
    val width: Int,
    val height: Int,
    val minDimension: Int,
    val maxDimension: Int,
    val laplacianVariance: Double,
    val p2Luma: Int,
    val p98Luma: Int,
    val contrastSpread: Int,
    val lumaStdDev: Double,
    val estimatedTextHeightPx: Double,
)

/** Pass/fail report returned by [ImageQualityGate]. */
data class ImageQualityReport(
    val accepted: Boolean,
    val reasons: List<ImageQualityRejectionReason>,
    val metrics: ImageQualityMetrics,
) {
    val primaryMessage: String?
        get() = reasons.firstOrNull()?.userMessage
}

/**
 * Pure-Kotlin image quality gate evaluating resolution, contrast/exposure, focus/sharpness
 * (Laplacian variance over text/grid blocks), and estimated text-line height before OCR.
 */
object ImageQualityGate {

    const val MIN_SHORT_EDGE_PX: Int = 480
    const val MIN_LONG_EDGE_PX: Int = 720
    const val MIN_CONTRAST_SPREAD: Int = 60
    const val MIN_LUMA_STD_DEV: Double = 10.0

    /**
     * Minimum variance of the discrete 3x3 Laplacian response across the active (ink/edge) region.
     *
     * Crisp 150/200 dpi screenshots and lightly compressed JPEGs easily exceed 250+, while heavy
     * Gaussian blurs collapse below ~50–100.
     */
    const val MIN_LAPLACIAN_VARIANCE: Double = 120.0

    /**
     * Minimum median dark-stroke band height (px) estimated from horizontal ink runs.
     * At 150 dpi a ~6–8 pt timetable font renders around 11–16 px tall.
     */
    const val MIN_ESTIMATED_TEXT_HEIGHT_PX: Double = 6.0

    /** Evaluates whether [image] is sharp, legible, and high-contrast enough for grid detection + OCR. */
    fun evaluate(image: GrayscaleImage): ImageQualityReport {
        val w = image.width
        val h = image.height
        val minDim = min(w, h)
        val maxDim = max(w, h)

        val (p2, p98, stdDev) = computeHistogramStats(image)
        val spread = p98 - p2
        val lapVar = computeActiveLaplacianVariance(image)
        val estTextHeight = estimateTextLineHeightPx(image, p2, p98)

        val reasons = mutableListOf<ImageQualityRejectionReason>()
        if (minDim < MIN_SHORT_EDGE_PX || maxDim < MIN_LONG_EDGE_PX) {
            reasons.add(ImageQualityRejectionReason.UNREADABLE_RESOLUTION)
        }
        if (spread < MIN_CONTRAST_SPREAD || stdDev < MIN_LUMA_STD_DEV) {
            reasons.add(ImageQualityRejectionReason.LOW_CONTRAST)
        }
        // Only judge blur/text-height when resolution & contrast are not completely degenerate
        // (still report them together if severely blurry).
        if (lapVar < MIN_LAPLACIAN_VARIANCE) {
            reasons.add(ImageQualityRejectionReason.TOO_BLURRY)
        }
        if (estTextHeight > 0.0 && estTextHeight < MIN_ESTIMATED_TEXT_HEIGHT_PX) {
            reasons.add(ImageQualityRejectionReason.TEXT_TOO_SMALL)
        }

        val metrics = ImageQualityMetrics(
            width = w,
            height = h,
            minDimension = minDim,
            maxDimension = maxDim,
            laplacianVariance = lapVar,
            p2Luma = p2,
            p98Luma = p98,
            contrastSpread = spread,
            lumaStdDev = stdDev,
            estimatedTextHeightPx = estTextHeight,
        )
        return ImageQualityReport(
            accepted = reasons.isEmpty(),
            reasons = reasons,
            metrics = metrics,
        )
    }

    private data class HistogramStats(val p2: Int, val p98: Int, val stdDev: Double)

    private fun computeHistogramStats(image: GrayscaleImage): HistogramStats {
        val hist = IntArray(256)
        val luma = image.luma
        var sum = 0.0
        var sumSq = 0.0
        for (b in luma) {
            val v = b.toInt() and 0xFF
            hist[v]++
            sum += v
            sumSq += v * v
        }
        val n = luma.size.toDouble()
        val mean = sum / n
        val variance = (sumSq / n - mean * mean).coerceAtLeast(0.0)

        val p2Target = (n * 0.02).toLong().coerceAtLeast(1L)
        val p98Target = (n * 0.98).toLong().coerceAtLeast(1L)
        var cum = 0L
        var p2 = 0
        var p98 = 255
        var foundP2 = false
        for (i in 0..255) {
            cum += hist[i]
            if (!foundP2 && cum >= p2Target) {
                p2 = i
                foundP2 = true
            }
            if (cum >= p98Target) {
                p98 = i
                break
            }
        }
        return HistogramStats(p2 = p2, p98 = p98, stdDev = sqrt(variance))
    }

    /**
     * Computes Laplacian variance over non-blank grid tiles (top active quartile by intensity
     * variance) so wide white margins on PDF screenshots do not dilute sharpness measurements,
     * while Gaussian blur across the page cleanly collapses the metric.
     */
    internal fun computeActiveLaplacianVariance(image: GrayscaleImage): Double {
        val w = image.width
        val h = image.height
        if (w < 3 || h < 3) return 0.0

        val tileSize = 32
        val tilesX = ((w - 2) + tileSize - 1) / tileSize
        val tilesY = ((h - 2) + tileSize - 1) / tileSize

        class TileStat(val intensityVar: Double, val lapVar: Double)
        val tiles = ArrayList<TileStat>(tilesX * tilesY)
        val luma = image.luma

        for (ty in 0 until tilesY) {
            val yStart = 1 + ty * tileSize
            val yEnd = min(h - 1, yStart + tileSize)
            for (tx in 0 until tilesX) {
                val xStart = 1 + tx * tileSize
                val xEnd = min(w - 1, xStart + tileSize)
                var count = 0
                var iSum = 0.0
                var iSumSq = 0.0
                var lSum = 0.0
                var lSumSq = 0.0
                for (y in yStart until yEnd) {
                    val row = y * w
                    val up = (y - 1) * w
                    val dn = (y + 1) * w
                    for (x in xStart until xEnd) {
                        val c = luma[row + x].toInt() and 0xFF
                        val lap = (
                            (luma[up + x].toInt() and 0xFF) +
                                (luma[dn + x].toInt() and 0xFF) +
                                (luma[row + x - 1].toInt() and 0xFF) +
                                (luma[row + x + 1].toInt() and 0xFF) -
                                4 * c
                            ).toDouble()
                        iSum += c
                        iSumSq += c * c
                        lSum += lap
                        lSumSq += lap * lap
                        count++
                    }
                }
                if (count < 16) continue
                val iMean = iSum / count
                val iVar = (iSumSq / count - iMean * iMean).coerceAtLeast(0.0)
                val lMean = lSum / count
                val lVar = (lSumSq / count - lMean * lMean).coerceAtLeast(0.0)
                tiles.add(TileStat(intensityVar = iVar, lapVar = lVar))
            }
        }

        if (tiles.isEmpty()) return 0.0
        // Filter out completely flat paper background tiles (intensity stdDev < ~5).
        val contentTiles = tiles.filter { it.intensityVar >= 25.0 }
        val chosen = if (contentTiles.isNotEmpty()) contentTiles else tiles
        // Use the 75th percentile of active tile Laplacian variances so dense text regions
        // represent focus accurately without being skewed by blank margins or single rule edges.
        val sortedLap = chosen.map { it.lapVar }.sorted()
        val p75Index = ((sortedLap.size - 1) * 0.75).toInt().coerceIn(0, sortedLap.lastIndex)
        return sortedLap[p75Index]
    }

    /**
     * Estimates typical text-line height in pixels by scanning vertical strips across the image,
     * finding dark horizontal text-band runs (ignoring 1–3 px ruling lines and huge solid blocks),
     * and returning their median height.
     */
    internal fun estimateTextLineHeightPx(
        image: GrayscaleImage,
        p2: Int,
        p98: Int,
    ): Double {
        val w = image.width
        val h = image.height
        if (w < 64 || h < 64) return 0.0
        val spread = p98 - p2
        if (spread < 25) return 0.0

        // Adaptive mid-dark threshold between paper background (p98) and ink (p2).
        val threshold = p2 + (spread * 0.55).toInt()
        val bandHeights = ArrayList<Int>(256)

        // Sample 12 vertical bands spanning the middle 80% of the page width.
        val stripCount = 12
        val xMargin = (w * 0.08).toInt()
        val usableW = (w - 2 * xMargin).coerceAtLeast(stripCount)
        val stripW = (usableW / stripCount).coerceAtLeast(8)
        val maxTextBandH = max(36, (h * 0.04).toInt())

        for (s in 0 until stripCount) {
            val sx0 = xMargin + s * stripW
            val sx1 = min(w - 1, sx0 + stripW)
            val sw = sx1 - sx0
            if (sw < 6) continue

            // Ignore horizontal ruling lines (rows where >85% of the strip is dark).
            var inRun = false
            var runStart = 0
            for (y in 0 until h) {
                var darkCount = 0
                val row = y * w
                for (x in sx0 until sx1) {
                    if ((image.luma[row + x].toInt() and 0xFF) < threshold) darkCount++
                }
                val ratio = darkCount.toDouble() / sw.toDouble()
                val isTextRow = ratio in 0.06..0.72
                if (isTextRow && !inRun) {
                    inRun = true
                    runStart = y
                } else if (!isTextRow && inRun) {
                    val runH = y - runStart
                    if (runH in 3..maxTextBandH) {
                        bandHeights.add(runH)
                    }
                    inRun = false
                }
            }
            if (inRun) {
                val runH = h - runStart
                if (runH in 3..maxTextBandH) {
                    bandHeights.add(runH)
                }
            }
        }

        if (bandHeights.size < 8) return 0.0
        bandHeights.sort()
        return bandHeights[bandHeights.size / 2].toDouble()
    }
}
