package io.github.ksvxydv.bunkmath

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.SectionFilter
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device R8-minified parity and latency smoke test for Phase 5's `PdfBoxGeometrySource`.
 *
 * Loads `mnnit_odd_2026_27.pdf` strictly from `androidTest` assets (never shipped in production
 * `app/src/main/assets/`).
 */
@RunWith(AndroidJUnit4::class)
class PdfBoxParityReleaseSmokeTest {

    @Test
    fun mnnitPdf_parsesWithExactParityUnderR8MinificationWithinLatencyBudget() = runBlocking {
        val targetContext = ApplicationProvider.getApplicationContext<Context>()
        val testContext = InstrumentationRegistry.getInstrumentation().context

        // Guardrail: verify the fixture PDF is NOT packaged in production app assets.
        val prodFixtureEntries = targetContext.assets.list("fixtures/mnnit").orEmpty()
        assertFalse(
            "Fixture PDF must NOT be packaged inside production app/src/main/assets/",
            "mnnit_odd_2026_27.pdf" in prodFixtureEntries,
        )

        val source = PdfBoxGeometrySource(targetContext)

        // Full 7-page extraction + classification + deterministic parse timing (cold run).
        val startNs = SystemClock.elapsedRealtimeNanos()
        val extraction = testContext.assets.open(ASSET_PATH).use { stream ->
            source.extract(
                inputStream = stream,
                maxPages = PdfGeometrySource.MAX_PAGES,
                maxBytes = PdfGeometrySource.MAX_FILE_BYTES,
            )
        }
        val extractDoneNs = SystemClock.elapsedRealtimeNanos()

        assertTrue("Expected Success but got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document
        assertEquals(7, doc.pageCount)

        val routing = PdfPageClassifier.classifyDocument(doc)
        assertTrue("Expected OfflineVector but got $routing", routing is PdfRoutingDecision.OfflineVector)
        val offline = routing as PdfRoutingDecision.OfflineVector

        val kinds = offline.classifications.map { it.page.metadata.pageNumber to it.kind }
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

        val charts = DeterministicTimetableParser.parseCharts(offline.pages)
        val totalDoneNs = SystemClock.elapsedRealtimeNanos()

        val extractMs = (extractDoneNs - startNs) / 1_000_000.0
        val totalMs = (totalDoneNs - startNs) / 1_000_000.0
        val summary = "extractMs=${"%.1f".format(extractMs)} totalMs=${"%.1f".format(totalMs)} charts=${charts.map { it.hourlyBlocks.size }}"
        Log.i(TAG, "PDFBOX_R8_SMOKE | $summary")
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            Bundle().apply { putString("pdfbox_r8_smoke", summary) },
        )

        // Exact Phase 4 parity counts across all 4 charts.
        assertEquals(4, charts.size)
        val names = listOf("cse_abc", "cse_def", "ee", "ece")
        val expectedCounts = listOf(63, 63, 33, 62)

        for (i in names.indices) {
            val chart = charts[i]
            val name = names[i]
            assertEquals("$name slot count mismatch", expectedCounts[i], chart.hourlyBlocks.size)
            assertEquals("$name legendMismatchCount must be 0", 0, chart.legendMismatchCount)
            assertTrue(
                "$name must have zero RED blocks under R8",
                chart.hourlyBlocks.none { it.block.confidence == Confidence.RED },
            )
            // Zero time-drift invariant: lunch column must never yield a slot.
            val lunchCol = chart.columns.single { c ->
                c.kind == io.github.ksvxydv.bunkmath.domain.scan.ColumnKind.LUNCH
            }
            assertTrue(
                "$name lunch column ${lunchCol.startTime}-${lunchCol.endTime} leaked a slot",
                chart.hourlyBlocks.none { it.startTime == lunchCol.startTime && it.endTime == lunchCol.endTime },
            )
            // Zero section leak invariant across filter slices.
            val sections = chart.hourlyBlocks.mapNotNull { it.block.section }.toSet()
            for (section in sections) {
                val filtered = SectionFilter.filter(
                    blocks = chart.hourlyBlocks,
                    selectedSection = section,
                    selectedBatch = null,
                    isSingleSectionChart = chart.vocabulary.isSingleSection,
                )
                assertTrue(
                    "$name leak detected for section $section",
                    filtered.all { it.block.section == section || chart.vocabulary.isSingleSection },
                )
            }
        }

        // Verify ECE header gap, EE lunch hour, and CSE A/B/C CSA lab merging under R8.
        assertEquals("13:00", charts[2].columns.single { it.kind == io.github.ksvxydv.bunkmath.domain.scan.ColumnKind.LUNCH }.startTime)
        assertTrue(charts[3].headerWarnings.any { it.flag == ScanFlag.HEADER_GAP && it.cellRef == "col10" })

        val csaFiltered = DeterministicTimetableParser.parseCharts(offline.pages, selectedSection = "CSA")[0]
        assertEquals(21, csaFiltered.filteredHourlyBlocks.size)
        assertEquals(13, csaFiltered.scanResult.slots.size)
        assertEquals(2, csaFiltered.scanResult.slots.count { it.componentType == ComponentType.LAB })

        // Verify on-device latency target (< 2000 ms for 7 pages).
        // (Log warning clearly if emulator runs slower; still assert functional parity strictly.)
        if (totalMs >= 2000.0) {
            Log.w(TAG, "7-page parse exceeded 2000 ms target on emulator: ${"%.1f".format(totalMs)} ms")
        }
        assertTrue(
            "Expected 7-page parse latency < 2000 ms, got ${"%.1f".format(totalMs)} ms",
            totalMs < 2000.0,
        )
    }

    private companion object {
        const val ASSET_PATH = "fixtures/mnnit/mnnit_odd_2026_27.pdf"
        const val TAG = "PdfBoxR8Smoke"
    }
}
