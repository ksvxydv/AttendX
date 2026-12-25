package io.github.ksvxydv.bunkmath.scan

import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class DeterministicParserMutationTest {

    private val json = Json { ignoreUnknownKeys = false }
    private val chartNames = listOf("cse_abc", "cse_def", "ee", "ece")

    @Test
    fun coordinateJitterBy1Point5PtPreservesPerfectScorecardAcrossAllCharts() {
        val originalPages = DeterministicParserScorecardTest.loadDomainPages(json)
        val rng = Random(seed = 20261219)

        val jitteredPages = originalPages.map { page ->
            val jitteredWords = page.words.map { w ->
                val dx = rng.nextDouble(-1.5, 1.5)
                val dy = rng.nextDouble(-1.5, 1.5)
                GeoWord(w.text, w.x0 + dx, w.y0 + dy, w.x1 + dx, w.y1 + dy)
            }
            val jitteredSegments = page.segments.map { s ->
                val dx = rng.nextDouble(-1.5, 1.5)
                val dy = rng.nextDouble(-1.5, 1.5)
                GeoSegment(s.x0 + dx, s.y0 + dy, s.x1 + dx, s.y1 + dy)
            }
            page.copy(words = jitteredWords, segments = jitteredSegments)
        }

        val parsed = DeterministicTimetableParser.parseCharts(jitteredPages)
        assertEquals("Jittered parse must still find 4 charts", 4, parsed.size)

        for (i in chartNames.indices) {
            val name = chartNames[i]
            val expected = DeterministicParserScorecardTest.loadExpected(json, name)
            val actual = parsed[i]
            val res = Scorecard.evaluate(
                chart = name,
                expected = expected.slots,
                predicted = DeterministicParserScorecardTest.toFixtureSlots(actual.hourlyBlocks),
            )
            println(
                "MUTATION_JITTER | $name | F1=${"%.4f".format(res.slotF1)} | " +
                    "drift=${res.driftCount} | leak=${res.leakCount} | silentWrong=${res.silentWrongCount}",
            )
            assertEquals("$name jittered slotF1", 1.0, res.slotF1, 1e-9)
            assertEquals("$name jittered driftCount", 0, res.driftCount)
            assertEquals("$name jittered leakCount", 0, res.leakCount)
            assertEquals("$name jittered silentWrongCount", 0, res.silentWrongCount)
        }
    }

    @Test
    fun missingVerticalRulesFallsBackToHeaderClusteringFlagsAmberAndNeverSilentWrong() {
        val pages = DeterministicParserScorecardTest.loadDomainPages(json)
        // Use EE (page 5) as single-page self-contained test chart.
        val eePage = pages[4]
        val expectedEe = DeterministicParserScorecardTest.loadExpected(json, "ee")

        // Delete ALL vertical ruling segments inside the main table region (y < 400).
        val noTableVerticals = eePage.copy(
            segments = eePage.segments.filterNot { seg ->
                val s = seg.normalized()
                s.isVertical(axisTolerance = 1.5) && s.y0 < 390.0
            },
        )

        val resultAllDeleted = DeterministicTimetableParser.parseCharts(listOf(noTableVerticals)).single()
        assertTrue(
            "Rule-less fallback must be flagged on chart",
            resultAllDeleted.usedRulelessFallback,
        )
        assertTrue(
            "Header warnings must include NO_RULING_LINES_FALLBACK",
            resultAllDeleted.headerWarnings.any { it.flag == ScanFlag.NO_RULING_LINES_FALLBACK && it.severity == Confidence.AMBER },
        )
        assertTrue(
            "Every emitted block must carry AMBER/RED confidence (never GREEN) when rules are missing",
            resultAllDeleted.hourlyBlocks.isNotEmpty() &&
                resultAllDeleted.hourlyBlocks.all {
                    it.block.confidence != Confidence.GREEN &&
                        ScanFlag.NO_RULING_LINES_FALLBACK in it.block.flags
                },
        )

        val scorecardAllDeleted = Scorecard.evaluate(
            chart = "ee_no_vrules",
            expected = expectedEe.slots,
            predicted = DeterministicParserScorecardTest.toFixtureSlots(resultAllDeleted.hourlyBlocks),
        )
        println(
            "MUTATION_NO_VRULES | ee | F1=${"%.4f".format(scorecardAllDeleted.slotF1)} | " +
                "drift=${scorecardAllDeleted.driftCount} | leak=${scorecardAllDeleted.leakCount} | " +
                "silentWrong=${scorecardAllDeleted.silentWrongCount}",
        )
        assertEquals("Missing vertical rules must never produce silentWrong GREEN", 0, scorecardAllDeleted.silentWrongCount)
        assertTrue(
            "Header X-clustering fallback should preserve high alignment on EE (got F1=${scorecardAllDeleted.slotF1})",
            scorecardAllDeleted.slotF1 >= 0.90,
        )

        // Also verify deleting vertical rules on a multi-section chart (ECE, pages 6+7) keeps silentWrong == 0.
        val eceNoVerticals = pages[5].copy(
            segments = pages[5].segments.filterNot { seg ->
                val s = seg.normalized()
                s.isVertical(axisTolerance = 1.5) && s.y0 < 450.0
            },
        )
        val eceResult = DeterministicTimetableParser.parseCharts(listOf(eceNoVerticals, pages[6])).single()
        assertTrue(eceResult.usedRulelessFallback)
        assertTrue(eceResult.hourlyBlocks.all { it.block.confidence != Confidence.GREEN })
        val eceScorecard = Scorecard.evaluate(
            chart = "ece_no_vrules",
            expected = DeterministicParserScorecardTest.loadExpected(json, "ece").slots,
            predicted = DeterministicParserScorecardTest.toFixtureSlots(eceResult.hourlyBlocks),
        )
        println(
            "MUTATION_NO_VRULES | ece | F1=${"%.4f".format(eceScorecard.slotF1)} | " +
                "drift=${eceScorecard.driftCount} | leak=${eceScorecard.leakCount} | " +
                "silentWrong=${eceScorecard.silentWrongCount}",
        )
        assertEquals(0, eceScorecard.silentWrongCount)
    }

    @Test
    fun dynamicLunchColumnSwapMovesLunchWithoutHardcodedHour() {
        val pages = DeterministicParserScorecardTest.loadDomainPages(json)
        val eePage = pages[4]

        // On EE Page 5, original lunch is col 6 (x=452.5..517.5, 13:00-14:00).
        // Swap the interior horizontal-rule gap to col 4 (x=297.5..375.5, 11:00-12:00)
        // by cutting interior day-row H-segments out of [297.5..375.5] and bridging across [452.5..517.5].
        val oldLunchX0 = 452.5
        val oldLunchX1 = 517.5
        val newLunchX0 = 297.5
        val newLunchX1 = 375.5

        val mutatedSegments = mutableListOf<GeoSegment>()
        val interiorYs = mutableSetOf<Double>()

        for (seg in eePage.segments) {
            val s = seg.normalized()
            val isInteriorDayDivider = s.isHorizontal(axisTolerance = 1.5) && s.y0 > 142.0 && s.y0 < 380.0
            if (isInteriorDayDivider) {
                interiorYs.add(s.y0)
                // Remove coverage inside [newLunchX0, newLunchX1]
                if (s.x0 < newLunchX0 && s.x1 > newLunchX1) {
                    mutatedSegments.add(GeoSegment(s.x0, s.y0, newLunchX0, s.y1))
                    mutatedSegments.add(GeoSegment(newLunchX1, s.y0, s.x1, s.y1))
                } else {
                    mutatedSegments.add(s)
                }
            } else {
                mutatedSegments.add(s)
            }
        }
        // Bridge across old lunch column so it now has continuous day-row horizontal rules.
        for (y in interiorYs) {
            mutatedSegments.add(GeoSegment(oldLunchX0 - 1.0, y, oldLunchX1 + 1.0, y))
        }

        // Also remove class text inside the new lunch column (so it acts as a genuine merged lunch column).
        val mutatedWords = eePage.words.filterNot { w ->
            w.cy > 140.0 && w.cy < 362.0 && w.cx >= newLunchX0 && w.cx < newLunchX1
        }.map { w ->
            // Drop any stray "Break" label from the old lunch column into the new one.
            if (w.cy > 140.0 && w.cy < 362.0 && w.cx >= oldLunchX0 && w.cx < oldLunchX1 &&
                w.text.equals("Break", ignoreCase = true)
            ) {
                val shift = (newLunchX0 + newLunchX1) / 2.0 - (oldLunchX0 + oldLunchX1) / 2.0
                w.copy(x0 = w.x0 + shift, x1 = w.x1 + shift)
            } else {
                w
            }
        }

        val swappedEe = eePage.copy(words = mutatedWords, segments = mutatedSegments)
        val result = DeterministicTimetableParser.parseCharts(listOf(swappedEe)).single()

        val lunchCols = result.columns.filter { it.kind == ColumnKind.LUNCH }
        assertEquals("Exactly one column must be detected as LUNCH after swap", 1, lunchCols.size)
        val movedLunch = lunchCols.single()
        println(
            "MUTATION_LUNCH_SWAP | ee | oldLunch=col6(13:00-14:00) -> newLunch=col${movedLunch.index}(${movedLunch.startTime}-${movedLunch.endTime})",
        )
        assertEquals(4, movedLunch.index)
        assertEquals("11:00", movedLunch.startTime)
        assertEquals("12:00", movedLunch.endTime)
        assertEquals(
            "Original lunch col 6 must now be a regular SLOT column",
            ColumnKind.SLOT,
            result.columns.single { it.index == 6 }.kind,
        )
        assertTrue(
            "Swapped lunch column must never emit class slots",
            result.hourlyBlocks.none { it.columnIndex == 4 },
        )

        // Second check: swap lunch solely via narrow-column geometry + rule gap (no lunch text needed).
        val cseAbc = pages[0]
        val oldCseX0 = 339.5
        val oldCseX1 = 374.5
        val newCseX0 = 436.5 // col 7 (14:00-15:00)
        val newCseX1 = 504.5

        val cseInteriorYs = mutableSetOf<Double>()
        val cseMutatedSegs = mutableListOf<GeoSegment>()
        for (seg in cseAbc.segments) {
            val s = seg.normalized()
            val isInterior = s.isHorizontal(axisTolerance = 1.5) && s.y0 > 125.0 && s.y0 < 530.0
            if (isInterior) {
                cseInteriorYs.add(s.y0)
                if (s.x0 < newCseX0 && s.x1 > newCseX1) {
                    cseMutatedSegs.add(GeoSegment(s.x0, s.y0, newCseX0, s.y1))
                    cseMutatedSegs.add(GeoSegment(newCseX1, s.y0, s.x1, s.y1))
                } else {
                    cseMutatedSegs.add(s)
                }
            } else {
                cseMutatedSegs.add(s)
            }
        }
        for (y in cseInteriorYs) {
            cseMutatedSegs.add(GeoSegment(oldCseX0 - 1.0, y, oldCseX1 + 1.0, y))
        }
        // Narrow check: verify we don't accidentally match old lunch by checking absolute x distance.
        val cseSwapped = cseAbc.copy(
            segments = cseMutatedSegs,
            words = cseAbc.words.filterNot { w ->
                w.cy > 122.0 && w.cy < 538.0 && w.cx >= newCseX0 && w.cx < newCseX1
            },
        )
        val cseResult = DeterministicTimetableParser.parseCharts(listOf(cseSwapped)).single()
        val cseMovedLunch = cseResult.columns.single { it.kind == ColumnKind.LUNCH }
        println(
            "MUTATION_LUNCH_SWAP | cse_abc | oldLunch=col5(12:00-13:00) -> newLunch=col${cseMovedLunch.index}(${cseMovedLunch.startTime}-${cseMovedLunch.endTime})",
        )
        assertEquals(7, cseMovedLunch.index)
        assertEquals("14:00", cseMovedLunch.startTime)
        assertEquals("15:00", cseMovedLunch.endTime)
        assertTrue(abs(cseMovedLunch.x0 - newCseX0) < 2.0)
        assertTrue(cseResult.hourlyBlocks.none { it.columnIndex == 7 })
    }
}
