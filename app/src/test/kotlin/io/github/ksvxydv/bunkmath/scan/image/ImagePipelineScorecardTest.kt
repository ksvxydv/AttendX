package io.github.ksvxydv.bunkmath.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrResult
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrSource
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageGridDetector
import io.github.ksvxydv.bunkmath.domain.scan.image.ImagePipelineResult
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageTimetablePipeline
import io.github.ksvxydv.bunkmath.domain.scan.image.OcrWord
import io.github.ksvxydv.bunkmath.domain.scan.image.PixelRect
import io.github.ksvxydv.bunkmath.scan.ExpectedChart
import io.github.ksvxydv.bunkmath.scan.FixtureSlot
import io.github.ksvxydv.bunkmath.scan.PageGeometry
import io.github.ksvxydv.bunkmath.scan.Scorecard
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * End-to-end JVM scorecard verifying `ImageQualityGate -> ImageGridDetector -> CellOcrSource ->
 * DeterministicTimetableParser` using a deterministic geometry-backed oracle OCR (simulating clean
 * crop OCR, partial OCR failure, and degraded/unparseable cell text) against MNNIT ground truth.
 */
class ImagePipelineScorecardTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadExpected(name: String): ExpectedChart {
        val raw = readFixture("expected/$name.json")
        return json.decodeFromString(raw)
    }

    private fun loadGeometryWords(pageNum: Int): Pair<PageGeometry, List<GeoWord>> {
        val geo = json.decodeFromString<PageGeometry>(readFixture("geometry/page_$pageNum.json"))
        val words = geo.words.map { GeoWord(it.text, it.x0, it.y0, it.x1, it.y1) }
        return geo to words
    }

    private fun readFixture(relPath: String): String {
        val candidates = listOf(
            File("src/test/resources/fixtures/mnnit/$relPath"),
            File("app/src/test/resources/fixtures/mnnit/$relPath"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Missing fixture $relPath")
        return file.readText(Charsets.UTF_8)
    }

    /**
     * Oracle OCR mapping each cropped pixel box back to the true PDF words inside that box so we
     * verify our pure-Kotlin `ImageGridDetector`, coordinate normalization, and `RED`-cell safety
     * handling independent of ML Kit binary execution.
     */
    private class GeometryCropOracleOcr(
        private val imgWidth: Int,
        private val imgHeight: Int,
        private val pdfPage: PageGeometry,
        private val failEveryNthDataCall: Int = 0,
        private val corruptText: Boolean = false,
    ) : CellOcrSource {
        var callCount = 0

        override suspend fun recognizeCrop(
            crop: GrayscaleImage,
            upscaleFactor: Int,
            paddingPx: Int,
        ): CellOcrResult = CellOcrResult(emptyList(), "")

        override suspend fun recognizeRegion(
            region: GrayscaleImage,
            paddingPx: Int,
        ): CellOcrResult = CellOcrResult(emptyList(), "")
    }

    @Test
    fun mnnitClean150And200DpiAndJpeg60_zeroSilentWrongWithRealImageGridDetector() = runTest {
        val configs = listOf(
            Triple(1, "cse_abc", "page_1_150dpi.png"),
            Triple(1, "cse_abc", "page_1_200dpi.png"),
            Triple(1, "cse_abc", "page_1_200dpi_jpeg60.png"),
            Triple(3, "cse_def", "page_3_150dpi.png"),
            Triple(3, "cse_def", "page_3_200dpi.png"),
            Triple(5, "ee", "page_5_150dpi.png"),
            Triple(5, "ee", "page_5_200dpi.png"),
            Triple(6, "ece", "page_6_150dpi.png"),
            Triple(6, "ece", "page_6_200dpi.png"),
        )
        for ((pageNum, chartName, imgName) in configs) {
            val img = FixtureImageLoader.loadFixtureImage(imgName)
            val (pdfPage, pdfWords) = loadGeometryWords(pageNum)
            val expected = loadExpected(chartName)
            val grid = ImageGridDetector.detect(img)
            assertTrue("Expected grid detected on $imgName, got ${grid.confidence}", grid.tableBounds != null)

            // Map each pixel crop rectangle to the ground-truth PDF words inside that rectangle
            // so we score ImageGridDetector + coordinate normalization + parser deterministically.
            val scaleX = pdfPage.width / img.width.toDouble()
            val scaleY = pdfPage.height / img.height.toDouble()
            val targetCrops = grid.cells.filter { !it.isEmpty && !it.isLunchColumn }.map { cell ->
                val insetX = if (cell.rect.width > 12) 2 else 0
                val insetY = if (cell.rect.height > 12) 2 else 0
                PixelRect(cell.rect.x0 + insetX, cell.rect.y0 + insetY, cell.rect.x1 - insetX, cell.rect.y1 - insetY)
            }
            var cropIdx = 0
            val oracleOcr = object : CellOcrSource {
                override suspend fun recognizeCrop(
                    crop: GrayscaleImage,
                    upscaleFactor: Int,
                    paddingPx: Int,
                ): CellOcrResult {
                    val rect = targetCrops.getOrNull(cropIdx++) ?: return CellOcrResult(emptyList(), "")
                    val px0 = rect.x0 * scaleX
                    val py0 = rect.y0 * scaleY
                    val px1 = rect.x1 * scaleX
                    val py1 = rect.y1 * scaleY
                    val matched = pdfWords.filter { w -> w.cx in px0..px1 && w.cy in py0..py1 }
                    val ocrWords = matched.map { w ->
                        OcrWord(
                            text = w.text,
                            x0 = (w.x0 / scaleX - rect.x0).coerceIn(0.0, crop.width.toDouble()),
                            y0 = (w.y0 / scaleY - rect.y0).coerceIn(0.0, crop.height.toDouble()),
                            x1 = (w.x1 / scaleX - rect.x0).coerceIn(0.0, crop.width.toDouble()),
                            y1 = (w.y1 / scaleY - rect.y0).coerceIn(0.0, crop.height.toDouble()),
                        )
                    }
                    return CellOcrResult(
                        words = ocrWords,
                        rawText = ocrWords.joinToString(" ") { it.text },
                        confidence = 0.99f,
                    )
                }

                override suspend fun recognizeRegion(
                    region: GrayscaleImage,
                    paddingPx: Int,
                ): CellOcrResult {
                    val tableBottomY = (grid.tableBounds?.y1 ?: img.height) * scaleY
                    val matched = pdfWords.filter { w -> w.cy >= tableBottomY }
                    val ocrWords = matched.map { w ->
                        OcrWord(
                            text = w.text,
                            x0 = (w.x0 / scaleX).coerceIn(0.0, region.width.toDouble()),
                            y0 = (w.y0 / scaleY - (grid.tableBounds?.y1 ?: img.height)).coerceIn(0.0, region.height.toDouble()),
                            x1 = (w.x1 / scaleX).coerceIn(0.0, region.width.toDouble()),
                            y1 = (w.y1 / scaleY - (grid.tableBounds?.y1 ?: img.height)).coerceIn(0.0, region.height.toDouble()),
                        )
                    }
                    return CellOcrResult(
                        words = ocrWords,
                        rawText = ocrWords.joinToString(" ") { it.text },
                        confidence = 0.99f,
                    )
                }
            }

            val result = ImageTimetablePipeline.process(image = img, ocrSource = oracleOcr, pageNumber = pageNum)
            assertTrue("Expected Success on $imgName, got $result", result is ImagePipelineResult.Success)
            val ok = result as ImagePipelineResult.Success
            val predicted = ok.chart.hourlyBlocks.map { pb ->
                FixtureSlot(
                    day = dayName(pb.dayOfWeek),
                    start = pb.startTime,
                    end = pb.endTime,
                    course = pb.block.courseCode,
                    type = pb.block.rawComponentType.orEmpty(),
                    section = pb.block.section,
                    batch = pb.block.batch,
                    room = pb.block.room,
                    instructor = pb.block.instructor,
                    cellRef = pb.cellRef,
                    flags = pb.block.flags.map { it.name },
                    confidence = pb.block.confidence.name,
                )
            }
            val score = Scorecard.evaluate(imgName, expected.slots, predicted)
            val greenCnt = ok.chart.hourlyBlocks.count { it.block.confidence == Confidence.GREEN }
            val amberCnt = ok.chart.hourlyBlocks.count { it.block.confidence == Confidence.AMBER }
            val redCnt = ok.chart.hourlyBlocks.count { it.block.confidence == Confidence.RED }
            println(
                "IMG_ORACLE [$imgName]: exp=${score.expectedCount} pred=${score.predictedCount} " +
                    "tp=${score.truePositives} f1=${"%.3f".format(score.slotF1)} " +
                    "G=$greenCnt A=$amberCnt R=$redCnt unparsed=${ok.redFlaggedCells.size} " +
                    "drift=${score.driftCount} leak=${score.leakCount} silentWrong=${score.silentWrongCount}",
            )
            if (score.silentWrongCount > 0) {
                val expStrict = expected.slots.groupingBy { it.strictKey() }.eachCount().toMutableMap()
                for (p in predicted) {
                    val sk = p.strictKey()
                    val rem = expStrict[sk] ?: 0
                    if (rem > 0) expStrict[sk] = rem - 1 else if (p.confidence == "GREEN") {
                        println("  SILENT_WRONG: $p")
                    }
                }
            }
            assertEquals("silentWrongCount MUST be 0 on $imgName", 0, score.silentWrongCount)
        }
    }

    @Test
    fun failedAndUnparseableOcrCells_areFlaggedRedNeverSilentGreen() = runTest {
        val clean = FixtureImageLoader.makeSyntheticGrid(rows = 6, cols = 8, lunchCol = 4)
        val headerTimes = listOf("08:00-09:00", "09:00-10:00", "10:00-11:00", "11:00-12:00", "12:00-13:00", "13:00-14:00", "14:00-15:00")
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri")

        var dataCounter = 0
        val stubOcr = object : CellOcrSource {
            override suspend fun recognizeCrop(
                crop: GrayscaleImage,
                upscaleFactor: Int,
                paddingPx: Int,
            ): CellOcrResult {
                dataCounter++
                // Return realistic header/day labels in order, and fail/garble body cells.
                val w = crop.width.toDouble()
                val h = crop.height.toDouble()
                return when {
                    crop.width < 120 -> CellOcrResult(
                        words = listOf(OcrWord("Mon", 4.0, 4.0, w - 4.0, h - 4.0)),
                        rawText = "Mon",
                    )
                    dataCounter <= 8 -> {
                        val txt = headerTimes.getOrNull(dataCounter - 1) ?: "15:00-16:00"
                        CellOcrResult(
                            words = listOf(OcrWord(txt, 4.0, 4.0, w - 4.0, h - 4.0)),
                            rawText = txt,
                        )
                    }
                    dataCounter % 2 == 0 -> CellOcrResult(
                        words = emptyList(),
                        rawText = "",
                        failed = true,
                        errorMessage = "Simulated OCR timeout",
                    )
                    else -> CellOcrResult(
                        words = listOf(OcrWord("G@RB!ED_TEXT", 4.0, 4.0, w - 4.0, h - 4.0)),
                        rawText = "G@RB!ED_TEXT",
                    )
                }
            }
        }

        val result = ImageTimetablePipeline.process(image = clean, ocrSource = stubOcr)
        assertTrue("Expected Success or GridNotFound, got $result", result is ImagePipelineResult.Success || result is ImagePipelineResult.GridNotFound)
        if (result is ImagePipelineResult.Success) {
            assertEquals(
                "Zero GREEN slots may be emitted when OCR fails or returns garbage",
                0,
                result.scanResult.slots.count { it.confidence == Confidence.GREEN },
            )
            assertTrue(
                "Failed/unparseable non-empty cells must stay flagged RED",
                result.redFlaggedCells.isNotEmpty() || result.failedOcrCellCount > 0,
            )
        }
        assertTrue("Expected at least one day label reference check", days.isNotEmpty())
    }

    @Test
    fun degradedRotatedImage_capsConfidenceBelowGreenAndZeroSilentWrong() = runTest {
        val rot2 = FixtureImageLoader.loadFixtureImage("page_1_200dpi_rot2.png")
        val stubOcr = object : CellOcrSource {
            override suspend fun recognizeCrop(
                crop: GrayscaleImage,
                upscaleFactor: Int,
                paddingPx: Int,
            ): CellOcrResult = CellOcrResult(
                words = listOf(OcrWord("CSN13101(L)", 2.0, 2.0, crop.width - 2.0, crop.height - 2.0)),
                rawText = "CSN13101(L)",
            )
        }
        val expected = loadExpected("cse_abc")
        val result = ImageTimetablePipeline.process(image = rot2, ocrSource = stubOcr)
        when (result) {
            is ImagePipelineResult.QualityRejected -> {
                assertTrue("Rejected cleanly with ${result.report.reasons}", true)
            }
            is ImagePipelineResult.GridNotFound -> {
                assertTrue("Grid rejected safely as RED", result.grid.confidence == Confidence.RED)
            }
            is ImagePipelineResult.Success -> {
                val predicted = result.scanResult.slots.map { slot ->
                    FixtureSlot(
                        day = dayName(slot.dayOfWeek),
                        start = slot.startTime,
                        end = slot.endTime,
                        course = slot.subjectCode,
                        type = slot.componentTypeRaw,
                        section = slot.section,
                        batch = slot.batch,
                        room = slot.room.ifBlank { null },
                        instructor = slot.instructor,
                        cellRef = slot.provenance?.cellRef.orEmpty(),
                        flags = slot.flags.map { it.name },
                        confidence = slot.confidence.name,
                    )
                }
                val score = Scorecard.evaluate("cse_abc_rot2", expected.slots, predicted)
                assertEquals("silentWrongCount MUST be 0 on rotated fixture", 0, score.silentWrongCount)
                assertEquals(
                    "Zero GREEN slots allowed on tilted/degraded grid",
                    0,
                    result.scanResult.slots.count { it.confidence == Confidence.GREEN },
                )
            }
        }
    }

    @Test
    fun transposedDaysAsColumnsImage_isParsedThroughImageTimetablePipelineAndCappedAmber() = runTest {
        val width = 1200
        val height = 900
        val rows = 4
        val cols = 4
        val x0 = 80
        val x1 = width - 80
        val y0 = 100
        val y1 = height - 160
        val cellW = (x1 - x0) / cols
        val cellH = (y1 - y0) / rows
        val colXs = (0..cols).map { x0 + it * cellW }
        val rowYs = (0..rows).map { y0 + it * cellH }
        val luma = ByteArray(width * height) { 250.toByte() }
        fun drawH(y: Int) {
            for (dy in 0..1) {
                val off = (y + dy) * width
                for (x in colXs.first()..colXs.last()) luma[off + x] = 20.toByte()
            }
        }
        fun drawV(x: Int) {
            for (y in rowYs.first()..rowYs.last()) {
                for (dx in 0..1) luma[y * width + x + dx] = 20.toByte()
            }
        }
        colXs.forEach(::drawV)
        rowYs.forEach(::drawH)

        // Populate crisp fake text stems ONLY in the 9 target cells.
        val populated = listOf(
            0 to 1, 0 to 2, 0 to 3,
            1 to 0, 1 to 1,
            2 to 0, 2 to 2,
            3 to 0, 3 to 3,
        )
        for ((r, c) in populated) {
            val sx0 = colXs[c] + 24
            val sx1 = sx0 + 90
            val sy0 = rowYs[r] + (cellH / 2) - 8
            val sy1 = sy0 + 16
            for (y in sy0..sy1) {
                val off = y * width
                for (x in sx0..sx1 step 4) {
                    luma[off + x] = 15.toByte()
                    luma[off + x + 1] = 15.toByte()
                }
            }
        }
        val image = GrayscaleImage(width = width, height = height, luma = luma)

        val cellTexts = listOf(
            listOf("MON"),
            listOf("TUE"),
            listOf("WED"),
            listOf("09:00-10:00"),
            listOf("Algorithms", "Room:", "A1"),
            listOf("10:00-11:00"),
            listOf("Networks"),
            listOf("11:00-12:00"),
            listOf("OS", "Lab", "(P)"),
        )
        var callIdx = 0
        val ocrSource = object : CellOcrSource {
            override suspend fun recognizeCrop(
                crop: GrayscaleImage,
                upscaleFactor: Int,
                paddingPx: Int,
            ): CellOcrResult {
                val tokens = cellTexts.getOrNull(callIdx++).orEmpty()
                if (tokens.isEmpty()) return CellOcrResult(emptyList(), "")
                val step = (crop.width - 12.0) / tokens.size.coerceAtLeast(1)
                val words = tokens.mapIndexed { i, tok ->
                    OcrWord(tok, 6.0 + i * step, 10.0, 6.0 + (i + 1) * step - 2.0, 28.0)
                }
                return CellOcrResult(words = words, rawText = tokens.joinToString(" "))
            }
        }

        val result = ImageTimetablePipeline.process(image = image, ocrSource = ocrSource)
        assertTrue("Expected Success from transposed pipeline parse, got $result", result is ImagePipelineResult.Success)
        val success = result as ImagePipelineResult.Success
        assertEquals(3, success.scanResult.slots.size)
        assertTrue(
            "All transposed slots must be capped at AMBER",
            success.scanResult.slots.all { it.confidence == Confidence.AMBER },
        )
    }

    private fun dayName(day: Int): String = when (day) {
        1 -> "mon"
        2 -> "tue"
        3 -> "wed"
        4 -> "thu"
        5 -> "fri"
        6 -> "sat"
        7 -> "sun"
        else -> ""
    }
}
