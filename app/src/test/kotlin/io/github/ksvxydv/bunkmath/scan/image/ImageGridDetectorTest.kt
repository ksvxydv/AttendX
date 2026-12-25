package io.github.ksvxydv.bunkmath.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageGridDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGridDetectorTest {

    @Test
    fun syntheticGrid_detectsExactRowsColsLunchAndEmptyCells() {
        val img = FixtureImageLoader.makeSyntheticGrid(rows = 6, cols = 8, lunchCol = 4)
        val grid = ImageGridDetector.detect(img)
        assertNotNull(grid.tableBounds)
        assertEquals(Confidence.GREEN, grid.confidence)
        assertEquals(7, grid.rowBounds.size)
        assertEquals(9, grid.colBounds.size)
        assertEquals(4, grid.lunchColumnIndex)
        assertTrue("Expected non-empty data cells to be found", grid.nonEmptyDataCells.isNotEmpty())
        assertTrue(
            "Empty cells must be deterministically skipped",
            grid.cells.any { it.isEmpty && !it.isHeaderRow && !it.isDayColumn && !it.isLunchColumn },
        )
        assertTrue(
            "Lunch column cells must never appear in nonEmptyDataCells",
            grid.nonEmptyDataCells.none { it.isLunchColumn },
        )
    }

    @Test
    fun syntheticGrid_handlesUnevenLightingWithoutLosingGrid() {
        val clean = FixtureImageLoader.makeSyntheticGrid(rows = 6, cols = 8, lunchCol = 4)
        val shaded = FixtureImageLoader.applyUnevenLighting(clean, minGain = 0.48)
        val grid = ImageGridDetector.detect(shaded)
        assertNotNull("Expected grid to survive uneven lighting", grid.tableBounds)
        assertEquals(7, grid.rowBounds.size)
        assertEquals(9, grid.colBounds.size)
        assertEquals(4, grid.lunchColumnIndex)
    }

    @Test
    fun detectsColumnsRowsAndLunchOnMnnit150And200DpiFixtures() {
        val expectedLunchNotes = mapOf(
            1 to "CSE A/B/C lunch 12-13",
            3 to "CSE D/E/F lunch 12-13",
            5 to "EE lunch 13-14",
            6 to "ECE lunch 12-13",
        )
        for ((page, label) in expectedLunchNotes) {
            for (dpi in listOf(150, 200)) {
                val name = "page_${page}_${dpi}dpi.png"
                val img = FixtureImageLoader.loadFixtureImage(name)
                val grid = ImageGridDetector.detect(img)
                println(
                    "GRID [$name - $label]: conf=${grid.confidence} rows=${grid.rowBounds.size - 1} " +
                        "cols=${grid.colBounds.size - 1} lunchCol=${grid.lunchColumnIndex} " +
                        "nonEmpty=${grid.nonEmptyDataCells.size} skew=${"%.2f".format(grid.skewAngleDeg)} " +
                        "strength=${"%.2f".format(grid.rulingStrength)} bounds=${grid.tableBounds}",
                )
                assertNotNull("Expected table bounds on $name", grid.tableBounds)
                assertTrue("Expected >= 4 rows on $name, got ${grid.rowBounds.size - 1}", grid.rowBounds.size - 1 >= 4)
                assertTrue("Expected >= 7 cols on $name, got ${grid.colBounds.size - 1}", grid.colBounds.size - 1 >= 7)
                assertNotNull("Expected lunch column detected on $name ($label)", grid.lunchColumnIndex)
                assertTrue("Expected non-empty data cells on $name", grid.nonEmptyDataCells.isNotEmpty())
            }
        }
    }

    @Test
    fun rotatedDegradedFixture_neverReturnsFalseGreenGridConfidence() {
        for (page in listOf(1, 3, 5, 6)) {
            val name = "page_${page}_200dpi_rot2.png"
            val img = FixtureImageLoader.loadFixtureImage(name)
            val grid = ImageGridDetector.detect(img)
            println("GRID [$name]: conf=${grid.confidence} skew=${"%.2f".format(grid.skewAngleDeg)} rows=${grid.rowBounds.size - 1} cols=${grid.colBounds.size - 1} warnings=${grid.warnings.map { it.message }}")
            assertTrue(
                "2-degree rotated fixture $name must NOT be marked GREEN (got ${grid.confidence})",
                grid.confidence != Confidence.GREEN,
            )
        }
    }

    @Test
    fun perspectiveAndLightingFixtures_neverCrashAndFlagNonGreenWhenDegraded() {
        for (page in listOf(1, 3, 5, 6)) {
            val name = "page_${page}_200dpi_persp_light.png"
            val img = FixtureImageLoader.loadFixtureImage(name)
            val grid = ImageGridDetector.detect(img)
            println("GRID [$name]: conf=${grid.confidence} skew=${"%.2f".format(grid.skewAngleDeg)} rows=${grid.rowBounds.size - 1} cols=${grid.colBounds.size - 1} strength=${"%.2f".format(grid.rulingStrength)}")
            assertTrue(
                "Perspective-warped fixture $name must NOT be silently GREEN if skewed/weak",
                grid.confidence != Confidence.GREEN || kotlin.math.abs(grid.skewAngleDeg) <= ImageGridDetector.MAX_CLEAN_SKEW_DEG,
            )
        }
    }

    @Test
    fun blankImage_returnsRedNoGridFound() {
        val blank = io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage(
            width = 1000,
            height = 800,
            luma = ByteArray(1000 * 800) { 255.toByte() },
        )
        val grid = ImageGridDetector.detect(blank)
        assertEquals(Confidence.RED, grid.confidence)
        assertTrue(grid.nonEmptyDataCells.isEmpty())
    }
}
