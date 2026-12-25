package io.github.ksvxydv.bunkmath.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.engine.ChartParseResult
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.PositionedBlock
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoSegment
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry as DomainPageGeometry

class DeterministicParserScorecardTest {

    private val json = Json { ignoreUnknownKeys = false }

    private val chartNames = listOf("cse_abc", "cse_def", "ee", "ece")

    internal companion object {
        fun loadDomainPages(json: Json): List<DomainPageGeometry> =
            (1..7).map { page ->
                val raw = DeterministicParserScorecardTest::class.java.classLoader
                    ?.getResourceAsStream("fixtures/mnnit/geometry/page_$page.json")
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: error("Missing geometry page_$page.json")
                val dto = json.decodeFromString(PageGeometry.serializer(), raw)
                DomainPageGeometry(
                    pageNumber = dto.page,
                    width = dto.width,
                    height = dto.height,
                    words = dto.words.map { GeoWord(it.text, it.x0, it.y0, it.x1, it.y1) },
                    segments = dto.segments.map { GeoSegment(it.x0, it.y0, it.x1, it.y1) },
                )
            }

        fun loadExpected(json: Json, name: String): ExpectedChart {
            val raw = DeterministicParserScorecardTest::class.java.classLoader
                ?.getResourceAsStream("fixtures/mnnit/expected/$name.json")
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: error("Missing expected/$name.json")
            return json.decodeFromString(ExpectedChart.serializer(), raw)
        }

        fun toFixtureSlots(blocks: List<PositionedBlock>): List<FixtureSlot> =
            blocks.map { pos ->
                val b = pos.block
                val typeCode = when (b.componentType) {
                    ComponentType.LECTURE -> "L"
                    ComponentType.TUTORIAL -> "T"
                    ComponentType.LAB -> "P"
                    null -> b.rawComponentType.orEmpty()
                }
                FixtureSlot(
                    day = pos.dayLabel,
                    start = pos.startTime,
                    end = pos.endTime,
                    course = b.courseCode,
                    type = typeCode,
                    section = b.section,
                    batch = b.batch,
                    room = b.room,
                    instructor = b.instructor,
                    rawTail = pos.rawTail.ifEmpty { null },
                    cellRef = pos.cellRef,
                    flags = b.flags.map { it.name }.sorted(),
                    confidence = b.confidence.name,
                )
            }
    }

    @Test
    fun allFourMnnitChartsScorePerfectF1ZeroDriftZeroLeakZeroSilentWrong() {
        val pages = loadDomainPages(json)
        val parsedCharts = DeterministicTimetableParser.parseCharts(pages)
        assertEquals("Expected 4 charts across 7 MNNIT pages", 4, parsedCharts.size)

        val expectedCounts = listOf(63, 63, 33, 62)

        for (i in chartNames.indices) {
            val name = chartNames[i]
            val expected = loadExpected(json, name)
            val actual = parsedCharts[i]
            val predictedSlots = toFixtureSlots(actual.hourlyBlocks)

            val result = Scorecard.evaluate(
                chart = name,
                expected = expected.slots,
                predicted = predictedSlots,
            )

            val green = actual.hourlyBlocks.count { it.block.confidence == Confidence.GREEN }
            val amber = actual.hourlyBlocks.count { it.block.confidence == Confidence.AMBER }
            val red = actual.hourlyBlocks.count { it.block.confidence == Confidence.RED }

            println(
                "SCORECARD | $name | pages=${actual.pdfPages} | expected=${result.expectedCount} | " +
                    "predicted=${result.predictedCount} | F1=${"%.4f".format(result.slotF1)} | " +
                    "drift=${result.driftCount} | leak=${result.leakCount} | silentWrong=${result.silentWrongCount} | " +
                    "G=$green A=$amber R=$red",
            )

            if (result.slotF1 < 1.0 || result.silentWrongCount > 0) {
                val expSet = expected.slots.groupingBy { it.strictKey() }.eachCount().toMutableMap()
                val extra = mutableListOf<FixtureSlot>()
                for (s in predictedSlots) {
                    val rem = expSet[s.strictKey()] ?: 0
                    if (rem > 0) expSet[s.strictKey()] = rem - 1 else extra.add(s)
                }
                val predSet = predictedSlots.groupingBy { it.strictKey() }.eachCount().toMutableMap()
                val missing = mutableListOf<FixtureSlot>()
                for (s in expected.slots) {
                    val rem = predSet[s.strictKey()] ?: 0
                    if (rem > 0) predSet[s.strictKey()] = rem - 1 else missing.add(s)
                }
                println("  MISSING ($name): ${missing.take(15)}")
                println("  EXTRA   ($name): ${extra.take(15)}")
            }

            assertEquals("$name hourly slot count mismatch", expectedCounts[i], actual.hourlyBlocks.size)
            assertEquals("$name slotF1 must be 1.0", 1.0, result.slotF1, 1e-9)
            assertEquals("$name driftCount must be 0", 0, result.driftCount)
            assertEquals("$name leakCount must be 0", 0, result.leakCount)
            assertEquals("$name silentWrongCount must be 0", 0, result.silentWrongCount)
        }
    }

    @Test
    fun allKnownDefectsAreExplicitlyFlaggedAndNeverSilentGreen() {
        val pages = loadDomainPages(json)
        val parsedCharts = DeterministicTimetableParser.parseCharts(pages)
        val byName = chartNames.zip(parsedCharts).toMap()

        val cseAbc = byName.getValue("cse_abc")
        val cseDef = byName.getValue("cse_def")
        val ee = byName.getValue("ee")
        val ece = byName.getValue("ece")

        // 1. CSE DEF hours mismatch: CSD CSN13250(L) counted 1h vs legend 2
        assertTrue(
            "cse_def must report CSD CSN13250(L) hours mismatch, got: ${cseDef.hoursMismatchMessages}",
            cseDef.hoursMismatchMessages.any { it.contains("CSD") && it.contains("CSN13250(L)") && it.contains("1h") && it.contains("2") },
        )

        // 2. ECE header gap on col10: printed 18:00, positional 17:00-18:00
        assertTrue(
            "ece must emit HEADER_GAP on col10, got: ${ece.headerWarnings}",
            ece.headerWarnings.any { it.flag == ScanFlag.HEADER_GAP && it.cellRef == "col10" },
        )
        val eceCol10 = ece.columns.single { it.index == 10 }
        assertEquals("17:00", eceCol10.startTime)
        assertEquals("18:00", eceCol10.endTime)

        // 3. Fused tokens: CSEGS6 (cse_def) & ECASEW10 (ece)
        assertFlaggedAmber(cseDef, "thu/col7", "CSN13400", ScanFlag.FUSED_TOKEN) {
            it.block.section == "CSE" && it.block.room == "GS6"
        }
        assertFlaggedAmber(ece, "wed/col4", "ECN13102", ScanFlag.FUSED_TOKEN) {
            it.block.section == "ECA" && it.block.room == "SEW10"
        }

        // 4. Punctuation tail + spilled instructor: CSF CSNB2. + ADA on cse_def fri/col7
        assertFlaggedAmber(cseDef, "fri/col7", "CSN13401", ScanFlag.PUNCTUATION_TAIL) {
            it.block.section == "CSF" && it.block.room == "CSNB2" && it.block.instructor == "ADA" &&
                ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE in it.block.flags
        }

        // 5. Double closing paren: CSN13400(L))
        assertTrue(
            "CSN13400(L)) must be flagged EXTRA_CLOSE_PAREN AMBER",
            cseAbc.hourlyBlocks.any {
                it.block.courseCode == "CSN13400" &&
                    ScanFlag.EXTRA_CLOSE_PAREN in it.block.flags &&
                    it.block.confidence == Confidence.AMBER
            },
        )

        // 6. Fuzzy instructor: RAMA -> RAM in cse_def
        val ramaBlocks = cseDef.hourlyBlocks.filter { ScanFlag.FUZZY_INSTRUCTOR in it.block.flags }
        assertTrue("cse_def must flag RAMA -> RAM fuzzy instructor blocks", ramaBlocks.isNotEmpty())
        assertTrue(ramaBlocks.all { it.block.instructor == "RAM" && it.block.confidence == Confidence.AMBER })

        // 7. No-legend-key inferred instructors: RT (ee) and HIN (ece)
        assertTrue(
            ee.hourlyBlocks.any {
                it.block.instructor == "RT" &&
                    ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY in it.block.flags &&
                    it.block.confidence == Confidence.AMBER
            },
        )
        assertTrue(
            ece.hourlyBlocks.any {
                it.block.instructor == "HIN" &&
                    ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY in it.block.flags &&
                    it.block.confidence == Confidence.AMBER
            },
        )

        // 8. EE thu/col3 stray open paren: AMN13250 (Elective1(L) FN1
        assertFlaggedAmber(ee, "thu/col3", "AMN13250", ScanFlag.STRAY_OPEN_PAREN) {
            it.startTime == "10:00" && it.endTime == "11:00" &&
                it.block.componentType == ComponentType.LECTURE &&
                it.block.room == "FN1"
        }

        // 9. Dynamic lunch detection: CSE/ECE = 12:00-13:00, EE = 13:00-14:00
        assertEquals("12:00", cseAbc.columns.single { it.kind == ColumnKind.LUNCH }.startTime)
        assertEquals("12:00", cseDef.columns.single { it.kind == ColumnKind.LUNCH }.startTime)
        assertEquals("13:00", ee.columns.single { it.kind == ColumnKind.LUNCH }.startTime)
        assertEquals("12:00", ece.columns.single { it.kind == ColumnKind.LUNCH }.startTime)

        // 10. Legend-mismatch count is 0 on clean MNNIT charts (no false RED mismatches).
        assertEquals(0, cseAbc.legendMismatchCount)
        assertEquals(0, cseDef.legendMismatchCount)
    }

    @Test
    fun coordinateParsedFacultyExpansionAndLabMergingAndSectionFilterMatchSpec() {
        val pages = loadDomainPages(json)

        val chartsDefault1 = DeterministicTimetableParser.parseCharts(pages, defaultLabUnits = 1)
        val chartsDefault2 = DeterministicTimetableParser.parseCharts(pages, defaultLabUnits = 2)

        val cseAbc1 = chartsDefault1[0]
        val cseDef1 = chartsDefault1[1]

        // Coordinate-parsed faculty expansion (zero interleaving on wrapped names)
        assertEquals("Dr. K. Sowjanya", cseAbc1.legend.facultyByInitials["KSO"])
        assertEquals("Dr. K. Sowjanya", cseDef1.legend.facultyByInitials["KSO"])
        assertEquals("Dr. Indu Dohare", cseDef1.legend.facultyByInitials["IND"])
        assertEquals("Dr. Aditya Anshul", cseAbc1.legend.facultyByInitials["ADA"])

        // Expanded full names appear on assembled ScanResult slots
        assertTrue(
            cseAbc1.scanResult.slots.any { it.instructor == "Dr. K. Sowjanya" },
        )
        assertTrue(
            cseDef1.scanResult.slots.any { it.instructor == "Dr. Indu Dohare" },
        )

        // Verify provenance is populated on every parsed block
        for (chart in chartsDefault1) {
            for (pos in chart.hourlyBlocks) {
                val prov = pos.block.provenance
                assertNotNull("Missing provenance on ${pos.cellRef}", prov)
                assertTrue("Page must be 1-based", prov!!.page in 1..7)
                assertTrue("cellRef must be non-blank", prov.cellRef.isNotBlank())
                assertNotNull("bbox must be populated", prov.bbox)
                assertTrue("rawText must be non-blank", prov.rawText.isNotBlank())
            }
        }

        // SectionFilter for CSA produces exact 13 merged slots (21 hourly - 6 identical 2h L pairs - 2 merged 2h P pairs),
        // keeping Thu 10:00-11:00 (LHC4) and Thu 11:00-12:00 (LH4) separate due to room mismatch.
        val csaUnits1 = DeterministicTimetableParser.parseCharts(pages, selectedSection = "CSA", defaultLabUnits = 1)[0]
        val csaUnits2 = DeterministicTimetableParser.parseCharts(pages, selectedSection = "CSA", defaultLabUnits = 2)[0]

        assertEquals(21, csaUnits1.filteredHourlyBlocks.size)
        assertTrue(csaUnits1.filteredHourlyBlocks.all { it.block.section == "CSA" })
        assertEquals("CSA merged slot count must be 13", 13, csaUnits1.scanResult.slots.size)
        assertEquals("CSA merged slot count must be 13", 13, csaUnits2.scanResult.slots.size)

        // Merged identical lecture pair: Mon 10:00-12:00 CSN13401(L) LHC1 SHB with units=null (default 1x)
        val monMergedLecture = csaUnits1.scanResult.slots.single {
            it.dayOfWeek == 1 && it.subjectCode == "CSN13401"
        }
        assertEquals("10:00", monMergedLecture.startTime)
        assertEquals("12:00", monMergedLecture.endTime)
        assertEquals(null, monMergedLecture.units)
        assertEquals(
            1,
            io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits(
                monMergedLecture.componentType,
                monMergedLecture.units,
                defaultLabUnits = 2,
            ),
        )

        // Different rooms must NOT merge: Thu 10:00-11:00 LHC4 vs 11:00-12:00 LH4
        val thuCsn13403 = csaUnits1.scanResult.slots.filter {
            it.dayOfWeek == 4 && it.subjectCode == "CSN13403"
        }
        assertEquals("Thu CSN13403 with LHC4 vs LH4 must stay separate", 2, thuCsn13403.size)
        assertEquals(setOf("LHC4", "LH4"), thuCsn13403.map { it.room }.toSet())

        // Expanding merged slots back to hourly segments recovers all 21 exact CSA hours
        val expandedHourCount = csaUnits1.scanResult.slots.sumOf { slot ->
            val s = io.github.ksvxydv.bunkmath.domain.TimetableImportMapper.parseTimeToMinutes(slot.startTime)!!
            val e = io.github.ksvxydv.bunkmath.domain.TimetableImportMapper.parseTimeToMinutes(slot.endTime)!!
            (e - s) / 60
        }
        assertEquals(21, expandedHourCount)

        val labs1 = csaUnits1.scanResult.slots.filter { it.componentType == ComponentType.LAB }
        val labs2 = csaUnits2.scanResult.slots.filter { it.componentType == ComponentType.LAB }
        assertEquals("CSA has exactly 2 merged lab sessions", 2, labs1.size)
        assertTrue(labs1.all { it.units == null })
        assertTrue(labs2.all { it.units == null })
        assertTrue(
            labs1.all {
                io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits(it.componentType, it.units, 1) == 1
            },
        )
        assertTrue(
            labs2.all {
                io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits(it.componentType, it.units, 2) == 2
            },
        )

        // Verify exact merged lab durations (Wed 14:00-16:00 and Fri 14:00-16:00)
        val wedLab = labs1.single { it.dayOfWeek == 3 }
        assertEquals("14:00", wedLab.startTime)
        assertEquals("16:00", wedLab.endTime)
        assertEquals("CSN13250", wedLab.subjectCode)

        val friLab = labs1.single { it.dayOfWeek == 5 }
        assertEquals("14:00", friLab.startTime)
        assertEquals("16:00", friLab.endTime)
        assertEquals("CSN13400", friLab.subjectCode)
    }

    private fun assertFlaggedAmber(
        chart: ChartParseResult,
        cellRef: String,
        courseCode: String,
        requiredFlag: ScanFlag,
        predicate: (PositionedBlock) -> Boolean,
    ) {
        val hit = chart.hourlyBlocks.firstOrNull {
            it.cellRef == cellRef && it.block.courseCode == courseCode && predicate(it)
        }
        assertNotNull("Missing expected block at $cellRef for $courseCode", hit)
        assertTrue(
            "Expected $requiredFlag on $cellRef $courseCode, got ${hit!!.block.flags}",
            requiredFlag in hit.block.flags,
        )
        assertEquals(
            "Expected AMBER confidence on $cellRef $courseCode",
            Confidence.AMBER,
            hit.block.confidence,
        )
    }
}
