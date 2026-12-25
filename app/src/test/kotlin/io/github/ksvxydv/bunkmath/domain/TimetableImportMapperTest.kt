package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableImportMapperTest {

    @Test
    fun map_mapsComponentTypes24hTimesAndMultiHourLabBlocks() {
        val extracted = ScanResult(
            subjects = listOf(
                ParsedSubject(code = "CS301", name = "Operating Systems", instructor = "Dr. Rao"),
                ParsedSubject(code = "CS302", name = "Database Lab"),
            ),
            slots = listOf(
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "Prac",
                    dayOfWeek = 1,
                    startTime = "14:00",
                    endTime = "17:00",
                    room = "Lab-2",
                ),
                ParsedSlot(
                    subjectCode = "CS301",
                    subjectName = "Operating Systems",
                    componentTypeRaw = "L",
                    dayOfWeek = 1,
                    startTime = "09:00",
                    endTime = "10:00",
                    room = "LH-101",
                ),
                ParsedSlot(
                    subjectCode = "CS301",
                    subjectName = "Operating Systems",
                    componentTypeRaw = "Tut",
                    dayOfWeek = 1,
                    startTime = "11:00",
                    endTime = "12:00",
                ),
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "P",
                    dayOfWeek = 3,
                    startTime = "18:00",
                    endTime = "24:00",
                ),
            ),
        )

        val plan = TimetableImportMapper.map(
            extracted = extracted,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
        )

        assertEquals(2, plan.subjects.size)
        assertTrue(plan.subjects.all { it.matchStatus is SubjectMatchStatus.NewSubject })
        assertNotEquals(plan.subjects[0].colorArgb, plan.subjects[1].colorArgb)

        assertEquals(4, plan.slots.size)
        // Monday sorted chronologically: 09:00 (L), 11:00 (T), 14:00-17:00 (LAB)
        val mondaySlots = plan.slots.filter { it.dayOfWeek == 1 }
        assertEquals(3, mondaySlots.size)
        assertEquals(ComponentType.LECTURE, mondaySlots[0].componentType)
        assertEquals(540, mondaySlots[0].startTimeMinutes)
        assertEquals(600, mondaySlots[0].endTimeMinutes)

        assertEquals(ComponentType.TUTORIAL, mondaySlots[1].componentType)
        assertEquals(660, mondaySlots[1].startTimeMinutes)
        assertEquals(720, mondaySlots[1].endTimeMinutes)

        assertEquals(ComponentType.LAB, mondaySlots[2].componentType)
        assertEquals(840, mondaySlots[2].startTimeMinutes)
        assertEquals(1020, mondaySlots[2].endTimeMinutes)
        assertEquals("Lab-2", mondaySlots[2].roomNumber)

        val wedSlot = plan.slots.single { it.dayOfWeek == 3 }
        assertEquals(ComponentType.LAB, wedSlot.componentType)
        assertEquals(1080, wedSlot.startTimeMinutes)
        assertEquals(1440, wedSlot.endTimeMinutes)
    }

    @Test
    fun map_deduplicatesSubjectsByNormalizedCodeThenName() {
        val existing = listOf(
            Subject(
                id = "sub-os",
                semesterId = "sem-1",
                name = "Operating Systems",
                code = "CS-301",
                colorArgb = 0xFF38BDF8L,
            ),
            Subject(
                id = "sub-cn",
                semesterId = "sem-1",
                name = "Computer Networks",
                code = null,
                colorArgb = 0xFF6366F1L,
            ),
        )

        val extracted = ScanResult(
            subjects = listOf(
                ParsedSubject(code = "cs 301", name = "OS (Core)"),
                ParsedSubject(code = "", name = "  computer   networks "),
                ParsedSubject(code = "CS305", name = "Compiler Design"),
            ),
            slots = listOf(
                ParsedSlot(
                    subjectCode = "CS301",
                    subjectName = "OS (Core)",
                    componentTypeRaw = "Lecture",
                    dayOfWeek = 2,
                    startTime = "10:00",
                    endTime = "11:00",
                ),
                ParsedSlot(
                    subjectCode = "",
                    subjectName = "Computer Networks",
                    componentTypeRaw = "Lab",
                    dayOfWeek = 4,
                    startTime = "14:00",
                    endTime = "16:00",
                ),
                ParsedSlot(
                    subjectCode = "CS305",
                    subjectName = "Compiler Design",
                    componentTypeRaw = "L",
                    dayOfWeek = 5,
                    startTime = "09:00",
                    endTime = "10:00",
                ),
            ),
        )

        val plan = TimetableImportMapper.map(
            extracted = extracted,
            existingSubjects = existing,
            existingSlots = emptyList(),
        )

        assertEquals(3, plan.subjects.size)
        assertEquals(SubjectMatchStatus.MatchedExisting("sub-os"), plan.subjects[0].matchStatus)
        assertEquals("Operating Systems", plan.subjects[0].name)
        assertEquals(SubjectMatchStatus.MatchedExisting("sub-cn"), plan.subjects[1].matchStatus)
        assertEquals(SubjectMatchStatus.NewSubject, plan.subjects[2].matchStatus)
        // New subject color avoids already-used existing colors
        assertFalse(plan.subjects[2].colorArgb in setOf(0xFF38BDF8L, 0xFF6366F1L))
    }

    @Test
    fun map_flagsDuplicateSlotsAndOverlappingRangesAndDropsInvalidIntervals() {
        val existingSubjects = listOf(
            Subject(
                id = "sub-os",
                semesterId = "sem-1",
                name = "Operating Systems",
                code = "CS301",
                colorArgb = 0xFF38BDF8L,
            ),
        )
        val existingSlots = listOf(
            TimetableSlot(
                id = "slot-existing-1",
                subjectId = "sub-os",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = 20_000L,
            ),
        )

        val extracted = ScanResult(
            subjects = listOf(
                ParsedSubject(code = "CS301", name = "Operating Systems"),
                ParsedSubject(code = "CS309", name = "Elective AI"),
            ),
            slots = listOf(
                // Exact duplicate of existing Monday 09:00 Lecture
                ParsedSlot(
                    subjectCode = "CS301",
                    subjectName = "Operating Systems",
                    componentTypeRaw = "L",
                    dayOfWeek = 1,
                    startTime = "09:00",
                    endTime = "10:00",
                ),
                // Overlaps Monday 09:30-10:30 with existing 09:00-10:00
                ParsedSlot(
                    subjectCode = "CS309",
                    subjectName = "Elective AI",
                    componentTypeRaw = "Lecture",
                    dayOfWeek = 1,
                    startTime = "09:30",
                    endTime = "10:30",
                ),
                // Invalid interval (end <= start) -> dropped
                ParsedSlot(
                    subjectCode = "CS309",
                    subjectName = "Elective AI",
                    componentTypeRaw = "L",
                    dayOfWeek = 2,
                    startTime = "11:00",
                    endTime = "10:00",
                ),
                // Invalid dayOfWeek -> dropped
                ParsedSlot(
                    subjectCode = "CS309",
                    subjectName = "Elective AI",
                    componentTypeRaw = "L",
                    dayOfWeek = 8,
                    startTime = "11:00",
                    endTime = "12:00",
                ),
            ),
        )

        val plan = TimetableImportMapper.map(
            extracted = extracted,
            existingSubjects = existingSubjects,
            existingSlots = existingSlots,
            referenceEpochDay = 20_005L,
        )

        assertEquals(2, plan.slots.size)
        val duplicateSlot = plan.slots[0]
        assertTrue(duplicateSlot.isDuplicateOfExisting)
        assertFalse(duplicateSlot.isIncluded)
        assertNull(duplicateSlot.overlapWarning)

        val overlappingSlot = plan.slots[1]
        assertFalse(overlappingSlot.isDuplicateOfExisting)
        assertTrue(overlappingSlot.isIncluded)
        assertNotNull(overlappingSlot.overlapWarning)
        assertTrue(plan.warnings.any { it.contains("Skipped 2 invalid class entries") })
        assertTrue(plan.warnings.any { it.contains("match") })
        assertTrue(plan.warnings.any { it.contains("overlapping", ignoreCase = true) })
    }

    @Test
    fun map_normalizesSingleDigitDotSecondsAndTwelveHourTimes() {
        val extracted = ScanResult(
            subjects = listOf(ParsedSubject(code = "MA101", name = "Calculus")),
            slots = listOf(
                ParsedSlot("MA101", "Calculus", "L", dayOfWeek = 1, startTime = "9:00", endTime = "9:55"),
                ParsedSlot("MA101", "Calculus", "L", dayOfWeek = 2, startTime = "09:00:00", endTime = "10:00:00"),
                ParsedSlot("MA101", "Calculus", "T", dayOfWeek = 3, startTime = "1:30 PM", endTime = "2:30 p.m."),
                ParsedSlot("MA101", "Calculus", "L", dayOfWeek = 4, startTime = "9 AM", endTime = "10 am"),
                ParsedSlot("MA101", "Calculus", "P", dayOfWeek = 5, startTime = "14.30", endTime = "16.30"),
            ),
        )

        val plan = TimetableImportMapper.map(extracted, emptyList(), emptyList())

        assertEquals(5, plan.slots.size)
        assertEquals(540 to 595, plan.slots[0].startTimeMinutes to plan.slots[0].endTimeMinutes)
        assertEquals(540 to 600, plan.slots[1].startTimeMinutes to plan.slots[1].endTimeMinutes)
        assertEquals(810 to 870, plan.slots[2].startTimeMinutes to plan.slots[2].endTimeMinutes)
        assertEquals(540 to 600, plan.slots[3].startTimeMinutes to plan.slots[3].endTimeMinutes)
        assertEquals(870 to 990, plan.slots[4].startTimeMinutes to plan.slots[4].endTimeMinutes)
    }

    @Test
    fun map_mergesDuplicateSubjectsInsideResponseAndDeduplicatesPunctuatedCodes() {
        val existing = listOf(
            Subject(
                id = "sub-csn",
                semesterId = "sem-1",
                name = "Software Engineering",
                code = "CSN 14403",
                colorArgb = 0xFF38BDF8L,
            ),
        )
        val extracted = ScanResult(
            subjects = listOf(
                // Duplicate entries with punctuation/whitespace differences and missing fields on first entry
                ParsedSubject(code = "", name = "Software Engineering", instructor = ""),
                ParsedSubject(code = "CSN-14403", name = "SE Lab", instructor = "Prof. Nair"),
                ParsedSubject(code = "csn14403", name = "Software Engg"),
                ParsedSubject(code = "CSN 201", name = "Discrete Math"),
                ParsedSubject(code = "CSN-201", name = "Discrete Mathematics", instructor = "Dr. Sen"),
            ),
            slots = listOf(
                // References alternate alias "Software Engg" without code
                ParsedSlot("", "Software Engg", "L", dayOfWeek = 1, startTime = "9:00", endTime = "10:00"),
                // References "csn14403"
                ParsedSlot("csn14403", "SE Lab", "P", dayOfWeek = 2, startTime = "14:00", endTime = "16:00"),
                // References new subject by alternate alias
                ParsedSlot("CSN-201", "Discrete Mathematics", "L", dayOfWeek = 3, startTime = "11:00", endTime = "12:00"),
            ),
        )

        val plan = TimetableImportMapper.map(extracted, existing, emptyList())

        assertEquals(2, plan.subjects.size)
        val csnDraft = plan.subjects[0]
        assertEquals(SubjectMatchStatus.MatchedExisting("sub-csn"), csnDraft.matchStatus)
        assertEquals("Software Engineering", csnDraft.name)
        val discreteDraft = plan.subjects[1]
        assertEquals(SubjectMatchStatus.NewSubject, discreteDraft.matchStatus)
        assertEquals("Dr. Sen", discreteDraft.instructorName)

        assertEquals(3, plan.slots.size)
        assertEquals(csnDraft.draftId, plan.slots[0].subjectDraftId)
        assertEquals(csnDraft.draftId, plan.slots[1].subjectDraftId)
        assertEquals(discreteDraft.draftId, plan.slots[2].subjectDraftId)
    }

    @Test
    fun map_synthesizesMissingSubjectOnlyForValidSlotsAndDropsPhantomInvalidSlots() {
        val extracted = ScanResult(
            subjects = emptyList(),
            slots = listOf(
                ParsedSlot(
                    subjectCode = "",
                    subjectName = "Quantum Computing",
                    componentTypeRaw = "Lecture",
                    dayOfWeek = 1,
                    startTime = "9:00",
                    endTime = "10:00",
                ),
                // Invalid slot should NOT synthesize a phantom subject
                ParsedSlot(
                    subjectCode = "",
                    subjectName = "Broken Ghost Subject",
                    componentTypeRaw = "Lecture",
                    dayOfWeek = 9,
                    startTime = "bad",
                    endTime = "10:00",
                ),
            ),
        )

        val plan = TimetableImportMapper.map(extracted, emptyList(), emptyList())

        assertEquals(1, plan.subjects.size)
        assertEquals("Quantum Computing", plan.subjects.single().name)
        assertEquals(1, plan.slots.size)
        assertEquals(plan.subjects.single().draftId, plan.slots.single().subjectDraftId)
        assertTrue(plan.warnings.any { it.contains("Skipped 1 invalid class entry") })
    }
}
