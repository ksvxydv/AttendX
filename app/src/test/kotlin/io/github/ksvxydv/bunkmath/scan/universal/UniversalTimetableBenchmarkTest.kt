package io.github.ksvxydv.bunkmath.scan.universal

import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableColumn
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableFaculty
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetablePayload
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableSubject
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.RoomNameSanitizer
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer
import io.github.ksvxydv.bunkmath.domain.scan.engine.AiTimetableValidator
import io.github.ksvxydv.bunkmath.domain.scan.engine.CellBlockParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.HeaderTimeParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.LegendParser
import io.github.ksvxydv.bunkmath.domain.scan.engine.LegendRegion
import io.github.ksvxydv.bunkmath.domain.scan.engine.RawBlockSegment
import io.github.ksvxydv.bunkmath.domain.scan.engine.RawCellDraft
import io.github.ksvxydv.bunkmath.domain.scan.engine.SlotAssembler
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import io.github.ksvxydv.bunkmath.domain.scan.image.BorderlessCardGridDetector
import io.github.ksvxydv.bunkmath.domain.scan.image.ColorImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageGridDetector
import io.github.ksvxydv.bunkmath.domain.scan.image.TransposedTableDetector
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * Generalization proof benchmark suite covering:
 * - Real holdout fixtures: `csa_pastel_cards.jpg`, `csd_pastel_cards.jpg`, `pie_mnnit_dense.jpg`
 * - Tier-1 pure-Kotlin grid detectors (`ImageGridDetector` & `BorderlessCardGridDetector`) on actual JPEG pixels
 * - Generalized `HeaderTimeParser` (12h AM/PM, en-dash/space headers, wrapped headers, 2h lunch, 50-min non-hourly)
 * - Generalized `LegendParser` (two-column split legend, `=` separator, mixed-case `ShS`, `FACULTY DIRECTORY` footer)
 * - Generalized `CellBlockParser` (code-less cards, `Room:`/`Prof.`, `PIN13301(P)P1`, `AMN13101(P1)`, `(EAA-B)` skip)
 * - Fuzzy subject normalization (`Object Oriented Prog.` <-> `Object Oriented Programming Lab (P)`, `Computer Arch.` <-> `Computer Architecture`)
 * - Synthetic holdouts: Transposed Days-as-Columns timetable & 50-minute no-lunch timetable
 * - Deterministic `AiTimetableValidator` safety checks (AMBER cap, overlap -> RED, bad time -> RED, degraded flag, LHC4 != LH4)
 */
class UniversalTimetableBenchmarkTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class GoldenFixture(
        val fixture: String,
        val title: String,
        val lunchStart: String,
        val lunchEnd: String,
        val expectedSubjectCount: Int,
        val expectedMergedSlotCount: Int,
        val expectedLectureCount: Int,
        val expectedLabCount: Int,
        val slots: List<GoldenSlot>,
    )

    @Serializable
    private data class GoldenSlot(
        val day: Int,
        val start: String,
        val end: String,
        val code: String = "",
        val subject: String,
        val type: String,
        val room: String = "",
        val instructor: String = "",
        val batch: String = "",
    )

    private fun loadFixtureFile(relPath: String): File {
        val candidates = listOf(
            File("src/test/resources/fixtures/universal/$relPath"),
            File("app/src/test/resources/fixtures/universal/$relPath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Missing universal fixture: $relPath")
    }

    private fun loadColorImage(name: String): ColorImage {
        val file = loadFixtureFile(name)
        val buffered = ImageIO.read(file) ?: error("Failed to decode $name")
        val w = buffered.width
        val h = buffered.height
        val argb = IntArray(w * h)
        buffered.getRGB(0, 0, w, h, argb, 0, w)
        return ColorImage(w, h, argb)
    }

    private fun loadGolden(name: String): GoldenFixture {
        val raw = loadFixtureFile("expected/$name.json").readText(Charsets.UTF_8)
        return json.decodeFromString(raw)
    }

    @Test
    fun realImageDetectors_reportHonestTier1GeometryOnCsaCsdPie() {
        // 1. PIE dense black ruled grid MUST be detected by primary dark-ruling projection detector.
        val pieImg = loadColorImage("pie_mnnit_dense.jpg")
        val pieGrid = ImageGridDetector.detect(pieImg.toGrayscale())
        println(
            "TIER1_GRID [pie_mnnit_dense.jpg]: detector=ruled conf=${pieGrid.confidence} " +
                "rows=${pieGrid.rowBounds.size - 1} cols=${pieGrid.colBounds.size - 1} " +
                "lunchCol=${pieGrid.lunchColumnIndex} nonEmpty=${pieGrid.nonEmptyDataCells.size} " +
                "rulingStrength=${"%.3f".format(pieGrid.rulingStrength)}",
        )
        assertNotNull("PIE ruled grid tableBounds must be detected", pieGrid.tableBounds)
        assertTrue("PIE must detect >= 6 rows (header + Mon..Fri/Sat)", pieGrid.rowBounds.size - 1 >= 6)
        assertTrue("PIE must detect >= 9 cols (day + periods + lunch)", pieGrid.colBounds.size - 1 >= 9)

        // 2. CSA & CSD borderless pastel card tables: verify ruled detector does NOT pretend GREEN
        //    and secondary BorderlessCardGridDetector detects table geometry capped at AMBER.
        for (name in listOf("csa_pastel_cards.jpg", "csd_pastel_cards.jpg")) {
            val img = loadColorImage(name)
            val ruled = ImageGridDetector.detect(img.toGrayscale())
            val card = BorderlessCardGridDetector.detect(img)
            println(
                "TIER1_GRID [$name]: ruledConf=${ruled.confidence} " +
                    "cardConf=${card?.confidence} " +
                    "cardRows=${card?.let { it.rowBounds.size - 1 }} " +
                    "cardCols=${card?.let { it.colBounds.size - 1 }} " +
                    "cardLunchCol=${card?.lunchColumnIndex} " +
                    "cardNonEmpty=${card?.nonEmptyDataCells?.size}",
            )
            assertTrue("Ruled detector must not report GREEN on borderless pastel $name", ruled.confidence != Confidence.GREEN)
            assertNotNull("BorderlessCardGridDetector must detect tableBounds on $name", card?.tableBounds)
            assertEquals("Borderless card detector MUST cap confidence at AMBER on $name", Confidence.AMBER, card!!.confidence)
            assertTrue("Borderless card detector must detect >= 5 rows on $name", card.rowBounds.size - 1 >= 5)
            assertNotNull("Borderless card detector must detect vertical LUNCH band on $name", card.lunchColumnIndex)
        }
    }

    @Test
    fun headerTimeParser_supports12hAmPmEnDashWrapped2hLunchAnd50MinIntervals() {
        // 1. Stacked 12h AM/PM with 2-hour lunch (CSA)
        val csaHeaders = listOf(
            1 to "08:00 AM\n09:00 AM",
            2 to "09:00 AM\n10:00 AM",
            3 to "10:00 AM\n11:00 AM",
            4 to "11:00 AM\n12:00 PM",
            5 to "LUNCH",
            6 to "02:00 PM\n03:00 PM",
            7 to "03:00 PM\n04:00 PM",
        )
        val (csaResolved, csaWarnings) = HeaderTimeParser.resolveSequence(csaHeaders, lunchColumnIndices = setOf(5))
        assertTrue("CSA headers should have zero HEADER_GAP warnings, got $csaWarnings", csaWarnings.isEmpty())
        assertEquals("12:00", csaResolved[4].startTime)
        assertEquals("14:00", csaResolved[4].endTime)
        assertEquals("14:00", csaResolved[5].startTime)
        assertEquals("15:00", csaResolved[5].endTime)

        // 2. PIE en-dash/space/wrapped headers
        val pieHeaders = listOf(
            1 to "08:00-09:00\nHrs.",
            2 to "09:00-10:00 Hrs.",
            3 to "10:00-11:00 Hrs.",
            4 to "11:00-12:00\nHrs.",
            5 to "12:00-13:00\nHrs.",
            6 to "13:00-\n14:00\nHrs.",
            7 to "14:00 – 15:00\nHrs.",
            8 to "15:00-16:00\nHrs.",
            9 to "16:00 -17:00 Hrs.",
            10 to "17:00 -18:00\nHrs.",
        )
        val (pieResolved, pieWarnings) = HeaderTimeParser.resolveSequence(pieHeaders, lunchColumnIndices = setOf(6))
        assertTrue("PIE headers should have zero warnings, got $pieWarnings", pieWarnings.isEmpty())
        assertEquals("13:00", pieResolved[5].startTime)
        assertEquals("14:00", pieResolved[5].endTime)
        assertEquals("14:00", pieResolved[6].startTime)
        assertEquals("15:00", pieResolved[6].endTime)
        assertEquals("16:00", pieResolved[8].startTime)
        assertEquals("17:00", pieResolved[8].endTime)
        assertEquals("17:00", pieResolved[9].startTime)
        assertEquals("18:00", pieResolved[9].endTime)

        // 3. Synthetic 50-minute non-hourly no-lunch timetable
        val fiftyMinHeaders = listOf(
            1 to "09:00 - 09:50",
            2 to "09:50 - 10:40",
            3 to "10:40 - 11:30",
            4 to "11:30 - 12:20",
            5 to "12:20 - 13:10",
        )
        val (fiftyResolved, fiftyWarnings) = HeaderTimeParser.resolveSequence(fiftyMinHeaders)
        assertTrue("50-min non-hourly headers must have zero warnings, got $fiftyWarnings", fiftyWarnings.isEmpty())
        assertEquals("09:00", fiftyResolved[0].startTime)
        assertEquals("09:50", fiftyResolved[0].endTime)
        assertEquals("12:20", fiftyResolved[4].startTime)
        assertEquals("13:10", fiftyResolved[4].endTime)
    }

    @Test
    fun pieLegendAndCellGrammars_parseSplitLegendMixedCaseShsFusedBatchesAndSkipEaa() {
        // Two-column split PIE legend (Lectures left, Practicals right) + mixed-case ShS faculty line
        val words = listOf(
            // Left column
            GeoWord("AMN13101=", 10.0, 200.0, 60.0, 210.0),
            GeoWord("Mechanics", 64.0, 200.0, 110.0, 210.0),
            GeoWord("of", 113.0, 200.0, 122.0, 210.0),
            GeoWord("Materials(3L)", 125.0, 200.0, 190.0, 210.0),
            GeoWord("PIN13101=", 10.0, 216.0, 60.0, 226.0),
            GeoWord("Industrial", 64.0, 216.0, 110.0, 226.0),
            GeoWord("Engineering(3L)", 113.0, 216.0, 185.0, 226.0),
            GeoWord("PIN13102=", 10.0, 232.0, 60.0, 242.0),
            GeoWord("Instrumentation", 64.0, 232.0, 130.0, 242.0),
            GeoWord("and", 133.0, 232.0, 148.0, 242.0),
            GeoWord("Process", 151.0, 232.0, 185.0, 242.0),
            GeoWord("Control(3L)", 188.0, 232.0, 235.0, 242.0),
            // Right column (separated by large X-gap)
            GeoWord("AMN13101=", 360.0, 200.0, 410.0, 210.0),
            GeoWord("Mechanics", 414.0, 200.0, 460.0, 210.0),
            GeoWord("of", 463.0, 200.0, 472.0, 210.0),
            GeoWord("Materials(2P)", 475.0, 200.0, 540.0, 210.0),
            GeoWord("PIN13301=", 360.0, 216.0, 410.0, 226.0),
            GeoWord("Fluid", 414.0, 216.0, 440.0, 226.0),
            GeoWord("and", 443.0, 216.0, 458.0, 226.0),
            GeoWord("Thermal", 461.0, 216.0, 495.0, 226.0),
            GeoWord("Engineering", 498.0, 216.0, 548.0, 226.0),
            GeoWord("Lab(2P)", 551.0, 216.0, 585.0, 226.0),
            // Faculty row with `=` and mixed-case `ShS`
            GeoWord("AD=Dr.", 10.0, 270.0, 42.0, 280.0),
            GeoWord("Anurag", 45.0, 270.0, 75.0, 280.0),
            GeoWord("Deepak,", 78.0, 270.0, 110.0, 280.0),
            GeoWord("ShS=Dr.", 115.0, 270.0, 152.0, 280.0),
            GeoWord("Shantanu", 155.0, 270.0, 195.0, 280.0),
            GeoWord("Srivastava,", 198.0, 270.0, 240.0, 280.0),
            GeoWord("KRS=Dr.", 245.0, 270.0, 282.0, 280.0),
            GeoWord("Kamal", 285.0, 270.0, 312.0, 280.0),
            GeoWord("Raj", 315.0, 270.0, 330.0, 280.0),
            GeoWord("Sharma", 333.0, 270.0, 365.0, 280.0),
        )
        val legend = LegendParser.parse(listOf(LegendRegion(1, words, emptyList(), emptyList())))

        assertEquals(3, legend.courses["AMN13101"]?.hoursByType?.get(ComponentType.LECTURE))
        assertEquals(2, legend.courses["AMN13101"]?.hoursByType?.get(ComponentType.LAB))
        assertEquals(2, legend.courses["PIN13301"]?.hoursByType?.get(ComponentType.LAB))
        assertEquals("Dr. Shantanu Srivastava", legend.lookupFaculty("ShS"))
        assertEquals("Dr. Shantanu Srivastava", legend.lookupFaculty("SHS"))
        assertEquals("Dr. Kamal Raj Sharma", legend.lookupFaculty("KRS"))

        val vocab = CellBlockParser.discoverVocabulary(emptyList(), legend)
        val draft = RawCellDraft(2, "tue", 2, "tue/col2", 1, 792.0, 612.0, 0.0, 0.0, 100.0, 40.0, emptyList(), 0, emptyList())

        // Fused batch suffix PIN13301(P)P1 KRS
        val (_, fusedSegs) = CellBlockParser.splitCellLinesIntoSegments(listOf("PIN13301(P)P1 KRS"))
        val fusedParsed = CellBlockParser.parseSegment(fusedSegs.single(), draft, "09:00", "11:00", vocab, legend)!!
        assertEquals("PIN13301", fusedParsed.block.courseCode)
        assertEquals(ComponentType.LAB, fusedParsed.block.componentType)
        assertEquals("P1", fusedParsed.block.batch)
        assertEquals("KRS", fusedParsed.block.instructor)

        // Batch-only practical marker AMN13101(P1)
        val (_, batchOnlySegs) = CellBlockParser.splitCellLinesIntoSegments(listOf("AMN13101(P1)"))
        val batchOnlyParsed = CellBlockParser.parseSegment(batchOnlySegs.single(), draft, "11:00", "13:00", vocab, legend)!!
        assertEquals("AMN13101", batchOnlyParsed.block.courseCode)
        assertEquals(ComponentType.LAB, batchOnlyParsed.block.componentType)
        assertEquals("P1", batchOnlyParsed.block.batch)

        // Mixed-case ShS instructor in cell tail PIN13102(L) FE18 ShS
        val (_, shsSegs) = CellBlockParser.splitCellLinesIntoSegments(listOf("PIN13102(L) FE18 ShS"))
        val shsParsed = CellBlockParser.parseSegment(shsSegs.single(), draft, "16:00", "17:00", vocab, legend)!!
        assertEquals("FE18", shsParsed.block.room)
        assertEquals("ShS", shsParsed.block.instructor)
        assertEquals("Dr. Shantanu Srivastava", legend.lookupFaculty(shsParsed.block.instructor))

        // Non-academic activity (EAA-B) gracefully skipped
        assertNull(CellBlockParser.parseCodelessCell(listOf("(EAA-B)"), draft, "08:00", "13:00", legend))
    }

    @Test
    fun codelessCardParsing_fuzzySubjectMergeAndFacultyDirectoryMatchCsaAndCsdGolden() {
        // Fuzzy normalization checks
        assertTrue(SubjectNameNormalizer.areEquivalent("Object Oriented Prog.", "Object Oriented Programming Lab (P)"))
        assertTrue(SubjectNameNormalizer.areEquivalent("OOP", "Object Oriented Programming"))
        assertTrue(SubjectNameNormalizer.areEquivalent("Computer Arch.", "Computer Architecture"))
        assertTrue(SubjectNameNormalizer.areEquivalent("Analysis of Algo", "Analysis of Algorithms"))
        assertEquals("L3 Lab, CSED", RoomNameSanitizer.sanitize("Room: L3 Lab, CSED"))
        assertEquals("KSO", RoomNameSanitizer.sanitizeInstructorCellPrefix("Prof. KSO"))

        // Parse CSD FACULTY DIRECTORY footer with wrapped (KSO)
        val dirWords = listOf(
            GeoWord("FACULTY", 10.0, 500.0, 55.0, 510.0),
            GeoWord("DIRECTORY", 58.0, 500.0, 115.0, 510.0),
            GeoWord(":", 118.0, 500.0, 122.0, 510.0),
            GeoWord("Automata", 10.0, 520.0, 60.0, 530.0),
            GeoWord("Theory:", 63.0, 520.0, 100.0, 530.0),
            GeoWord("PD", 104.0, 520.0, 120.0, 530.0),
            GeoWord("Object", 240.0, 520.0, 275.0, 530.0),
            GeoWord("Oriented", 278.0, 520.0, 320.0, 530.0),
            GeoWord("Prog.:", 323.0, 520.0, 352.0, 530.0),
            GeoWord("Dr.", 355.0, 520.0, 370.0, 530.0),
            GeoWord("K.", 373.0, 520.0, 383.0, 530.0),
            GeoWord("Sowjanya", 386.0, 520.0, 430.0, 530.0),
            GeoWord("(KSO)", 355.0, 532.0, 388.0, 542.0),
        )
        val dirLegend = LegendParser.parse(listOf(LegendRegion(1, dirWords, emptyList(), emptyList())))
        assertEquals("Dr. K. Sowjanya", dirLegend.lookupFaculty("KSO"))

        // Parse CSD Thursday OOP Lab card with comma inside room name
        val draft = RawCellDraft(4, "thu", 5, "thu/col5", 1, 792.0, 400.0, 0.0, 0.0, 100.0, 40.0, emptyList(), 0, emptyList())
        val oopLab = CellBlockParser.parseCodelessCell(
            lines = listOf("Object Oriented Prog. Lab (P)", "Room: L3 Lab, CSED", "Prof. KSO"),
            cell = draft,
            startTime = "13:00",
            endTime = "15:00",
            legend = dirLegend,
        )!!
        assertEquals(ComponentType.LAB, oopLab.block.componentType)
        assertEquals("L3 Lab, CSED", oopLab.block.room)
        assertEquals("KSO", oopLab.block.instructor)
        assertEquals("Dr. K. Sowjanya", dirLegend.lookupFaculty(oopLab.block.instructor))
        assertEquals("Object Oriented Prog.", oopLab.block.courseName)
        assertEquals(Confidence.AMBER, oopLab.block.confidence)
    }

    @Test
    fun goldenFixtures_allThreeExpectedCountsMatchVerifiedSpec() {
        val csa = loadGolden("csa_pastel_cards")
        assertEquals(5, csa.expectedSubjectCount)
        assertEquals(13, csa.slots.size)
        assertEquals(11, csa.slots.count { it.type == "L" })
        assertEquals(2, csa.slots.count { it.type == "P" })
        assertEquals("12:00", csa.lunchStart)
        assertEquals("14:00", csa.lunchEnd)
        assertEquals(2, csa.slots.count { it.day == 4 && it.subject == "Automata Theory" })

        val csd = loadGolden("csd_pastel_cards")
        assertEquals(5, csd.expectedSubjectCount)
        assertEquals(12, csd.slots.size)
        assertEquals(10, csd.slots.count { it.type == "L" })
        assertEquals(2, csd.slots.count { it.type == "P" })
        assertEquals("12:00", csd.lunchStart)
        assertEquals("13:00", csd.lunchEnd)
        assertTrue(csd.slots.any { it.room == "L3 Lab, CSED" && it.instructor == "Dr. K. Sowjanya" })

        val pie = loadGolden("pie_mnnit_dense")
        assertEquals(7, pie.expectedSubjectCount)
        assertEquals(22, pie.slots.size)
        assertEquals(17, pie.slots.count { it.type == "L" })
        assertEquals(5, pie.slots.count { it.type == "P" })
        assertEquals("13:00", pie.lunchStart)
        assertEquals("14:00", pie.lunchEnd)
        assertTrue(pie.slots.any { it.code == "PIN13102" && it.instructor == "Dr. Shantanu Srivastava" })
        assertTrue(pie.slots.any { it.code == "PIN13301" && it.type == "P" && it.batch == "P1" })
        assertTrue(pie.slots.any { it.code == "AMN13101" && it.type == "P" && it.batch == "P1" })
    }

    @Test
    fun syntheticHoldout_transposedDaysAsColumnsTimetable() {
        val words = listOf(
            // Days across top row
            GeoWord("MON", 120.0, 40.0, 160.0, 52.0),
            GeoWord("TUE", 260.0, 40.0, 300.0, 52.0),
            GeoWord("WED", 400.0, 40.0, 440.0, 52.0),
            // Times down left column
            GeoWord("09:00-10:00", 10.0, 100.0, 80.0, 112.0),
            GeoWord("10:00-11:00", 10.0, 160.0, 80.0, 172.0),
            GeoWord("11:00-12:00", 10.0, 220.0, 80.0, 232.0),
            // Cells
            GeoWord("Algorithms", 110.0, 98.0, 170.0, 110.0),
            GeoWord("Room:", 110.0, 112.0, 140.0, 122.0),
            GeoWord("A1", 142.0, 112.0, 160.0, 122.0),
            GeoWord("Networks", 250.0, 158.0, 310.0, 170.0),
            GeoWord("OS", 395.0, 218.0, 415.0, 230.0),
            GeoWord("Lab", 418.0, 218.0, 440.0, 230.0),
            GeoWord("(P)", 442.0, 218.0, 460.0, 230.0),
        )
        val page = PageGeometry(pageNumber = 1, width = 600.0, height = 320.0, words = words, segments = emptyList())
        assertTrue("TransposedTableDetector must recognize Days-as-Columns", TransposedTableDetector.isTransposed(page))

        val result = TransposedTableDetector.tryParse(page)
        assertNotNull(result)
        assertEquals(3, result!!.slots.size)
        assertTrue("All transposed heuristic slots must be capped below GREEN", result.slots.all { it.confidence == Confidence.AMBER })
        val mon = result.slots.single { it.dayOfWeek == 1 }
        assertEquals("09:00", mon.startTime)
        assertEquals("10:00", mon.endTime)
        assertEquals("A1", mon.room)
        val wed = result.slots.single { it.dayOfWeek == 3 }
        assertEquals(ComponentType.LAB, wed.componentType)
        assertEquals("11:00", wed.startTime)
        assertEquals("12:00", wed.endTime)
    }

    @Test
    fun aiTimetableValidator_enforcesAmberCapMergesAndFlagsBadTimesOverlapsAndDegraded() {
        val payload = AiTimetablePayload(
            title = "Section CSA — Weekly Timetable",
            columns = listOf(
                AiTimetableColumn(480, 540, false),
                AiTimetableColumn(600, 660, false),
                AiTimetableColumn(660, 720, false),
                AiTimetableColumn(720, 840, true),
            ),
            subjects = listOf(
                AiTimetableSubject(name = "Computer Arch.", shortName = "CA"),
                AiTimetableSubject(name = "Automata Theory"),
                AiTimetableSubject(name = "Object Oriented Prog."),
            ),
            faculty = listOf(
                AiTimetableFaculty(key = "RAN", fullName = "Dr. Ranvijay"),
            ),
            slots = listOf(
                // Identical consecutive Mon 10-11 & 11-12 -> MUST merge to 10:00-12:00
                AiTimetableSlot(1, 600, 660, "Computer Architecture", null, "LECTURE", "Room: LHC1", "Prof. SHB", null, "CA", "HIGH"),
                AiTimetableSlot(1, 660, 720, "Computer Architecture", null, "LECTURE", "LHC1", "SHB", null, "CA", "HIGH"),
                // Thu LHC4 vs LH4 -> MUST stay separate!
                AiTimetableSlot(4, 600, 660, "Automata Theory", null, "LECTURE", "LHC4", "RAN", null, "AT LHC4", "HIGH"),
                AiTimetableSlot(4, 660, 720, "Automata Theory", null, "LECTURE", "LH4", "RAN", null, "AT LH4", "HIGH"),
                // Overlapping Tue slots -> MUST both be forced RED with TIME_OVERLAP
                AiTimetableSlot(2, 540, 600, "Automata Theory", null, "LECTURE", "GS8", "RAN", null, "AT", "HIGH"),
                AiTimetableSlot(2, 570, 630, "Object Oriented Programming Lab (P)", null, "LAB", "CCSF", "RSY", null, "OOP", "HIGH"),
                // Invalid inverted time -> MUST be forced RED
                AiTimetableSlot(5, 700, 600, "Bad Time Subject", null, "LECTURE", "G1", "X", null, "bad", "HIGH"),
                // Non-academic activity -> MUST be skipped
                AiTimetableSlot(6, 480, 780, "(EAA-B)", null, "OTHER", null, null, null, "(EAA-B)", "HIGH"),
            ),
        )

        val validated = AiTimetableValidator.validate(payload, degraded = true)

        // Zero GREEN slots allowed from AI Vision!
        assertEquals("Zero GREEN slots allowed from AI Vision", 0, validated.slots.count { it.confidence == Confidence.GREEN })
        assertTrue("All slots must carry AI_VISION_PARSED", validated.slots.all { ScanFlag.AI_VISION_PARSED in it.flags })
        assertTrue("Degraded model must attach DEGRADED_MODEL", validated.slots.all { ScanFlag.DEGRADED_MODEL in it.flags })

        // Non-academic EAA-B excluded
        assertTrue(validated.slots.none { it.subjectName.contains("EAA") })

        // Mon 10:00-12:00 merged cleanly with Room: & Prof. prefixes stripped
        val monCa = validated.slots.single { it.dayOfWeek == 1 }
        assertEquals("10:00", monCa.startTime)
        assertEquals("12:00", monCa.endTime)
        assertEquals("LHC1", monCa.room)
        assertEquals("SHB", monCa.instructor)
        assertEquals(Confidence.AMBER, monCa.confidence)

        // Thu LHC4 vs LH4 kept separate and faculty expanded
        val thuAt = validated.slots.filter { it.dayOfWeek == 4 }
        assertEquals(2, thuAt.size)
        assertEquals(setOf("LHC4", "LH4"), thuAt.map { it.room }.toSet())
        assertTrue(thuAt.all { it.instructor == "Dr. Ranvijay" })

        // Overlapping Tue slots forced RED
        val tueSlots = validated.slots.filter { it.dayOfWeek == 2 }
        assertEquals(2, tueSlots.size)
        assertTrue(tueSlots.all { it.confidence == Confidence.RED && ScanFlag.TIME_OVERLAP in it.flags })

        // Bad time slot forced RED
        val friSlot = validated.slots.single { it.dayOfWeek == 5 }
        assertEquals(Confidence.RED, friSlot.confidence)
        assertTrue(ScanFlag.HEADER_TIME_ANOMALY in friSlot.flags)

        // TimetableImportMapper merges "Object Oriented Prog." & "Object Oriented Programming Lab (P)"
        // into ONE subject while keeping LAB distinct
        val plan = TimetableImportMapper.map(validated, emptyList(), emptyList())
        val oopSubjects = plan.subjects.filter { it.name.contains("Object Oriented", ignoreCase = true) }
        assertEquals("OOP lecture/lab variants must merge into 1 subject", 1, oopSubjects.size)
        assertEquals(ComponentType.LAB, plan.slots.single { it.dayOfWeek == 2 && it.roomNumber == "CCSF" }.componentType)
    }
}
