package io.github.ksvxydv.bunkmath.domain.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin secondary grid detector for borderless / pastel card-based web timetables
 * (zero OpenCV, zero Android dependencies).
 *
 * Designed for layouts without black ruling lines (like Section CSA / CSD pastel card charts):
 * 1. Estimates background RGB from the page margins / bright neutral pixels.
 * 2. Detects saturated vertical card accent bars (left-edge colored strips) and tinted card regions
 *    via RGB distance & saturation delta from the background.
 * 3. Recovers table bounds, horizontal day-row bands, and vertical column boundaries (including
 *    full-height tinted lunch columns lacking horizontal row dividers).
 * 4. Always caps [DetectedImageGrid.confidence] at [Confidence.AMBER] with
 *    [ScanFlag.NO_RULING_LINES_FALLBACK] so heuristic card layouts are never silently marked `GREEN`.
 */
object BorderlessCardGridDetector {

    /** Minimum RGB Euclidean distance from background for a pixel to count as tinted card/accent. */
    private const val TINT_DISTANCE_THRESHOLD: Double = 8.0
    /** Minimum chroma (max(R,G,B) - min(R,G,B)) for a strong colored card left-accent bar
     * (set above pale pastel yellow card fills which sit around chroma ~50-75). */
    private const val ACCENT_CHROMA_THRESHOLD: Int = 95
    /** Minimum fraction of table height covered by a subtle border or card-edge transition. */
    private const val SUBTLE_BORDER_MIN_DELTA: Double = 5.0

    fun detect(image: ColorImage): DetectedImageGrid? {
        val w = image.width
        val h = image.height
        if (w < 240 || h < 160) return null

        val scale = ImageGridDetector.CANONICAL_LONG_EDGE_PT / max(w, h).toDouble()
        val pageWidth = w * scale
        val pageHeight = h * scale

        val (bgR, bgG, bgB) = estimateBackgroundRgb(image)

        // Find saturated vertical accent bars (like purple/blue/green/yellow/red left bars on cards).
        val accentVProj = IntArray(w)
        val tintedRowProj = IntArray(h)
        val tintedColProj = IntArray(w)
        val cardMask = BooleanArray(w * h)
        val accentMask = BooleanArray(w * h)

        for (y in 0 until h) {
            val rowOff = y * w
            var rowTinted = 0
            for (x in 0 until w) {
                val px = image.argb[rowOff + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val dr = (r - bgR).toDouble()
                val dg = (g - bgG).toDouble()
                val db = (b - bgB).toDouble()
                val dist = sqrt(dr * dr + dg * dg + db * db)
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC

                // Subtle tinted card fill OR darker text/border.
                if (dist >= TINT_DISTANCE_THRESHOLD) {
                    cardMask[rowOff + x] = true
                    rowTinted++
                    tintedColProj[x]++
                }
                if (chroma >= ACCENT_CHROMA_THRESHOLD && dist >= 35.0) {
                    accentMask[rowOff + x] = true
                    accentVProj[x]++
                }
            }
            tintedRowProj[y] = rowTinted
        }

        // Detect subtle thin light-gray outer card/table border lines (e.g. #E2E8F0 on #FFFFFF)
        // to pinpoint the outer table frame cleanly.
        val accentCols = extractPeaks(accentVProj, minVal = max(18, (h * 0.06).roundToInt()), maxWidth = max(12, w / 80))
        if (accentCols.size < 3) {
            // Not enough colored card accent bars to confidently treat as a pastel card timetable.
            return null
        }

        // Locate main table vertical band from accent-bar pixel density (excludes top title legend dots
        // and bottom faculty directory banner!).
        val accentRowProj = IntArray(h)
        for (y in 0 until h) {
            val rowOff = y * w
            var cnt = 0
            for (x in accentCols) {
                val xLo = max(0, x - 2)
                val xHi = min(w - 1, x + 2)
                for (xx in xLo..xHi) {
                    if (accentMask[rowOff + xx]) {
                        cnt++
                        break
                    }
                }
            }
            accentRowProj[y] = cnt
        }

        val activeAccentRows = accentRowProj.indices.filter { accentRowProj[it] >= 1 }
        if (activeAccentRows.size < h / 5) return null

        // Find the largest contiguous vertical block of accent bars (gap tolerance ~ 3% of height for
        // rows without colored cards or slight padding).
        val maxYGap = max(12, (h * 0.06).roundToInt())
        val (bodyTopRaw, bodyBottomRaw) = findLargestContiguousSpan(activeAccentRows, maxYGap) ?: return null
        if (bodyBottomRaw - bodyTopRaw < h * 0.25) return null

        // Estimate outer table left/right edges using subtle horizontal/vertical border transitions.
        val tableLeft = findTableLeftEdge(image, bgR, bgG, bgB, bodyTopRaw, bodyBottomRaw)
            ?: max(0, (accentCols.first() - (w * 0.14).roundToInt()))
        val tableRight = findTableRightEdge(image, bgR, bgG, bgB, bodyTopRaw, bodyBottomRaw)
            ?: (w - max(1, w / 40))
        if (tableRight - tableLeft < w * 0.45) return null

        // Estimate header row top right above bodyTopRaw (header height is typically 0.5x..1.0x one day row).
        val estHeaderTop = findHeaderTop(image, bgR, bgG, bgB, tableLeft, tableRight, bodyTopRaw)
            ?: max(0, bodyTopRaw - ((bodyBottomRaw - bodyTopRaw) / 5.5).roundToInt())
        val tableTop = estHeaderTop
        val tableBottom = min(h - 1, bodyBottomRaw + 4)

        // Detect horizontal day-row boundaries strictly inside [bodyTopRaw .. bodyBottomRaw]
        // by combining subtle horizontal card gaps (uncolored/background strips) and accent-bar gaps.
        val rowBounds = detectCardRowBounds(
            image = image,
            accentCols = accentCols,
            accentMask = accentMask,
            tableLeft = tableLeft,
            tableRight = tableRight,
            headerTop = tableTop,
            bodyTop = bodyTopRaw,
            bodyBottom = tableBottom,
            bgR = bgR,
            bgG = bgG,
            bgB = bgB,
        )
        if (rowBounds.size < 4) return null

        // Detect vertical lunch strip (uniform low-chroma tinted gray band spanning full body height
        // with NO accent bars inside it, e.g. CSA/CSD vertical LUNCH column).
        val lunchBand = detectVerticalLunchBand(
            image = image,
            bgR = bgR,
            bgG = bgG,
            bgB = bgB,
            accentCols = accentCols,
            tableLeft = tableLeft,
            tableRight = tableRight,
            bodyTop = rowBounds[1],
            bodyBottom = rowBounds.last(),
        )

        // Merge column boundaries from accent bars, lunch strip edges, and table edges.
        val rawColBounds = mutableListOf<Int>()
        rawColBounds.add(tableLeft)
        rawColBounds.addAll(accentCols.filter { it in (tableLeft + 24) until (tableRight - 24) })
        if (lunchBand != null) {
            rawColBounds.add(lunchBand.first)
            rawColBounds.add(lunchBand.second)
        }
        rawColBounds.add(tableRight)

        val minColGap = max(24, (w * 0.045).roundToInt())
        val colBounds = mergeCloseCoords(rawColBounds.sorted(), minGap = minColGap)
        if (colBounds.size < 5) return null

        // Snap lunch column index inside merged colBounds.
        val lunchColIdx = lunchBand?.let { (lx0, lx1) ->
            val lMid = (lx0 + lx1) / 2
            (1 until colBounds.size - 2).firstOrNull { c ->
                lMid in colBounds[c]..colBounds[c + 1]
            }
        }

        // Build cells & compute inner ink density from grayscale version (ignoring pale card fills!).
        val gray = image.toGrayscale()
        val ink = ImageGridDetector.adaptiveBinarize(gray)
        val numRows = rowBounds.size - 1
        val numCols = colBounds.size - 1
        val cells = ArrayList<DetectedCellCrop>(numRows * numCols)
        val nonEmptyData = ArrayList<DetectedCellCrop>()

        for (r in 0 until numRows) {
            val y0 = rowBounds[r]
            val y1 = rowBounds[r + 1]
            val isHeader = (r == 0)
            for (c in 0 until numCols) {
                val x0 = colBounds[c]
                val x1 = colBounds[c + 1]
                val isDay = (c == 0)
                val isLunch = (c == lunchColIdx)
                val rect = PixelRect(x0, y0, x1, y1)
                val density = ImageGridDetector.computeCellInkDensity(ink, w, h, rect)
                val isEmpty = density < ImageGridDetector.EMPTY_CELL_INK_DENSITY_THRESHOLD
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

        val tableRect = PixelRect(colBounds.first(), rowBounds.first(), colBounds.last(), rowBounds.last())
        val segments = buildCanonicalSegments(rowBounds, colBounds, tableRect, lunchColIdx, scale)

        val warnings = listOf(
            ScanWarning(
                flag = ScanFlag.NO_RULING_LINES_FALLBACK,
                message = "Detected borderless card layout using color accent bars — verify extracted classes.",
                severity = Confidence.AMBER,
            ),
        )

        return DetectedImageGrid(
            imageWidth = w,
            imageHeight = h,
            tableBounds = tableRect,
            rowBounds = rowBounds,
            colBounds = colBounds,
            headerRowIndex = 0,
            lunchColumnIndex = lunchColIdx,
            cells = cells,
            nonEmptyDataCells = nonEmptyData,
            segments = segments,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            pxToPtScale = scale,
            // Strict safety rule: borderless/card clustering always caps at AMBER.
            confidence = Confidence.AMBER,
            skewAngleDeg = 0.0,
            rulingStrength = 0.55,
            warnings = warnings,
        )
    }

    private fun estimateBackgroundRgb(image: ColorImage): Triple<Int, Int, Int> {
        val w = image.width
        val h = image.height
        val rs = ArrayList<Int>(512)
        val gs = ArrayList<Int>(512)
        val bs = ArrayList<Int>(512)
        val stepX = max(1, w / 48)
        val stepY = max(1, h / 48)
        // Sample outermost 6% margins where cards do not sit.
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val inMargin = x < w * 0.05 || x > w * 0.95 || y < h * 0.04 || y > h * 0.96
                if (!inMargin) continue
                val px = image.argbAt(x, y)
                rs.add((px ushr 16) and 0xFF)
                gs.add((px ushr 8) and 0xFF)
                bs.add(px and 0xFF)
            }
        }
        if (rs.isEmpty()) return Triple(250, 250, 252)
        rs.sort(); gs.sort(); bs.sort()
        val mid = rs.size / 2
        return Triple(rs[mid], gs[mid], bs[mid])
    }

    private fun findTableLeftEdge(
        image: ColorImage,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        bodyTop: Int,
        bodyBottom: Int,
    ): Int? {
        val w = image.width
        val spanH = (bodyBottom - bodyTop).coerceAtLeast(1)
        for (x in 0 until (w * 0.25).roundToInt()) {
            var hits = 0
            for (y in bodyTop until bodyBottom step 2) {
                val px = image.argbAt(x, y)
                val dr = abs(((px ushr 16) and 0xFF) - bgR)
                val dg = abs(((px ushr 8) and 0xFF) - bgG)
                val db = abs((px and 0xFF) - bgB)
                if (dr + dg + db >= 18) hits++
            }
            if (hits >= (spanH / 2) * 0.55) {
                return x
            }
        }
        return null
    }

    private fun findTableRightEdge(
        image: ColorImage,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        bodyTop: Int,
        bodyBottom: Int,
    ): Int? {
        val w = image.width
        val spanH = (bodyBottom - bodyTop).coerceAtLeast(1)
        for (x in w - 1 downTo (w * 0.75).roundToInt()) {
            var hits = 0
            for (y in bodyTop until bodyBottom step 2) {
                val px = image.argbAt(x, y)
                val dr = abs(((px ushr 16) and 0xFF) - bgR)
                val dg = abs(((px ushr 8) and 0xFF) - bgG)
                val db = abs((px and 0xFF) - bgB)
                if (dr + dg + db >= 18) hits++
            }
            if (hits >= (spanH / 2) * 0.55) {
                return x
            }
        }
        return null
    }

    private fun findHeaderTop(
        image: ColorImage,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        tableLeft: Int,
        tableRight: Int,
        bodyTop: Int,
    ): Int? {
        val spanW = (tableRight - tableLeft).coerceAtLeast(1)
        val searchTop = max(0, bodyTop - (image.height * 0.16).roundToInt())
        for (y in (bodyTop - 12).coerceAtLeast(searchTop) downTo searchTop) {
            var hits = 0
            for (x in tableLeft until tableRight step 3) {
                val px = image.argbAt(x, y)
                val dr = abs(((px ushr 16) and 0xFF) - bgR)
                val dg = abs(((px ushr 8) and 0xFF) - bgG)
                val db = abs((px and 0xFF) - bgB)
                if (dr + dg + db >= 16) hits++
            }
            if (hits >= (spanW / 3) * 0.55) {
                return y
            }
        }
        return null
    }

    private fun detectCardRowBounds(
        image: ColorImage,
        accentCols: List<Int>,
        accentMask: BooleanArray,
        tableLeft: Int,
        tableRight: Int,
        headerTop: Int,
        bodyTop: Int,
        bodyBottom: Int,
        bgR: Int,
        bgG: Int,
        bgB: Int,
    ): List<Int> {
        val w = image.width
        val spanW = (tableRight - tableLeft).coerceAtLeast(1)

        // Primary signal: horizontal card-edge / subtle-divider transitions (row y vs y-1 RGB delta >= 12
        // across >= 45% of the table width). Note: vertical colored accent bars often touch across
        // adjacent day rows, so we must NOT reject a row divider just because accent bars are active.
        val dividerScores = DoubleArray(image.height)
        for (y in (bodyTop + 1).coerceAtLeast(1) until (bodyBottom - 4).coerceAtMost(image.height)) {
            var deltaHits = 0
            for (x in tableLeft until tableRight step 2) {
                val px = image.argbAt(x, y)
                val pu = image.argbAt(x, y - 1)
                val dr = abs(((px ushr 16) and 0xFF) - ((pu ushr 16) and 0xFF)) +
                    abs(((px ushr 8) and 0xFF) - ((pu ushr 8) and 0xFF)) +
                    abs((px and 0xFF) - (pu and 0xFF))
                if (dr >= 12) deltaHits++
            }
            dividerScores[y] = deltaHits.toDouble() / max(1, (tableRight - tableLeft) / 2).toDouble()
        }

        val minRowGap = max(36, (image.height * 0.08).roundToInt())
        val rawPeaks = mutableListOf<Int>()
        var y = (bodyTop + 1).coerceAtLeast(1)
        val yEnd = (bodyBottom - 4).coerceAtMost(image.height)
        while (y < yEnd) {
            if (dividerScores[y] >= 0.45) {
                var bestY = y
                var bestS = dividerScores[y]
                var scan = y + 1
                while (scan < yEnd && scan - bestY <= minRowGap / 2) {
                    if (dividerScores[scan] > bestS) {
                        bestS = dividerScores[scan]
                        bestY = scan
                    }
                    scan++
                }
                rawPeaks.add(bestY)
                y = bestY + minRowGap / 2
            } else {
                y++
            }
        }

        if (rawPeaks.size >= 3) {
            // Merge headerTop, bodyTop, discovered day dividers, and bodyBottom.
            val all = mutableListOf<Int>()
            all.add(headerTop)
            all.add(bodyTop)
            all.addAll(rawPeaks)
            all.add(bodyBottom)
            return mergeCloseCoords(all.sorted(), minGap = minRowGap)
        }

        // Fallback: split rows strictly from vertical accent-bar run starts (robust when horizontal lines are invisible).
        val rowStarts = mutableListOf<Int>()
        for (cx in accentCols) {
            var inRun = false
            var runStart = 0
            for (y in bodyTop..bodyBottom) {
                val hit = (max(0, cx - 2)..min(w - 1, cx + 2)).any { accentMask[y * w + it] }
                if (hit && !inRun) {
                    inRun = true
                    runStart = y
                } else if (!hit && inRun) {
                    if (y - runStart >= minRowGap / 2) {
                        rowStarts.add(runStart)
                    }
                    inRun = false
                }
            }
            if (inRun && bodyBottom - runStart >= minRowGap / 2) {
                rowStarts.add(runStart)
            }
        }

        val snappedStarts = mergeCloseCoords(rowStarts.sorted(), minGap = minRowGap)
        if (snappedStarts.size < 2) return emptyList()
        return mergeCloseCoords(
            (listOf(headerTop) + snappedStarts + listOf(bodyBottom)).sorted(),
            minGap = minRowGap,
        )
    }

    /**
     * Detects a vertical neutral-tinted `LUNCH` column spanning `[bodyTop .. bodyBottom]`
     * (uniform cool-gray/tinted fill distinct from pure white background with zero card accent bars).
     */
    private fun detectVerticalLunchBand(
        image: ColorImage,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        accentCols: List<Int>,
        tableLeft: Int,
        tableRight: Int,
        bodyTop: Int,
        bodyBottom: Int,
    ): Pair<Int, Int>? {
        val spanH = (bodyBottom - bodyTop).coerceAtLeast(1)
        val xStart = tableLeft + ((tableRight - tableLeft) * 0.25).roundToInt()
        val xEnd = tableLeft + ((tableRight - tableLeft) * 0.85).roundToInt()
        val candidates = BooleanArray(image.width)

        for (x in xStart until xEnd) {
            // Skip x near any colored card accent bar.
            if (accentCols.any { abs(it - x) <= 6 }) continue
            var neutralTintedHits = 0
            for (y in bodyTop until bodyBottom step 2) {
                val px = image.argbAt(x, y)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC
                val distBg = abs(r - bgR) + abs(g - bgG) + abs(b - bgB)
                // Neutral light-gray lunch column fill (e.g. #EEF2F6 on #FFFFFF): low chroma, small-to-medium delta.
                if (chroma <= 22 && distBg in 14..110) {
                    neutralTintedHits++
                }
            }
            if (neutralTintedHits >= (spanH / 2) * 0.72) {
                candidates[x] = true
            }
        }

        // Find the widest contiguous run (at least 2.5% of image width).
        val minLunchW = max(18, (image.width * 0.025).roundToInt())
        var bestStart = -1
        var bestEnd = -1
        var curStart = -1
        for (x in xStart until xEnd) {
            if (candidates[x]) {
                if (curStart == -1) curStart = x
            } else if (curStart != -1) {
                if (x - curStart > bestEnd - bestStart) {
                    bestStart = curStart
                    bestEnd = x
                }
                curStart = -1
            }
        }
        if (curStart != -1 && xEnd - curStart > bestEnd - bestStart) {
            bestStart = curStart
            bestEnd = xEnd
        }
        return if (bestStart >= 0 && bestEnd - bestStart >= minLunchW) bestStart to bestEnd else null
    }

    private fun extractPeaks(proj: IntArray, minVal: Int, maxWidth: Int): List<Int> {
        val peaks = mutableListOf<Int>()
        var inRun = false
        var start = 0
        var bestVal = 0
        var bestIdx = 0
        for (i in proj.indices) {
            val v = proj[i]
            if (v >= minVal) {
                if (!inRun) {
                    inRun = true
                    start = i
                    bestVal = v
                    bestIdx = i
                } else if (v > bestVal) {
                    bestVal = v
                    bestIdx = i
                }
            } else if (inRun) {
                if (i - start <= maxWidth) {
                    peaks.add(bestIdx)
                }
                inRun = false
            }
        }
        if (inRun && proj.size - start <= maxWidth) {
            peaks.add(bestIdx)
        }
        return peaks
    }

    private fun findLargestContiguousSpan(sortedIndices: List<Int>, maxGap: Int): Pair<Int, Int>? {
        if (sortedIndices.isEmpty()) return null
        var bestStart = sortedIndices[0]
        var bestEnd = sortedIndices[0]
        var curStart = sortedIndices[0]
        var prev = sortedIndices[0]
        for (i in 1 until sortedIndices.size) {
            val v = sortedIndices[i]
            if (v - prev > maxGap) {
                if (prev - curStart > bestEnd - bestStart) {
                    bestStart = curStart
                    bestEnd = prev
                }
                curStart = v
            }
            prev = v
        }
        if (prev - curStart > bestEnd - bestStart) {
            bestStart = curStart
            bestEnd = prev
        }
        return bestStart to bestEnd
    }

    private fun mergeCloseCoords(sorted: List<Int>, minGap: Int): List<Int> {
        if (sorted.isEmpty()) return emptyList()
        val out = mutableListOf<Int>()
        var sum = sorted[0]
        var count = 1
        var last = sorted[0]
        for (i in 1 until sorted.size) {
            val v = sorted[i]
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

    private fun buildCanonicalSegments(
        rowBounds: List<Int>,
        colBounds: List<Int>,
        tableRect: PixelRect,
        lunchColIndex: Int?,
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

        val lunchX0 = lunchColIndex?.let { colBounds[it] * scale }
        val lunchX1 = lunchColIndex?.let { colBounds[it + 1] * scale }

        for ((idx, y) in rowBounds.withIndex()) {
            val sy = y * scale
            val isInternalBodyRule = idx >= 2 && idx < rowBounds.lastIndex
            if (isInternalBodyRule && lunchX0 != null && lunchX1 != null) {
                if (lunchX0 > tx0 + 1.0) segments.add(GeoSegment(tx0, sy, lunchX0, sy))
                if (tx1 > lunchX1 + 1.0) segments.add(GeoSegment(lunchX1, sy, tx1, sy))
            } else {
                segments.add(GeoSegment(tx0, sy, tx1, sy))
            }
        }
        return segments
    }
}
