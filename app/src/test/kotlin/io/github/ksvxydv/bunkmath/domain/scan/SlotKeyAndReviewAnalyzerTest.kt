package io.github.ksvxydv.bunkmath.domain.scan

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepResult
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedScanSource
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathRoutes
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.data.scan.session.InMemoryScanSessionStore
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportPhase
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SlotKeyAndReviewAnalyzerTest {

    private lateinit var testDispatcher: kotlinx.coroutines.test.TestDispatcher
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var settingsPreferences: SettingsPreferences
    private var fakeNow = 50_000L

    private val semesterStart = LocalDate.of(2026, 1, 5).toEpochDay()
    private val today = LocalDate.of(2026, 2, 11).toEpochDay()
    private val semesterEnd = LocalDate.of(2026, 5, 15).toEpochDay()

    private val dateProvider = object : DateProvider {
        override fun todayEpochDay(): Long = today
    }

    @Before
    fun setUp() {
        testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        fakeNow = 50_000L
        val appContext = ApplicationProvider.getApplicationContext<Application>()
        settingsPreferences = SettingsPreferences(appContext)
        runBlocking { settingsPreferences.setDefaultLabUnits(1) }
        database = Room.inMemoryDatabaseBuilder(appContext, BunkMathDatabase::class.java)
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
        runBlocking { settingsPreferences.setDefaultLabUnits(1) }
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun slotKey_isCanonicalAcrossExistingDraftAndPersistedRepresentations() {
        val existingSlot = TimetableSlot(
            id = "slot-db-1",
            subjectId = "sub-os",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = 1,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = semesterStart,
        )
        val matchedSubjectDraft = ImportedSubjectDraft(
            draftId = "subj_1",
            code = "CS-301",
            name = "Operating Systems",
            instructorName = null,
            colorArgb = 0xFF38BDF8L,
            matchStatus = SubjectMatchStatus.MatchedExisting("sub-os"),
        )
        val draftSlot = ImportedSlotDraft(
            draftId = "slot_1",
            subjectDraftId = "subj_1",
            subjectName = "Operating Systems",
            componentType = ComponentType.LECTURE,
            dayOfWeek = 1,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            roomNumber = "LH-1",
        )

        val keyFromExisting = SlotKey.forExisting(existingSlot)
        val keyFromDraft = SlotKey.forDraft(draftSlot, matchedSubjectDraft)
        val keyFromRepo = SlotKey.forPersistedSubject(
            subjectId = " sub-os ",
            dayOfWeek = 1,
            startMinutes = 540,
            endMinutes = 600,
            componentType = ComponentType.LECTURE,
        )

        assertEquals(keyFromExisting, keyFromDraft)
        assertEquals(keyFromExisting, keyFromRepo)

        // NewSubject normalization equivalence: code punctuation/case and name spacing/case
        val newSubA = ImportedSubjectDraft(
            draftId = "subj_a",
            code = " cs-302 ",
            name = "Networks",
            instructorName = null,
            colorArgb = 0xFF34D399L,
            matchStatus = SubjectMatchStatus.NewSubject,
        )
        val newSubB = ImportedSubjectDraft(
            draftId = "subj_b",
            code = "CS302",
            name = "Computer Networks",
            instructorName = null,
            colorArgb = 0xFF34D399L,
            matchStatus = SubjectMatchStatus.NewSubject,
        )
        val slotA = draftSlot.copy(draftId = "a", subjectDraftId = "subj_a")
        val slotB = draftSlot.copy(draftId = "b", subjectDraftId = "subj_b")
        assertEquals(SlotKey.forDraft(slotA, newSubA), SlotKey.forDraft(slotB, newSubB))
    }

    @Test
    fun reviewAnalyzer_evaluatesOverlapsForIncludedSlotsOnly() {
        val subjects = listOf(
            ImportedSubjectDraft("s1", "CS301", "OS", null, 0xFF38BDF8L, SubjectMatchStatus.NewSubject, isIncluded = true),
            ImportedSubjectDraft("s2", "CS302", "CN", null, 0xFF34D399L, SubjectMatchStatus.NewSubject, isIncluded = true),
        )
        val slot1 = ImportedSlotDraft("slot_1", "s1", "OS", ComponentType.LECTURE, dayOfWeek = 1, startTimeMinutes = 540, endTimeMinutes = 600, roomNumber = "LH1", isIncluded = true)
        val slot2 = ImportedSlotDraft("slot_2", "s2", "CN", ComponentType.LECTURE, dayOfWeek = 1, startTimeMinutes = 570, endTimeMinutes = 630, roomNumber = "LH2", isIncluded = true)

        // Both included -> both carry overlap warnings
        val bothIncluded = ReviewAnalyzer.analyze(subjects, listOf(slot1, slot2), emptyList(), emptyList())
        assertEquals(2, bothIncluded.overlapCount)
        assertTrue(bothIncluded.slots.all { it.overlapWarning != null && ScanFlag.TIME_OVERLAP in it.flags })

        // Excluding slot 2 clears overlap warning on slot 1 and slot 2
        val slot2Excluded = ReviewAnalyzer.analyze(
            subjects,
            listOf(slot1, slot2.copy(isIncluded = false)),
            emptyList(),
            emptyList(),
        )
        assertEquals(0, slot2Excluded.overlapCount)
        assertTrue(slot2Excluded.slots.all { it.overlapWarning == null && ScanFlag.TIME_OVERLAP !in it.flags })
        assertTrue(slot2Excluded.warningMessages.none { it.contains("overlapping", ignoreCase = true) })

        // Re-including slot 2 restores overlap warnings on both
        val slot2ReIncluded = ReviewAnalyzer.analyze(
            subjects,
            slot2Excluded.slots.map { if (it.draftId == "slot_2") it.copy(isIncluded = true) else it },
            emptyList(),
            emptyList(),
        )
        assertEquals(2, slot2ReIncluded.overlapCount)
        assertTrue(slot2ReIncluded.slots.all { it.overlapWarning != null && ScanFlag.TIME_OVERLAP in it.flags })

        // Excluding subject s2 also clears overlap on s1's slot
        val subject2Excluded = ReviewAnalyzer.analyze(
            subjects.map { if (it.draftId == "s2") it.copy(isIncluded = false) else it },
            listOf(slot1, slot2),
            emptyList(),
            emptyList(),
        )
        assertEquals(0, subject2Excluded.overlapCount)
        assertNull(subject2Excluded.slots[0].overlapWarning)
    }

    @Test
    fun viewModel_recomputesOverlapDuplicateAndUnknownTypeWarningsLiveOnEveryMutation() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Spring 2026", semesterStart, semesterEnd, isActive = true),
        )
        repository.upsertSubject(
            Subject("sub-existing", "sem-1", "Operating Systems", "CS301", 0xFF38BDF8L),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = "db-slot-1",
                subjectId = "sub-existing",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 4,
                startTimeMinutes = 600,
                endTimeMinutes = 660,
                effectiveFromEpochDay = semesterStart,
            ),
        )
        settingsPreferences.setDefaultLabUnits(2)

        val fakePreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.Success("image/png", "ZmFrZQ==")

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.Error("unused")

            override fun cleanupTempCapture(uriString: String?) = Unit
        }

        val fakeScanner = object : ScannerClient {
            override suspend fun repairCells(
                cells: List<CellRepairInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome = error("unused")

            override suspend fun transcribeCrops(
                crops: List<CropTranscribeInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome = error("unused")
        }

        val sessionStore = InMemoryScanSessionStore()
        val initialPlan = TimetableImportMapper.map(
            extracted = ScanResult(
                subjects = listOf(
                    ParsedSubject("CS301", "Operating Systems"),
                    ParsedSubject("CS302", "Computer Networks"),
                ),
                slots = listOf(
                    ParsedSlot("CS301", "Operating Systems", "L", dayOfWeek = 1, startTime = "09:00", endTime = "10:00", room = "LH1"),
                    ParsedSlot("CS302", "Computer Networks", "L", dayOfWeek = 1, startTime = "09:30", endTime = "10:30", room = "LH2"),
                    ParsedSlot("CS302", "Computer Networks", "X", dayOfWeek = 2, startTime = "14:00", endTime = "16:00", room = "Lab-1"),
                ),
            ),
            existingSubjects = repository.getSubjects("sem-1"),
            existingSlots = repository.getActiveSlots("sem-1"),
            referenceEpochDay = dateProvider.todayEpochDay(),
            defaultLabUnits = 2,
        )
        val session = sessionStore.create(
            sources = listOf(PersistedScanSource("content://sample/chart.pdf", "application/pdf")),
        ).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pipelinePhase = PersistedSessionPhase.REVIEW,
            reviewState = PersistedReviewState(
                subjects = initialPlan.subjects.map {
                    PersistedSubjectDraft(
                        draftId = it.draftId,
                        code = it.code,
                        name = it.name,
                        instructorName = it.instructorName,
                        colorArgb = it.colorArgb,
                        matchedExistingId = (it.matchStatus as? SubjectMatchStatus.MatchedExisting)?.existingId,
                        isIncluded = it.isIncluded,
                    )
                },
                slots = initialPlan.slots.map {
                    PersistedSlotDraft(
                        draftId = it.draftId,
                        subjectDraftId = it.subjectDraftId,
                        subjectName = it.subjectName,
                        componentType = it.componentType?.name,
                        rawComponentType = it.rawComponentType,
                        units = it.units,
                        hasExplicitUnitsOverride = it.hasExplicitUnitsOverride,
                        dayOfWeek = it.dayOfWeek,
                        startTimeMinutes = it.startTimeMinutes,
                        endTimeMinutes = it.endTimeMinutes,
                        roomNumber = it.roomNumber,
                        confidence = it.confidence.name,
                        flags = it.flags.map { f -> f.name },
                        isDuplicateOfExisting = it.isDuplicateOfExisting,
                        isDuplicateInDraft = it.isDuplicateInDraft,
                        overlapWarning = it.overlapWarning,
                        warningMessage = it.warningMessage,
                        isIncluded = it.isIncluded,
                    )
                },
                warnings = initialPlan.warnings,
                defaultLabUnits = 2,
            ),
        )
        sessionStore.save(session)

        val viewModel = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = fakePreprocessor,
            scannerClient = fakeScanner,
            pdfGeometrySource = object : PdfGeometrySource {
                override suspend fun extract(
                    inputStream: java.io.InputStream,
                    maxPages: Int,
                    maxBytes: Long,
                ): PdfExtractionResult = PdfExtractionResult.Failure(PdfErrorKind.EMPTY_FILE, "unused")
            },
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
        val initialReview = viewModel.uiState.awaitPhase {
            it.activeSemester != null && it.phase is TimetableImportPhase.Review
        }.phase as TimetableImportPhase.Review

        val osSlot = initialReview.slots.first { it.subjectName == "Operating Systems" }
        val cnOverlapSlot = initialReview.slots.first { it.subjectName == "Computer Networks" && it.dayOfWeek == 1 }
        val unknownSlot = initialReview.slots.first { it.componentType == null }

        // Initial review: OS & CN overlap; unknown slot is RED & excluded
        assertNotNull(osSlot.overlapWarning)
        assertNotNull(cnOverlapSlot.overlapWarning)
        assertEquals(Confidence.RED, unknownSlot.confidence)
        assertFalse(unknownSlot.isIncluded)

        // 1. Toggle overlapping CN slot off -> OS overlap warning clears immediately
        viewModel.toggleSlotIncluded(cnOverlapSlot.draftId)
        val afterToggleOff = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertNull(afterToggleOff.slots.first { it.draftId == osSlot.draftId }.overlapWarning)
        assertTrue(afterToggleOff.warnings.none { it.contains("overlapping", ignoreCase = true) })

        // 2. Toggle CN slot back on -> overlap warning returns immediately
        viewModel.toggleSlotIncluded(cnOverlapSlot.draftId)
        val afterToggleOn = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertNotNull(afterToggleOn.slots.first { it.draftId == osSlot.draftId }.overlapWarning)

        // 3. Edit CN slot to non-overlapping 11:00-12:00 -> overlap clears live
        assertTrue(
            viewModel.updateSlot(
                slotId = cnOverlapSlot.draftId,
                subjectId = cnOverlapSlot.subjectDraftId,
                dayOfWeek = 1,
                startTime = "11:00",
                endTime = "12:00",
                componentType = "L",
                room = "LH2",
            ),
        )
        val afterUpdateTime = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(afterUpdateTime.slots.all { it.overlapWarning == null })

        // 4. Add a duplicate of OS Mon 09:00-10:00 -> duplicate-in-draft warning appears live
        assertTrue(
            viewModel.addSlot(
                subjectId = osSlot.subjectDraftId,
                dayOfWeek = 1,
                startTime = "09:00",
                endTime = "10:00",
                componentType = "L",
                room = "LH1",
            ),
        )
        val afterAddDuplicate = viewModel.uiState.value.phase as TimetableImportPhase.Review
        val addedDuplicate = afterAddDuplicate.slots.first { it.draftId.startsWith("slot_manual_") }
        assertTrue(addedDuplicate.isDuplicateInDraft)
        assertTrue(ScanFlag.DUPLICATE_IN_DRAFT in addedDuplicate.flags)

        // 5. Remove duplicate -> duplicate warning clears live
        viewModel.removeSlot(addedDuplicate.draftId)
        val afterRemoveDup = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(afterRemoveDup.slots.none { it.isDuplicateInDraft })
        assertTrue(afterRemoveDup.warnings.none { it.contains("more than once", ignoreCase = true) })

        // 6. Pick "P" for unknown-type slot -> clears UNKNOWN_COMPONENT_TYPE, upgrades confidence, assigns defaultLabUnits=2
        assertTrue(
            viewModel.updateSlot(
                slotId = unknownSlot.draftId,
                subjectId = unknownSlot.subjectDraftId,
                dayOfWeek = 2,
                startTime = "14:00",
                endTime = "16:00",
                componentType = "P",
                room = "Lab-1",
            ),
        )
        val afterFixUnknown = viewModel.uiState.value.phase as TimetableImportPhase.Review
        val fixedLab = afterFixUnknown.slots.first { it.draftId == unknownSlot.draftId }
        assertEquals(ComponentType.LAB, fixedLab.componentType)
        assertEquals(Confidence.GREEN, fixedLab.confidence)
        assertFalse(ScanFlag.UNKNOWN_COMPONENT_TYPE in fixedLab.flags)
        assertTrue(fixedLab.isIncluded)
        assertEquals(2, fixedLab.units)

        // 7. Switching global lab weight updates non-overridden lab, but preserves explicit per-slot override
        viewModel.updateDefaultLabUnits(1)
        val afterGlobalOne = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(1, afterGlobalOne.slots.first { it.draftId == unknownSlot.draftId }.units)

        viewModel.updateSlotUnits(unknownSlot.draftId, 3)
        viewModel.updateDefaultLabUnits(2)
        val afterOverrideAndGlobalTwo = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(3, afterOverrideAndGlobalTwo.slots.first { it.draftId == unknownSlot.draftId }.units)

        // 8. Editing OS slot to match existing Thursday 10:00-11:00 Lecture flags duplicate-of-existing live
        assertTrue(
            viewModel.updateSlot(
                slotId = osSlot.draftId,
                subjectId = osSlot.subjectDraftId,
                dayOfWeek = 4,
                startTime = "10:00",
                endTime = "11:00",
                componentType = "L",
                room = "LH1",
            ),
        )
        val afterMatchExisting = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(afterMatchExisting.slots.first { it.draftId == osSlot.draftId }.isDuplicateOfExisting)
    }

    private suspend fun <T> StateFlow<T>.awaitPhase(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) {
            withTimeout(15_000L) { first(predicate) }
        }
}
