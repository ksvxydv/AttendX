package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomNameSanitizerTest {

    @Test
    fun sanitize_stripsLeadingRoomAndRmPrefixesCaseInsensitively() {
        assertEquals("GS6", RoomNameSanitizer.sanitize("Room: GS6"))
        assertEquals("GS6", RoomNameSanitizer.sanitize("Room GS6"))
        assertEquals("L3 Lab, CSED", RoomNameSanitizer.sanitize("Room: L3 Lab, CSED"))
        assertEquals("CCSF Lab", RoomNameSanitizer.sanitize("room:   CCSF   Lab "))
        assertEquals("LH-204", RoomNameSanitizer.sanitize("Rm: LH-204"))
        assertEquals("LH-204", RoomNameSanitizer.sanitize("rm. LH-204"))
        assertEquals("LH-204", RoomNameSanitizer.sanitize("RM LH-204"))
        assertEquals("GS6", RoomNameSanitizer.sanitize("Room: Rm. GS6"))
        assertEquals("LHC1", RoomNameSanitizer.sanitize("LHC1"))
    }

    @Test
    fun sanitize_returnsNullForBlankOrPrefixOnly() {
        assertNull(RoomNameSanitizer.sanitize(null))
        assertNull(RoomNameSanitizer.sanitize(""))
        assertNull(RoomNameSanitizer.sanitize("   "))
        assertNull(RoomNameSanitizer.sanitize("Room:"))
        assertNull(RoomNameSanitizer.sanitize("Rm."))
    }

    @Test
    fun timetableImportMapper_sanitizesParsedRoomPrefix() {
        val result = ScanResult(
            subjects = listOf(ParsedSubject(code = "CS101", name = "Intro")),
            slots = listOf(
                ParsedSlot(
                    subjectCode = "CS101",
                    subjectName = "Intro",
                    componentTypeRaw = "L",
                    dayOfWeek = 1,
                    startTime = "09:00",
                    endTime = "10:00",
                    room = "Room: L3 Lab, CSED",
                ),
            ),
        )
        val plan = TimetableImportMapper.map(result, emptyList(), emptyList())
        assertEquals("L3 Lab, CSED", plan.slots.single().roomNumber)
    }
}
