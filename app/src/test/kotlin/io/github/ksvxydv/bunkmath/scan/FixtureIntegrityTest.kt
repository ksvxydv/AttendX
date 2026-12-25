package io.github.ksvxydv.bunkmath.scan

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureIntegrityTest {

    private val json = Json {
        ignoreUnknownKeys = false
    }

    private val charts = listOf("cse_abc", "cse_def", "ee", "ece")

    private fun readResource(path: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream(path)
        assertNotNull("Missing test resource: $path", stream)
        return stream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun loadChart(name: String): ExpectedChart =
        json.decodeFromString(ExpectedChart.serializer(), readResource("fixtures/mnnit/expected/$name.json"))

    private fun loadKnownDefects(): KnownDefectsFile =
        json.decodeFromString(KnownDefectsFile.serializer(), readResource("fixtures/mnnit/known_defects.json"))

    @Test
    fun allExpectedFixturesAndKnownDefectsSchemaValidate() {
        val defects = loadKnownDefects()
        assertTrue("known_defects.json must record CSE DEF hours mismatch", defects.hoursMismatches.isNotEmpty())
        assertTrue("known_defects.json must record ECE header defect", defects.headerDefects.isNotEmpty())
        assertTrue("known_defects.json must record formatting quirks", defects.formattingQuirks.size >= 7)

        for (name in charts) {
            val chart = loadChart(name)
            assertTrue("$name must have PDF pages", chart.pdfPages.isNotEmpty())
            assertTrue("$name must have columns", chart.columns.size >= 8)
            assertTrue("$name must have slots", chart.slots.isNotEmpty())
            assertTrue("$name must have legend entries", chart.legend.isNotEmpty())

            // No unresolved wrapped-legend faculty placeholders may remain
            chart.faculty.forEach { (key, value) ->
                assertFalse(
                    "$name faculty[$key] still has unresolved placeholder: $value",
                    value.contains("wrapped", ignoreCase = true),
                )
            }

            // Every slot must have valid day, time, course, type, and confidence
            val validDays = setOf("mon", "tue", "wed", "thu", "fri", "sat")
            val validTypes = setOf("L", "T", "P")
            val validConfidence = setOf("GREEN", "AMBER", "RED")
            for (slot in chart.slots) {
                assertTrue("$name invalid day: ${slot.day}", slot.day in validDays)
                assertTrue("$name invalid type: ${slot.type}", slot.type in validTypes)
                assertTrue("$name invalid confidence: ${slot.confidence}", slot.confidence in validConfidence)
                assertTrue("$name missing cell_ref on ${slot.course}", slot.cellRef.isNotBlank())
                assertTrue("$name invalid start time: ${slot.start}", Regex("""\d{2}:\d{2}""").matches(slot.start))
                assertTrue("$name invalid end time: ${slot.end}", Regex("""\d{2}:\d{2}""").matches(slot.end))
            }
        }
    }

    @Test
    fun verifiedCorrectionsArePresentInGoldenFixtures() {
        val cseAbc = loadChart("cse_abc")
        val cseDef = loadChart("cse_def")
        val ee = loadChart("ee")

        assertEquals("Dr. K. Sowjanya", cseAbc.faculty["KSO"])
        assertEquals("Dr. K. Sowjanya", cseDef.faculty["KSO"])
        assertEquals("Dr. Indu Dohare", cseDef.faculty["IND"])

        // EE Page 5 thu/col3 AMN13250(L) in FN1 must be present and hours invariant cleared
        val thuCol3 = ee.slots.find { it.cellRef == "thu/col3" && it.course == "AMN13250" }
        assertNotNull("EE must include verified thu/col3 AMN13250(L) slot", thuCol3)
        assertEquals("10:00", thuCol3!!.start)
        assertEquals("11:00", thuCol3.end)
        assertEquals("L", thuCol3.type)
        assertEquals("FN1", thuCol3.room)
        assertTrue("EE hours_invariant_mismatches must be empty", ee.hoursInvariantMismatches.isEmpty())
    }

    @Test
    fun exportedGeometryFilesSchemaValidateForAllSevenPages() {
        for (page in 1..7) {
            val geo = json.decodeFromString(
                PageGeometry.serializer(),
                readResource("fixtures/mnnit/geometry/page_$page.json"),
            )
            assertEquals(page, geo.page)
            assertTrue("page $page width must be positive", geo.width > 0.0)
            assertTrue("page $page height must be positive", geo.height > 0.0)
            assertTrue("page $page must contain words", geo.words.isNotEmpty())
            assertTrue("page $page must contain ruling segments", geo.segments.isNotEmpty())

            for (w in geo.words) {
                assertTrue("page $page word x0<=x1: $w", w.x0 <= w.x1 + 0.01)
                assertTrue("page $page word y0<=y1: $w", w.y0 <= w.y1 + 0.01)
            }
            for (s in geo.segments) {
                val isVertical = kotlin.math.abs(s.x0 - s.x1) < 1.0
                val isHorizontal = kotlin.math.abs(s.y0 - s.y1) < 1.0
                assertTrue("page $page segment must be axis-aligned: $s", isVertical || isHorizontal)
            }
        }
    }

    @Test
    fun weeklyHoursInvariantMatchesLegendOrIsListedInKnownDefects() {
        val defects = loadKnownDefects()
        val allowedMismatches = defects.hoursMismatches.associateBy {
            Triple(it.chart, it.section, Pair(it.course, it.type))
        }

        val unexpectedMismatches = mutableListOf<String>()

        for (name in charts) {
            val chart = loadChart(name)
            val counts = chart.slots.groupingBy {
                Triple(it.section, it.course, it.type)
            }.eachCount()

            for ((key, countedHours) in counts) {
                val (section, course, type) = key
                val legendHours = chart.legend[course]?.hours?.get(type) ?: continue
                if (countedHours != legendHours) {
                    val defect = allowedMismatches[Triple(name, section, Pair(course, type))]
                    if (defect == null) {
                        unexpectedMismatches += "$name $section $course($type): counted ${countedHours}h vs legend ${legendHours}h"
                    } else {
                        assertEquals(
                            "Known defect countedHours mismatch for $name $section $course($type)",
                            defect.countedHours,
                            countedHours,
                        )
                        assertEquals(
                            "Known defect legendHours mismatch for $name $section $course($type)",
                            defect.legendHours,
                            legendHours,
                        )
                    }
                }
            }
        }

        assertTrue(
            "Unexpected weekly-hours mismatches:\n${unexpectedMismatches.joinToString("\n")}",
            unexpectedMismatches.isEmpty(),
        )
    }

    @Test
    fun scorecardComputesPerfectDriftLeakAndSilentWrongMetrics() {
        val cseAbc = loadChart("cse_abc")
        val perfect = Scorecard.evaluate("cse_abc", cseAbc.slots, cseAbc.slots)
        assertEquals(1.0, perfect.slotF1, 1e-9)
        assertEquals(0, perfect.driftCount)
        assertEquals(0, perfect.leakCount)
        assertEquals(0, perfect.silentWrongCount)

        // Shift one GREEN slot by 1 hour -> drift=1, silentWrong=1, F1 < 1.0
        val driftedSlot = cseAbc.slots.first().copy(start = "17:00", end = "18:00", confidence = "GREEN")
        val drifted = cseAbc.slots.drop(1) + driftedSlot
        val driftRes = Scorecard.evaluate("cse_abc", cseAbc.slots, drifted)
        assertTrue(driftRes.slotF1 < 1.0)
        assertEquals(1, driftRes.driftCount)
        assertEquals(1, driftRes.silentWrongCount)

        // Leak a foreign section (CSD into CSE A/B/C) -> leak=1, silentWrong=1
        val leakedSlot = cseAbc.slots.first().copy(section = "CSD", confidence = "AMBER")
        val leaked = cseAbc.slots.drop(1) + leakedSlot
        val leakRes = Scorecard.evaluate("cse_abc", cseAbc.slots, leaked)
        assertEquals(1, leakRes.leakCount)
        assertEquals(0, leakRes.silentWrongCount) // AMBER is flagged, not silent wrong
    }
}
