package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepResult
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.data.scan.session.InMemoryScanSessionStore
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedProvenance
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedScanSource
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.QuotaScope
import io.github.ksvxydv.bunkmath.domain.scan.RepairMeta
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.RepairVocabulary
import io.github.ksvxydv.bunkmath.domain.scan.RepairedCellResult
import io.github.ksvxydv.bunkmath.domain.scan.RepairedSlotCandidate
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScannerError
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathRoutes
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportContent
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportPhase
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportUiState
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class Phase8RepairFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var testDispatcher: kotlinx.coroutines.test.TestDispatcher
    private val createdViewModels = mutableListOf<TimetableImportViewModel>()
    private lateinit var db: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var settingsPreferences: SettingsPreferences
    private val dateProvider = object : DateProvider {
        override fun todayEpochDay(): Long = 20_010L
    }

    @Before
    fun setup() {
        testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AttendanceRepository(
            database = db,
            semesterDao = db.semesterDao(),
            subjectDao = db.subjectDao(),
            timetableSlotDao = db.timetableSlotDao(),
            attendanceRecordDao = db.attendanceRecordDao(),
            holidayDao = db.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = 1_000L
            },
        )
        kotlinx.coroutines.runBlocking {
            repository.upsertSemester(
                Semester(
                    id = "sem_phase8",
                    name = "Odd 2026",
                    startDateEpochDay = 20_000L,
                    endDateEpochDay = 20_120L,
                    isActive = true,
                ),
            )
        }
        settingsPreferences = SettingsPreferences(context)
    }

    @After
    fun teardown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun seedReviewSession(store: InMemoryScanSessionStore): String {
        val session = store.create(
            sources = listOf(PersistedScanSource("content://sample/chart.pdf", "application/pdf")),
            sessionId = "scan_phase8_test",
        ).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pipelinePhase = PersistedSessionPhase.REVIEW,
            reviewState = PersistedReviewState(
                subjects = listOf(
                    PersistedSubjectDraft("sub_os", "CS301", "Operating Systems", colorArgb = 0xFF38BDF8L),
                ),
                slots = listOf(
                    PersistedSlotDraft(
                        draftId = "slot_green",
                        subjectDraftId = "sub_os",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LECTURE.name,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = "LH1",
                        confidence = Confidence.GREEN.name,
                        provenance = PersistedProvenance(1, "Mon/col1", rawText = "CS301(L) LH1"),
                        isIncluded = true,
                    ),
                    PersistedSlotDraft(
                        draftId = "slot_red",
                        subjectDraftId = "sub_os",
                        subjectName = "Operating Systems",
                        componentType = null,
                        rawComponentType = "X",
                        dayOfWeek = 2,
                        startTimeMinutes = 600,
                        endTimeMinutes = 660,
                        roomNumber = "LH2",
                        confidence = Confidence.RED.name,
                        flags = listOf(ScanFlag.UNKNOWN_COMPONENT_TYPE.name),
                        provenance = PersistedProvenance(1, "Tue/col2", rawText = "CS301(X) LH2"),
                        warningMessage = "Unknown component type 'X'",
                        isIncluded = false,
                    ),
                ),
            ),
        )
        store.save(session)
        return session.sessionId
    }

    private fun createVm(store: InMemoryScanSessionStore, sessionId: String, client: ScannerClient) =
        TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = object : TimetableMediaPreprocessor {
                override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                    MediaPrepResult.Error("unused")
                override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                    MediaPrepListResult.Error("unused")
            },
            scannerClient = client,
            pdfGeometrySource = object : PdfGeometrySource {
                override suspend fun extract(
                    inputStream: InputStream,
                    maxPages: Int,
                    maxBytes: Long,
                ): PdfExtractionResult = PdfExtractionResult.Failure(PdfErrorKind.EMPTY_FILE, "unused")
            },
            scanSessionStore = store,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to sessionId)),
        ).also(createdViewModels::add)

    @Test
    fun degradedRepairResponse_capsSlotAtAmberSetsFlagAndOnlySendsRedCells() = runTest(testDispatcher) {
        val store = InMemoryScanSessionStore()
        val sessionId = seedReviewSession(store)
        val capturedCells = AtomicReference<List<CellRepairInput>>(emptyList())

        val client = object : ScannerClient {
            override suspend fun repairCells(
                cells: List<CellRepairInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome {
                capturedCells.set(cells)
                return RepairOutcome.Success(
                    results = listOf(
                        RepairedCellResult(
                            cellRef = "Tue/col2",
                            rawText = "CS301(X) LH2",
                            slots = listOf(
                                RepairedSlotCandidate(
                                    subjectCode = "CS301",
                                    subjectName = "Operating Systems",
                                    componentType = ComponentType.TUTORIAL,
                                    dayOfWeek = 2,
                                    startTime = "10:00",
                                    endTime = "11:00",
                                    room = "LH2",
                                ),
                            ),
                        ),
                    ),
                    meta = RepairMeta(
                        requestId = "req_deg",
                        provider = "gemini",
                        model = "gemini-3.5-flash-lite",
                        degraded = true,
                        latencyMs = 120L,
                    ),
                )
            }

            override suspend fun transcribeCrops(
                crops: List<CropTranscribeInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome = error("unexpected")
        }

        val vm = createVm(store, sessionId, client)
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                vm.uiState.first { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            }
        }
        vm.repairFlaggedCells()
        advanceUntilIdle()
        val review = vm.uiState.first {
            val r = it.phase as? TimetableImportPhase.Review
            r != null && !r.isRepairing && r.repairedCellsCount == 1
        }.phase as TimetableImportPhase.Review
        assertEquals(listOf("Tue/col2"), capturedCells.get().map { it.cellRef })

        assertEquals("gemini-3.5-flash-lite", review.repairDegradedModel)
        assertEquals(1, review.repairedCellsCount)

        val untouchedGreen = review.slots.first { it.draftId == "slot_green" }
        assertEquals(Confidence.GREEN, untouchedGreen.confidence)

        val repairedSlot = review.slots.first { it.draftId == "slot_red" }
        assertEquals(ComponentType.TUTORIAL, repairedSlot.componentType)
        assertEquals("Repaired slot from degraded model MUST be capped at AMBER!", Confidence.AMBER, repairedSlot.confidence)
        assertTrue(ScanFlag.DEGRADED_MODEL in repairedSlot.flags)
        assertEquals("gemini-3.5-flash-lite", store.load(sessionId)?.reviewState?.repairDegradedModel)
    }

    @Test
    fun dailyQuota429_preservesAllOnDeviceSlotsAndShowsDailyLimitMessage() = runTest(testDispatcher) {
        val store = InMemoryScanSessionStore()
        val sessionId = seedReviewSession(store)

        val client = object : ScannerClient {
            override suspend fun repairCells(
                cells: List<CellRepairInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome = RepairOutcome.Failure(
                ScannerError.QuotaExceeded(scope = QuotaScope.DAY, retryAfterSec = 43_200),
            )

            override suspend fun transcribeCrops(
                crops: List<CropTranscribeInput>,
                vocabulary: RepairVocabulary,
            ): RepairOutcome = error("unexpected")
        }

        val vm = createVm(store, sessionId, client)
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                vm.uiState.first { it.activeSemester != null && it.phase is TimetableImportPhase.Review }
            }
        }
        vm.repairFlaggedCells()
        advanceUntilIdle()
        val review = vm.uiState.first {
            val r = it.phase as? TimetableImportPhase.Review
            r != null && !r.isRepairing && r.repairErrorMessage != null
        }.phase as TimetableImportPhase.Review

        assertEquals(2, review.slots.size)
        assertEquals(Confidence.GREEN, review.slots.first { it.draftId == "slot_green" }.confidence)
        assertEquals(Confidence.RED, review.slots.first { it.draftId == "slot_red" }.confidence)
        assertTrue(review.repairErrorIsDailyQuota)
        assertEquals(ScannerError.DAILY_QUOTA_MESSAGE, review.repairErrorMessage)
        assertFalse(review.repairErrorMessage!!.contains("wait a minute", ignoreCase = true))
        assertTrue(review.canImport)
    }

    @Test
    fun reviewUi_displaysRepairButtonDegradedBannerAndDailyErrorBanner() {
        val state = TimetableImportUiState(
            phase = TimetableImportPhase.Review(
                subjects = listOf(
                    ImportedSubjectDraft("sub_1", "CS301", "OS", null, 0xFF38BDF8L, SubjectMatchStatus.NewSubject),
                ),
                slots = listOf(
                    ImportedSlotDraft(
                        draftId = "s_red",
                        subjectDraftId = "sub_1",
                        subjectName = "OS",
                        componentType = null,
                        rawComponentType = "X",
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = "LH1",
                        confidence = Confidence.RED,
                        isIncluded = false,
                    ),
                ),
                warnings = emptyList(),
                repairDegradedModel = "gemini-3.5-flash-lite",
                repairErrorMessage = ScannerError.DAILY_QUOTA_MESSAGE,
                repairErrorIsDailyQuota = true,
            ),
        )

        composeRule.setContent {
            BunkMathTheme {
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

        composeRule.onNodeWithTag("repair_flagged_cells_button").assertIsDisplayed()
        composeRule.onNodeWithText("Repair 1 flagged cell").assertIsDisplayed()
        composeRule.onNodeWithTag("repair_degraded_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("repair_error_banner").assertIsDisplayed()
        composeRule.onNodeWithText(ScannerError.DAILY_QUOTA_MESSAGE).assertIsDisplayed()
    }
}
