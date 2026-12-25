package io.github.ksvxydv.bunkmath.domain.scan

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TimetableImportMapperPhase3Test {

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var fakeNow = 10_000L

    private val semesterStart = LocalDate.of(2026, 1, 5).toEpochDay()
    private val today = LocalDate.of(2026, 2, 11).toEpochDay()
    private val semesterEnd = LocalDate.of(2026, 5, 15).toEpochDay()

    @Before
    fun setUp() {
        fakeNow = 10_000L
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = fakeNow++
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun map_unknownComponentTypeProducesRedConfidenceWarningAndExcludedByDefault() {
        val scanResult = ScanResult(
            subjects = listOf(ParsedSubject(code = "CS310", name = "Seminar & Ethics")),
            slots = listOf(
                ParsedSlot("CS310", "Seminar & Ethics", "X", dayOfWeek = 1, startTime = "09:00", endTime = "10:00"),
                ParsedSlot("CS310", "Seminar & Ethics", "", dayOfWeek = 2, startTime = "10:00", endTime = "11:00"),
                ParsedSlot("CS310", "Seminar & Ethics", "S", dayOfWeek = 3, startTime = "11:00", endTime = "12:00"),
            ),
        )

        val plan = TimetableImportMapper.map(
            extracted = scanResult,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
        )

        assertEquals(3, plan.slots.size)
        for (slot in plan.slots) {
            assertNull("Unknown componentType must never coerce to LECTURE", slot.componentType)
            assertEquals(Confidence.RED, slot.confidence)
            assertTrue(ScanFlag.UNKNOWN_COMPONENT_TYPE in slot.flags)
            assertFalse("Unknown componentType must be excluded by default", slot.isIncluded)
            assertNotNull(slot.warningMessage)
        }
        assertTrue(plan.warnings.any { it.contains("unknown component type", ignoreCase = true) })
        assertTrue(plan.structuredWarnings.any { it.flag == ScanFlag.UNKNOWN_COMPONENT_TYPE && it.severity == Confidence.RED })
    }

    @Test
    fun map_mergesContiguousLabBlocksAndAppliesConfigurableDefaultLabUnits() {
        val scanResult = ScanResult(
            subjects = listOf(
                ParsedSubject(code = "CS301", name = "Operating Systems"),
                ParsedSubject(code = "CS302", name = "Database Lab"),
            ),
            slots = listOf(
                // Two contiguous 1-hour lab cells in the same room/section -> should merge into 14:00-16:00
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "P",
                    dayOfWeek = 1,
                    startTime = "14:00",
                    endTime = "15:00",
                    room = "CCSF-1",
                    section = "CSA",
                    provenance = Provenance(page = 1, cellRef = "mon/col6", rawText = "CS302(P) CSA CCSF-1"),
                ),
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "P",
                    dayOfWeek = 1,
                    startTime = "15:00",
                    endTime = "16:00",
                    room = "CCSF-1",
                    section = "CSA",
                    provenance = Provenance(page = 1, cellRef = "mon/col7", rawText = "CS302(P) CSA CCSF-1"),
                ),
                // Contiguous hour in a DIFFERENT room -> must NOT merge with Lab-2
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "P",
                    dayOfWeek = 2,
                    startTime = "14:00",
                    endTime = "15:00",
                    room = "CCSF-1",
                    section = "CSA",
                ),
                ParsedSlot(
                    subjectCode = "CS302",
                    subjectName = "Database Lab",
                    componentTypeRaw = "P",
                    dayOfWeek = 2,
                    startTime = "15:00",
                    endTime = "16:00",
                    room = "CCSF-2",
                    section = "CSA",
                ),
                // Contiguous identical lectures -> merge into 1 combined 09:00-11:00 slot (units = 1)
                ParsedSlot("CS301", "Operating Systems", "L", dayOfWeek = 3, startTime = "09:00", endTime = "10:00", room = "LH1"),
                ParsedSlot("CS301", "Operating Systems", "L", dayOfWeek = 3, startTime = "10:00", endTime = "11:00", room = "LH1"),
                // Tutorial -> stays units = 1
                ParsedSlot("CS301", "Operating Systems", "T", dayOfWeek = 4, startTime = "11:00", endTime = "12:00", room = "GS4"),
            ),
        )

        val planDefault1 = TimetableImportMapper.map(
            extracted = scanResult,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
            defaultLabUnits = 1,
        )
        assertEquals(5, planDefault1.slots.size)
        val mergedMonLab1 = planDefault1.slots.single { it.dayOfWeek == 1 }
        assertEquals(ComponentType.LAB, mergedMonLab1.componentType)
        assertEquals(840, mergedMonLab1.startTimeMinutes)
        assertEquals(960, mergedMonLab1.endTimeMinutes)
        assertEquals(1, mergedMonLab1.units)
        assertEquals("mon/col6+mon/col7", mergedMonLab1.provenance?.cellRef)

        val planDefault2 = TimetableImportMapper.map(
            extracted = scanResult,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
            defaultLabUnits = 2,
        )
        assertEquals(5, planDefault2.slots.size)
        val mergedMonLab2 = planDefault2.slots.single { it.dayOfWeek == 1 }
        assertEquals(840, mergedMonLab2.startTimeMinutes)
        assertEquals(960, mergedMonLab2.endTimeMinutes)
        assertEquals(2, mergedMonLab2.units)

        // Different rooms on Tuesday stay separate, each with units = 2
        val tueLabs = planDefault2.slots.filter { it.dayOfWeek == 2 }
        assertEquals(2, tueLabs.size)
        assertTrue(tueLabs.all { it.units == 2 })

        // Merged lecture (09:00-11:00) and tutorial stay units = 1 even when defaultLabUnits = 2
        val lecturesAndTutorials = planDefault2.slots.filter { it.componentType != ComponentType.LAB }
        assertEquals(2, lecturesAndTutorials.size)
        assertTrue(lecturesAndTutorials.all { it.units == 1 })
        val wedLecture = lecturesAndTutorials.single { it.dayOfWeek == 3 }
        assertEquals(540, wedLecture.startTimeMinutes)
        assertEquals(660, wedLecture.endTimeMinutes)
    }

    @Test
    fun repositoryImport_deduplicatesConcurrentlyAndRepeatedlyViaCanonicalSlotKey() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Spring 2026", semesterStart, semesterEnd, isActive = true),
        )
        repository.upsertSubject(
            Subject("sub-os", "sem-1", "Operating Systems", "CS301", 0xFF38BDF8L),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = "existing-os-mon",
                subjectId = "sub-os",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = semesterStart,
            ),
        )

        val draftSubjects = listOf(
            ImportedSubjectDraft(
                draftId = "s1",
                code = "CS301",
                name = "Operating Systems",
                instructorName = null,
                colorArgb = 0xFF38BDF8L,
                matchStatus = SubjectMatchStatus.MatchedExisting("sub-os"),
                isIncluded = true,
            ),
            ImportedSubjectDraft(
                draftId = "s2",
                code = "CS302",
                name = "Computer Networks Lab",
                instructorName = null,
                colorArgb = 0xFF34D399L,
                matchStatus = SubjectMatchStatus.NewSubject,
                isIncluded = true,
            ),
        )

        val draftSlots = listOf(
            // Duplicate of existing DB slot even if forced isIncluded = true -> must be skipped by DB dedupe
            ImportedSlotDraft(
                draftId = "slot-dup-existing",
                subjectDraftId = "s1",
                subjectName = "Operating Systems",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "LH1",
                isIncluded = true,
            ),
            // Valid new lab slot with units = 2
            ImportedSlotDraft(
                draftId = "slot-cn-lab-1",
                subjectDraftId = "s2",
                subjectName = "Computer Networks Lab",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = 2,
                startTimeMinutes = 840,
                endTimeMinutes = 960,
                roomNumber = "Lab-3",
                isIncluded = true,
            ),
            // Exact duplicate within the same batch -> must be skipped
            ImportedSlotDraft(
                draftId = "slot-cn-lab-dup",
                subjectDraftId = "s2",
                subjectName = "Computer Networks Lab",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = 2,
                startTimeMinutes = 840,
                endTimeMinutes = 960,
                roomNumber = "Lab-3",
                isIncluded = true,
            ),
            // Unknown componentType even if forced isIncluded = true -> must never persist
            ImportedSlotDraft(
                draftId = "slot-unknown",
                subjectDraftId = "s2",
                subjectName = "Computer Networks Lab",
                componentType = null,
                rawComponentType = "X",
                units = 1,
                dayOfWeek = 3,
                startTimeMinutes = 600,
                endTimeMinutes = 660,
                roomNumber = null,
                isIncluded = true,
            ),
        )

        val firstImport = repository.importExtractedTimetable(
            semesterId = "sem-1",
            subjects = draftSubjects,
            slots = draftSlots,
            effectiveFromEpochDay = today,
        )
        assertEquals(1, firstImport.createdSubjectsCount)
        assertEquals(1, firstImport.createdSlotsCount)

        val savedSubjects = repository.getSubjects("sem-1")
        assertEquals(2, savedSubjects.size)
        val savedSlots = repository.getActiveSlots("sem-1")
        assertEquals(2, savedSlots.size)
        val insertedLab = savedSlots.first { it.componentType == ComponentType.LAB }
        assertEquals(2, insertedLab.units)

        // Repeated import call with identical NewSubject & slots -> zero duplicates created
        val repeatedImport = repository.importExtractedTimetable(
            semesterId = "sem-1",
            subjects = draftSubjects,
            slots = draftSlots,
            effectiveFromEpochDay = today,
        )
        assertEquals(0, repeatedImport.createdSubjectsCount)
        assertEquals(0, repeatedImport.createdSlotsCount)
        assertEquals(2, repository.getSubjects("sem-1").size)
        assertEquals(2, repository.getActiveSlots("sem-1").size)
    }
}
