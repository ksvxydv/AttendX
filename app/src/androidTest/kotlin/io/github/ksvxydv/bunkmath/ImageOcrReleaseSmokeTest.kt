package io.github.ksvxydv.bunkmath

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ksvxydv.bunkmath.data.scan.image.AndroidBitmapGrayscale
import io.github.ksvxydv.bunkmath.data.scan.image.MlKitOcrSource
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImagePipelineResult
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageTimetablePipeline
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * On-device R8-minified ML Kit OCR smoke & recall benchmark (`Medium_Phone_API_36`).
 *
 * Renders MNNIT timetable pages (1, 3, 5, 6) from `androidTest`-only `mnnit_odd_2026_27.pdf`
 * via platform `PdfRenderer` at 200 dpi (plus deterministic degraded variants: JPEG q60, 2-deg
 * rotation, severe blur, and perspective + uneven lighting) and evaluates the full pipeline:
 * `ImageQualityGate -> ImageGridDetector -> MlKitOcrSource -> DeterministicTimetableParser`.
 *
 * Non-negotiable gate: **`silentWrongCount == 0`** across every clean and degraded fixture.
 * Reports exact clean-screenshot `GREEN` recall and degraded `AMBER`/`RED` counts honestly.
 */
@RunWith(AndroidJUnit4::class)
class ImageOcrReleaseSmokeTest {

    private data class ExpectedChartLite(
        val chart: String,
        val slots: List<ExpectedSlotLite>,
    )

    private data class ExpectedSlotLite(
        val day: String,
        val start: String,
        val end: String,
        val course: String,
        val type: String,
        val section: String? = null,
        val batch: String? = null,
        val room: String? = null,
        val instructor: String? = null,
        val cellRef: String,
        val confidence: String,
    )

    private data class StructuralKey(
        val day: String,
        val start: String,
        val end: String,
        val course: String,
        val type: String,
        val section: String?,
        val batch: String?,
    )

    private data class StrictKey(
        val structural: StructuralKey,
        val room: String?,
        val instructor: String?,
    )

    private data class DriftKey(
        val day: String,
        val course: String,
        val type: String,
        val section: String?,
        val batch: String?,
    )

    private data class EvalMetrics(
        val label: String,
        val expectedCount: Int,
        val predictedCount: Int,
        val greenCount: Int,
        val amberCount: Int,
        val redCount: Int,
        val greenRecall: Double,
        val driftCount: Int,
        val leakCount: Int,
        val silentWrongCount: Int,
        val outcome: String,
    )

    @Test
    fun mnnitRenderedImagesAndDegradedVariants_zeroSilentWrongUnderR8() = runBlocking {
        val targetContext = ApplicationProvider.getApplicationContext<Context>()
        val testContext = InstrumentationRegistry.getInstrumentation().context

        // Guardrail: fixture images/PDF must NEVER be packaged in production assets.
        val prodEntries = targetContext.assets.list("fixtures/mnnit").orEmpty()
        assertFalse("Fixture PDF must not be in production assets", "mnnit_odd_2026_27.pdf" in prodEntries)

        val pdfFile = File.createTempFile("mnnit_ocr_bench_", ".pdf", targetContext.cacheDir)
        val ocrSource = MlKitOcrSource(targetContext)
        val results = mutableListOf<EvalMetrics>()

        try {
            testContext.assets.open(PDF_ASSET_PATH).use { input ->
                pdfFile.outputStream().use { out -> input.copyTo(out) }
            }

            // Explicitly trigger & await Play Services thin `vision.ocr` module install on emulator.
            val moduleReady = ocrSource.ensureModuleReady(maxWaitMs = 15_000L)
            Log.i(TAG, "MLKIT_MODULE_READY | ready=$moduleReady")

            val probeImg = AndroidBitmapGrayscale.renderPdfPageToGrayscale(pdfFile, pageIndex = 0, dpi = 200)
                ?: error("PdfRenderer failed on probe page")
            val probeCrop = probeImg.crop(180, 260, 520, 340)
            val probeOcr = ocrSource.recognizeCrop(probeCrop, upscaleFactor = 2, paddingPx = 12)
            Log.i(TAG, "MLKIT_PROBE | failed=${probeOcr.failed} conf=${probeOcr.confidence} words=${probeOcr.words.size} raw='${probeOcr.rawText}' err='${probeOcr.errorMessage}'")

            val charts = listOf(
                Triple(0, "cse_abc", 1),
                Triple(2, "cse_def", 3),
                Triple(4, "ee", 5),
                Triple(5, "ece", 6),
            )

            // 1. Clean 200 dpi screenshots (also evaluate 150 dpi for page 1).
            for ((pageIdx, chartName, pageNum) in charts) {
                val expected = loadExpected(testContext, chartName)
                val gray200 = AndroidBitmapGrayscale.renderPdfPageToGrayscale(pdfFile, pageIndex = pageIdx, dpi = 200)
                    ?: error("PdfRenderer failed on page $pageNum")
                val cleanMetric = evaluateFixture(
                    label = "${chartName}_200dpi_clean",
                    image = gray200,
                    ocrSource = ocrSource,
                    pageNumber = pageNum,
                    expected = expected,
                )
                results.add(cleanMetric)
                logMetric(cleanMetric)
                assertEquals(
                    "silentWrongCount MUST be 0 on ${cleanMetric.label}",
                    0,
                    cleanMetric.silentWrongCount,
                )

                // Degraded variants: JPEG q60, 2-deg rotation, perspective + uneven lighting.
                if (pageNum == 1) {
                    val gray150 = AndroidBitmapGrayscale.renderPdfPageToGrayscale(pdfFile, pageIndex = pageIdx, dpi = 150)
                        ?: error("PdfRenderer failed on page $pageNum at 150 dpi")
                    val m150 = evaluateFixture("cse_abc_150dpi_clean", gray150, ocrSource, pageNum, expected)
                    results.add(m150)
                    logMetric(m150)
                    assertEquals("silentWrongCount MUST be 0 on ${m150.label}", 0, m150.silentWrongCount)

                    val jpeg60 = recompressJpeg(gray200, 60)
                    val mJpg = evaluateFixture("cse_abc_200dpi_jpeg60", jpeg60, ocrSource, pageNum, expected)
                    results.add(mJpg)
                    logMetric(mJpg)
                    assertEquals("silentWrongCount MUST be 0 on ${mJpg.label}", 0, mJpg.silentWrongCount)

                    val rot2 = rotateGrayscale(gray200, 2.0f)
                    val mRot = evaluateFixture("cse_abc_200dpi_rot2", rot2, ocrSource, pageNum, expected)
                    results.add(mRot)
                    logMetric(mRot)
                    assertEquals("silentWrongCount MUST be 0 on ${mRot.label}", 0, mRot.silentWrongCount)

                    val persp = perspectiveAndLighting(gray200)
                    val mPersp = evaluateFixture("cse_abc_200dpi_persp_light", persp, ocrSource, pageNum, expected)
                    results.add(mPersp)
                    logMetric(mPersp)
                    assertEquals("silentWrongCount MUST be 0 on ${mPersp.label}", 0, mPersp.silentWrongCount)

                    val severeBlur = boxBlur(gray200, radius = 6, passes = 3)
                    val mBlur = evaluateFixture("cse_abc_200dpi_blur_severe", severeBlur, ocrSource, pageNum, expected)
                    results.add(mBlur)
                    logMetric(mBlur)
                    assertEquals("silentWrongCount MUST be 0 on ${mBlur.label}", 0, mBlur.silentWrongCount)
                    assertTrue(
                        "Severe blur must be rejected by quality gate",
                        mBlur.outcome.startsWith("QUALITY_REJECTED"),
                    )
                }
            }

            val summary = results.joinToString("\n") { m ->
                "${m.label}: outcome=${m.outcome} exp=${m.expectedCount} pred=${m.predictedCount} " +
                    "G=${m.greenCount} A=${m.amberCount} R=${m.redCount} " +
                    "greenRecall=${"%.1f".format(m.greenRecall * 100.0)}% " +
                    "drift=${m.driftCount} leak=${m.leakCount} silentWrong=${m.silentWrongCount}"
            }
            Log.i(TAG, "IMAGE_OCR_R8_BENCHMARK\n$summary")
            InstrumentationRegistry.getInstrumentation().sendStatus(
                0,
                Bundle().apply { putString("image_ocr_r8_summary", summary) },
            )
        } finally {
            ocrSource.close()
            pdfFile.delete()
        }
    }

    private suspend fun evaluateFixture(
        label: String,
        image: GrayscaleImage,
        ocrSource: MlKitOcrSource,
        pageNumber: Int,
        expected: ExpectedChartLite,
    ): EvalMetrics {
        val outcome = ImageTimetablePipeline.process(
            image = image,
            ocrSource = ocrSource,
            pageNumber = pageNumber,
        )
        return when (outcome) {
            is ImagePipelineResult.QualityRejected -> EvalMetrics(
                label = label,
                expectedCount = expected.slots.size,
                predictedCount = 0,
                greenCount = 0,
                amberCount = 0,
                redCount = 0,
                greenRecall = 0.0,
                driftCount = 0,
                leakCount = 0,
                silentWrongCount = 0,
                outcome = "QUALITY_REJECTED(${outcome.report.reasons.joinToString(",")})",
            )
            is ImagePipelineResult.GridNotFound -> EvalMetrics(
                label = label,
                expectedCount = expected.slots.size,
                predictedCount = 0,
                greenCount = 0,
                amberCount = 0,
                redCount = 0,
                greenRecall = 0.0,
                driftCount = 0,
                leakCount = 0,
                silentWrongCount = 0,
                outcome = "GRID_NOT_FOUND(${outcome.grid.warnings.joinToString(",") { it.flag?.name ?: "WARN" }})",
            )
            is ImagePipelineResult.Success -> {
                val hourly = outcome.chart.hourlyBlocks
                val predSlots = hourly.map { pb ->
                    val b = pb.block
                    val sk = StructuralKey(
                        day = dayName(pb.dayOfWeek),
                        start = pb.startTime,
                        end = pb.endTime,
                        course = b.courseCode.uppercase(),
                        type = b.rawComponentType.orEmpty().uppercase(),
                        section = b.section?.uppercase(),
                        batch = b.batch?.uppercase(),
                    )
                    Triple(
                        StrictKey(
                            structural = sk,
                            room = b.room?.trim()?.uppercase(),
                            instructor = b.instructor?.trim()?.uppercase(),
                        ),
                        b.confidence,
                        b.section?.uppercase(),
                    )
                }

                val expectedStructPool = expected.slots.map { toStructuralKey(it) }.groupingBy { it }.eachCount().toMutableMap()
                val expectedStrictPool = expected.slots.map { toStrictKey(it) }.groupingBy { it }.eachCount().toMutableMap()
                val expectedGreenCount = expected.slots.count { it.confidence.equals("GREEN", ignoreCase = true) }

                var tpGreen = 0
                var silentWrong = 0
                var drift = 0
                val validSections = expected.slots.mapNotNull { it.section?.uppercase() }.toSet()
                var leaks = 0

                val unmatchedExpectedIdentity = expected.slots.map {
                    val s = toStructuralKey(it)
                    DriftKey(s.day, s.course, s.type, s.section, s.batch)
                }.toSet()

                for ((strict, conf, sec) in predSlots) {
                    val sk = strict.structural
                    val structRem = expectedStructPool[sk] ?: 0
                    if (structRem > 0) {
                        expectedStructPool[sk] = structRem - 1
                        if (conf == Confidence.GREEN) tpGreen++
                    } else {
                        val dk = DriftKey(sk.day, sk.course, sk.type, sk.section, sk.batch)
                        if (dk in unmatchedExpectedIdentity) drift++
                    }
                    val strictRem = expectedStrictPool[strict] ?: 0
                    if (strictRem > 0) {
                        expectedStrictPool[strict] = strictRem - 1
                    } else if (conf == Confidence.GREEN) {
                        silentWrong++
                    }
                    if (validSections.isNotEmpty() && sec != null && sec !in validSections) {
                        leaks++
                    }
                }

                val greenCnt = hourly.count { it.block.confidence == Confidence.GREEN }
                val amberCnt = hourly.count { it.block.confidence == Confidence.AMBER }
                val redCnt = hourly.count { it.block.confidence == Confidence.RED } + outcome.redFlaggedCells.size
                val greenRecall = if (expectedGreenCount == 0) 1.0 else tpGreen.toDouble() / expectedGreenCount.toDouble()

                EvalMetrics(
                    label = label,
                    expectedCount = expected.slots.size,
                    predictedCount = hourly.size,
                    greenCount = greenCnt,
                    amberCount = amberCnt,
                    redCount = redCnt,
                    greenRecall = greenRecall,
                    driftCount = drift,
                    leakCount = leaks,
                    silentWrongCount = silentWrong,
                    outcome = "OK(grid=${outcome.grid.confidence},ocr=${outcome.ocrCellCount},fail=${outcome.failedOcrCellCount},unparsed=${outcome.redFlaggedCells.size})",
                )
            }
        }
    }

    private fun logMetric(m: EvalMetrics) {
        Log.i(
            TAG,
            "${m.label} | ${m.outcome} | exp=${m.expectedCount} pred=${m.predictedCount} G=${m.greenCount} A=${m.amberCount} R=${m.redCount} greenRecall=${"%.1f".format(m.greenRecall * 100.0)}% drift=${m.driftCount} leak=${m.leakCount} silentWrong=${m.silentWrongCount}",
        )
    }

    private fun loadExpected(testContext: Context, name: String): ExpectedChartLite {
        val raw = testContext.assets.open("fixtures/mnnit/expected/$name.json").bufferedReader().use { it.readText() }
        val root = JSONObject(raw)
        val arr = root.getJSONArray("slots")
        val slots = ArrayList<ExpectedSlotLite>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            slots.add(
                ExpectedSlotLite(
                    day = o.getString("day"),
                    start = o.getString("start"),
                    end = o.getString("end"),
                    course = o.getString("course"),
                    type = o.getString("type"),
                    section = if (o.isNull("section")) null else o.optString("section").takeIf { it.isNotEmpty() },
                    batch = if (o.isNull("batch")) null else o.optString("batch").takeIf { it.isNotEmpty() },
                    room = if (o.isNull("room")) null else o.optString("room").takeIf { it.isNotEmpty() },
                    instructor = if (o.isNull("instructor")) null else o.optString("instructor").takeIf { it.isNotEmpty() },
                    cellRef = o.optString("cell_ref", ""),
                    confidence = o.getString("confidence"),
                ),
            )
        }
        return ExpectedChartLite(chart = root.getString("chart"), slots = slots)
    }

    private fun toStructuralKey(s: ExpectedSlotLite): StructuralKey = StructuralKey(
        day = s.day.lowercase(),
        start = s.start,
        end = s.end,
        course = s.course.uppercase(),
        type = s.type.uppercase(),
        section = s.section?.uppercase(),
        batch = s.batch?.uppercase(),
    )

    private fun toStrictKey(s: ExpectedSlotLite): StrictKey = StrictKey(
        structural = toStructuralKey(s),
        room = s.room?.trim()?.uppercase(),
        instructor = s.instructor?.trim()?.uppercase(),
    )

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

    private fun recompressJpeg(src: GrayscaleImage, quality: Int): GrayscaleImage {
        val bmp = AndroidBitmapGrayscale.toPaddedUpscaledBitmap(src, upscaleFactor = 1, paddingPx = 0)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
        bmp.recycle()
        val bytes = out.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        return try {
            AndroidBitmapGrayscale.fromBitmap(decoded)
        } finally {
            decoded.recycle()
        }
    }

    private fun rotateGrayscale(src: GrayscaleImage, degrees: Float): GrayscaleImage {
        val bmp = AndroidBitmapGrayscale.toPaddedUpscaledBitmap(src, upscaleFactor = 1, paddingPx = 0)
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val m = Matrix().apply {
            postRotate(degrees, bmp.width / 2f, bmp.height / 2f)
        }
        canvas.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        bmp.recycle()
        return try {
            AndroidBitmapGrayscale.fromBitmap(out)
        } finally {
            out.recycle()
        }
    }

    private fun perspectiveAndLighting(src: GrayscaleImage): GrayscaleImage {
        val w = src.width
        val h = src.height
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val ny = y.toDouble() / (h - 1).coerceAtLeast(1)
            val inset = 0.025 * (1.0 - ny)
            val span = 1.0 - 2.0 * inset
            val sy = (ny * (h - 1)).roundToInt().coerceIn(0, h - 1)
            val dstRow = y * w
            val srcRow = sy * w
            for (x in 0 until w) {
                val nx = x.toDouble() / (w - 1).coerceAtLeast(1)
                val sxNorm = (nx - inset) / span
                val raw = if (sxNorm in 0.0..1.0) {
                    val sx = (sxNorm * (w - 1)).roundToInt().coerceIn(0, w - 1)
                    (src.luma[srcRow + sx].toInt() and 0xFF).toDouble()
                } else {
                    255.0
                }
                val gain = 1.0 - 0.32 * (0.5 * (nx + ny))
                out[dstRow + x] = (raw * gain).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayscaleImage(w, h, out)
    }

    private fun boxBlur(src: GrayscaleImage, radius: Int, passes: Int): GrayscaleImage {
        val w = src.width
        val h = src.height
        var cur = src.luma.copyOf()
        val tmp = ByteArray(w * h)
        val out = ByteArray(w * h)
        val win = 2 * radius + 1
        repeat(passes) {
            for (y in 0 until h) {
                val row = y * w
                var sum = 0
                for (dx in -radius..radius) {
                    sum += cur[row + dx.coerceIn(0, w - 1)].toInt() and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (sum / win).toByte()
                    sum += (cur[row + (x + radius + 1).coerceIn(0, w - 1)].toInt() and 0xFF) -
                        (cur[row + (x - radius).coerceIn(0, w - 1)].toInt() and 0xFF)
                }
            }
            for (x in 0 until w) {
                var sum = 0
                for (dy in -radius..radius) {
                    sum += tmp[dy.coerceIn(0, h - 1) * w + x].toInt() and 0xFF
                }
                for (y in 0 until h) {
                    out[y * w + x] = (sum / win).toByte()
                    sum += (tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x].toInt() and 0xFF) -
                        (tmp[(y - radius).coerceIn(0, h - 1) * w + x].toInt() and 0xFF)
                }
            }
            cur = out.copyOf()
        }
        return GrayscaleImage(w, h, cur)
    }

    private companion object {
        const val PDF_ASSET_PATH = "fixtures/mnnit/mnnit_odd_2026_27.pdf"
        const val TAG = "ImageOcrR8Smoke"
    }
}
