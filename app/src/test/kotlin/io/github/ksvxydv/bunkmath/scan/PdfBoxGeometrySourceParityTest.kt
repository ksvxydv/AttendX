package io.github.ksvxydv.bunkmath.scan

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PdfBoxGeometrySourceParityTest {

    private val json = Json { ignoreUnknownKeys = false }
    private val chartNames = listOf("cse_abc", "cse_def", "ee", "ece")
    private val expectedCounts = listOf(63, 63, 33, 62)

    private lateinit var source: PdfBoxGeometrySource

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        PDFBoxResourceLoader.init(context)
        source = PdfBoxGeometrySource(context)
    }

    @Test
    fun mnnitPdf_reproducesExactPhase4ParityAndClassifiesAllSevenPages() = runTest {
        val pdfStream = javaClass.classLoader
            ?.getResourceAsStream("fixtures/mnnit/mnnit_odd_2026_27.pdf")
            ?: error("Missing fixtures/mnnit/mnnit_odd_2026_27.pdf")

        val extraction = pdfStream.use { source.extract(it) }
        assertTrue("Expected extraction Success but got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document
        assertEquals("MNNIT PDF must have 7 pages", 7, doc.pageCount)

        val routing = PdfPageClassifier.classifyDocument(doc)
        assertTrue("Expected OfflineVector routing but got $routing", routing is PdfRoutingDecision.OfflineVector)
        val offline = routing as PdfRoutingDecision.OfflineVector

        val kinds = offline.classifications.map { it.page.metadata.pageNumber to it.kind }
        kinds.forEach { (pageNo, kind) ->
            val info = offline.classifications[pageNo - 1]
            println(
                "CLASSIFY | page=$pageNo | kind=$kind | visChars=${info.page.metadata.visibleCharCount} | " +
                    "timeHits=${info.timeHeaderHits} | cols=${info.detectedColumnCount} | " +
                    "aligns=${info.alignsWithPrecedingTable} | legend=${info.hasLegendContent} | " +
                    "segs=${info.page.metadata.segmentCount} | words=${info.page.geometry.words.size}",
            )
        }
        assertEquals(
            listOf(
                1 to PdfPageKind.VECTOR_TIMETABLE,
                2 to PdfPageKind.VECTOR_AUXILIARY,
                3 to PdfPageKind.VECTOR_TIMETABLE,
                4 to PdfPageKind.VECTOR_AUXILIARY,
                5 to PdfPageKind.VECTOR_TIMETABLE,
                6 to PdfPageKind.VECTOR_TIMETABLE,
                7 to PdfPageKind.VECTOR_AUXILIARY,
            ),
            kinds,
        )

        val parsedCharts = DeterministicTimetableParser.parseCharts(offline.pages)
        assertEquals("Expected 4 charts across 7 MNNIT pages", 4, parsedCharts.size)

        for (i in chartNames.indices) {
            val name = chartNames[i]
            val expected = DeterministicParserScorecardTest.loadExpected(json, name)
            val actual = parsedCharts[i]
            val predictedSlots = DeterministicParserScorecardTest.toFixtureSlots(actual.hourlyBlocks)

            val result = Scorecard.evaluate(
                chart = name,
                expected = expected.slots,
                predicted = predictedSlots,
            )

            val green = actual.hourlyBlocks.count { it.block.confidence == Confidence.GREEN }
            val amber = actual.hourlyBlocks.count { it.block.confidence == Confidence.AMBER }
            val red = actual.hourlyBlocks.count { it.block.confidence == Confidence.RED }

            println(
                "PDFBOX_PARITY | $name | pages=${actual.pdfPages} | expected=${result.expectedCount} | " +
                    "predicted=${result.predictedCount} | F1=${"%.4f".format(result.slotF1)} | " +
                    "drift=${result.driftCount} | leak=${result.leakCount} | silentWrong=${result.silentWrongCount} | " +
                    "G=$green A=$amber R=$red",
            )

            if (result.slotF1 < 1.0 || result.silentWrongCount > 0 || actual.hourlyBlocks.size != expectedCounts[i]) {
                val expCounts = expected.slots.groupingBy { it.strictKey() }.eachCount().toMutableMap()
                val extra = mutableListOf<FixtureSlot>()
                for (s in predictedSlots) {
                    val rem = expCounts[s.strictKey()] ?: 0
                    if (rem > 0) expCounts[s.strictKey()] = rem - 1 else extra.add(s)
                }
                val predCounts = predictedSlots.groupingBy { it.strictKey() }.eachCount().toMutableMap()
                val missing = mutableListOf<FixtureSlot>()
                for (s in expected.slots) {
                    val rem = predCounts[s.strictKey()] ?: 0
                    if (rem > 0) predCounts[s.strictKey()] = rem - 1 else missing.add(s)
                }
                println("  MISSING ($name): ${missing.take(20)}")
                println("  EXTRA   ($name): ${extra.take(20)}")
            }

            assertEquals("$name hourly slot count mismatch", expectedCounts[i], actual.hourlyBlocks.size)
            assertEquals("$name slotF1 must be 1.0", 1.0, result.slotF1, 1e-9)
            assertEquals("$name driftCount must be 0", 0, result.driftCount)
            assertEquals("$name leakCount must be 0", 0, result.leakCount)
            assertEquals("$name silentWrongCount must be 0", 0, result.silentWrongCount)
        }
    }

    @Test
    fun thinFilledRectanglesAndCropBoxAndRotation_normalizeToMatchingTopDownSpace() = runTest {
        for (rotation in listOf(0, 90, 180, 270)) {
            val bytes = ByteArrayOutputStream().use { out ->
                PDDocument().use { doc ->
                    val media = PDRectangle(0f, 0f, 600f, 400f)
                    val crop = PDRectangle(40f, 30f, 520f, 340f)
                    val page = PDPage(media).apply {
                        cropBox = crop
                        setRotation(rotation)
                    }
                    doc.addPage(page)

                    PDPageContentStream(doc, page).use { cs ->
                        // Draw a thin filled horizontal border (1.5 pt thick) in user space
                        cs.setNonStrokingColor(0f, 0f, 0f)
                        cs.addRect(100f, 300f, 200f, 1.5f)
                        cs.fill()

                        // Draw a stroked vertical line in user space
                        cs.setStrokingColor(0f, 0f, 0f)
                        cs.moveTo(100f, 100f)
                        cs.lineTo(100f, 300f)
                        cs.stroke()

                        // Place text near the intersection
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 12f)
                        cs.newLineAtOffset(110f, 280f)
                        cs.showText("Hello")
                        cs.endText()
                    }
                    doc.save(out)
                }
                out.toByteArray()
            }

            val result = source.extract(ByteArrayInputStream(bytes))
            assertTrue("Rotation $rotation failed: $result", result is PdfExtractionResult.Success)
            val page = (result as PdfExtractionResult.Success).document.pages.single()
            val geo = page.geometry

            val expectedW = if (rotation == 90 || rotation == 270) 340.0 else 520.0
            val expectedH = if (rotation == 90 || rotation == 270) 520.0 else 340.0
            assertEquals("width mismatch for rotation $rotation", expectedW, geo.width, 0.5)
            assertEquals("height mismatch for rotation $rotation", expectedH, geo.height, 0.5)
            assertEquals("rotation $rotation should emit 2 segments", 2, geo.segments.size)

            assertTrue("Expected extracted words for rotation $rotation", geo.words.isNotEmpty())
            val wx0 = geo.words.minOf { it.x0 }
            val wy0 = geo.words.minOf { it.y0 }
            val wx1 = geo.words.maxOf { it.x1 }
            val wy1 = geo.words.maxOf { it.y1 }
            assertTrue(
                "Words outside visual bounds for rotation $rotation: ($wx0,$wy0)-($wx1,$wy1) in ${geo.width}x${geo.height}",
                wx0 >= 0.0 && wx1 <= geo.width && wy0 >= 0.0 && wy1 <= geo.height,
            )

            // Expected visual coordinates of the user-space point (110, 280) after CropBox(40,30,520,340) + rotation + Y-flip.
            val lx = 110.0 - 40.0
            val ly = 280.0 - 30.0
            val (expX, expY) = when (rotation) {
                90 -> ly to lx
                180 -> (520.0 - lx) to ly
                270 -> (340.0 - ly) to (520.0 - lx)
                else -> lx to (340.0 - ly)
            }
            val (wcx, wcy) = ((wx0 + wx1) / 2.0) to ((wy0 + wy1) / 2.0)
            assertTrue(
                "Word center ($wcx,$wcy) did not match expected ($expX,$expY) for rotation $rotation",
                abs(wcx - expX) < 35.0 && abs(wcy - expY) < 35.0,
            )

            // Verify both segments sit right next to the word in the exact same top-down coordinate space.
            val nearWord = geo.segments.all { seg ->
                val sx = (seg.x0 + seg.x1) / 2.0
                val sy = (seg.y0 + seg.y1) / 2.0
                abs(sx - wcx) < 150.0 && abs(sy - wcy) < 150.0
            }
            assertTrue("Segments did not align with word space for rotation $rotation: words=${geo.words} segs=${geo.segments}", nearWord)
            if (rotation == 0) {
                assertTrue("Expected intact word 'Hello' for rotation 0, got ${geo.words}", geo.words.any { it.text == "Hello" })
            }
        }
    }
}
