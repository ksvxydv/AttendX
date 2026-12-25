package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepResult
import io.github.ksvxydv.bunkmath.data.ai.PreparedImageFile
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
import io.github.ksvxydv.bunkmath.data.scan.image.LocalImageRasterizer
import io.github.ksvxydv.bunkmath.data.scan.session.InMemoryScanSessionStore
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.scan.geometry.ExtractedPdfPage
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfDocumentGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageKind
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageMetadata
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrResult
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrSource
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageQualityRejectionReason
import io.github.ksvxydv.bunkmath.scan.image.FixtureImageLoader
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathRoutes
import io.github.ksvxydv.bunkmath.ui.timetable.ScanProgressStep
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportPhase
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class Phase7ImageViewModelTest {

    private val testDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
    private lateinit var db: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var settingsPreferences: SettingsPreferences
    private val dateProvider = object : DateProvider {
        override fun todayEpochDay(): Long = 20_010L
    }

    @Before
    fun setup() = runTest(testDispatcher) {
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
                override fun nowMillis(): Long = 100_000L
            },
        )
        repository.upsertSemester(
            Semester(
                id = "sem_test",
                name = "Odd 2026",
                startDateEpochDay = 20_000L,
                endDateEpochDay = 20_120L,
                isActive = true,
            ),
        )
        settingsPreferences = SettingsPreferences(context)
        settingsPreferences.setDefaultLabUnits(1)
    }

    @After
    fun teardown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun startScan_rejectsBlurryImageWithQualityGateMessageAndEmitsStages() = runTest(testDispatcher) {
        val blurry = FixtureImageLoader.boxBlur(FixtureImageLoader.makeSyntheticGrid(), radius = 6, passes = 3)
        val sessionStore = InMemoryScanSessionStore()
        val session = sessionStore.create(emptyList(), sessionId = "scan_blur_test")
        var ocrCalls = 0
        val ocrSource = object : CellOcrSource {
            override suspend fun recognizeCrop(
                crop: GrayscaleImage,
                upscaleFactor: Int,
                paddingPx: Int,
            ): CellOcrResult {
                ocrCalls++
                return CellOcrResult(emptyList(), "")
            }
        }
        val rasterizer = object : LocalImageRasterizer {
            override fun decodeImageFile(path: String): GrayscaleImage = blurry
            override fun renderPdfPage(pdfPath: String, pageIndex: Int, dpi: Int): GrayscaleImage = blurry
        }
        val preprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.Error("unused")
            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.ImagesReady(
                    listOf(PreparedImageFile("content://img/1", "/tmp/fake.png", blurry.width, blurry.height, "image/png")),
                )
        }
        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = preprocessor,
            scannerClient = failingRemoteClient(),
            pdfGeometrySource = unusedPdfSource(),
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
            cellOcrSource = ocrSource,
            imageRasterizer = rasterizer,
        )

        val observedStages = mutableListOf<ScanProgressStep?>()
        val collector = launch { vm.stageFlow.collect { observedStages.add(it) } }

        vm.startScan(listOf(Uri.parse("content://img/1")), listOf("image/png"), existingSessionId = session.sessionId)
        val finalState = kotlinx.coroutines.withContext(Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000L) {
                vm.uiState.first { it.phase !is TimetableImportPhase.Scanning }
            }
        }
        collector.cancel()

        assertEquals("Quality gate must block OCR calls on blurry image", 0, ocrCalls)
        val phase = finalState.phase
        assertTrue("Expected Error phase, got $phase", phase is TimetableImportPhase.Error)
        assertEquals(
            ImageQualityRejectionReason.TOO_BLURRY.userMessage,
            (phase as TimetableImportPhase.Error).message,
        )
        assertTrue(
            "Expected CHECKING_QUALITY stage to be emitted, got $observedStages",
            ScanProgressStep.CHECKING_QUALITY in observedStages,
        )
    }

    @Test
    fun startScan_routesPdfImageFallbackThrough200DpiRasterizerAndOnDeviceOcr() = runTest(testDispatcher) {
        val blurry = FixtureImageLoader.boxBlur(FixtureImageLoader.makeSyntheticGrid(), radius = 6, passes = 3)
        val sessionStore = InMemoryScanSessionStore()
        val session = sessionStore.create(emptyList(), sessionId = "scan_pdf_fb_test")
        var renderedDpi = -1
        var renderedPageIndex = -1
        val rasterizer = object : LocalImageRasterizer {
            override fun decodeImageFile(path: String): GrayscaleImage? = null
            override fun renderPdfPage(pdfPath: String, pageIndex: Int, dpi: Int): GrayscaleImage {
                renderedPageIndex = pageIndex
                renderedDpi = dpi
                return blurry
            }
        }
        val dummyPage = ExtractedPdfPage(
            geometry = PageGeometry(1, 612.0, 792.0, emptyList(), emptyList()),
            metadata = PdfPageMetadata(
                pageNumber = 1,
                width = 612.0,
                height = 792.0,
                rotationDegrees = 0,
                totalCharCount = 0,
                visibleCharCount = 0,
                invisibleCharCount = 0,
                garbledCharCount = 0,
                imageCoverageRatio = 0.95,
                imageCount = 1,
                segmentCount = 0,
            ),
        )
        val pdfDoc = PdfDocumentGeometry(1, listOf(dummyPage))
        val routing = PdfRoutingDecision.ImageFallback(
            imagePageIndices = listOf(0),
            classifications = emptyList(),
            reason = "Scanned image page",
        )
        val preprocessor = object : TimetableMediaPreprocessor {
            override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                MediaPrepResult.Error("unused")
            override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                MediaPrepListResult.PdfReady(
                    MediaPrepResult.StreamedPdf(
                        tempFilePath = "/tmp/scanned.pdf",
                        sizeBytes = 1024L,
                        pageCount = 1,
                        documentGeometry = pdfDoc,
                        routingDecision = routing,
                    ),
                )
        }
        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = preprocessor,
            scannerClient = failingRemoteClient(),
            pdfGeometrySource = unusedPdfSource(),
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
            cellOcrSource = object : CellOcrSource {
                override suspend fun recognizeCrop(crop: GrayscaleImage, upscaleFactor: Int, paddingPx: Int): CellOcrResult =
                    CellOcrResult(emptyList(), "")
            },
            imageRasterizer = rasterizer,
        )

        vm.startScan(listOf(Uri.parse("content://docs/scanned.pdf")), listOf("application/pdf"), existingSessionId = session.sessionId)
        val finalState = kotlinx.coroutines.withContext(Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(10_000L) {
                vm.uiState.first { it.phase !is TimetableImportPhase.Scanning }
            }
        }

        assertEquals("Expected PdfRoutingDecision.ImageFallback to render page 0", 0, renderedPageIndex)
        assertEquals("Expected 200 dpi rendering", 200, renderedDpi)
        val phase = finalState.phase
        assertTrue("Expected Error from PDF fallback quality gate, got $phase", phase is TimetableImportPhase.Error)
        val errorMessage = (phase as TimetableImportPhase.Error).message
        assertFalse(
            "PDF error copy must NOT suggest photo lighting/retake/glare: $errorMessage",
            errorMessage.contains("lighting", ignoreCase = true) ||
                errorMessage.contains("glare", ignoreCase = true) ||
                errorMessage.contains("retake", ignoreCase = true),
        )
        assertTrue(
            "PDF error copy should mention valid timetable PDF: $errorMessage",
            errorMessage.contains("PDF", ignoreCase = true),
        )
    }

    @Test
    fun scanWithAiVision_withManualEdits_promptsAndPreservesDraftOnCancel() = runTest(testDispatcher) {
        val sessionStore = InMemoryScanSessionStore()
        val session = sessionStore.create(emptyList(), sessionId = "scan_draft_guard")
        val existingReview = io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState(
            subjects = listOf(
                io.github.ksvxydv.bunkmath.data.scan.session.PersistedSubjectDraft(
                    draftId = "sub_1",
                    name = "Original Subject",
                    code = "CS101",
                    colorArgb = 0xFF111215,
                ),
            ),
            slots = listOf(
                io.github.ksvxydv.bunkmath.data.scan.session.PersistedSlotDraft(
                    draftId = "slot_1",
                    subjectDraftId = "sub_1",
                    subjectName = "Original Subject",
                    componentType = "LECTURE",
                    rawComponentType = "L",
                    units = 1,
                    dayOfWeek = 1,
                    startTimeMinutes = 540,
                    endTimeMinutes = 600,
                ),
            ),
        )
        sessionStore.save(
            session.copy(
                pipelinePhase = io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase.REVIEW,
                reviewState = existingReview,
                pdfTempFilePath = "/tmp/fake.pdf",
                pdfPageCount = 3,
            ),
        )

        val vm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = object : TimetableMediaPreprocessor {
                override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                    MediaPrepResult.Error("unused")
                override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                    MediaPrepListResult.Error("unused")
            },
            scannerClient = failingRemoteClient(),
            pdfGeometrySource = unusedPdfSource(),
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )

        val initial = vm.uiState.first { it.phase is TimetableImportPhase.Review }
        assertTrue(initial.phase is TimetableImportPhase.Review)

        // User makes a manual edit to the subject name.
        vm.updateSubjectDetails("sub_1", "Renamed Manually", "CS101")
        val edited = vm.uiState.value.phase as TimetableImportPhase.Review
        assertEquals("Renamed Manually", edited.subjects.single().name)
        assertTrue(edited.hasManualEdits)

        // Attempting AI Vision scan must prompt instead of calling Worker or wiping edits.
        vm.scanWithAiVision()
        val prompted = vm.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(prompted.pendingAiVisionOverwriteConfirmation)
        assertFalse(prompted.isScanningWithAiVision)
        assertEquals("Renamed Manually", prompted.subjects.single().name)

        // Cancelling keeps manual edits intact.
        vm.dismissAiVisionOverwriteConfirmation()
        val afterCancel = vm.uiState.value.phase as TimetableImportPhase.Review
        assertFalse(afterCancel.pendingAiVisionOverwriteConfirmation)
        assertEquals("Renamed Manually", afterCancel.subjects.single().name)

        // Recreating the ViewModel from the persisted scan session must retain hasManualEdits.
        val restoredVm = TimetableImportViewModel(
            repository = repository,
            mediaPreprocessor = object : TimetableMediaPreprocessor {
                override suspend fun prepare(uriString: String, explicitMimeType: String?): MediaPrepResult =
                    MediaPrepResult.Error("unused")
                override suspend fun prepareAll(inputs: List<Pair<Uri, String?>>): MediaPrepListResult =
                    MediaPrepListResult.Error("unused")
            },
            scannerClient = failingRemoteClient(),
            pdfGeometrySource = unusedPdfSource(),
            scanSessionStore = sessionStore,
            settingsPreferences = settingsPreferences,
            dateProvider = dateProvider,
            savedStateHandle = SavedStateHandle(mapOf(BunkMathRoutes.ARG_SESSION_ID to session.sessionId)),
        )
        val restored = restoredVm.uiState.first { it.phase is TimetableImportPhase.Review }.phase as TimetableImportPhase.Review
        assertTrue("hasManualEdits must persist across session restore", restored.hasManualEdits)
        restoredVm.scanWithAiVision()
        val restoredPrompt = restoredVm.uiState.value.phase as TimetableImportPhase.Review
        assertTrue(restoredPrompt.pendingAiVisionOverwriteConfirmation)
    }

    private fun failingRemoteClient(): ScannerClient = object : ScannerClient {
        override suspend fun repairCells(
            cells: List<CellRepairInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome = error("Remote Worker must NOT be called in Phase 7 on-device image path!")

        override suspend fun transcribeCrops(
            crops: List<CropTranscribeInput>,
            vocabulary: RepairVocabulary,
        ): RepairOutcome = error("Remote Worker must NOT be called in Phase 7 on-device image path!")
    }

    private fun unusedPdfSource(): PdfGeometrySource = object : PdfGeometrySource {
        override suspend fun extract(inputStream: InputStream, maxPages: Int, maxBytes: Long): PdfExtractionResult =
            error("unused")
    }
}
