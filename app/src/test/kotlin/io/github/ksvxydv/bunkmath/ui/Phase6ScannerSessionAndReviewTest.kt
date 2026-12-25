package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepResult
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.RepairVocabulary
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.data.scan.session.FileScanSessionStore
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedScanSource
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionStore
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SectionDetection
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfErrorKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathRoutes
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.timetable.ScanProgressStep
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportContent
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportPhase
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportUiState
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class Phase6ScannerSessionAndReviewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var settingsPreferences: SettingsPreferences
    private lateinit var sessionDir: File
    private lateinit var sessionStore: FileScanSessionStore

    private val semesterStart = LocalDate.of(2026, 7, 1).toEpochDay()
    private val today = LocalDate.of(2026, 8, 1).toEpochDay()
    private val semesterEnd = LocalDate.of(2026, 12, 15).toEpochDay()

    private val dateProvider = object : DateProvider {
        override fun todayEpochDay(): Long = today
    }

    private val unusedPdfSource = object : PdfGeometrySource {
        override suspend fun extract(
            inputStream: InputStream,
            maxPages: Int,
            maxBytes: Long,
        ): PdfExtractionResult = PdfExtractionResult.Failure(PdfErrorKind.EMPTY_FILE, "unused")
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val appContext = ApplicationProvider.getApplicationContext<Application>()
        PDFBoxResourceLoader.init(appContext)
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
                override fun nowMillis(): Long = 100_000L
            },
        )

        sessionDir = Files.createTempDirectory("bunkmath_scan_sessions_test").toFile()
        sessionStore = FileScanSessionStore(sessionDir)
    }

    @After
    fun tearDown() {
        database.close()
        sessionDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private suspend fun seedSemester() {
        repository.upsertSemester(
            Semester(
                id = "sem-p6",
                name = "Odd 2026",
                startDateEpochDay = semesterStart,
                endDateEpochDay = semesterEnd,
                isActive = true,
            ),
        )
    }

    private suspend fun <T> StateFlow<T>.awaitPhase(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) {
            withTimeout(15_000L) { first(predicate) }
        }

    private fun failNetworkScanner(): ScannerClient = object : ScannerClient {
        override suspend fun repairCells(
            cells: List<CellRepairInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome {
            error("Network repairCells() MUST NOT be called in offline PDF or session restore path!")
        }

        override suspend fun transcribeCrops(
            crops: List<CropTranscribeInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome {
            error("Network transcribeCrops() MUST NOT be called in offline PDF or session restore path!")
        }
    }

    @Test
    fun missingMalformedOrExpiredSessionId_transitionsImmediatelyToError() {
        val noArgVm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(),
        )
        assertTrue(noArgVm.uiState.value.phase is TimetableImportPhase.Error)
        assertFalse((noArgVm.uiState.value.phase as TimetableImportPhase.Error).canRetry)

        val traversalVm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to "../etc/passwd")),
        )
        assertTrue(traversalVm.uiState.value.phase is TimetableImportPhase.Error)
        assertFalse((traversalVm.uiState.value.phase as TimetableImportPhase.Error).canRetry)

        val missingFileVm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to "scan_doesnotexist1234")),
        )
        assertTrue(missingFileVm.uiState.value.phase is TimetableImportPhase.Error)
        assertFalse((missingFileVm.uiState.value.phase as TimetableImportPhase.Error).canRetry)
    }

    @Test
    fun recreateAfterSlotEditAndLabWeightToggle_restoresAllEditsWithZeroScans() = runTest {
        seedSemester()

        val initialSession = sessionStore.create(
            sources = listOf(PersistedScanSource("content://sample/chart.pdf", "application/pdf")),
        ).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pipelinePhase = PersistedSessionPhase.REVIEW,
            completedScansCount = 1,
            reviewState = PersistedReviewState(
                subjects = listOf(
                    PersistedSubjectDraft(
                        draftId = "sub_os",
                        code = "CS301",
                        name = "Operating Systems",
                        colorArgb = 0xFF38BDF8L,
                        isIncluded = true,
                    ),
                ),
                slots = listOf(
                    PersistedSlotDraft(
                        draftId = "slot_lec",
                        subjectDraftId = "sub_os",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LECTURE.name,
                        units = 1,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = "LH1",
                    ),
                    PersistedSlotDraft(
                        draftId = "slot_lab",
                        subjectDraftId = "sub_os",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LAB.name,
                        units = 1,
                        dayOfWeek = 2,
                        startTimeMinutes = 840,
                        endTimeMinutes = 960,
                        roomNumber = "Lab-1",
                    ),
                ),
                defaultLabUnits = 1,
            ),
        )
        sessionStore.save(initialSession)

        val zeroCallPreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult {
                error("prepare() must NOT run on session restore!")
            }

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult {
                error("prepareAll() must NOT run on session restore!")
            }
        }

        val vm1 = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = zeroCallPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to initialSession.sessionId)),
        )

        vm1.uiState.awaitPhase { it.activeSemester != null }
        val initialReview = vm1.uiState.value.phase as TimetableImportPhase.Review
        val lectureSlot = initialReview.slots.first { it.componentType == ComponentType.LECTURE }
        val labSlot = initialReview.slots.first { it.componentType == ComponentType.LAB }
        assertEquals(1, labSlot.units)

        // Mutate: edit lecture room & time + flip lab weight 1x -> 2x
        assertTrue(
            vm1.updateSlot(
                slotId = lectureSlot.draftId,
                subjectId = lectureSlot.subjectDraftId,
                dayOfWeek = 3,
                startTime = "10:00",
                endTime = "11:00",
                componentType = "L",
                room = "GS7",
            ),
        )
        vm1.updateDefaultLabUnits(2)

        // Simulate Activity recreate() / process death: brand-new ViewModel with same sessionId & ZERO network/prep
        val vm2 = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = zeroCallPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to initialSession.sessionId)),
        )

        vm2.uiState.awaitPhase { it.activeSemester != null }
        val restored = vm2.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(2, restored.defaultLabUnits)
        val restoredLec = restored.slots.first { it.draftId == lectureSlot.draftId }
        val restoredLab = restored.slots.first { it.draftId == labSlot.draftId }
        assertEquals(3, restoredLec.dayOfWeek)
        assertEquals(600, restoredLec.startTimeMinutes)
        assertEquals("GS7", restoredLec.roomNumber)
        assertEquals(2, restoredLab.units)
        assertEquals(1, sessionStore.load(initialSession.sessionId)?.completedScansCount)
    }

    @Test
    fun offlinePdfFlow_mnnitPdfReachesMultiChartSectionPickerAndReviewWithZeroNetworkCalls() = runTest {
        seedSemester()

        val sourceFixture = locateMnnitPdf()
        val pdfFile = File(sessionDir, "timetable_pdf_test_copy.pdf").also { sourceFixture.copyTo(it, overwrite = true) }
        val pdfBoxSource = PdfBoxGeometrySource(ApplicationProvider.getApplicationContext<Application>())
        val extraction = pdfFile.inputStream().buffered().use { stream ->
            pdfBoxSource.extract(stream)
        }
        assertTrue("Expected PdfExtractionResult.Success, got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document
        val routing = PdfPageClassifier.classifyDocument(doc)

        val pdfPreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.StreamedPdf(
                    tempFilePath = pdfFile.absolutePath,
                    sizeBytes = pdfFile.length(),
                    pageCount = doc.pageCount,
                    documentGeometry = doc,
                    routingDecision = routing,
                )

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.PdfReady(
                    MediaPrepResult.StreamedPdf(
                        tempFilePath = pdfFile.absolutePath,
                        sizeBytes = pdfFile.length(),
                        pageCount = doc.pageCount,
                        documentGeometry = doc,
                        routingDecision = routing,
                    ),
                )
        }

        val session = sessionStore.create(
            sources = listOf(PersistedScanSource(Uri.fromFile(pdfFile).toString(), "application/pdf")),
        )

        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = pdfPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = pdfBoxSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )

        val confirm = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.ConfirmSection }
            .phase as TimetableImportPhase.ConfirmSection
        assertTrue(confirm.isOfflinePdf)
        assertEquals(4, confirm.availableCharts.size)
        assertFalse(confirm.canProceed)

        // Pick Chart 0 (CSE A/B/C) -> Section CSA
        val csaSection = confirm.sections.first { it.code == "CSA" }
        vm.selectSection(csaSection)
        vm.confirmSectionAndExtract()

        val review = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review
        assertTrue(review.isOfflinePdf)
        assertEquals(13, review.slots.size)
        assertEquals(2, review.slots.count { it.componentType == ComponentType.LAB })
        assertTrue(review.slots.all { it.provenance?.bbox != null })

        // Verify ECE chart (index 3) surfaces HEADER_GAP on col10 and column-time editor remaps slots + clears warning
        vm.startScan(listOf(Uri.fromFile(pdfFile)), listOf("application/pdf"))
        val confirm2 = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.ConfirmSection }
            .phase as TimetableImportPhase.ConfirmSection
        vm.selectChart(3)
        val eceConfirm = vm.uiState.value.phase as TimetableImportPhase.ConfirmSection
        val firstEceSection = eceConfirm.sections.first()
        vm.selectSection(firstEceSection)
        vm.confirmSectionAndExtract()

        val eceReview = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review
        assertTrue(eceReview.hasHeaderGapWarning)

        val col10Before = eceReview.columns.first { it.index == 10 }
        val slotsInCol10 = eceReview.slots.filter {
            10 in TimetableImportViewModel.extractColumnIndices(it.provenance?.cellRef)
        }
        assertTrue(vm.applyColumnTimeOverrides(mapOf(10 to (17 * 60 to 18 * 60))))
        val eceAfter = vm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(17 * 60, eceAfter.columns.first { it.index == 10 }.startTimeMinutes)
        assertEquals(18 * 60, eceAfter.columns.first { it.index == 10 }.endTimeMinutes)
        slotsInCol10.forEach { oldSlot ->
            val updated = eceAfter.slots.first { it.draftId == oldSlot.draftId }
            assertEquals(18 * 60, updated.endTimeMinutes)
        }
        assertNotNull(col10Before)
    }

    @Test
    fun offlinePdfFlow_singleSectionEeChartInsideMultiChartPdfCanProceedAndSwitchBack() = runTest {
        seedSemester()

        val sourceFixture = locateMnnitPdf()
        val pdfFile = File(sessionDir, "timetable_pdf_ee_test_copy.pdf").also { sourceFixture.copyTo(it, overwrite = true) }
        val pdfBoxSource = PdfBoxGeometrySource(ApplicationProvider.getApplicationContext<Application>())
        val extraction = pdfFile.inputStream().buffered().use { stream ->
            pdfBoxSource.extract(stream)
        }
        assertTrue("Expected PdfExtractionResult.Success, got $extraction", extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document
        val routing = PdfPageClassifier.classifyDocument(doc)

        val pdfPreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.StreamedPdf(
                    tempFilePath = pdfFile.absolutePath,
                    sizeBytes = pdfFile.length(),
                    pageCount = doc.pageCount,
                    documentGeometry = doc,
                    routingDecision = routing,
                )

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.PdfReady(
                    MediaPrepResult.StreamedPdf(
                        tempFilePath = pdfFile.absolutePath,
                        sizeBytes = pdfFile.length(),
                        pageCount = doc.pageCount,
                        documentGeometry = doc,
                        routingDecision = routing,
                    ),
                )
        }

        val session = sessionStore.create(
            sources = listOf(PersistedScanSource(Uri.fromFile(pdfFile).toString(), "application/pdf")),
        )

        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = pdfPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = pdfBoxSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )

        val confirm = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.ConfirmSection }
            .phase as TimetableImportPhase.ConfirmSection
        assertEquals(4, confirm.availableCharts.size)
        assertFalse(confirm.isSingleSection)
        assertFalse(confirm.canProceed)

        val eeChart = confirm.availableCharts.first { it.pdfPages == listOf(5) }
        assertTrue("Expected EE chart to be single-section", eeChart.isSingleSection)
        assertTrue("Expected EE chart to have no section chips", eeChart.sections.isEmpty())

        // Select EE (Page 5 • Single timetable) inside the 4-chart PDF.
        vm.selectChart(eeChart.index)
        val eeConfirm = vm.uiState.value.phase as TimetableImportPhase.ConfirmSection
        assertEquals(eeChart.index, eeConfirm.selectedChartIndex)
        assertTrue("Expected EE chart selection to set isSingleSection=true", eeConfirm.isSingleSection)
        assertNull(eeConfirm.selectedSection)
        assertTrue("Expected EE chart selection to enable Continue without a section chip", eeConfirm.canProceed)

        // Switching back to CSE A/B/C must still require selecting a section.
        vm.selectChart(0)
        val cseConfirm = vm.uiState.value.phase as TimetableImportPhase.ConfirmSection
        assertEquals(0, cseConfirm.selectedChartIndex)
        assertFalse(cseConfirm.isSingleSection)
        assertNull(cseConfirm.selectedSection)
        assertFalse(cseConfirm.canProceed)

        // Switch back to EE, confirm without picking any section chip, and verify Review gets the exact EE slots.
        vm.selectChart(eeChart.index)
        vm.confirmSectionAndExtract()

        val eeReview = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review
        assertTrue(eeReview.isOfflinePdf)
        assertEquals(29, eeReview.slots.size)
        val labs = eeReview.slots.filter { it.componentType == ComponentType.LAB }
        assertEquals(4, labs.size)
        assertTrue(labs.all { it.endTimeMinutes - it.startTimeMinutes == 120 })
        assertTrue(eeReview.slots.all { it.provenance?.page == 5 })
        assertEquals(
            setOf("AMN13250", "CSN13101", "ECN13401", "EEN13101", "EEN13102", "EEN13250", "HSN13602"),
            eeReview.subjects.map { it.code }.toSet(),
        )
    }

    @Test
    fun columnTimeOverrideAndBulkConfidenceToggle_recomputeReviewAnalyzerLive() = runTest {
        seedSemester()

        val session = sessionStore.create(
            sources = listOf(PersistedScanSource("content://sample/chart.pdf", "application/pdf")),
        )
        // Seed a review session directly in store with two slots (col1 09:00-10:00 and col2 10:00-11:00)
        // plus one RED known-type slot (excluded) and one RED unknown-type slot (excluded).
        sessionStore.save(
            session.copy(
                pipelinePhase = io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase.REVIEW,
                sourceMode = io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode.PDF_VECTOR,
                reviewState = io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState(
                    subjects = listOf(
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft(
                            draftId = "s1",
                            code = "CS301",
                            name = "Operating Systems",
                            colorArgb = 0xFF111215L,
                        ),
                    ),
                    slots = listOf(
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft(
                            draftId = "slot1",
                            subjectDraftId = "s1",
                            subjectName = "Operating Systems",
                            componentType = "LECTURE",
                            dayOfWeek = 1,
                            startTimeMinutes = 540,
                            endTimeMinutes = 600,
                            confidence = "GREEN",
                            provenance = io.github.ksvxydv.bunkmath.data.scan.session.PersistedProvenance(
                                page = 1,
                                cellRef = "Mon/col1",
                                bbox = io.github.ksvxydv.bunkmath.data.scan.session.PersistedBBox(0.1f, 0.2f, 0.2f, 0.3f),
                            ),
                            isIncluded = true,
                        ),
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft(
                            draftId = "slot2",
                            subjectDraftId = "s1",
                            subjectName = "Operating Systems",
                            componentType = "LECTURE",
                            dayOfWeek = 1,
                            startTimeMinutes = 600,
                            endTimeMinutes = 660,
                            confidence = "AMBER",
                            flags = listOf("FUSED_TOKEN"),
                            provenance = io.github.ksvxydv.bunkmath.data.scan.session.PersistedProvenance(
                                page = 1,
                                cellRef = "Mon/col2",
                            ),
                            isIncluded = true,
                        ),
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft(
                            draftId = "slotRedKnown",
                            subjectDraftId = "s1",
                            subjectName = "Operating Systems",
                            componentType = "TUTORIAL",
                            dayOfWeek = 2,
                            startTimeMinutes = 660,
                            endTimeMinutes = 720,
                            confidence = "RED",
                            flags = listOf("LEGEND_MISMATCH"),
                            isIncluded = false,
                        ),
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft(
                            draftId = "slotRedUnknown",
                            subjectDraftId = "s1",
                            subjectName = "Operating Systems",
                            componentType = null,
                            rawComponentType = "X",
                            dayOfWeek = 3,
                            startTimeMinutes = 720,
                            endTimeMinutes = 780,
                            confidence = "RED",
                            flags = listOf("UNKNOWN_COMPONENT_TYPE"),
                            isIncluded = false,
                        ),
                    ),
                    columns = listOf(
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedColumnModel(
                            index = 1,
                            kind = "SLOT",
                            startTime = "09:00",
                            endTime = "10:00",
                            startTimeMinutes = 540,
                            endTimeMinutes = 600,
                            x0 = 100.0,
                            x1 = 160.0,
                            headerText = "09:00-10:00",
                        ),
                        io.github.ksvxydv.bunkmath.data.scan.session.PersistedColumnModel(
                            index = 2,
                            kind = "SLOT",
                            startTime = "10:00",
                            endTime = "11:00",
                            startTimeMinutes = 600,
                            endTimeMinutes = 660,
                            x0 = 160.0,
                            x1 = 220.0,
                            headerText = "10:00-11:00",
                        ),
                    ),
                ),
            ),
        )

        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )

        vm.uiState.awaitPhase { it.activeSemester != null }
        // Remap col2 to 09:30-10:30 -> creates overlap with slot1 immediately!
        assertTrue(vm.applyColumnTimeOverrides(mapOf(2 to (570 to 630))))
        val overlapped = vm.uiState.value.phase as TimetableImportPhase.Review
        assertNotNull(overlapped.slots.first { it.draftId == "slot1" }.overlapWarning)
        assertNotNull(overlapped.slots.first { it.draftId == "slot2" }.overlapWarning)

        // Bulk exclude AMBER -> clears overlap immediately
        vm.bulkSetConfidenceIncluded(Confidence.AMBER, false)
        val cleared = vm.uiState.value.phase as TimetableImportPhase.Review
        assertFalse(cleared.slots.first { it.draftId == "slot2" }.isIncluded)
        assertNull(cleared.slots.first { it.draftId == "slot1" }.overlapWarning)

        // Bulk include RED -> enables known-type RED slot, never forces unknown-type slot ON
        vm.bulkSetConfidenceIncluded(Confidence.RED, true)
        val afterRedBulk = vm.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(afterRedBulk.slots.first { it.draftId == "slotRedKnown" }.isIncluded)
        assertFalse(afterRedBulk.slots.first { it.draftId == "slotRedUnknown" }.isIncluded)
    }

    @Test
    fun reviewAndErrorUi_zeroSelectionCopyMatrixToggleLabWeightAndErrorButtons() {
        var labToggleSelected: Int? = null
        var columnTimesApplied: Map<Int, Pair<Int, Int>>? = null
        var savedUnits: Int? = null

        val reviewState = TimetableImportUiState(
            todayEpochDay = today,
            phase = TimetableImportPhase.Review(
                subjects = listOf(
                    ImportedSubjectDraft(
                        draftId = "s1",
                        code = "CS301",
                        name = "Operating Systems",
                        instructorName = null,
                        colorArgb = 0xFF111215L,
                        matchStatus = SubjectMatchStatus.MatchedExisting("existing-1"),
                        isIncluded = false,
                    ),
                ),
                slots = listOf(
                    ImportedSlotDraft(
                        draftId = "slot1",
                        subjectDraftId = "s1",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LAB,
                        units = 1,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 660,
                        roomNumber = "Lab-1",
                        confidence = Confidence.AMBER,
                        flags = setOf(ScanFlag.FUSED_TOKEN),
                        provenance = Provenance(
                            page = 1,
                            cellRef = "Mon/col1",
                            bbox = NormalizedBBox(0.1f, 0.2f, 0.3f, 0.4f),
                        ),
                        isIncluded = false,
                    ),
                ),
                warnings = emptyList(),
                columns = listOf(
                    ColumnModel(
                        index = 1,
                        kind = ColumnKind.SLOT,
                        startTime = "09:00",
                        endTime = "10:00",
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        x0 = 0.0,
                        x1 = 60.0,
                        headerText = "09:00-10:00",
                        warnings = listOf(ScanWarning(ScanFlag.HEADER_GAP, "Gap in col1", Confidence.AMBER, "col1")),
                    ),
                ),
                headerWarnings = listOf(ScanWarning(ScanFlag.HEADER_GAP, "Gap in col1", Confidence.AMBER, "col1")),
                isOfflinePdf = true,
            ),
        )

        var mode by mutableStateOf("review")
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                if (mode == "review") {
                    TimetableImportContent(
                        uiState = reviewState,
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
                        onDefaultLabUnitsChange = { labToggleSelected = it },
                        onApplyColumnTimeOverrides = { columnTimesApplied = it },
                        onConfirmImport = {},
                        onImportCompleted = {},
                        onUpdateSlot = { _, _, _, _, _, _, _, units -> savedUnits = units },
                    )
                } else {
                    TimetableImportContent(
                        uiState = TimetableImportUiState(
                            todayEpochDay = today,
                            phase = TimetableImportPhase.Error("Network timeout", canRetry = true),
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
        }

        // Disabled import CTA never says "Import 0 Classes"
        composeRule.onNodeWithTag("import_confirm_button").assertIsNotEnabled()
        composeRule.onNodeWithText("Select classes to import").assertIsDisplayed()

        // 1-tap Lab weight toggle 2x
        composeRule.onNodeWithTag("lab_weight_toggle_2x").performClick()
        assertEquals(2, labToggleSelected)

        // Toggle to Matrix preview
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Matrix"))
        composeRule.onNodeWithText("Matrix").performClick()
        composeRule.onNodeWithTag("import_matrix_preview").assertIsDisplayed()

        // Open Column Times editor & apply edit
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Fix Times"))
        composeRule.onNodeWithTag("open_column_times_button").performClick()
        composeRule.onNodeWithTag("col_start_1").performTextClearance()
        composeRule.onNodeWithTag("col_start_1").performTextInput("08:00")
        composeRule.onNodeWithTag("save_column_times_button").performScrollTo().performClick()
        assertEquals(mapOf(1 to (480 to 600)), columnTimesApplied)

        // Open EditDraftSlotSheet and select Weightage 3
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("List"))
        composeRule.onNodeWithText("List").performClick()
        composeRule.onNodeWithTag("import_review_list").performScrollToNode(hasText("Lab-1"))
        composeRule.onNodeWithTag("slot_row_slot1").performClick()
        composeRule.onNodeWithTag("draft_slot_weightage_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_class_button").performScrollTo().performClick()
        assertEquals(3, savedUnits)

        // Switch to Error view and verify distinct Retry Scan vs Pick Different File buttons
        mode = "error"
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Retry Scan").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithText("Pick Different File").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun labWeightToggle_updatesPdfScannedMergedLabsPersistsToRoomPreservesOverridesAndSurvivesRestore() = runTest {
        seedSemester()
        settingsPreferences.setDefaultLabUnits(2)

        val sourceFixture = locateMnnitPdf()
        val pdfFile = File(sessionDir, "timetable_pdf_lab_weight.pdf").also { sourceFixture.copyTo(it, overwrite = true) }
        val pdfBoxSource = PdfBoxGeometrySource(ApplicationProvider.getApplicationContext<Application>())
        val extraction = pdfBoxSource.extract(pdfFile.inputStream().buffered())
        assertTrue(extraction is PdfExtractionResult.Success)
        val doc = (extraction as PdfExtractionResult.Success).document
        val routing = PdfPageClassifier.classifyDocument(doc)

        val pdfPreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.StreamedPdf(
                    tempFilePath = pdfFile.absolutePath,
                    sizeBytes = pdfFile.length(),
                    pageCount = doc.pageCount,
                    documentGeometry = doc,
                    routingDecision = routing,
                )

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.PdfReady(
                    MediaPrepResult.StreamedPdf(
                        tempFilePath = pdfFile.absolutePath,
                        sizeBytes = pdfFile.length(),
                        pageCount = doc.pageCount,
                        documentGeometry = doc,
                        routingDecision = routing,
                    ),
                )
        }

        val session = sessionStore.create(
            sources = listOf(PersistedScanSource(Uri.fromFile(pdfFile).toString(), "application/pdf")),
        )
        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = pdfPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = pdfBoxSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )

        val confirm = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.ConfirmSection }
            .phase as TimetableImportPhase.ConfirmSection
        vm.selectSection(confirm.sections.first { it.code == "CSA" })
        vm.confirmSectionAndExtract()

        val initialReview = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.Review }
            .phase as TimetableImportPhase.Review
        assertEquals(2, initialReview.defaultLabUnits)
        val initialLabs = initialReview.slots.filter { it.componentType == ComponentType.LAB }
        assertEquals(2, initialLabs.size)
        assertTrue("Initial labs should start at 2x", initialLabs.all { it.units == 2 })
        assertTrue("Parser-derived labs must NOT carry explicit override", initialLabs.none { it.hasExplicitUnitsOverride })

        // Toggle 2x -> 1x and verify Review UI + process-death restore
        vm.updateDefaultLabUnits(1)
        val afterToggle1x = vm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(1, afterToggle1x.defaultLabUnits)
        assertTrue(
            "All PDF-scanned merged labs must switch to units=1 on 1x toggle",
            afterToggle1x.slots.filter { it.componentType == ComponentType.LAB }.all { it.units == 1 },
        )

        // Simulate process death / recreate() before import
        val restoredVm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
        restoredVm.uiState.awaitPhase { it.activeSemester != null }
        val restored1x = restoredVm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(1, restored1x.defaultLabUnits)
        assertTrue(restored1x.slots.filter { it.componentType == ComponentType.LAB }.all { it.units == 1 })

        // Manual override on first lab (3x) survives subsequent 1x <-> 2x global toggles
        val firstLabId = restored1x.slots.first { it.componentType == ComponentType.LAB }.draftId
        val secondLabId = restored1x.slots.last { it.componentType == ComponentType.LAB }.draftId
        restoredVm.updateSlotUnits(firstLabId, 3)
        restoredVm.updateDefaultLabUnits(2)
        val afterToggle2x = restoredVm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(3, afterToggle2x.slots.first { it.draftId == firstLabId }.units)
        assertEquals(2, afterToggle2x.slots.first { it.draftId == secondLabId }.units)

        restoredVm.updateDefaultLabUnits(1)
        val afterToggleBack1x = restoredVm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals(3, afterToggleBack1x.slots.first { it.draftId == firstLabId }.units)
        assertEquals(1, afterToggleBack1x.slots.first { it.draftId == secondLabId }.units)

        // Import into in-memory Room and assert persisted SQLite units match (3 for overridden, 1 for default)
        restoredVm.confirmImport()
        restoredVm.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }
        val persistedLabs = repository.getActiveSlots("sem-p6")
            .filter { it.componentType == ComponentType.LAB }
            .sortedBy { it.dayOfWeek }
        assertEquals(2, persistedLabs.size)
        val subjectCodes = repository.getSubjects("sem-p6").associate { it.id to it.code }
        val csn13250 = persistedLabs.single { subjectCodes[it.subjectId] == "CSN13250" }
        val csn13400 = persistedLabs.single { subjectCodes[it.subjectId] == "CSN13400" }
        assertEquals("Overridden lab should persist units=3", 3, csn13250.units)
        assertEquals("Non-overridden lab should persist units=1", 1, csn13400.units)
    }

    @Test
    fun labWeightToggle_pdfAndImagePathsAgreeAndImport2xAfter1xToggle() = runTest {
        seedSemester()
        settingsPreferences.setDefaultLabUnits(1)

        val sourceFixture = locateMnnitPdf()
        val pdfFile = File(sessionDir, "timetable_pdf_lab_weight_2x.pdf").also { sourceFixture.copyTo(it, overwrite = true) }
        val pdfBoxSource = PdfBoxGeometrySource(ApplicationProvider.getApplicationContext<Application>())
        val extraction = pdfBoxSource.extract(pdfFile.inputStream().buffered())
        val doc = (extraction as PdfExtractionResult.Success).document
        val routing = PdfPageClassifier.classifyDocument(doc)

        // Both PDF and image/OCR pipelines assemble via DeterministicTimetableParser -> SlotAssembler.
        val vectorRouting = routing as io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision.OfflineVector
        val chart = io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
            .parseCharts(vectorRouting.pages, selectedSection = "CSA", defaultLabUnits = 2)
            .first()
        val pdfMapped = io.github.ksvxydv.bunkmath.domain.TimetableImportMapper.map(
            extracted = chart.scanResult,
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
            defaultLabUnits = 2,
        )
        val imageLikeMapped = io.github.ksvxydv.bunkmath.domain.TimetableImportMapper.map(
            extracted = chart.scanResult.copy(
                metadata = chart.scanResult.metadata.copy(sourceKind = "image_ocr"),
            ),
            existingSubjects = emptyList(),
            existingSlots = emptyList(),
            defaultLabUnits = 2,
        )
        assertEquals(
            pdfMapped.slots.filter { it.componentType == ComponentType.LAB }.map { it.units to it.hasExplicitUnitsOverride },
            imageLikeMapped.slots.filter { it.componentType == ComponentType.LAB }.map { it.units to it.hasExplicitUnitsOverride },
        )
        assertTrue(pdfMapped.slots.filter { it.componentType == ComponentType.LAB }.none { it.hasExplicitUnitsOverride })

        val pdfPreprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.StreamedPdf(pdfFile.absolutePath, pdfFile.length(), doc.pageCount, doc, routing)

            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.PdfReady(
                    MediaPrepResult.StreamedPdf(pdfFile.absolutePath, pdfFile.length(), doc.pageCount, doc, routing),
                )
        }
        val session = sessionStore.create(
            sources = listOf(PersistedScanSource(Uri.fromFile(pdfFile).toString(), "application/pdf")),
        )
        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = pdfPreprocessor,
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = pdfBoxSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
        val confirm = vm.uiState.awaitPhase { it.phase is TimetableImportPhase.ConfirmSection }
            .phase as TimetableImportPhase.ConfirmSection
        vm.selectSection(confirm.sections.first { it.code == "CSA" })
        vm.confirmSectionAndExtract()
        vm.uiState.awaitPhase { it.phase is TimetableImportPhase.Review }

        // Toggle 1x -> 2x and import into SQLite
        vm.updateDefaultLabUnits(2)
        vm.confirmImport()
        vm.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }

        val persistedLabs = repository.getActiveSlots("sem-p6").filter { it.componentType == ComponentType.LAB }
        assertEquals(2, persistedLabs.size)
        assertTrue("All labs must persist units=2 after 1x->2x toggle", persistedLabs.all { it.units == 2 })
    }

    @Test
    fun explicitBackExit_deletesSessionJsonAndTempFilesWhileProcessDeathPreservesThem() = runTest {
        seedSemester()
        val appContext = ApplicationProvider.getApplicationContext<Application>()
        val capturesDir = File(
            appContext.cacheDir,
            io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor.CAPTURES_DIR_NAME,
        ).apply { mkdirs() }
        val tempPdf = File(capturesDir, "timetable_pdf_f024.pdf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val tempCapture = File(capturesDir, "capture_f024.jpg").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
        try {
            val captureUri = Uri.fromFile(tempCapture)
            val session = sessionStore.create(
                sources = listOf(
                    PersistedScanSource(captureUri.toString(), "image/jpeg"),
                    PersistedScanSource(Uri.fromFile(tempPdf).toString(), "application/pdf"),
                ),
            ).copy(
                sourceMode = ScanSessionSourceMode.PDF_VECTOR,
                pdfTempFilePath = tempPdf.absolutePath,
                pipelinePhase = PersistedSessionPhase.REVIEW,
                completedScansCount = 1,
                reviewState = PersistedReviewState(
                    subjects = listOf(
                        PersistedSubjectDraft(
                            draftId = "subj_1",
                            code = "CS301",
                            name = "Operating Systems",
                            instructorName = null,
                            colorArgb = 0xFF111215L,
                            matchedExistingId = null,
                            isIncluded = true,
                        ),
                    ),
                    slots = listOf(
                        PersistedSlotDraft(
                            draftId = "slot_1",
                            subjectDraftId = "subj_1",
                            subjectName = "Operating Systems",
                            componentType = ComponentType.LECTURE.name,
                            rawComponentType = "L",
                            units = 1,
                            hasExplicitUnitsOverride = false,
                            dayOfWeek = 1,
                            startTimeMinutes = 540,
                            endTimeMinutes = 600,
                            roomNumber = "LH1",
                            confidence = Confidence.GREEN.name,
                            flags = emptyList(),
                            isIncluded = true,
                        ),
                    ),
                    warnings = emptyList(),
                    defaultLabUnits = 1,
                ),
            )
            sessionStore.save(session)
            val sessionFile = File(sessionDir, "${session.sessionId}.json")
            assertTrue(sessionFile.isFile)
            assertTrue(tempPdf.isFile)
            assertTrue(tempCapture.isFile)

            val preprocessor = io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor(
                appContext,
                unusedPdfSource,
            )

            // Process death / recreate() without explicit exit must preserve session & temp files with 0 duplicate scans.
            val vm1 = TimetableImportViewModel(
                repository = repository,
                mediaPreprocessor = preprocessor,
                scannerClient = failNetworkScanner(),
                pdfGeometrySource = unusedPdfSource,
                scanSessionStore = sessionStore,
                settingsPreferences = settingsPreferences,
                dateProvider = dateProvider,
                savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
            )
            vm1.uiState.awaitPhase { it.activeSemester != null }
            assertEquals(1, sessionStore.load(session.sessionId)?.completedScansCount)
            assertTrue("Session JSON must survive recreate/process death", sessionFile.isFile)
            assertTrue("Temp PDF must survive recreate/process death", tempPdf.isFile)
            assertTrue("Temp capture must survive recreate/process death", tempCapture.isFile)

            val vm2 = TimetableImportViewModel(
                repository = repository,
                mediaPreprocessor = preprocessor,
                scannerClient = failNetworkScanner(),
                pdfGeometrySource = unusedPdfSource,
                scanSessionStore = sessionStore,
                settingsPreferences = settingsPreferences,
                dateProvider = dateProvider,
                savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
            )
            vm2.uiState.awaitPhase { it.activeSemester != null }
            assertEquals(1, sessionStore.load(session.sessionId)?.completedScansCount)

            // System Back on TimetableImportContent MUST invoke onCancelScan (deleting session JSON & temp files).
            var navigatedBack = false
            val currentUiState = vm2.uiState.value
            lateinit var backDispatcher: androidx.activity.OnBackPressedDispatcher
            composeRule.setContent {
                backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                BunkMathTheme(darkTheme = false) {
                    TimetableImportContent(
                        uiState = currentUiState,
                        onCancelScan = {
                            vm2.cancelScan()
                            navigatedBack = true
                        },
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
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                backDispatcher.onBackPressed()
            }
            composeRule.waitForIdle()

            assertTrue("System Back must trigger exit callback", navigatedBack)
            assertFalse("Session JSON must be deleted on explicit exit", sessionFile.exists())
            assertFalse("Temp PDF must be deleted on explicit exit", tempPdf.exists())
            // AndroidMediaPreprocessor.cleanupTempCapture dispatches asynchronously on Dispatchers.IO.
            withContext(Dispatchers.Default) {
                withTimeout(2_000L) {
                    while (tempCapture.exists()) {
                        kotlinx.coroutines.delay(10L)
                    }
                }
            }
            assertFalse("Temp capture must be deleted on explicit exit", tempCapture.exists())
        } finally {
            tempPdf.delete()
            tempCapture.delete()
        }
    }

    @Test
    fun cleanupStale_usesSevenDayRetentionForSessionsAndCaptures() = runTest {
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        assertEquals(sevenDaysMs, ScanSessionStore.STALE_SESSION_MAX_AGE_MS)

        val oldSession = File(sessionDir, "old_sess_1234.json").apply { writeText("{}") }
        val recentSession = File(sessionDir, "new_sess_1234.json").apply { writeText("{}") }
        val now = System.currentTimeMillis()
        oldSession.setLastModified(now - sevenDaysMs - 60_000L)
        recentSession.setLastModified(now - (2L * 24L * 60L * 60L * 1000L))

        sessionStore.cleanupStale()
        assertFalse("Sessions older than 7 days must be pruned", oldSession.exists())
        assertTrue("Sessions newer than 7 days must be kept", recentSession.exists())

        val appContext = ApplicationProvider.getApplicationContext<Application>()
        val capturesDir = File(
            appContext.cacheDir,
            io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor.CAPTURES_DIR_NAME,
        ).apply { mkdirs() }
        val oldCapture = File(capturesDir, "old_cap.pdf").apply { writeBytes(byteArrayOf(1)) }
        val recentCapture = File(capturesDir, "recent_cap.pdf").apply { writeBytes(byteArrayOf(2)) }
        try {
            oldCapture.setLastModified(now - sevenDaysMs - 60_000L)
            recentCapture.setLastModified(now - (2L * 24L * 60L * 60L * 1000L))

            io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor.cleanupStaleTempCaptures(
                context = appContext,
                nowMillis = now,
            )
            assertFalse("Captures older than 7 days must be pruned", oldCapture.exists())
            assertTrue("Captures newer than 7 days must be kept", recentCapture.exists())
        } finally {
            oldCapture.delete()
            recentCapture.delete()
        }
    }

    @Test
    fun confirmImport_readsTodayEpochDayDynamicallyAfterMidnightAdvance() = runTest {
        seedSemester()
        val day1 = today
        val day2 = today + 4L
        var currentDay = day1
        val advancingDateProvider = object : DateProvider {
            override fun todayEpochDay(): Long = currentDay
        }

        val session = sessionStore.create(
            sources = listOf(PersistedScanSource("content://sample/f018.pdf", "application/pdf")),
        ).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pipelinePhase = PersistedSessionPhase.REVIEW,
            reviewState = PersistedReviewState(
                subjects = listOf(
                    PersistedSubjectDraft(
                        draftId = "subj_1",
                        code = "CS301",
                        name = "Operating Systems",
                        instructorName = null,
                        colorArgb = 0xFF111215L,
                        matchedExistingId = null,
                        isIncluded = true,
                    ),
                ),
                slots = listOf(
                    PersistedSlotDraft(
                        draftId = "slot_1",
                        subjectDraftId = "subj_1",
                        subjectName = "Operating Systems",
                        componentType = ComponentType.LECTURE.name,
                        rawComponentType = "L",
                        units = 1,
                        hasExplicitUnitsOverride = false,
                        dayOfWeek = 1,
                        startTimeMinutes = 540,
                        endTimeMinutes = 600,
                        roomNumber = "LH1",
                        confidence = Confidence.GREEN.name,
                        flags = emptyList(),
                        isIncluded = true,
                    ),
                ),
                warnings = emptyList(),
                defaultLabUnits = 1,
                effectiveFromStart = false,
            ),
        )
        sessionStore.save(session)

        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = noOpPreprocessor(),
            scannerClient = failNetworkScanner(),
            pdfGeometrySource = unusedPdfSource,
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = advancingDateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
        vm.uiState.awaitPhase { it.activeSemester != null }
        assertEquals(day1, vm.uiState.value.todayEpochDay)

        // Advance clock across days between scan/review and commit.
        currentDay = day2
        vm.confirmImport()
        vm.uiState.awaitPhase { (it.phase as? TimetableImportPhase.Review)?.importConfirmed == true }

        val imported = repository.getActiveSlots("sem-p6")
        assertEquals(1, imported.size)
        assertEquals(
            "Commit-time effectiveFromEpochDay must use live date ($day2), not init snapshot ($day1)",
            day2,
            imported.single().effectiveFromEpochDay,
        )
        assertEquals(day2, vm.uiState.value.todayEpochDay)
    }

    @Test
    fun scanErrorView_rendersSourceAwareGuidanceForPdfVsImage() {
        var isPdf by mutableStateOf(true)
        composeRule.setContent {
            BunkMathTheme(darkTheme = false) {
                TimetableImportContent(
                    uiState = TimetableImportUiState(
                        todayEpochDay = today,
                        phase = if (isPdf) {
                            TimetableImportPhase.Error(
                                message = "Could not find a readable timetable in this PDF.",
                                canRetry = false,
                                isPdfSource = true,
                            )
                        } else {
                            TimetableImportPhase.Error(
                                message = "Image contrast is too low or washed out. Please improve lighting and retake.",
                                canRetry = true,
                                isPdfSource = false,
                            )
                        },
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

        // PDF error state: shows PDF-specific hint (valid / password-free / non-empty timetable PDF), NO lighting/glare copy.
        composeRule.onNodeWithTag("error_source_hint").assertIsDisplayed()
        composeRule.onNodeWithText("valid", substring = true, ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithText("lighting", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("glare", substring = true, ignoreCase = true).assertDoesNotExist()

        // Image error state: keeps photo-clarity guidance.
        isPdf = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_source_hint")
            .assertIsDisplayed()
            .assert(hasText("lighting", substring = true, ignoreCase = true))
    }

    private fun noOpPreprocessor(): TimetableMediaPreprocessor = object : TimetableMediaPreprocessor {
        override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
            MediaPrepResult.Error("unused")

        override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
            MediaPrepListResult.Error("unused")
    }

    private fun locateMnnitPdf(): File {
        val candidates = listOf(
            File("src/test/resources/fixtures/mnnit/mnnit_odd_2026_27.pdf"),
            File("app/src/test/resources/fixtures/mnnit/mnnit_odd_2026_27.pdf"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate mnnit_odd_2026_27.pdf from ${File(".").absolutePath}")
    }
}
