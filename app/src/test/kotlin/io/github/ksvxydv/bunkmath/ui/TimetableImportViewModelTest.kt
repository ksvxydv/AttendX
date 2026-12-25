package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepResult
import io.github.ksvxydv.bunkmath.data.ai.ScanMediaPayload
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedScanSource
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.RepairVocabulary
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
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.SectionDetection
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.data.scan.session.InMemoryScanSessionStore
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.timetable.ScanProgressStep
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportContent
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportPhase
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportUiState
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TimetableImportViewModelTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var testDispatcher: kotlinx.coroutines.test.TestDispatcher
    private val createdViewModels = mutableListOf<TimetableImportViewModel>()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var settingsPreferences: SettingsPreferences
    private var widgetSyncCalls = 0
    private var alarmSyncCalls = 0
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
        widgetSyncCalls = 0
        alarmSyncCalls = 0
        fakeNow = 50_000L

        val appContext = ApplicationProvider.getApplicationContext<Application>()
        settingsPreferences = SettingsPreferences(appContext)
        runBlocking { settingsPreferences.setDefaultLabUnits(1) }
        database = Room.inMemoryDatabaseBuilder(
            appContext,
            BunkMathDatabase::class.java,
        )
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
                override suspend fun onAttendanceMutated() {
                    widgetSyncCalls++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmSyncCalls++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = fakeNow++
            },
        )
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun seedActiveSemesterAndExistingSubject() {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = semesterStart,
                endDateEpochDay = semesterEnd,
                isActive = true,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-existing",
                semesterId = "sem-1",
                name = "Operating Systems",
                code = "CS301",
                colorArgb = 0xFF38BDF8L,
            ),
        )
        widgetSyncCalls = 0
        alarmSyncCalls = 0
    }

    private suspend fun <T> StateFlow<T>.awaitPhase(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) {
            withTimeout(15_000L) { first(predicate) }
        }

    private open class FakePreprocessor(
        private val payloads: List<ScanMediaPayload> = listOf(ScanMediaPayload("image/jpeg", "ZmFrZQ==")),
        private val onCleanup: (String) -> Unit = {},
    ) : TimetableMediaPreprocessor {
        var prepareAllCalls = 0
            private set

        override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
            MediaPrepResult.Success(payloads.first().mimeType, payloads.first().base64Data)

        override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult {
            prepareAllCalls++
            return MediaPrepListResult.Success(payloads)
        }

        override fun cleanupTempCapture(uriString: String?) {
            if (uriString != null) onCleanup(uriString)
        }
    }

    private val unusedPdfSource = object : PdfGeometrySource {
        override suspend fun extract(
            inputStream: java.io.InputStream,
            maxPages: Int,
            maxBytes: Long,
        ): PdfExtractionResult = PdfExtractionResult.Failure(PdfErrorKind.EMPTY_FILE, "unused")
    }

    private fun unusedScannerClient(): ScannerClient = object : ScannerClient {
        override suspend fun repairCells(
            cells: List<CellRepairInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome = error("repairCells() should not be called in this test")

        override suspend fun transcribeCrops(
            crops: List<CropTranscribeInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome = error("transcribeCrops() should not be called in this test")
    }

    private fun newViewModel(
        repo: AttendanceRepository = repository,
        preprocessor: TimetableMediaPreprocessor = FakePreprocessor(),
        scannerClient: ScannerClient = unusedScannerClient(),
        sessionStore: InMemoryScanSessionStore = InMemoryScanSessionStore(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ): TimetableImportViewModel = TimetableImportViewModel(
        repository = repo,
        mediaPreprocessor = preprocessor,
        scannerClient = scannerClient,
        pdfGeometrySource = unusedPdfSource,
        scanSessionStore = sessionStore,
        settingsPreferences = settingsPreferences,
        dateProvider = dateProvider,
        savedStateHandle = savedStateHandle,
    ).also(createdViewModels::add)

    private suspend fun reviewViewModel(
        scanResult: ScanResult,
        repo: AttendanceRepository = repository,
        defaultLabUnits: Int = 1,
    ): TimetableImportViewModel {
        val store = InMemoryScanSessionStore()
        val plan = TimetableImportMapper.map(
            extracted = scanResult,
            existingSubjects = repo.getSubjects("sem-1"),
            existingSlots = repo.getActiveSlots("sem-1"),
            referenceEpochDay = today,
            defaultLabUnits = defaultLabUnits,
        )
        val session = store.create(
            sources = listOf(PersistedScanSource("content://sample/chart.pdf", "application/pdf")),
        ).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pipelinePhase = PersistedSessionPhase.REVIEW,
            reviewState = PersistedReviewState(
                subjects = plan.subjects.map {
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
                slots = plan.slots.map {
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
                warnings = plan.warnings,
                defaultLabUnits = defaultLabUnits,
            ),
        )
        store.save(session)
        return newViewModel(
            repo = repo,
            sessionStore = store,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
    }

    @Test
    fun legacyFullFileCloudPayload_isRejectedWithoutCallingRemoteClient() = runTest {
        seedActiveSemesterAndExistingSubject()
        val cleaned = mutableListOf<String>()
        val preprocessor = FakePreprocessor(onCleanup = { cleaned.add(it) })
        val viewModel = newViewModel(preprocessor = preprocessor, scannerClient = unusedScannerClient())

        val uri = "content://sample/legacy.png"
        viewModel.startScan(listOf(Uri.parse(uri)), listOf("image/png"))

        val err = viewModel.uiState.awaitPhase { it.phase is TimetableImportPhase.Error }
            .phase as TimetableImportPhase.Error
        assertFalse(err.canRetry)
        assertTrue(err.message.contains("removed", ignoreCase = true))
        assertEquals(listOf(uri), cleaned)
    }

    @Test
    fun toggleSubjectIncluded_excludesAndBlocksOrphanSlotTogglesUntilSubjectReEnabled() = runTest {
        seedActiveSemesterAndExistingSubject()

        val viewModel = reviewViewModel(
            ScanResult(
                subjects = listOf(ParsedSubject("CS302", "Computer Networks")),
                slots = listOf(
                    ParsedSlot("CS302", "Computer Networks", "L", dayOfWeek = 1, startTime = "9:00", endTime = "10:00"),
                    ParsedSlot("CS302", "Computer Networks", "P", dayOfWeek = 2, startTime = "14:00", endTime = "16:00"),
                ),
            ),
        )
        val review = viewModel.uiState.awaitPhase { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review

        val subjectId = review.subjects.single().draftId
        val slotId = review.slots.first().draftId

        viewModel.toggleSubjectIncluded(subjectId)
        val excludedReview = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(0, excludedReview.newSubjectsCount)
        assertEquals(0, excludedReview.includedSlotsCount)
        assertFalse(excludedReview.canImport)

        viewModel.toggleSlotIncluded(slotId)
        val stillExcluded = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(0, stillExcluded.newSubjectsCount)
        assertEquals(0, stillExcluded.includedSlotsCount)
        assertFalse(stillExcluded.canImport)
    }

    @Test
    fun updateSubjectDetails_preservesSpacesWhileTypingCourseCode() = runTest {
        seedActiveSemesterAndExistingSubject()

        val viewModel = reviewViewModel(
            ScanResult(
                subjects = listOf(ParsedSubject("CSN", "Networks")),
                slots = listOf(ParsedSlot("CSN", "Networks", "L", dayOfWeek = 1, startTime = "9:00", endTime = "10:00")),
            ),
        )
        val review = viewModel.uiState.awaitPhase { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review
        val subjectId = review.subjects.single().draftId

        viewModel.updateSubjectDetails(subjectId, "Computer Networks", "CSN ")
        val updated = (viewModel.uiState.value.phase as TimetableImportPhase.Review).subjects.single()
        assertEquals("CSN ", updated.code)
    }

    @Test
    fun confirmImport_doubleTapGuardPreventsDuplicateRoomTransactions() = runTest {
        seedActiveSemesterAndExistingSubject()

        val slowSyncRepo = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() {
                    delay(80)
                    widgetSyncCalls++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmSyncCalls++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = fakeNow++
            },
        )

        val viewModel = reviewViewModel(
            scanResult = ScanResult(
                subjects = listOf(ParsedSubject("CS308", "Cloud Computing")),
                slots = listOf(ParsedSlot("CS308", "Cloud Computing", "L", dayOfWeek = 1, startTime = "10:00", endTime = "11:00")),
            ),
            repo = slowSyncRepo,
        )
        viewModel.uiState.awaitPhase { it.activeSemester != null && it.phase is TimetableImportPhase.Review }

        repeat(5) { viewModel.confirmImport() }

        viewModel.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }
        assertEquals(2, slowSyncRepo.getSubjects("sem-1").size)
        assertEquals(1, slowSyncRepo.getActiveSlots("sem-1").size)
        assertEquals(1, widgetSyncCalls)
        assertEquals(1, alarmSyncCalls)
    }

    @Test
    fun repositoryImport_rollsBackAtomicallyIfTransactionFails() = runTest {
        seedActiveSemesterAndExistingSubject()

        val badSubjects = listOf(
            ImportedSubjectDraft(
                draftId = "s1",
                code = "CS400",
                name = "Algorithms",
                instructorName = null,
                colorArgb = 0xFF34D399L,
                matchStatus = SubjectMatchStatus.NewSubject,
                isIncluded = true,
            ),
        )
        var threw = false
        try {
            repository.importExtractedTimetable(
                semesterId = "non-existent-semester",
                subjects = badSubjects,
                slots = listOf(
                    ImportedSlotDraft(
                        draftId = "slot-1",
                        subjectDraftId = "s1",
                        subjectName = "Algorithms",
                        componentType = ComponentType.LECTURE,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = null,
                    ),
                ),
                effectiveFromEpochDay = today,
            )
        } catch (_: Exception) {
            threw = true
        }

        assertTrue(threw)
        assertEquals(1, repository.getSubjects("sem-1").size)
        assertEquals(0, repository.getActiveSlots("sem-1").size)
        assertEquals(0, widgetSyncCalls)
        assertEquals(0, alarmSyncCalls)
    }

    @Test
    fun confirmSectionUi_handlesMultiSectionAndSingleSectionInLightAndDarkModes() {
        val multiState = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.ConfirmSection(
                chartTitle = "B.Tech CSE Timetable",
                isSingleSection = false,
                sections = listOf(
                    DetectedSection("Section A", "CSA", batches = listOf("A1", "A2")),
                    DetectedSection("Section B", "CSB"),
                    DetectedSection("Section C", "CSC"),
                ),
                pageCount = 2,
            ),
        )

        var selectedSection by mutableStateOf<DetectedSection?>(null)
        var darkTheme by mutableStateOf(false)
        composeRule.setContent {
            val currentPhase = (multiState.phase as TimetableImportPhase.ConfirmSection).copy(
                selectedSection = selectedSection,
            )
            BunkMathTheme(darkTheme = darkTheme) {
                TimetableImportContent(
                    uiState = multiState.copy(phase = currentPhase),
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = { selectedSection = it },
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = {},
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                )
            }
        }

        composeRule.onNodeWithText("Which section is yours?").assertIsDisplayed()
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_section_button").assertIsNotEnabled()

        composeRule.onNodeWithText("Section A (CSA)").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_section_button").assertIsEnabled()
        composeRule.onNodeWithText("Load Section A (CSA)").assertIsDisplayed()
        composeRule.onNodeWithText("A1").assertIsDisplayed()

        darkTheme = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_section_button").assertIsEnabled()
    }

    @Test
    fun confirmSectionUi_singleSectionShowsOneTapConfirmAndChangeFile() {
        val singleState = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.ConfirmSection(
                chartTitle = "Semester 6 Timetable",
                isSingleSection = true,
                sections = listOf(DetectedSection("Section B", "CSB")),
                selectedSection = DetectedSection("Section B", "CSB"),
                pageCount = 1,
            ),
        )

        var confirmClicks = 0
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                TimetableImportContent(
                    uiState = singleState,
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = {},
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = { confirmClicks++ },
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                )
            }
        }

        composeRule.onNodeWithText("Single timetable detected").assertIsDisplayed()
        composeRule.onNodeWithText("Section B (CSB)").assertIsDisplayed()
        composeRule.onNodeWithText("Confirm & Load Timetable").assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.onNodeWithText("Change File").assertIsDisplayed().assertIsEnabled()
        assertEquals(1, confirmClicks)
    }

    @Test
    fun importReviewUi_rendersCleanlyInLightAndDarkModes() {
        val sampleState = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.Review(
                subjects = listOf(
                    ImportedSubjectDraft(
                        draftId = "s1",
                        code = "CS301",
                        name = "Operating Systems",
                        instructorName = null,
                        colorArgb = 0xFF38BDF8L,
                        matchStatus = SubjectMatchStatus.MatchedExisting("sub-existing"),
                    ),
                    ImportedSubjectDraft(
                        draftId = "s2",
                        code = "CS305",
                        name = "Compiler Design",
                        instructorName = null,
                        colorArgb = 0xFF34D399L,
                        matchStatus = SubjectMatchStatus.NewSubject,
                    ),
                ),
                slots = listOf(
                    ImportedSlotDraft(
                        draftId = "slot-1",
                        subjectDraftId = "s2",
                        subjectName = "Compiler Design",
                        componentType = ComponentType.LAB,
                        dayOfWeek = 1,
                        startTimeMinutes = 840,
                        endTimeMinutes = 1020,
                        roomNumber = "Lab-4",
                    ),
                ),
                warnings = listOf("Check room number for Monday lab."),
            ),
        )

        var darkTheme by mutableStateOf(false)
        composeRule.setContent {
            BunkMathTheme(darkTheme = darkTheme) {
                TimetableImportContent(
                    uiState = sampleState,
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = {},
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = {},
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                )
            }
        }

        composeRule.onNodeWithText("Review Notes").assertIsDisplayed()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Compiler Design"))
        composeRule.onAllNodesWithText("Compiler Design").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Lab-4"))
        composeRule.onNodeWithText("Lab-4").assertIsDisplayed()
        composeRule.onNodeWithTag("import_confirm_button").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithText("Import 1 Subject & 1 Class").assertIsDisplayed()

        darkTheme = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("import_confirm_button").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun importReviewUi_disablesExcludedSlotCheckboxWrapsLongTextAndHonorsReducedMotion() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        val longSubjectName = "Advanced Distributed Cloud Microservices & Consensus Systems"
        val longRoom = "Academic-Block-B-North-Wing-Seminar-Hall-304"
        val sixMondaySlots = (0 until 6).map { idx ->
            ImportedSlotDraft(
                draftId = "slot-$idx",
                subjectDraftId = if (idx == 0) "s-excluded" else "s-long",
                subjectName = if (idx == 0) "Excluded Course" else longSubjectName,
                componentType = ComponentType.LECTURE,
                dayOfWeek = 1,
                startTimeMinutes = 540 + idx * 60,
                endTimeMinutes = 595 + idx * 60,
                roomNumber = if (idx == 1) longRoom else "LH-$idx",
                isIncluded = idx != 0,
            )
        }

        val state = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.Review(
                subjects = listOf(
                    ImportedSubjectDraft(
                        draftId = "s-excluded",
                        code = "EX101",
                        name = "Excluded Course",
                        instructorName = null,
                        colorArgb = 0xFF38BDF8L,
                        matchStatus = SubjectMatchStatus.NewSubject,
                        isIncluded = false,
                    ),
                    ImportedSubjectDraft(
                        draftId = "s-long",
                        code = "CSN-99999-LONG-COURSE-CODE",
                        name = longSubjectName,
                        instructorName = null,
                        colorArgb = 0xFF34D399L,
                        matchStatus = SubjectMatchStatus.NewSubject,
                        isIncluded = true,
                    ),
                ),
                slots = sixMondaySlots,
                warnings = emptyList(),
            ),
        )

        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                TimetableImportContent(
                    uiState = state,
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = {},
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = {},
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                )
            }
        }

        composeRule.onNodeWithText("Import 1 Subject & 5 Classes").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Excluded with subject"))
        composeRule.onNodeWithText("Excluded with subject").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Include Excluded Course Lecture").assertIsNotEnabled()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText(longRoom))
        composeRule.onNodeWithText(longRoom).assertIsDisplayed()
    }

    @Test
    fun scanningView_rendersPass2SectionLabelAndHonorsReducedMotion() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                TimetableImportContent(
                    uiState = TimetableImportUiState(
                        todayEpochDay = today,
                        phase = TimetableImportPhase.Scanning(
                            step = ScanProgressStep.READING,
                            activeSectionLabel = "Section A (CSA)",
                        ),
                    ),
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = {},
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = {},
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                )
            }
        }

        composeRule.onNodeWithText("Scanning Timetable").assertIsDisplayed()
        composeRule.onAllNodesWithText("Reading Section A (CSA) classes...").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun updateSlot_validates24hTimesUpdatesSubjectLinkAndPersistsOnConfirmImport() = runTest {
        seedActiveSemesterAndExistingSubject()

        val viewModel = reviewViewModel(
            ScanResult(
                subjects = listOf(
                    ParsedSubject("CS301", "Operating Systems"),
                    ParsedSubject("CS302", "Computer Networks"),
                ),
                slots = listOf(
                    ParsedSlot("CS301", "Operating Systems", "L", dayOfWeek = 1, startTime = "09:00", endTime = "10:00", room = "LH-1"),
                    ParsedSlot("CS302", "Computer Networks", "L", dayOfWeek = 1, startTime = "11:00", endTime = "12:00", room = "LH-2"),
                ),
            ),
        )
        val review = viewModel.uiState.awaitPhase { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review

        val osSubject = review.subjects.first { it.code == "CS301" }
        val cnSubject = review.subjects.first { it.code == "CS302" }
        val firstSlot = review.slots.first { it.subjectDraftId == osSubject.draftId }

        // Invalid time formats & non-positive ranges must be rejected
        assertFalse(viewModel.updateSlot(firstSlot.draftId, osSubject.draftId, 1, "9:00", "10:00", "L", "LH-1"))
        assertFalse(viewModel.updateSlot(firstSlot.draftId, osSubject.draftId, 1, "25:00", "26:00", "L", "LH-1"))
        assertFalse(viewModel.updateSlot(firstSlot.draftId, osSubject.draftId, 1, "10:00", "10:00", "L", "LH-1"))
        assertFalse(viewModel.updateSlot(firstSlot.draftId, osSubject.draftId, 1, "12:00", "11:00", "L", "LH-1"))
        assertFalse(viewModel.updateSlot(firstSlot.draftId, osSubject.draftId, 1, "02:00 PM", "03:00 PM", "L", "LH-1"))

        val afterInvalid = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(540, afterInvalid.slots.first { it.draftId == firstSlot.draftId }.startTimeMinutes)
        assertEquals(osSubject.draftId, afterInvalid.slots.first { it.draftId == firstSlot.draftId }.subjectDraftId)

        // Valid update: shift time, change day, switch type to P, update room, and relink to CN
        val applied = viewModel.updateSlot(
            slotId = firstSlot.draftId,
            subjectId = cnSubject.draftId,
            dayOfWeek = 3,
            startTime = "14:00",
            endTime = "16:00",
            componentType = "P",
            room = " CCSF Lab ",
        )
        assertTrue(applied)

        val updatedReview = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(listOf(1, 3), updatedReview.slots.map { it.dayOfWeek })
        val editedSlot = updatedReview.slots.first { it.draftId == firstSlot.draftId }
        assertEquals(cnSubject.draftId, editedSlot.subjectDraftId)
        assertEquals("Computer Networks", editedSlot.subjectName)
        assertEquals(ComponentType.LAB, editedSlot.componentType)
        assertEquals(840, editedSlot.startTimeMinutes)
        assertEquals(960, editedSlot.endTimeMinutes)
        assertEquals("CCSF Lab", editedSlot.roomNumber)

        viewModel.confirmImport()
        viewModel.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }

        val savedSubjects = repository.getSubjects("sem-1")
        val savedCn = savedSubjects.first { it.code == "CS302" }
        val savedSlots = repository.getActiveSlots("sem-1")
        assertEquals(2, savedSlots.size)
        assertTrue(
            savedSlots.any {
                it.subjectId == savedCn.id &&
                    it.dayOfWeek == 3 &&
                    it.startTimeMinutes == 840 &&
                    it.endTimeMinutes == 960 &&
                    it.componentType == ComponentType.LAB &&
                    it.roomNumber == "CCSF Lab"
            },
        )
    }

    @Test
    fun addSlot_insertsSortedSelectedSlotReIncludesExcludedSubjectAndPersistsOnConfirmImport() = runTest {
        seedActiveSemesterAndExistingSubject()

        val viewModel = reviewViewModel(
            ScanResult(
                subjects = listOf(
                    ParsedSubject("CS301", "Operating Systems"),
                    ParsedSubject("CS302", "Computer Networks"),
                ),
                slots = listOf(
                    ParsedSlot("CS301", "Operating Systems", "L", dayOfWeek = 2, startTime = "10:00", endTime = "11:00", room = "GS7"),
                ),
            ),
        )
        val review = viewModel.uiState.awaitPhase { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review

        val osSubject = review.subjects.first { it.code == "CS301" }
        val cnSubject = review.subjects.first { it.code == "CS302" }

        // Exclude CN, then manually add a class for CN — it should re-include CN and sort cleanly
        viewModel.toggleSubjectIncluded(cnSubject.draftId)
        assertFalse(viewModel.addSlot(cnSubject.draftId, 1, "11:00", "10:00", "T", "GS8"))
        assertFalse(viewModel.addSlot(cnSubject.draftId, 1, "14:60", "15:00", "T", "GS8"))

        assertTrue(viewModel.addSlot(cnSubject.draftId, 1, "08:00", "09:00", "T", "GS8"))
        assertTrue(viewModel.addSlot(osSubject.draftId, 2, "09:00", "10:00", "L", "LHC1"))

        val updatedReview = viewModel.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(3, updatedReview.slots.size)
        assertEquals(3, updatedReview.includedSlotsCount)
        assertEquals(
            listOf(
                Triple(1, 480, "Computer Networks"),
                Triple(2, 540, "Operating Systems"),
                Triple(2, 600, "Operating Systems"),
            ),
            updatedReview.slots.map { Triple(it.dayOfWeek, it.startTimeMinutes, it.subjectName) },
        )

        viewModel.confirmImport()
        viewModel.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }

        val savedCn = repository.getSubjects("sem-1").first { it.code == "CS302" }
        val savedSlots = repository.getActiveSlots("sem-1")
        assertEquals(3, savedSlots.size)
        assertTrue(
            savedSlots.any {
                it.subjectId == savedCn.id &&
                    it.dayOfWeek == 1 &&
                    it.startTimeMinutes == 480 &&
                    it.endTimeMinutes == 540 &&
                    it.componentType == ComponentType.TUTORIAL &&
                    it.roomNumber == "GS8"
            },
        )
    }

    @Test
    fun editDraftSlotSheet_validatesInlineAndInvokesEditAndAddCallbacksInLightAndDarkModes() {
        val sampleState = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.Review(
                subjects = listOf(
                    ImportedSubjectDraft(
                        draftId = "s1",
                        code = "CS301",
                        name = "Operating Systems",
                        instructorName = null,
                        colorArgb = 0xFF38BDF8L,
                        matchStatus = SubjectMatchStatus.MatchedExisting("sub-existing"),
                    ),
                ),
                slots = listOf(
                    ImportedSlotDraft(
                        draftId = "slot-1",
                        subjectDraftId = "s1",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LECTURE,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = "LH-1",
                    ),
                ),
                warnings = emptyList(),
            ),
        )

        var darkTheme by mutableStateOf(false)
        var capturedUpdate: List<Any>? = null
        var capturedAdd: List<Any>? = null
        composeRule.setContent {
            BunkMathTheme(darkTheme = darkTheme) {
                TimetableImportContent(
                    uiState = sampleState,
                    onCancelScan = {},
                    onRetry = {},
                    onChooseAnotherFile = {},
                    onSelectSection = {},
                    onSelectBatch = {},
                    onCustomFilterChange = {},
                    onConfirmSection = {},
                    onToggleSubject = {},
                    onUpdateSubject = { _, _, _ -> },
                    onToggleSlot = {},
                    onRemoveSlot = {},
                    onEffectiveFromStartChange = {},
                    onConfirmImport = {},
                    onImportCompleted = {},
                    onUpdateSlot = { slotId, subjectId, day, start, end, type, room, _ ->
                        capturedUpdate = listOf(slotId, subjectId, day, start, end, type, room)
                    },
                    onAddSlot = { subjectId, day, start, end, type, room, _ ->
                        capturedAdd = listOf(subjectId, day, start, end, type, room)
                    },
                )
            }
        }

        // Open Edit Class sheet by tapping the slot row
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("LH-1"))
        composeRule.onNodeWithTag("slot_row_slot-1").performClick()
        composeRule.onNodeWithText("Edit Class").assertIsDisplayed()

        // Invalid end time shows inline error and disables Save Class
        composeRule.onNodeWithTag("slot_end_time_field").performTextClearance()
        composeRule.onNodeWithTag("slot_end_time_field").performTextInput("08:30")
        composeRule.onNodeWithTag("slot_time_error").assertIsDisplayed()
        composeRule.onNodeWithTag("save_class_button").assertIsNotEnabled()

        // Fix end time, switch room, and save
        composeRule.onNodeWithTag("slot_end_time_field").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("slot_end_time_field").performTextInput("10:30")
        composeRule.onNodeWithTag("slot_room_field").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("slot_room_field").performTextInput("GS7")
        composeRule.onNodeWithTag("save_class_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("slot-1", "s1", 1, "09:00", "10:30", "L", "GS7"), capturedUpdate)

        // Switch to Obsidian Dark Mode and open + Add Class
        darkTheme = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Add Class"))
        composeRule.onNodeWithTag("add_class_button").performClick()
        composeRule.onNodeWithText("Save Class").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithContentDescription("Practical").performScrollTo().performClick()
        composeRule.onNodeWithTag("slot_room_field").performScrollTo().performTextInput("CCSF Lab")
        composeRule.onNodeWithTag("save_class_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("s1", 1, "09:00", "10:00", "P", "CCSF Lab"), capturedAdd)
    }
}
