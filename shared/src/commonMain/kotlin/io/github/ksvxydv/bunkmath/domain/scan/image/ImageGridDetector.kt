package io.github.ksvxydv.bunkmath.domain.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Integer pixel rectangle inside a source [GrayscaleImage] (`x0 < x1`, `y0 < y1`). */
data class PixelRect(
    val x0: Int,
    val y0: Int,
    val x1: Int,
    val y1: Int,
) {
    val width: Int get() = (x1 - x0).coerceAtLeast(0)
    val height: Int get() = (y1 - y0).coerceAtLeast(0)
}

/** Single cell discovered by [ImageGridDetector]. */
data class DetectedCellCrop(
    val rowIndex: Int,
    val colIndex: Int,
    val rect: PixelRect,
    val inkDensity: Double,
    val isEmpty: Boolean,
    val isHeaderRow: Boolean,
    val isDayColumn: Boolean,
    val isLunchColumn: Boolean,
)

/** Full output of pure-Kotlin ruling-line projection and cell ink-density analysis. */
data class DetectedImageGrid(
    val imageWidth: Int,
    val imageHeight: Int,
    val tableBounds: PixelRect?,
    val rowBounds: List<Int>,
    val colBounds: List<Int>,
    val headerRowIndex: Int,
    val lunchColumnIndex: Int?,
    val cells: List<DetectedCellCrop>,
    val nonEmptyDataCells: List<DetectedCellCrop>,
    /** Axis-aligned segments mapped to canonical PDF-point page coordinates for `DeterministicTimetableParser`. */
    val segments: List<GeoSegment>,
    /** Canonical page width matching [segments]. */
    val pageWidth: Double,
    /** Canonical page height matching [segments]. */
    val pageHeight: Double,
    /** Coordinate scale factor converting image pixels to canonical PDF points (`point = px * scale`). */
    val pxToPtScale: Double,
    /** `GREEN` for crisp, complete aligned grids; `AMBER` for weak/partial/skewed grids; `RED` if missing. */
    val confidence: Confidence,
    val skewAngleDeg: Double = 0.0,
    val rulingStrength: Double = 0.0,
    val warnings: List<ScanWarning> = emptyList(),
)

/**
 * Pure-Kotlin timetable grid detector (zero OpenCV).
 *
 * Pipeline:
 * 1. Adaptive local-contrast binarization using an integral image (robust to uneven phone lighting).
 * 2. Dominant skew estimation across `[-5°, +5°]` (flags `AMBER` when skewed rather than silently shifting).
 * 3. Horizontal & vertical dark-pixel projection profiles -> morphological run merging & noise rejection.
 * 4. Table bounding-box extraction, header row & day column identification, lunch column detection
 *    (column missing internal day-row horizontal rules, or unusually narrow interior column).
 * 5. Per-cell ink density (excluding inner border margins) to skip empty cells deterministically.
 */
object ImageGridDetector {

    /** Canonical long edge (PDF points) matching standard Letter / MNNIT chart geometry. */
    const val CANONICAL_LONG_EDGE_PT: Double = 792.0

    /** Minimum fraction of table span covered by ink for a projection peak to count as a ruling line. */
    private const val STRONG_H_RULE_COVERAGE: Double = 0.55
    private const val WEAK_H_RULE_COVERAGE: Double = 0.35
    private const val STRONG_V_RULE_COVERAGE: Double = 0.58
    private const val WEAK_V_RULE_COVERAGE: Double = 0.35

    /** Default per-cell ink density threshold (excluding cell border margins). */
    const val EMPTY_CELL_INK_DENSITY_THRESHOLD: Double = 0.008

    /** Skew beyond this threshold downgrades the grid to `AMBER` so slots are never silently `GREEN`. */
    const val MAX_CLEAN_SKEW_DEG: Double = 0.65

    /** Detects timetable ruling lines, lunch column, and non-empty cells in [image]. */
    fun detect(image: GrayscaleImage): DetectedImageGrid {
        val w = image.width
        val h = image.height
        val longEdge = max(w, h).toDouble()
        val scale = CANONICAL_LONG_EDGE_PT / longEdge
        val pageWidth = w * scale
        val pageHeight = h * scale

        val ink = adaptiveBinarize(image)
        val skewDeg = estimateSkewAngleDeg(ink, w, h)

        // Compute global horizontal and vertical ruling projection profiles.
        val hProj = IntArray(h)
        val vProj = IntArray(w)
        for (y in 0 until h) {
            val rowOff = y * w
            var count = 0
            for (x in 0 until w) {
                if (ink[rowOff + x]) {
                    count++
                    vProj[x]++
                }
            }
            hProj[y] = count
        }

        // Initial ruling band discovery using generous global width/height thresholds so margins
        // don't suppress table lines.
        val globalHMinLen = (w * 0.32).roundToInt().coerceAtLeast(24)
        val globalVMinLen = (h * 0.14).roundToInt().coerceAtLeast(24)

        var hLines = extractLineCenters(hProj, globalHMinLen, maxThickness = max(8, (h * 0.012).roundToInt()))
        var vLines = extractLineCenters(vProj, globalVMinLen, maxThickness = max(8, (w * 0.012).roundToInt()))

        // Filter out horizontal lines that are actually text baselines by verifying continuous runs!
        hLines = filterContinuousHorizontalRules(ink, w, h, hLines, minRunRatio = 0.32)
        vLines = filterContinuousVerticalRules(ink, w, h, vLines, minRunRatio = 0.16)

        // Fallback for low-contrast / uneven-lighting photos where global continuity dips slightly.
        var usedWeakRules = false
        if (hLines.size < 3 || vLines.size < 5) {
            val weakH = filterContinuousHorizontalRules(
                ink,
                w,
                h,
                extractLineCenters(hProj, (w * 0.22).roundToInt().coerceAtLeast(20), max(10, (h * 0.015).roundToInt())),
                minRunRatio = 0.22,
            )
            val weakV = filterContinuousVerticalRules(
                ink,
                w,
                h,
                extractLineCenters(vProj, (h * 0.10).roundToInt().coerceAtLeast(20), max(10, (w * 0.015).roundToInt())),
                minRunRatio = 0.12,
            )
            if (weakH.size >= 3 && weakV.size >= 5) {
                hLines = weakH
                vLines = weakV
                usedWeakRules = true
            }
        }

        // Focus strictly on the largest contiguous vertical-rule table band (separates main timetable
        // from legend tables that may sit below it on the same page!).
        val refinedTable = isolateMainTableBand(ink, w, h, hLines, vLines)
        if (refinedTable == null) {
            return DetectedImageGrid(
                imageWidth = w,
                imageHeight = h,
                tableBounds = null,
                rowBounds = emptyList(),
                colBounds = emptyList(),
                headerRowIndex = 0,
                lunchColumnIndex = null,
                cells = emptyList(),
                nonEmptyDataCells = emptyList(),
                segments = emptyList(),
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                pxToPtScale = scale,
                confidence = Confidence.RED,
                skewAngleDeg = skewDeg,
                rulingStrength = 0.0,
                warnings = listOf(
                    ScanWarning(
                        flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                        message = "Could not detect a complete timetable grid in this image.",
                        severity = Confidence.RED,
                    ),
                ),
            )
        }

        val (rowBounds, colBounds, tableRect, rulingStrength) = refinedTable
        val numRows = rowBounds.size - 1
        val numCols = colBounds.size - 1
        val headerRowIndex = 0
        val lunchColIdx = detectLunchColumn(ink, w, rowBounds, colBounds, headerRowIndex)

        // Build cells and compute inner-margin ink density.
        val cells = ArrayList<DetectedCellCrop>(numRows * numCols)
        val nonEmptyData = ArrayList<DetectedCellCrop>()
        for (r in 0 until numRows) {
            val y0 = rowBounds[r]
            val y1 = rowBounds[r + 1]
            val isHeader = (r == headerRowIndex)
            for (c in 0 until numCols) {
                val x0 = colBounds[c]
                val x1 = colBounds[c + 1]
                val isDay = (c == 0)
                val isLunch = (c == lunchColIdx)
                val rect = PixelRect(x0, y0, x1, y1)
                val density = computeCellInkDensity(ink, w, h, rect)
                val isEmpty = density < EMPTY_CELL_INK_DENSITY_THRESHOLD
                val cell = DetectedCellCrop(
                    rowIndex = r,
                    colIndex = c,
                    rect = rect,
                    inkDensity = density,
                    isEmpty = isEmpty,
                    isHeaderRow = isHeader,
                    isDayColumn = isDay,
                    isLunchColumn = isLunch,
                )
                cells.add(cell)
                if (!isEmpty && !isHeader && !isDay && !isLunch) {
                    nonEmptyData.add(cell)
                }
            }
        }

        // Convert detected table lines into canonical PDF-point GeoSegments so
        // DeterministicTimetableParser (GridBuilder / ColumnModelBuilder / LunchDetector)
        // can consume them directly.
        val segments = buildCanonicalSegments(
            rowBounds = rowBounds,
            colBounds = colBounds,
            tableRect = tableRect,
            lunchColIndex = lunchColIdx,
            headerRowIndex = headerRowIndex,
            scale = scale,
        )

        val warnings = mutableListOf<ScanWarning>()
        val isSkewed = abs(skewDeg) > MAX_CLEAN_SKEW_DEG
        val isPartialOrWeak = usedWeakRules ||
            rulingStrength < STRONG_H_RULE_COVERAGE ||
            numRows < 4 ||
            numCols < 5

        if (isSkewed) {
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.OCR_DEGRADED,
                    message = "Image appears tilted (${format1Dec(skewDeg)}°); grid alignment flagged for review.",
                    severity = Confidence.AMBER,
                ),
            )
        }
        if (isPartialOrWeak) {
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                    message = "Grid ruling lines are weak or partial; verify column and row alignment.",
                    severity = Confidence.AMBER,
                ),
            )
        }

        val gridConfidence = when {
            numRows < 2 || numCols < 3 -> Confidence.RED
            isSkewed || isPartialOrWeak -> Confidence.AMBER
            else -> Confidence.GREEN
        }

        return DetectedImageGrid(
            imageWidth = w,
            imageHeight = h,
            tableBounds = tableRect,
            rowBounds = rowBounds,
            colBounds = colBounds,
            headerRowIndex = headerRowIndex,
            lunchColumnIndex = lunchColIdx,
            cells = cells,
            nonEmptyDataCells = nonEmptyData,
            segments = segments,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            pxToPtScale = scale,
            confidence = gridConfidence,
            skewAngleDeg = skewDeg,
            rulingStrength = rulingStrength,
            warnings = warnings,
        )
    }

    /**
     * Bradley-style integral-image adaptive thresholding: classifies each pixel as ink (`true`)
     * when it is significantly darker than its local neighborhood mean OR clearly dark globally.
     */
    internal fun adaptiveBinarize(
        image: GrayscaleImage,
        windowRadius: Int = max(12, min(image.width, image.height) / 48),
        deltaPercent: Int = 10,
    ): BooleanArray {
        val w = image.width
        val h = image.height
        val integral = image.buildIntegralImage()
        val stride = w + 1
        val out = BooleanArray(w * h)
        val factor = (100 - deltaPercent)

        for (y in 0 until h) {
            val y0 = max(0, y - windowRadius)
            val y1 = min(h - 1, y + windowRadius)
            val iy0 = y0 * stride
            val iy1 = (y1 + 1) * stride
            val rowOff = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - windowRadius)
                val x1 = min(w - 1, x + windowRadius)
                val count = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[iy1 + x1 + 1] -
                    integral[iy1 + x0] -
                    integral[iy0 + x1 + 1] +
                    integral[iy0 + x0]
                val luma = image.luma[rowOff + x].toInt() and 0xFF
                // Require at least 10 luma units darker than local mean so paper texture/noise
                // in blank regions doesn't turn into ink speckles.
                val localThreshold = (sum * factor) / (count.toLong() * 100L)
                val mean = sum / count.toLong()
                out[rowOff + x] = luma < localThreshold && (mean - luma) >= 12
            }
        }
        return out
    }

    /**
     * Estimates dominant table tilt in degrees using horizontal projection profile variance
     * (sharp horizontal ruling lines maximize the sum of squared row densities when level).
     * Coarse 0.5° scan across `[-5°, +5°]` followed by 0.2° refinement.
     */
    internal fun estimateSkewAngleDeg(
        ink: BooleanArray,
        width: Int,
        height: Int,
    ): Double {
        // Subsample for fast pure-Kotlin evaluation (max ~250x250 points).
        val step = max(1, max(width, height) / 260)
        val cx = width / 2.0
        val cy = height / 2.0
        val ptsX = ArrayList<Int>(4096)
        val ptsY = ArrayList<Int>(4096)
        var y = 0
        while (y < height) {
            val row = y * width
            var x = 0
            while (x < width) {
                if (ink[row + x]) {
                    ptsX.add(x)
                    ptsY.add(y)
                }
                x += step
            }
            y += step
        }
        if (ptsX.size < 40) return 0.0

        // Cap sampled points if extremely dense.
        val sampleStride = max(1, ptsX.size / 6000)

        fun scoreAngle(deg: Double): Double {
            val rad = deg * (kotlin.math.PI / 180.0)
            val sinA = kotlin.math.sin(rad)
            val cosA = kotlin.math.cos(rad)
            val binCount = (height / step) + 4
            val bins = IntArray(binCount)
            var i = 0
            while (i < ptsX.size) {
                val dx = ptsX[i] - cx
                val dy = ptsY[i] - cy
                val ry = (-dx * sinA + dy * cosA + cy) / step
                val bi = ry.roundToInt()
                if (bi in 0 until binCount) bins[bi]++
                i += sampleStride
            }
            var varianceScore = 0.0
            for (b in bins) {
                varianceScore += b.toDouble() * b.toDouble()
            }
            return varianceScore
        }

        var bestAngle = 0.0
        var bestScore = scoreAngle(0.0)
        var a = -5.0
        while (a <= 5.001) {
            val s = scoreAngle(a)
            if (s > bestScore) {
                bestScore = s
                bestAngle = a
            }
            a += 0.5
        }
        var fine = bestAngle - 0.6
        val fineEnd = bestAngle + 0.6
        while (fine <= fineEnd + 0.001) {
            val s = scoreAngle(fine)
            if (s > bestScore) {
                bestScore = s
                bestAngle = fine
            }
            fine += 0.2
        }
        return bestAngle
    }

    /** Extracts peak-center coordinates of contiguous runs above [minCount] in a 1D projection profile. */
    private fun extractLineCenters(
        proj: IntArray,
        minCount: Int,
        maxThickness: Int,
    ): List<Int> {
        val centers = mutableListOf<Int>()
        var inRun = false
        var runStart = 0
        var bestVal = 0
        var bestIdx = 0
        for (i in proj.indices) {
            val v = proj[i]
            if (v >= minCount) {
                if (!inRun) {
                    inRun = true
                    runStart = i
                    bestVal = v
                    bestIdx = i
                } else if (v > bestVal) {
                    bestVal = v
                    bestIdx = i
                }
            } else if (inRun) {
                val thickness = i - runStart
                if (thickness <= maxThickness) {
                    centers.add(bestIdx)
                }
                inRun = false
            }
        }
        if (inRun && (proj.size - runStart) <= maxThickness) {
            centers.add(bestIdx)
        }
        return centers
    }

    /**
     * Keeps horizontal candidate lines that actually possess a long continuous dark stroke
     * (rejects dense rows of text whose summed glyph pixels look like a projection spike).
     */
    private fun filterContinuousHorizontalRules(
        ink: BooleanArray,
        w: Int,
        h: Int,
        candidates: List<Int>,
        minRunRatio: Double,
    ): List<Int> {
        val minRun = (w * minRunRatio).roundToInt().coerceAtLeast(24)
        val maxGap = max(4, w / 160) // tolerate tiny anti-aliasing or JPEG breaks
        return candidates.filter { y ->
            val yLo = max(0, y - 1)
            val yHi = min(h - 1, y + 1)
            var bestRun = 0
            var curRun = 0
            var gap = 0
            for (x in 0 until w) {
                var hit = false
                for (yy in yLo..yHi) {
                    if (ink[yy * w + x]) {
                        hit = true
                        break
                    }
                }
                if (hit) {
                    curRun += gap + 1
                    gap = 0
                    if (curRun > bestRun) bestRun = curRun
                } else {
                    gap++
                    if (gap > maxGap) {
                        curRun = 0
                        gap = 0
                    }
                }
            }
            bestRun >= minRun
        }
    }

    /** Keeps vertical candidate lines that possess a long continuous dark stroke. */
    private fun filterContinuousVerticalRules(
        ink: BooleanArray,
        w: Int,
        h: Int,
        candidates: List<Int>,
        minRunRatio: Double,
    ): List<Int> {
        val minRun = (h * minRunRatio).roundToInt().coerceAtLeast(24)
        val maxGap = max(4, h / 180)
        return candidates.filter { x ->
            val xLo = max(0, x - 1)
            val xHi = min(w - 1, x + 1)
            var bestRun = 0
            var curRun = 0
            var gap = 0
            for (y in 0 until h) {
                var hit = false
                val rowOff = y * w
                for (xx in xLo..xHi) {
                    if (ink[rowOff + xx]) {
                        hit = true
                        break
                    }
                }
                if (hit) {
                    curRun += gap + 1
                    gap = 0
                    if (curRun > bestRun) bestRun = curRun
                } else {
                    gap++
                    if (gap > maxGap) {
                        curRun = 0
                        gap = 0
                    }
                }
            }
            bestRun >= minRun
        }
    }

    private data class IsolatedTable(
        val rowBounds: List<Int>,
        val colBounds: List<Int>,
        val tableRect: PixelRect,
        val rulingStrength: Double,
    )

    /**
     * Separates the main timetable grid from any legend table below it by inspecting the vertical
     * rule span of the widest cluster of vertical lines, then snapping internal horizontal rules
     * inside `[tableTop, tableBottom]` and filtering spurious tiny gaps.
     */
    private fun isolateMainTableBand(
        ink: BooleanArray,
        w: Int,
        h: Int,
        hLines: List<Int>,
        vLines: List<Int>,
    ): IsolatedTable? {
        if (vLines.size < 4 || hLines.size < 3) return null

        // Merge any nearly-identical double-border lines within tolerance.
        val minColGap = max(14, (w * 0.025).roundToInt())
        val minRowGap = max(12, (h * 0.015).roundToInt())
        val snappedCols = mergeCloseLines(vLines, minColGap)
        val snappedRowsAll = mergeCloseLines(hLines, minRowGap)
        if (snappedCols.size < 4 || snappedRowsAll.size < 3) return null

        // Find vertical spans (y0, y1) covered by each vertical rule in the upper/main timetable area.
        val lineSpans = snappedCols.mapNotNull { x ->
            findVerticalRuleSpan(ink, w, h, x)
        }
        if (lineSpans.size < 4) return null

        // Group spans belonging to the primary timetable (the cluster with the widest X span and
        // overlapping top/bottom Y bounds).
        val sortedByTop = lineSpans.sortedBy { it.first }
        val anchorTop = sortedByTop[sortedByTop.size / 4].first
        val anchorBottom = lineSpans.map { it.second }.filter { it > anchorTop + minRowGap * 3 }.sorted().let {
            if (it.isEmpty()) return null
            it[it.size / 2]
        }

        val yTol = max(20, (h * 0.03).roundToInt())
        val tableTop = hLines.minByOrNull { abs(it - anchorTop) }?.takeIf { abs(it - anchorTop) <= yTol } ?: anchorTop
        val tableBottom = hLines.minByOrNull { abs(it - anchorBottom) }?.takeIf { abs(it - anchorBottom) <= yTol } ?: anchorBottom
        if (tableBottom - tableTop < minRowGap * 2) return null

        // Re-collect vertical lines that actually span the main table height `[tableTop, tableBottom]`.
        val tableSpanH = (tableBottom - tableTop).toDouble()
        val rawTableCols = mutableListOf<Int>()
        for (x in 0 until w) {
            var hits = 0
            var y = tableTop
            while (y <= tableBottom) {
                if (ink[y * w + x]) hits++
                y++
            }
            if (hits >= tableSpanH * WEAK_V_RULE_COVERAGE) {
                rawTableCols.add(x)
            }
        }
        val finalCols = mergeCloseLines(
            extractLineCentersFromSet(rawTableCols, maxGap = 3),
            minGap = minColGap,
        )
        if (finalCols.size < 4) return null

        val tableLeft = finalCols.first()
        val tableRight = finalCols.last()
        val tableSpanW = (tableRight - tableLeft).toDouble()
        if (tableSpanW < w * 0.35) return null

        // Re-collect horizontal rules inside `[tableTop, tableBottom]` strictly over `[tableLeft, tableRight]`.
        val rawTableRows = mutableListOf<Int>()
        for (y in (tableTop - 4).coerceAtLeast(0)..(tableBottom + 4).coerceAtMost(h - 1)) {
            var hits = 0
            val rowOff = y * w
            for (x in tableLeft..tableRight) {
                if (ink[rowOff + x]) hits++
            }
            if (hits >= tableSpanW * WEAK_H_RULE_COVERAGE) {
                rawTableRows.add(y)
            }
        }
        val finalRows = mergeCloseLines(
            extractLineCentersFromSet(rawTableRows, maxGap = 3),
            minGap = minRowGap,
        )
        if (finalRows.size < 3) return null

        // Compute ruling strength: average coverage of detected horizontal & vertical rules.
        var totalCoverage = 0.0
        for (y in finalRows) {
            var hits = 0
            for (x in tableLeft..tableRight) {
                if (hasInkIn3x3Y(ink, w, h, x, y)) hits++
            }
            totalCoverage += hits / tableSpanW
        }
        for (x in finalCols) {
            var hits = 0
            for (y in finalRows.first()..finalRows.last()) {
                if (hasInkIn3x3X(ink, w, h, x, y)) hits++
            }
            totalCoverage += hits / (finalRows.last() - finalRows.first()).coerceAtLeast(1).toDouble()
        }
        val avgStrength = totalCoverage / (finalRows.size + finalCols.size).coerceAtLeast(1)

        val rect = PixelRect(
            x0 = finalCols.first(),
            y0 = finalRows.first(),
            x1 = finalCols.last(),
            y1 = finalRows.last(),
        )
        return IsolatedTable(
            rowBounds = finalRows,
            colBounds = finalCols,
            tableRect = rect,
            rulingStrength = avgStrength.coerceIn(0.0, 1.0),
        )
    }

    private fun findVerticalRuleSpan(
        ink: BooleanArray,
        w: Int,
        h: Int,
        x: Int,
    ): Pair<Int, Int>? {
        val xLo = max(0, x - 1)
        val xHi = min(w - 1, x + 1)
        val maxGap = max(6, h / 80)
        var bestStart = -1
        var bestEnd = -1
        var curStart = -1
        var lastHit = -1
        for (y in 0 until h) {
            var hit = false
            val rowOff = y * w
            for (xx in xLo..xHi) {
                if (ink[rowOff + xx]) {
                    hit = true
                    break
                }
            }
            if (hit) {
                if (curStart == -1 || y - lastHit > maxGap) {
                    if (curStart != -1 && (lastHit - curStart) > (bestEnd - bestStart)) {
                        bestStart = curStart
                        bestEnd = lastHit
                    }
                    curStart = y
                }
                lastHit = y
            }
        }
        if (curStart != -1 && (lastHit - curStart) > (bestEnd - bestStart)) {
            bestStart = curStart
            bestEnd = lastHit
        }
        return if (bestStart >= 0 && bestEnd - bestStart >= h * 0.14) bestStart to bestEnd else null
    }

    private fun extractLineCentersFromSet(sortedCoords: List<Int>, maxGap: Int): List<Int> {
        if (sortedCoords.isEmpty()) return emptyList()
        val centers = mutableListOf<Int>()
        var sum = sortedCoords[0]
        var count = 1
        var prev = sortedCoords[0]
        for (i in 1 until sortedCoords.size) {
            val v = sortedCoords[i]
            if (v - prev <= maxGap) {
                sum += v
                count++
            } else {
                centers.add((sum.toDouble() / count).roundToInt())
                sum = v
                count = 1
            }
            prev = v
        }
        centers.add((sum.toDouble() / count).roundToInt())
        return centers
    }

    private fun mergeCloseLines(sorted: List<Int>, minGap: Int): List<Int> {
        if (sorted.isEmpty()) return emptyList()
        val s = sorted.sorted()
        val out = mutableListOf<Int>()
        var sum = s[0]
        var count = 1
        var last = s[0]
        for (i in 1 until s.size) {
            val v = s[i]
            if (v - last < minGap) {
                sum += v
                count++
            } else {
                out.add((sum.toDouble() / count).roundToInt())
                sum = v
                count = 1
            }
            last = v
        }
        out.add((sum.toDouble() / count).roundToInt())
        return out
    }

    /**
     * Detects the lunch column from geometry:
     * 1. Primary signal: an interior column whose interior lacks horizontal day-row ruling lines
     *    (the tall merged "LUNCH" cell).
     * 2. Secondary signal: an interior column significantly narrower than the median slot column.
     */
    internal fun detectLunchColumn(
        ink: BooleanArray,
        w: Int,
        rowBounds: List<Int>,
        colBounds: List<Int>,
        headerRowIndex: Int,
    ): Int? {
        val numCols = colBounds.size - 1
        val numRows = rowBounds.size - 1
        if (numCols < 4 || numRows <= headerRowIndex + 2) return null

        val internalHBoundaries = rowBounds.subList(headerRowIndex + 2, rowBounds.size - 1)
        if (internalHBoundaries.isEmpty()) return null

        // Check fraction of internal day-row horizontal rules actually inked inside each interior column.
        var bestIdx: Int? = null
        var bestMissingRatio = 0.0
        val colWidths = (1 until numCols).map { colBounds[it + 1] - colBounds[it] }.sorted()
        val medianWidth = colWidths[colWidths.size / 2].toDouble()

        for (c in 1 until numCols) {
            val x0 = colBounds[c]
            val x1 = colBounds[c + 1]
            val pad = max(3, ((x1 - x0) * 0.12).roundToInt())
            val sx0 = (x0 + pad).coerceAtMost(x1 - 1)
            val sx1 = (x1 - pad).coerceAtLeast(sx0 + 1)
            val span = (sx1 - sx0).toDouble()

            var missing = 0
            for (hy in internalHBoundaries) {
                var hits = 0
                for (x in sx0 until sx1) {
                    if (hasInkIn3x3Y(ink, w, ink.size / w, x, hy)) hits++
                }
                if (hits / span < 0.38) {
                    missing++
                }
            }
            val missingRatio = missing.toDouble() / internalHBoundaries.size.toDouble()
            if (missingRatio >= 0.6 && missingRatio > bestMissingRatio) {
                bestMissingRatio = missingRatio
                bestIdx = c
            }
        }
        if (bestIdx != null) return bestIdx

        // Fallback: unusually narrow interior column (skip day column 0 and first/last edges if extreme).
        for (c in 2 until numCols - 1) {
            val cw = (colBounds[c + 1] - colBounds[c]).toDouble()
            if (cw < medianWidth * 0.62) {
                return c
            }
        }
        return null
    }

    /** Computes fraction of ink pixels strictly inside [rect] after trimming cell border margins. */
    internal fun computeCellInkDensity(
        ink: BooleanArray,
        w: Int,
        h: Int,
        rect: PixelRect,
        marginRatio: Double = 0.08,
    ): Double {
        val padX = max(3, (rect.width * marginRatio).roundToInt())
        val padY = max(3, (rect.height * marginRatio).roundToInt())
        val x0 = (rect.x0 + padX).coerceIn(0, w - 1)
        val x1 = (rect.x1 - padX).coerceIn(x0 + 1, w)
        val y0 = (rect.y0 + padY).coerceIn(0, h - 1)
        val y1 = (rect.y1 - padY).coerceIn(y0 + 1, h)
        var dark = 0L
        var total = 0L
        for (y in y0 until y1) {
            val rowOff = y * w
            for (x in x0 until x1) {
                if (ink[rowOff + x]) dark++
                total++
            }
        }
        return if (total == 0L) 0.0 else dark.toDouble() / total.toDouble()
    }

    /**
     * Emits clean canonical-scale [GeoSegment]s mirroring the detected table rulings,
     * deliberately omitting internal day-row horizontal rules inside the detected lunch column so
     * [io.github.ksvxydv.bunkmath.domain.scan.engine.LunchDetector] recognizes it unambiguously.
     */
    private fun buildCanonicalSegments(
        rowBounds: List<Int>,
        colBounds: List<Int>,
        tableRect: PixelRect,
        lunchColIndex: Int?,
        headerRowIndex: Int,
        scale: Double,
    ): List<GeoSegment> {
        val segments = ArrayList<GeoSegment>(rowBounds.size + colBounds.size)
        val tx0 = tableRect.x0 * scale
        val tx1 = tableRect.x1 * scale
        val ty0 = tableRect.y0 * scale
        val ty1 = tableRect.y1 * scale

        for (x in colBounds) {
            val sx = x * scale
            segments.add(GeoSegment(sx, ty0, sx, ty1))
        }

        val internalBodyStartRow = headerRowIndex + 2
        val lunchX0 = lunchColIndex?.let { colBounds[it] * scale }
        val lunchX1 = lunchColIndex?.let { colBounds[it + 1] * scale }

        for ((idx, y) in rowBounds.withIndex()) {
            val sy = y * scale
            val isInternalBodyRule = idx >= internalBodyStartRow && idx < rowBounds.lastIndex
            if (isInternalBodyRule && lunchX0 != null && lunchX1 != null) {
                if (lunchX0 > tx0 + 1.0) segments.add(GeoSegment(tx0, sy, lunchX0, sy))
                if (tx1 > lunchX1 + 1.0) segments.add(GeoSegment(lunchX1, sy, tx1, sy))
            } else {
                segments.add(GeoSegment(tx0, sy, tx1, sy))
            }
        }
        return segments
    }

    private fun hasInkIn3x3Y(ink: BooleanArray, w: Int, h: Int, x: Int, y: Int): Boolean {
        val yLo = max(0, y - 1)
        val yHi = min(h - 1, y + 1)
        for (yy in yLo..yHi) {
            if (ink[yy * w + x]) return true
        }
        return false
    }

    private fun hasInkIn3x3X(ink: BooleanArray, w: Int, h: Int, x: Int, y: Int): Boolean {
        val xLo = max(0, x - 1)
        val xHi = min(w - 1, x + 1)
        val rowOff = y * w
        for (xx in xLo..xHi) {
            if (ink[rowOff + xx]) return true
        }
        return false
    }

    private fun format1Dec(v: Double): String {
        val rounded = (v * 10.0).roundToInt() / 10.0
        return rounded.toString()
    }
}
