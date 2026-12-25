package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.LegendCourseEntry
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.ParsedBlock
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotAssemblerMergeTest {

    private fun slot(
        day: Int = 1,
        start: String,
        end: String,
        code: String = "CSN14101",
        name: String = "Computer Architecture",
        type: ComponentType? = ComponentType.LECTURE,
        typeRaw: String = when (type) {
            ComponentType.LECTURE -> "L"
            ComponentType.TUTORIAL -> "T"
            ComponentType.LAB -> "P"
            null -> "X"
        },
        room: String = "LHC1",
        instructor: String? = "SHB",
        section: String? = "CSA",
        batch: String? = null,
        confidence: Confidence = Confidence.GREEN,
        flags: Set<ScanFlag> = emptySet(),
        provenance: Provenance? = null,
    ) = ParsedSlot(
        subjectCode = code,
        subjectName = name,
        componentTypeRaw = typeRaw,
        componentType = type,
        dayOfWeek = day,
        startTime = start,
        endTime = end,
        room = room,
        section = section,
        batch = batch,
        instructor = instructor,
        units = null,
        confidence = confidence,
        flags = flags,
        provenance = provenance,
    )

    @Test
    fun consecutiveIdenticalLectures_mergeIntoSingleBlockWithUnionProvenance() {
        val slots = listOf(
            slot(
                start = "10:00",
                end = "11:00",
                confidence = Confidence.GREEN,
                flags = emptySet(),
                provenance = Provenance(
                    page = 1,
                    cellRef = "mon/col3",
                    bbox = NormalizedBBox(0.20f, 0.30f, 0.30f, 0.40f),
                    rawText = "CSN14101(L) CSA LHC1 SHB",
                ),
            ),
            slot(
                start = "11:00",
                end = "12:00",
                room = "  lhc1  ",
                instructor = " shb ",
                confidence = Confidence.AMBER,
                flags = setOf(ScanFlag.FUZZY_INSTRUCTOR),
                provenance = Provenance(
                    page = 1,
                    cellRef = "mon/col4",
                    bbox = NormalizedBBox(0.30f, 0.30f, 0.40f, 0.40f),
                    rawText = "CSN14101(L) CSA lhc1 shb",
                ),
            ),
        )

        val merged = SlotAssembler.mergeContiguousLabSlots(slots)
        assertEquals(1, merged.size)
        val combined = merged.single()
        assertEquals("10:00", combined.startTime)
        assertEquals("12:00", combined.endTime)
        assertEquals(ComponentType.LECTURE, combined.componentType)
        assertNull("Merged L must emit units=null for default 1x/user override", combined.units)
        assertEquals(1, effectiveUnits(combined.componentType, combined.units, defaultLabUnits = 2))
        assertEquals(Confidence.AMBER, combined.confidence)
        assertTrue(ScanFlag.FUZZY_INSTRUCTOR in combined.flags)
        assertEquals("mon/col3+mon/col4", combined.provenance?.cellRef)
        val provenance = combined.provenance!!
        val bbox = provenance.bbox!!
        assertEquals(0.20f, bbox.x0, 1e-4f)
        assertEquals(0.30f, bbox.y0, 1e-4f)
        assertEquals(0.40f, bbox.x1, 1e-4f)
        assertEquals(0.40f, bbox.y1, 1e-4f)
        assertTrue(provenance.rawText.contains("LHC1"))
        assertTrue(provenance.rawText.contains("lhc1"))
    }

    @Test
    fun consecutiveIdenticalTutorials_mergeIntoSingleBlock() {
        val slots = listOf(
            slot(start = "14:00", end = "15:00", code = "CSN14102", name = "Algorithms", type = ComponentType.TUTORIAL, room = "GS6", instructor = "KSO"),
            slot(start = "15:00", end = "16:00", code = "CSN14102", name = "Algorithms", type = ComponentType.TUTORIAL, room = "GS6", instructor = "KSO"),
        )

        val merged = SlotAssembler.mergeContiguousLabSlots(slots)
        assertEquals(1, merged.size)
        assertEquals("14:00", merged.single().startTime)
        assertEquals("16:00", merged.single().endTime)
        assertNull(merged.single().units)
    }

    @Test
    fun consecutiveLecturesWithDifferentRooms_doNotMerge() {
        val slots = listOf(
            slot(start = "10:00", end = "11:00", code = "CSN14200", name = "Automata Theory", room = "LHC4", instructor = "RAN"),
            slot(start = "11:00", end = "12:00", code = "CSN14200", name = "Automata Theory", room = "LH4", instructor = "RAN"),
        )

        val merged = SlotAssembler.mergeContiguousLabSlots(slots)
        assertEquals(2, merged.size)
    }

    @Test
    fun identicalSlotsSeparatedByLunchGap_doNotMerge() {
        val slots = listOf(
            slot(start = "11:00", end = "12:00", code = "CSN14101", name = "Computer Architecture", room = "LHC1", instructor = "SHB"),
            slot(start = "13:00", end = "14:00", code = "CSN14101", name = "Computer Architecture", room = "LHC1", instructor = "SHB"),
        )

        val merged = SlotAssembler.mergeContiguousLabSlots(slots)
        assertEquals(2, merged.size)
    }

    @Test
    fun identicalSlotsWithDifferentInstructorOrBatch_doNotMerge() {
        val diffInstructor = listOf(
            slot(start = "10:00", end = "11:00", instructor = "SHB"),
            slot(start = "11:00", end = "12:00", instructor = "RAN"),
        )
        assertEquals(2, SlotAssembler.mergeContiguousLabSlots(diffInstructor).size)

        val diffBatch = listOf(
            slot(start = "14:00", end = "16:00", type = ComponentType.LAB, batch = "CS1"),
            slot(start = "16:00", end = "17:00", type = ComponentType.LAB, batch = "CS2"),
        )
        assertEquals(2, SlotAssembler.mergeContiguousLabSlots(diffBatch).size)
    }

    @Test
    fun threeConsecutiveIdenticalSlots_mergeIntoThreeHourBlock() {
        val slots = listOf(
            slot(start = "09:00", end = "10:00"),
            slot(start = "10:00", end = "11:00"),
            slot(start = "11:00", end = "12:00"),
        )

        val merged = SlotAssembler.mergeContiguousLabSlots(slots)
        assertEquals(1, merged.size)
        assertEquals("09:00", merged.single().startTime)
        assertEquals("12:00", merged.single().endTime)
    }

    @Test
    fun hoursInvariantChecker_countsDurationHoursNotSlotCount() {
        val mergedTwoHourBlock = PositionedBlock(
            dayOfWeek = 1,
            dayLabel = "mon",
            columnIndex = 3,
            startTime = "10:00",
            endTime = "12:00",
            cellRef = "mon/col3+mon/col4",
            rawTail = "CSA LHC1 SHB",
            block = ParsedBlock(
                courseCode = "CSN14101",
                courseName = "Computer Architecture",
                componentType = ComponentType.LECTURE,
                rawComponentType = "L",
                section = "CSA",
                room = "LHC1",
                instructor = "SHB",
            ),
        )
        val legend = ParsedLegend(
            courses = mapOf(
                "CSN14101" to LegendCourseEntry(
                    courseCode = "CSN14101",
                    name = "Computer Architecture",
                    hoursByType = mapOf(ComponentType.LECTURE to 2),
                    instructorBySection = mapOf("CSA" to "SHB"),
                ),
            ),
            facultyByInitials = mapOf("SHB" to "Dr. S. H. B."),
        )

        val outcome = HoursInvariantChecker.validate(listOf(mergedTwoHourBlock), legend)
        assertTrue(
            "Expected 2-hour merged block to satisfy legend 2h with zero mismatches, got: ${outcome.hoursMismatchMessages}",
            outcome.hoursMismatchMessages.isEmpty(),
        )
    }

    @Test
    fun timetableImportMapper_mergesConsecutiveIdenticalLecturesWithDefault1Unit() {
        val scanResult = ScanResult(
            subjects = listOf(ParsedSubject(code = "CSN14101", name = "Computer Architecture", instructor = "SHB")),
            slots = listOf(
                slot(start = "10:00", end = "11:00"),
                slot(start = "11:00", end = "12:00"),
                slot(day = 2, start = "10:00", end = "11:00", room = "LHC4", instructor = "RAN"),
                slot(day = 2, start = "11:00", end = "12:00", room = "LH4", instructor = "RAN"),
            ),
        )

        val plan = TimetableImportMapper.map(
            extracted = scanResult,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
            defaultLabUnits = 2,
        )

        val monSlots = plan.slots.filter { it.dayOfWeek == 1 }
        assertEquals(1, monSlots.size)
        assertEquals(600, monSlots.single().startTimeMinutes)
        assertEquals(720, monSlots.single().endTimeMinutes)
        assertEquals(1, monSlots.single().units)

        val tueSlots = plan.slots.filter { it.dayOfWeek == 2 }
        assertEquals(2, tueSlots.size)
    }
}
