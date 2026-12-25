package io.github.ksvxydv.bunkmath.ui.timetable

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.bunkmath.data.ai.MediaPrepListResult
import io.github.ksvxydv.bunkmath.data.ai.PreparedImageFile
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.scan.image.LocalImageRasterizer
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedChartSummary
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedColumnTimeOverride
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedConfirmState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedReviewState
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedScanSource
import io.github.ksvxydv.bunkmath.data.scan.session.PersistedSessionPhase
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSession
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionSourceMode
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionStore
import io.github.ksvxydv.bunkmath.data.scan.session.toDomain
import io.github.ksvxydv.bunkmath.data.scan.session.toPersisted
import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableOutcome
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.FullImageParseInput
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.QuotaScope
import io.github.ksvxydv.bunkmath.domain.scan.RepairConfidencePolicy
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.RepairVocabulary
import io.github.ksvxydv.bunkmath.domain.scan.ReviewAnalyzer
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.ScannerError
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits
import io.github.ksvxydv.bunkmath.domain.scan.engine.AiTimetableValidator
import io.github.ksvxydv.bunkmath.domain.scan.engine.ChartParseResult
import io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PageGeometry
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfExtractionResult
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfPageClassifier
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfRoutingDecision
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrResult
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrSource
import io.github.ksvxydv.bunkmath.domain.scan.image.ColorImage
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImagePipelineResult
import io.github.ksvxydv.bunkmath.domain.scan.image.ImagePipelineStage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageTimetablePipeline
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathRoutes
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/** Real pipeline progress steps emitted across offline PDF and on-device image scan flows. */
enum class ScanProgressStep(
    val defaultLabel: String,
    val isPdfStage: Boolean = false,
    val isImageStage: Boolean = false,
) {
    OPENING_PDF("Opening PDF...", isPdfStage = true),
    EXTRACTING_GEOMETRY("Extracting geometry...", isPdfStage = true),
    DETECTING_GRID("Detecting grid & lunch...", isPdfStage = true),
    PARSING_CLASSES("Parsing classes & legend...", isPdfStage = true),
    CHECKING_CONFLICTS("Checking conflicts...", isPdfStage = true),
    CHECKING_QUALITY("Checking image quality...", isImageStage = true),
    DETECTING_IMAGE_GRID("Detecting table grid...", isImageStage = true),
    READING_CELLS("Reading cells on-device...", isImageStage = true),
    VALIDATING_TIMETABLE("Validating timetable...", isImageStage = true),
    PREPARING("Preparing chart..."),
    DETECTING("Detecting sections & layout..."),
    READING("Reading timetable classes..."),
    ORGANIZING("Organizing subjects & slots...");

    fun labelFor(activeSectionLabel: String?): String = when {
        this == READING && !activeSectionLabel.isNullOrBlank() -> "Reading $activeSectionLabel classes..."
        this == PARSING_CLASSES && !activeSectionLabel.isNullOrBlank() -> "Parsing $activeSectionLabel classes & legend..."
        else -> defaultLabel
    }
}

/** UI summary for one chart discovered inside a multi-chart vector PDF. */
data class ChartOption(
    val index: Int,
    val title: String,
    val pdfPages: List<Int>,
    val isSingleSection: Boolean,
    val sections: List<DetectedSection>,
    val columns: List<ColumnModel>,
    val headerWarnings: List<ScanWarning> = emptyList(),
    val usedRulelessFallback: Boolean = false,
)

/** UI phases for [TimetableImportScreen]. */
sealed interface TimetableImportPhase {
    data class Scanning(
        val step: ScanProgressStep,
        val activeSectionLabel: String? = null,
    ) : TimetableImportPhase

    data class ConfirmSection(
        val chartTitle: String,
        val isSingleSection: Boolean,
        val sections: List<DetectedSection>,
        val selectedSection: DetectedSection? = null,
        val selectedBatch: String? = null,
        val customFilter: String = "",
        val pageCount: Int = 1,
        val availableCharts: List<ChartOption> = emptyList(),
        val selectedChartIndex: Int = 0,
        val isOfflinePdf: Boolean = false,
    ) : TimetableImportPhase {
        val canProceed: Boolean
            get() = isSingleSection || selectedSection != null || customFilter.trim().isNotEmpty()
    }

    data class Error(
        val message: String,
        val canRetry: Boolean = true,
        val isPdfSource: Boolean = false,
        val canScanWithAiVision: Boolean = false,
        val isScanningWithAiVision: Boolean = false,
    ) : TimetableImportPhase

    data class Review(
        val subjects: List<ImportedSubjectDraft>,
        val slots: List<ImportedSlotDraft>,
        val warnings: List<String>,
        val structuredWarnings: List<ScanWarning> = emptyList(),
        val baseWarnings: List<ScanWarning> = emptyList(),
        val defaultLabUnits: Int = 1,
        val effectiveFromStart: Boolean = false,
        val isImporting: Boolean = false,
        val importConfirmed: Boolean = false,
        val importError: String? = null,
        val columns: List<ColumnModel> = emptyList(),
        val headerWarnings: List<ScanWarning> = emptyList(),
        val columnOverrides: Map<Int, Pair<Int, Int>> = emptyMap(),
        val sourcePdfPath: String? = null,
        val selectedChartIndex: Int = 0,
        val selectedChartTitle: String = "",
        val selectedSectionLabel: String? = null,
        val isOfflinePdf: Boolean = false,
        val isRepairing: Boolean = false,
        val repairErrorMessage: String? = null,
        val repairRetryAfterSec: Int? = null,
        val repairErrorIsDailyQuota: Boolean = false,
        val repairDegradedModel: String? = null,
        val repairedCellsCount: Int = 0,
        val canScanWithAiVision: Boolean = false,
        val isScanningWithAiVision: Boolean = false,
        val hasManualEdits: Boolean = false,
        val pendingAiVisionOverwriteConfirmation: Boolean = false,
        val aiVisionScopeNotice: String? = null,
    ) : TimetableImportPhase {
        val newSubjectsCount: Int
            get() = subjects.count {
                it.isIncluded &&
                    it.name.trim().isNotEmpty() &&
                    it.matchStatus is SubjectMatchStatus.NewSubject
            }

        val includedSlotsCount: Int
            get() {
                val includedSubjectIds = subjects
                    .filter { it.isIncluded && it.name.trim().isNotEmpty() }
                    .mapTo(HashSet()) { it.draftId }
                return slots.count {
                    it.isIncluded &&
                        it.componentType != null &&
                        it.subjectDraftId in includedSubjectIds
                }
            }

        val greenCount: Int
            get() = slots.count { it.confidence == Confidence.GREEN }

        val amberCount: Int
            get() = slots.count { it.confidence == Confidence.AMBER }

        val redCount: Int
            get() = slots.count { it.confidence == Confidence.RED }

        val hasHeaderGapWarning: Boolean
            get() = headerWarnings.any {
                it.flag == ScanFlag.HEADER_GAP || it.flag == ScanFlag.HEADER_TIME_ANOMALY
            } || columns.any { col ->
                col.warnings.any { w -> w.flag == ScanFlag.HEADER_GAP || w.flag == ScanFlag.HEADER_TIME_ANOMALY }
            }

        val canImport: Boolean
            get() = !isImporting && !importConfirmed && (newSubjectsCount > 0 || includedSlotsCount > 0)
    }
}

/** Full UI state for the Timetable Scanner & Review flow. */
data class TimetableImportUiState(
    val activeSemester: Semester? = null,
    val todayEpochDay: Long = 0L,
    val phase: TimetableImportPhase = TimetableImportPhase.Scanning(ScanProgressStep.OPENING_PDF),
    val sessionId: String? = null,
)

/**
 * Coordinates persistent [ScanSession] restore/save, on-device offline vector PDF parsing
 * (`PdfBoxGeometrySource -> PdfPageClassifier -> DeterministicTimetableParser -> TimetableImportMapper`),
 * the existing image fallback flow, live [ReviewAnalyzer] recomputation, column-time overrides,
 * lab weightage toggling, and atomic Room import.
 */
@HiltViewModel
class TimetableImportViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    private val mediaPreprocessor: TimetableMediaPreprocessor,
    private val scannerClient: ScannerClient,
    private val pdfGeometrySource: PdfGeometrySource,
    private val scanSessionStore: ScanSessionStore,
    private val settingsPreferences: SettingsPreferences,
    private val dateProvider: DateProvider,
    private val savedStateHandle: SavedStateHandle,
    private val cellOcrSource: CellOcrSource = NoOpCellOcrSource,
    private val imageRasterizer: LocalImageRasterizer = NoOpImageRasterizer,
) : ViewModel() {

    private fun currentTodayEpochDay(): Long = dateProvider.todayEpochDay()

    private val _uiState = MutableStateFlow(
        TimetableImportUiState(todayEpochDay = currentTodayEpochDay()),
    )
    val uiState: StateFlow<TimetableImportUiState> = _uiState.asStateFlow()

    private val _stageFlow = MutableStateFlow<ScanProgressStep?>(null)
    val stageFlow: StateFlow<ScanProgressStep?> = _stageFlow.asStateFlow()

    private var scanJob: Job? = null
    private var repairJob: Job? = null
    private var importJob: Job? = null
    private var activeSession: ScanSession? = null
    private var lastInputs: List<Pair<Uri, String?>> = emptyList()
    private var cachedVectorPages: List<PageGeometry>? = null
    private var cachedParsedCharts: List<ChartParseResult>? = null
    private var cachedPreparedImagePaths: List<String> = emptyList()
    private var cachedImageExtraWarnings: List<ScanWarning> = emptyList()
    private var cachedImageRedSlots: List<io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot> = emptyList()
    private var cachedRedCropInputs: List<CropTranscribeInput> = emptyList()
    private var lastFilterHint: String = ""
    private var lastActiveSectionLabel: String? = null
    private var cachedExistingSubjects: List<Subject> = emptyList()
    private var cachedExistingSlots: List<TimetableSlot> = emptyList()
    private var hasExplicitlyResetOrCompleted: Boolean = false

    init {
        val routeSessionId = savedStateHandle.get<String>(BunkMathRoutes.ARG_SESSION_ID)
        restoreOrFailFromRoute(routeSessionId)
    }

    private fun restoreOrFailFromRoute(routeSessionId: String?) {
        if (routeSessionId == null) {
            setErrorState(
                message = "Scan session is missing. Please select a timetable file to begin.",
                canRetry = false,
                persist = false,
            )
            return
        }
        if (!ScanSessionStore.isValidSessionId(routeSessionId)) {
            setErrorState(
                message = "Scan session link is invalid or malformed. Please select your timetable file again.",
                canRetry = false,
                persist = false,
            )
            return
        }

        val loaded = scanSessionStore.load(routeSessionId)
        if (loaded == null) {
            setErrorState(
                message = "This scan session could not be restored or has expired. Please select your timetable file again.",
                canRetry = false,
                persist = false,
            )
            return
        }

        activeSession = loaded
        lastInputs = loaded.sources.mapNotNull { src ->
            runCatching { Uri.parse(src.uri) }.getOrNull()?.let { it to src.mimeType }
        }
        _uiState.update { it.copy(sessionId = loaded.sessionId) }

        when (loaded.pipelinePhase) {
            PersistedSessionPhase.REVIEW -> restoreReviewSession(loaded)
            PersistedSessionPhase.CONFIRM_SECTION -> restoreConfirmSession(loaded)
            PersistedSessionPhase.ERROR -> {
                _stageFlow.value = null
                _uiState.update {
                    it.copy(
                        phase = TimetableImportPhase.Error(
                            message = loaded.errorMessage ?: "Could not read timetable.",
                            canRetry = loaded.errorCanRetry && lastInputs.isNotEmpty(),
                            isPdfSource = isActiveSourcePdf(),
                        ),
                    )
                }
                loadSemesterContextAsync()
            }
            PersistedSessionPhase.INIT -> {
                if (lastInputs.isNotEmpty()) {
                    startScan(
                        uris = lastInputs.map { it.first },
                        mimeTypes = lastInputs.map { it.second },
                        existingSessionId = loaded.sessionId,
                    )
                } else {
                    setErrorState(
                        message = "No source files were found in this scan session. Please select a file again.",
                        canRetry = false,
                        persist = true,
                    )
                }
            }
        }
    }

    private fun restoreReviewSession(session: ScanSession) {
        val persisted = session.reviewState
        if (persisted == null) {
            setErrorState(
                message = "Saved review data is incomplete. Please select your timetable file again.",
                canRetry = false,
                persist = true,
            )
            return
        }
        val columns = persisted.columns.map { it.toDomain() }
        val headerWarnings = persisted.headerWarnings.map { it.toDomain() }
        val overrides = persisted.columnOverrides.mapNotNull { (k, v) ->
            k.toIntOrNull()?.let { colIdx -> colIdx to (v.startTimeMinutes to v.endTimeMinutes) }
        }.toMap()

        _stageFlow.value = null
        _uiState.update {
            it.copy(
                sessionId = session.sessionId,
                phase = TimetableImportPhase.Review(
                    subjects = persisted.subjects.map { s -> s.toDomain() },
                    slots = persisted.slots.map { s -> s.toDomain() },
                    warnings = persisted.warnings,
                    structuredWarnings = persisted.structuredWarnings.map { w -> w.toDomain() },
                    baseWarnings = persisted.baseWarnings.map { w -> w.toDomain() },
                    defaultLabUnits = TimetableImportMapper.sanitizeDefaultLabUnits(persisted.defaultLabUnits),
                    effectiveFromStart = persisted.effectiveFromStart,
                    importConfirmed = persisted.importConfirmed,
                    columns = columns,
                    headerWarnings = headerWarnings,
                    columnOverrides = overrides,
                    sourcePdfPath = session.pdfTempFilePath,
                    selectedChartIndex = persisted.selectedChartIndex,
                    selectedChartTitle = persisted.selectedChartTitle,
                    selectedSectionLabel = persisted.selectedSectionLabel,
                    isOfflinePdf = session.sourceMode == ScanSessionSourceMode.PDF_VECTOR ||
                        session.sourceMode == ScanSessionSourceMode.IMAGE_ON_DEVICE,
                    repairErrorMessage = persisted.repairErrorMessage,
                    repairRetryAfterSec = persisted.repairRetryAfterSec,
                    repairErrorIsDailyQuota = persisted.repairErrorIsDailyQuota,
                    repairDegradedModel = persisted.repairDegradedModel,
                    repairedCellsCount = persisted.repairedCellsCount,
                    hasManualEdits = persisted.hasManualEdits,
                ),
            )
        }
        loadSemesterContextAsync()
    }

    private fun restoreConfirmSession(session: ScanSession) {
        val confirm = session.confirmState
        if (confirm == null) {
            setErrorState(
                message = "Saved section selection data is incomplete. Please select your file again.",
                canRetry = false,
                persist = true,
            )
            return
        }
        val charts = confirm.availableCharts.ifEmpty { session.charts }.map { it.toChartOption() }
        _stageFlow.value = null
        _uiState.update {
            it.copy(
                sessionId = session.sessionId,
                phase = TimetableImportPhase.ConfirmSection(
                    chartTitle = confirm.chartTitle,
                    isSingleSection = confirm.isSingleSection,
                    sections = confirm.sections.map { s -> s.toDomain() },
                    selectedSection = confirm.selectedSection?.toDomain(),
                    selectedBatch = confirm.selectedBatch,
                    customFilter = confirm.customFilter,
                    pageCount = confirm.pageCount,
                    availableCharts = charts,
                    selectedChartIndex = confirm.selectedChartIndex,
                    isOfflinePdf = session.sourceMode == ScanSessionSourceMode.PDF_VECTOR ||
                        session.sourceMode == ScanSessionSourceMode.IMAGE_ON_DEVICE,
                ),
            )
        }
        loadSemesterContextAsync()
    }

    private fun loadSemesterContextAsync() {
        viewModelScope.launch {
            val semester = repository.getActiveSemester()
            if (semester != null) {
                cachedExistingSubjects = repository.getSubjects(semester.id)
                cachedExistingSlots = repository.getActiveSlots(semester.id)
                _uiState.update { it.copy(activeSemester = semester) }
            }
        }
    }

    fun startScan(
        uris: List<Uri>,
        mimeTypes: List<String?> = emptyList(),
        existingSessionId: String? = null,
    ) {
        if (uris.isEmpty()) return

        val nextUriStrings = uris.mapTo(HashSet()) { it.toString() }
        val replacedCaptures = lastInputs
            .map { it.first.toString() }
            .filter { it !in nextUriStrings }
        if (replacedCaptures.isNotEmpty()) {
            mediaPreprocessor.cleanupTempCaptures(replacedCaptures)
        }

        // Delete any old cached PDF file when replacing sources with a brand-new scan.
        if (existingSessionId == null) {
            deletePdfTempFile(activeSession?.pdfTempFilePath)
        }

        val inputs = uris.mapIndexed { index, uri ->
            uri to mimeTypes.getOrNull(index)?.takeIf { it.isNotBlank() }
        }
        val persistedSources = inputs.map { (uri, mime) ->
            PersistedScanSource(uri = uri.toString(), mimeType = mime)
        }

        val session = if (existingSessionId != null && activeSession?.sessionId == existingSessionId) {
            activeSession!!.copy(
                sources = persistedSources,
                pipelinePhase = PersistedSessionPhase.INIT,
                errorMessage = null,
            ).also { scanSessionStore.save(it) }
        } else {
            val fresh = scanSessionStore.create(sources = persistedSources)
            savedStateHandle[BunkMathRoutes.ARG_SESSION_ID] = fresh.sessionId
            fresh
        }
        activeSession = session
        lastInputs = inputs
        repairJob?.cancel()
        cachedVectorPages = null
        cachedParsedCharts = null
        deletePreparedImageFiles()
        cachedImageExtraWarnings = emptyList()
        cachedImageRedSlots = emptyList()
        cachedRedCropInputs = emptyList()
        lastFilterHint = ""
        lastActiveSectionLabel = null
        hasExplicitlyResetOrCompleted = false

        val isLikelyPdf = inputs.size == 1 && (
            inputs.first().second.equals("application/pdf", ignoreCase = true) ||
                inputs.first().first.toString().endsWith(".pdf", ignoreCase = true)
            )
        val initialStep = if (isLikelyPdf) ScanProgressStep.OPENING_PDF else ScanProgressStep.PREPARING

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            emitStage(initialStep)
            _uiState.update { it.copy(sessionId = session.sessionId) }

            val prepResult = mediaPreprocessor.prepareAll(inputs)
            when (prepResult) {
                is MediaPrepListResult.Error -> {
                    cleanupAllTrackedCaptures()
                    setErrorState(
                        message = prepResult.message,
                        canRetry = false,
                        persist = true,
                    )
                }

                is MediaPrepListResult.PdfReady -> {
                    val pdf = prepResult.pdf
                    activeSession = activeSession?.copy(
                        pdfTempFilePath = pdf.tempFilePath,
                        pdfPageCount = pdf.pageCount,
                    )
                    when (val routing = pdf.routingDecision) {
                        is PdfRoutingDecision.OfflineVector -> {
                            runOfflineVectorDetectPass(
                                tempFilePath = pdf.tempFilePath,
                                pageCount = pdf.pageCount,
                                pages = routing.pages,
                            )
                        }
                        is PdfRoutingDecision.ImageFallback -> {
                            runOnDevicePdfImageFallbackPass(
                                tempFilePath = pdf.tempFilePath,
                                pageCount = pdf.pageCount,
                                routing = routing,
                            )
                        }
                    }
                }

                is MediaPrepListResult.ImagesReady -> {
                    runOnDeviceImagesPass(prepResult.images)
                }

                is MediaPrepListResult.Success -> {
                    cleanupAllTrackedCaptures()
                    setErrorState(
                        message = "Full-file cloud scanning has been removed for privacy and accuracy. Please select a PDF or image to parse on-device.",
                        canRetry = false,
                        persist = true,
                    )
                }
            }
        }
    }

    private suspend fun runOfflineVectorDetectPass(
        tempFilePath: String?,
        pageCount: Int,
        pages: List<PageGeometry>,
    ) {
        val semester = repository.getActiveSemester()
        if (semester == null) {
            cleanupAllTrackedCaptures()
            setErrorState(
                message = "No active semester found. Create or activate a semester before importing a timetable.",
                canRetry = false,
                persist = true,
            )
            return
        }
        _uiState.update { it.copy(activeSemester = semester) }
        cachedExistingSubjects = repository.getSubjects(semester.id)
        cachedExistingSlots = repository.getActiveSlots(semester.id)

        emitStage(ScanProgressStep.DETECTING_GRID)
        val defaultLabUnits = TimetableImportMapper.sanitizeDefaultLabUnits(
            settingsPreferences.getReminderPreferences().defaultLabUnits,
        )

        val parsedCharts = withContext(Dispatchers.Default) {
            DeterministicTimetableParser.parseCharts(
                pages = pages,
                defaultLabUnits = defaultLabUnits,
            )
        }

        if (parsedCharts.isEmpty()) {
            val hasLocalPdf = !tempFilePath.isNullOrBlank()
            setErrorState(
                message = "No timetable chart header grid was found in this PDF. You can try Scan with AI Vision (sends a PNG image of page 1, never the raw PDF) or pick another file.",
                canRetry = false,
                persist = true,
                isPdfSource = true,
                canScanWithAiVision = hasLocalPdf,
            )
            return
        }

        emitStage(ScanProgressStep.PARSING_CLASSES)
        cachedVectorPages = pages
        cachedParsedCharts = parsedCharts

        val chartOptions = parsedCharts.mapIndexed { index, chart ->
            buildChartOption(index = index, chart = chart)
        }
        val firstChart = chartOptions.first()
        val effectiveSingle = firstChart.sections.size <= 1 || firstChart.isSingleSection
        val preselectedSection = if (effectiveSingle) firstChart.sections.firstOrNull() else null

        val confirmPhase = TimetableImportPhase.ConfirmSection(
            chartTitle = firstChart.title,
            isSingleSection = effectiveSingle,
            sections = firstChart.sections,
            selectedSection = preselectedSection,
            selectedBatch = null,
            customFilter = "",
            pageCount = pageCount,
            availableCharts = chartOptions,
            selectedChartIndex = 0,
            isOfflinePdf = true,
        )

        val updatedSession = (activeSession ?: return).copy(
            sourceMode = ScanSessionSourceMode.PDF_VECTOR,
            pdfTempFilePath = tempFilePath,
            pdfPageCount = pageCount,
            pipelinePhase = PersistedSessionPhase.CONFIRM_SECTION,
            errorMessage = null,
            errorCanRetry = false,
            charts = chartOptions.map { it.toPersisted() },
            selectedChartIndex = 0,
            confirmState = confirmPhase.toPersisted(),
            selectedLabWeightage = defaultLabUnits,
        )
        activeSession = updatedSession
        scanSessionStore.save(updatedSession)

        _stageFlow.value = null
        _uiState.update { it.copy(phase = confirmPhase) }
    }

    private suspend fun runOnDeviceImagesPass(images: List<PreparedImageFile>) {
        cachedPreparedImagePaths = images.map { it.tempFilePath }
        val loadedPages = withContext(Dispatchers.Default) {
            images.mapIndexedNotNull { idx, img ->
                val color = imageRasterizer.decodeColorImageFile(img.tempFilePath)
                val gray = color?.toGrayscale() ?: imageRasterizer.decodeImageFile(img.tempFilePath)
                gray?.let { Triple(idx + 1, it, color) }
            }
        }
        if (loadedPages.isEmpty()) {
            deletePreparedImageFiles()
            cleanupAllTrackedCaptures()
            setErrorState(
                message = "Could not decode the selected timetable image(s).",
                canRetry = false,
                persist = true,
            )
            return
        }
        runOnDeviceGrayscalePagesPass(
            grayscalePages = loadedPages.map { it.first to it.second },
            colorPagesByNum = loadedPages.mapNotNull { (num, _, color) -> color?.let { num to it } }.toMap(),
            sourcePdfTempPath = null,
            sourcePageCount = images.size,
        )
    }

    private suspend fun runOnDevicePdfImageFallbackPass(
        tempFilePath: String?,
        pageCount: Int,
        routing: PdfRoutingDecision.ImageFallback,
    ) {
        if (tempFilePath.isNullOrBlank()) {
            setErrorState(
                message = "Could not access the scanned PDF for on-device OCR.",
                canRetry = false,
                persist = true,
            )
            return
        }
        emitStage(ScanProgressStep.CHECKING_QUALITY)
        val targetIndices = routing.imagePageIndices.ifEmpty { (0 until pageCount).toList() }
        val renderedPages = withContext(Dispatchers.Default) {
            targetIndices.mapNotNull { pageIdx ->
                imageRasterizer.renderPdfPage(
                    pdfPath = tempFilePath,
                    pageIndex = pageIdx,
                    dpi = LocalImageRasterizer.DEFAULT_PDF_RENDER_DPI,
                )?.let { (pageIdx + 1) to it }
            }
        }
        if (renderedPages.isEmpty()) {
            deletePdfTempFile(tempFilePath)
            activeSession = activeSession?.copy(pdfTempFilePath = null)
            setErrorState(
                message = "Could not render pages from this scanned PDF (${routing.reason}).",
                canRetry = false,
                persist = true,
            )
            return
        }
        runOnDeviceGrayscalePagesPass(
            grayscalePages = renderedPages,
            sourcePdfTempPath = tempFilePath,
            sourcePageCount = pageCount,
        )
    }

    private suspend fun runOnDeviceGrayscalePagesPass(
        grayscalePages: List<Pair<Int, GrayscaleImage>>,
        sourcePdfTempPath: String?,
        sourcePageCount: Int,
        colorPagesByNum: Map<Int, ColorImage> = emptyMap(),
    ) {
        val semester = repository.getActiveSemester()
        if (semester == null) {
            deletePreparedImageFiles()
            cleanupAllTrackedCaptures()
            setErrorState(
                message = "No active semester found. Create or activate a semester before importing a timetable.",
                canRetry = false,
                persist = true,
            )
            return
        }
        _uiState.update { it.copy(activeSemester = semester) }
        cachedExistingSubjects = repository.getSubjects(semester.id)
        cachedExistingSlots = repository.getActiveSlots(semester.id)

        val defaultLabUnits = TimetableImportMapper.sanitizeDefaultLabUnits(
            settingsPreferences.getReminderPreferences().defaultLabUnits,
        )

        val successfulGeometries = mutableListOf<PageGeometry>()
        val collectedCharts = mutableListOf<ChartParseResult>()
        val collectedWarnings = mutableListOf<ScanWarning>()
        val collectedRedSlots = mutableListOf<io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot>()
        var firstRejection: String? = null

        val isPdfSource = sourcePdfTempPath != null || isActiveSourcePdf()
        for ((pageNum, gray) in grayscalePages) {
            val result = withContext(Dispatchers.Default) {
                ImageTimetablePipeline.process(
                    image = gray,
                    ocrSource = cellOcrSource,
                    pageNumber = pageNum,
                    defaultLabUnits = defaultLabUnits,
                    colorImage = colorPagesByNum[pageNum],
                    onStage = { stage ->
                        val step = when (stage) {
                            ImagePipelineStage.CHECKING_QUALITY -> ScanProgressStep.CHECKING_QUALITY
                            ImagePipelineStage.DETECTING_GRID -> ScanProgressStep.DETECTING_IMAGE_GRID
                            ImagePipelineStage.READING_CELLS -> ScanProgressStep.READING_CELLS
                            ImagePipelineStage.VALIDATING_TIMETABLE -> ScanProgressStep.VALIDATING_TIMETABLE
                        }
                        emitStage(step)
                    },
                )
            }
            when (result) {
                is ImagePipelineResult.QualityRejected -> {
                    if (firstRejection == null) {
                        firstRejection = if (isPdfSource) {
                            "Could not find a readable timetable in this PDF. Make sure it is a valid, non-empty, password-free timetable PDF."
                        } else {
                            result.report.primaryMessage
                                ?: "Image quality is too low to read reliably. Please retake or pick a clearer image."
                        }
                    }
                }
                is ImagePipelineResult.GridNotFound -> {
                    if (firstRejection == null) {
                        firstRejection = if (isPdfSource) {
                            "No timetable table grid was detected in this PDF. Make sure it is a valid, non-empty, password-free timetable PDF."
                        } else {
                            result.grid.warnings.firstOrNull()?.message
                                ?: "Could not detect a timetable grid in this image. Please crop closer to the table and ensure borders are visible."
                        }
                    }
                }
                is ImagePipelineResult.Success -> {
                    successfulGeometries.add(result.pageGeometry)
                    collectedCharts.add(result.chart)
                    collectedWarnings.addAll(result.scanResult.warnings)
                    collectedRedSlots.addAll(
                        result.scanResult.slots.filter {
                            it.confidence == Confidence.RED && it.componentType == null
                        },
                    )
                }
            }
        }

        if (collectedCharts.isEmpty()) {
            val hasAiVisionSource = cachedPreparedImagePaths.isNotEmpty() || !sourcePdfTempPath.isNullOrBlank()
            setErrorState(
                message = firstRejection ?: if (isPdfSource) {
                    "Could not find a readable timetable in this PDF. Make sure it is a valid, non-empty, password-free timetable PDF."
                } else {
                    "Could not read a timetable grid from the selected image(s)."
                },
                canRetry = true,
                persist = true,
                isPdfSource = isPdfSource,
                canScanWithAiVision = hasAiVisionSource,
            )
            return
        }

        cachedVectorPages = successfulGeometries
        cachedParsedCharts = collectedCharts
        cachedImageExtraWarnings = collectedWarnings.distinctBy { Triple(it.flag, it.cellRef, it.message) }
        cachedImageRedSlots = collectedRedSlots

        val chartOptions = collectedCharts.mapIndexed { index, chart ->
            buildChartOption(index = index, chart = chart)
        }
        val firstChart = chartOptions.first()
        val effectiveSingle = firstChart.sections.size <= 1 || firstChart.isSingleSection
        val preselectedSection = if (effectiveSingle) firstChart.sections.firstOrNull() else null

        val confirmPhase = TimetableImportPhase.ConfirmSection(
            chartTitle = firstChart.title,
            isSingleSection = effectiveSingle,
            sections = firstChart.sections,
            selectedSection = preselectedSection,
            selectedBatch = null,
            customFilter = "",
            pageCount = sourcePageCount,
            availableCharts = chartOptions,
            selectedChartIndex = 0,
            isOfflinePdf = true,
        )

        val updatedSession = (activeSession ?: return).copy(
            sourceMode = ScanSessionSourceMode.IMAGE_ON_DEVICE,
            pdfTempFilePath = sourcePdfTempPath,
            pdfPageCount = sourcePageCount,
            pipelinePhase = PersistedSessionPhase.CONFIRM_SECTION,
            errorMessage = null,
            errorCanRetry = false,
            charts = chartOptions.map { it.toPersisted() },
            selectedChartIndex = 0,
            confirmState = confirmPhase.toPersisted(),
            selectedLabWeightage = defaultLabUnits,
        )
        activeSession = updatedSession
        scanSessionStore.save(updatedSession)

        _stageFlow.value = null
        _uiState.update { it.copy(phase = confirmPhase) }
    }

    fun selectChart(chartIndex: Int) {
        updateConfirmSection(persist = true) { confirm ->
            val chart = confirm.availableCharts.firstOrNull { it.index == chartIndex }
                ?: return@updateConfirmSection confirm
            val effectiveSingle = chart.sections.size <= 1 || chart.isSingleSection
            val preselected = if (chart.sections.size == 1) chart.sections.first() else null
            confirm.copy(
                chartTitle = chart.title,
                isSingleSection = effectiveSingle,
                sections = chart.sections,
                selectedSection = preselected,
                selectedBatch = null,
                selectedChartIndex = chartIndex,
            )
        }
    }

    fun selectSection(section: DetectedSection) {
        updateConfirmSection(persist = true) { confirm ->
            confirm.copy(
                selectedSection = section,
                selectedBatch = if (confirm.selectedSection == section) confirm.selectedBatch else null,
            )
        }
    }

    fun selectBatch(batch: String) {
        updateConfirmSection(persist = true) { confirm ->
            val nextBatch = if (confirm.selectedBatch == batch) null else batch
            confirm.copy(selectedBatch = nextBatch)
        }
    }

    fun updateCustomFilter(filter: String) {
        updateConfirmSection(persist = true) { confirm ->
            confirm.copy(customFilter = filter)
        }
    }

    fun confirmSectionAndExtract() {
        val confirm = _uiState.value.phase as? TimetableImportPhase.ConfirmSection ?: return
        if (!confirm.canProceed) return

        val sectionDisplay = confirm.selectedSection?.let(::formatSectionDisplay)
        val batchPart = confirm.selectedBatch?.trim()?.takeIf { it.isNotEmpty() }
        val customPart = confirm.customFilter.trim().takeIf { it.isNotEmpty() }

        val filterHint = buildFilterHint(
            sectionDisplay = sectionDisplay,
            batchPart = batchPart,
            customPart = customPart,
        )
        val activeLabel = sectionDisplay ?: customPart

        lastFilterHint = filterHint
        lastActiveSectionLabel = activeLabel

        if (confirm.isOfflinePdf) {
            scanJob?.cancel()
            scanJob = viewModelScope.launch {
                runOfflinePdfExtractPass(confirm, activeLabel)
            }
            return
        }

        setErrorState(
            message = "Legacy cloud extraction has been removed. Please re-select your PDF or image to parse on-device.",
            canRetry = false,
            persist = true,
        )
    }

    private suspend fun runOfflinePdfExtractPass(
        confirm: TimetableImportPhase.ConfirmSection,
        activeSectionLabel: String?,
    ) {
        val semester = _uiState.value.activeSemester ?: repository.getActiveSemester()
        if (semester == null) {
            setErrorState(
                message = "No active semester found. Create or activate a semester before importing a timetable.",
                canRetry = false,
                persist = true,
            )
            return
        }
        _uiState.update { it.copy(activeSemester = semester) }

        val defaultLabUnits = TimetableImportMapper.sanitizeDefaultLabUnits(
            settingsPreferences.getReminderPreferences().defaultLabUnits,
        )

        // Reuse in-memory geometry when still alive; after process death, re-read the local cached PDF offline.
        var pages = cachedVectorPages
        if (pages == null) {
            val pdfPath = activeSession?.pdfTempFilePath
            val pdfFile = pdfPath?.let(::File)?.takeIf { it.isFile }
            if (pdfFile == null) {
                setErrorState(
                    message = "The cached PDF file is no longer available. Please select the PDF again.",
                    canRetry = false,
                    persist = true,
                )
                return
            }
            emitStage(ScanProgressStep.EXTRACTING_GEOMETRY, activeSectionLabel)
            val extraction = withContext(Dispatchers.Default) {
                pdfFile.inputStream().buffered().use { stream ->
                    pdfGeometrySource.extract(stream)
                }
            }
            when (extraction) {
                is PdfExtractionResult.Failure -> {
                    setErrorState(extraction.message, canRetry = false, persist = true)
                    return
                }
                is PdfExtractionResult.Success -> {
                    val routing = PdfPageClassifier.classifyDocument(extraction.document)
                    if (routing !is PdfRoutingDecision.OfflineVector) {
                        setErrorState(
                            message = "Could not re-read vector pages from the cached PDF.",
                            canRetry = false,
                            persist = true,
                        )
                        return
                    }
                    pages = routing.pages
                    cachedVectorPages = pages
                }
            }
        }

        emitStage(ScanProgressStep.PARSING_CLASSES, activeSectionLabel)
        val selectedSectionCode = confirm.selectedSection?.code?.takeIf { it.isNotBlank() }
            ?: confirm.selectedSection?.label?.takeIf { it.isNotBlank() }
            ?: confirm.customFilter.trim().takeIf { it.isNotBlank() }
        val selectedBatchCode = confirm.selectedBatch?.trim()?.takeIf { it.isNotBlank() }

        val parsedCharts = withContext(Dispatchers.Default) {
            DeterministicTimetableParser.parseCharts(
                pages = pages,
                selectedSection = selectedSectionCode,
                selectedBatch = selectedBatchCode,
                defaultLabUnits = defaultLabUnits,
            )
        }

        val targetChart = parsedCharts.getOrNull(confirm.selectedChartIndex)
            ?: parsedCharts.firstOrNull()
        if (targetChart == null) {
            setErrorState(
                message = "The selected chart could not be parsed. Please choose another chart or file.",
                canRetry = false,
                persist = true,
            )
            return
        }

        emitStage(ScanProgressStep.CHECKING_CONFLICTS, activeSectionLabel)
        val existingSubjects = repository.getSubjects(semester.id)
        val existingSlots = repository.getActiveSlots(semester.id)
        cachedExistingSubjects = existingSubjects
        cachedExistingSlots = existingSlots

        val isOnDeviceImage = activeSession?.sourceMode == ScanSessionSourceMode.IMAGE_ON_DEVICE
        val enrichedScanResult = if (isOnDeviceImage) {
            val downgraded = targetChart.scanResult.slots.map { slot ->
                if (cachedImageExtraWarnings.any { it.flag == ScanFlag.OCR_DEGRADED && it.cellRef == null && it.severity == Confidence.AMBER } &&
                    slot.confidence == Confidence.GREEN
                ) {
                    slot.copy(confidence = Confidence.AMBER, flags = slot.flags + ScanFlag.OCR_DEGRADED)
                } else {
                    slot
                }
            }
            targetChart.scanResult.copy(
                slots = downgraded + cachedImageRedSlots,
                warnings = (targetChart.headerWarnings + targetChart.scanResult.warnings + cachedImageExtraWarnings)
                    .distinctBy { Triple(it.flag, it.cellRef, it.message) },
            )
        } else {
            targetChart.scanResult.copy(
                warnings = (targetChart.headerWarnings + targetChart.scanResult.warnings)
                    .distinctBy { it.flag to it.message },
            )
        }

        val plan = withContext(Dispatchers.Default) {
            TimetableImportMapper.map(
                extracted = enrichedScanResult,
                existingSubjects = existingSubjects,
                existingSlots = existingSlots,
                referenceEpochDay = currentTodayEpochDay(),
                defaultLabUnits = defaultLabUnits,
            )
        }

        if (plan.subjects.isEmpty() && plan.slots.isEmpty()) {
            val hintNote = plan.warnings.firstOrNull()?.let { " $it" }.orEmpty()
            setErrorState(
                message = "No subjects or weekly classes were found for the selected section.$hintNote",
                canRetry = false,
                persist = true,
            )
            return
        }

        val reviewPhase = TimetableImportPhase.Review(
            subjects = plan.subjects,
            slots = plan.slots,
            warnings = plan.warnings,
            structuredWarnings = plan.structuredWarnings,
            baseWarnings = plan.structuredWarnings,
            defaultLabUnits = defaultLabUnits,
            effectiveFromStart = false,
            columns = targetChart.columns,
            headerWarnings = targetChart.headerWarnings,
            columnOverrides = emptyMap(),
            sourcePdfPath = activeSession?.pdfTempFilePath,
            selectedChartIndex = confirm.selectedChartIndex,
            selectedChartTitle = confirm.chartTitle,
            selectedSectionLabel = activeSectionLabel,
            isOfflinePdf = true,
            canScanWithAiVision = isOnDeviceImage &&
                (cachedPreparedImagePaths.isNotEmpty() || !activeSession?.pdfTempFilePath.isNullOrBlank()),
        )

        persistReviewState(reviewPhase, incrementScanCount = true)
        _stageFlow.value = null
        _uiState.update { it.copy(phase = reviewPhase) }
    }

    /**
     * Opt-in repair for flagged `RED` slots/crops ONLY.
     *
     * Guardrails:
     * - NEVER sends `GREEN`/`AMBER` slots or PDFs.
     * - NEVER discards on-device slots when the Worker fails (`429` daily/minute, `503`, offline, timeout).
     * - Caps repaired slots at `Confidence.AMBER` with `ScanFlag.DEGRADED_MODEL` whenever `meta.degraded == true`.
     */
    fun repairFlaggedCells() {
        val currentReview = _uiState.value.phase as? TimetableImportPhase.Review ?: return
        if (currentReview.isRepairing || currentReview.importConfirmed) return

        val redSlots = currentReview.slots.filter { it.confidence == Confidence.RED }
        if (redSlots.isEmpty()) return

        repairJob?.cancel()
        updateReview(persist = false) { review ->
            review.copy(
                isRepairing = true,
                repairErrorMessage = null,
                repairRetryAfterSec = null,
                repairErrorIsDailyQuota = false,
            )
        }

        val vocabulary = RepairVocabulary(
            subjects = currentReview.subjects.mapNotNull { s ->
                val label = listOfNotNull(s.code?.takeIf { it.isNotBlank() }, s.name.trim().takeIf { it.isNotBlank() })
                    .joinToString(" ")
                label.takeIf { it.isNotEmpty() }
            },
            sections = listOfNotNull(currentReview.selectedSectionLabel?.takeIf { it.isNotBlank() }),
            instructors = currentReview.slots.mapNotNull { it.instructor?.takeIf { i -> i.isNotBlank() } }.distinct(),
            rooms = currentReview.slots.mapNotNull { it.roomNumber?.takeIf { r -> r.isNotBlank() } }.distinct(),
        )

        val redRefs = redSlots.mapNotNull { it.provenance?.cellRef?.takeIf { r -> r.isNotBlank() } }.toSet()
        val matchingCrops = cachedRedCropInputs.filter { it.cellRef in redRefs }

        repairJob = viewModelScope.launch {
            val outcome = if (matchingCrops.isNotEmpty()) {
                scannerClient.transcribeCrops(crops = matchingCrops, vocabulary = vocabulary)
            } else {
                val cellInputs = redSlots.map { slot ->
                    val cellRef = slot.provenance?.cellRef?.takeIf { it.isNotBlank() } ?: slot.draftId
                    val rawText = slot.provenance?.rawText?.takeIf { it.isNotBlank() }
                        ?: buildString {
                            append(slot.subjectName)
                            slot.rawComponentType?.let { append(" (").append(it).append(")") }
                            slot.roomNumber?.let { append(" ").append(it) }
                        }
                    CellRepairInput(
                        cellRef = cellRef,
                        rawText = rawText,
                        dayOfWeek = slot.dayOfWeek.takeIf { it in 1..7 },
                        startTime = formatMinutesAscii(slot.startTimeMinutes),
                        endTime = formatMinutesAscii(slot.endTimeMinutes),
                        reason = slot.warningMessage,
                    )
                }
                scannerClient.repairCells(cells = cellInputs, vocabulary = vocabulary)
            }

            when (outcome) {
                is RepairOutcome.Failure -> {
                    val err = outcome.error
                    val retryAfter = when (err) {
                        is ScannerError.QuotaExceeded -> err.retryAfterSec
                        is ScannerError.ServiceBusy -> err.retryAfterSec
                        is ScannerError.RateLimited -> err.retryAfterSec
                        else -> null
                    }
                    val isDaily = err is ScannerError.QuotaExceeded && err.scope == QuotaScope.DAY
                    updateReview(reanalyze = false, persist = true) { review ->
                        review.copy(
                            isRepairing = false,
                            repairErrorMessage = err.userMessage(),
                            repairRetryAfterSec = retryAfter,
                            repairErrorIsDailyQuota = isDaily,
                        )
                    }
                }

                is RepairOutcome.Success -> {
                    applyRepairSuccess(
                        results = outcome.results,
                        degraded = outcome.meta.degraded,
                        model = outcome.meta.model,
                    )
                }
            }
        }
    }

    fun dismissRepairError() {
        updateReview(persist = true) { review ->
            review.copy(
                repairErrorMessage = null,
                repairRetryAfterSec = null,
                repairErrorIsDailyQuota = false,
            )
        }
    }

    /**
     * Opt-in Tier-2 full-image AI Vision fallback (`parse-timetable-image`).
     *
     * Guardrails:
     * - NEVER uploads raw PDFs. If the source is a non-standard PDF, rasterizes ONLY page 1
     *   locally to a lossless PNG under `MAX_BODY_BYTES`.
     * - Validates every returned slot deterministically via [AiTimetableValidator] (capped at
     *   `AMBER` / `RED`, never `GREEN`).
     * - On offline / 429 / 401 / 503 / 413 errors, preserves the on-device draft/error intact.
     */
    fun confirmAiVisionOverwrite() {
        _uiState.update { state ->
            val p = state.phase as? TimetableImportPhase.Review ?: return@update state
            state.copy(phase = p.copy(pendingAiVisionOverwriteConfirmation = false))
        }
        scanWithAiVision(confirmOverwrite = true)
    }

    fun dismissAiVisionOverwriteConfirmation() {
        _uiState.update { state ->
            val p = state.phase as? TimetableImportPhase.Review ?: return@update state
            state.copy(phase = p.copy(pendingAiVisionOverwriteConfirmation = false))
        }
    }

    fun scanWithAiVision(confirmOverwrite: Boolean = false) {
        val currentPhase = _uiState.value.phase
        val isFromError = currentPhase is TimetableImportPhase.Error
        val isFromReview = currentPhase is TimetableImportPhase.Review
        if (!isFromError && !isFromReview) return
        if (isFromError && currentPhase.isScanningWithAiVision) return
        if (isFromReview && currentPhase.isScanningWithAiVision) return

        // Guard manual review edits from accidental overwrite by full-image AI Vision.
        if (
            currentPhase is TimetableImportPhase.Review &&
            currentPhase.hasManualEdits &&
            !confirmOverwrite &&
            (currentPhase.subjects.isNotEmpty() || currentPhase.slots.isNotEmpty())
        ) {
            _uiState.update { state ->
                val p = state.phase as? TimetableImportPhase.Review ?: return@update state
                state.copy(phase = p.copy(pendingAiVisionOverwriteConfirmation = true))
            }
            return
        }

        val totalPreparedImages = cachedPreparedImagePaths.size
        val imagePaths = cachedPreparedImagePaths.take(2)
        val pdfPath = activeSession?.pdfTempFilePath?.takeIf { it.isNotBlank() }
        val pdfPagesCount = activeSession?.pdfPageCount ?: 0
        val aiVisionScopeNotice = when {
            totalPreparedImages > 2 ->
                "AI Vision scanned only the first 2 of $totalPreparedImages images."
            imagePaths.isEmpty() && pdfPath != null && pdfPagesCount > 1 ->
                "AI Vision scanned only page 1 of $pdfPagesCount PDF pages (raw PDFs are never uploaded)."
            imagePaths.isEmpty() && pdfPath != null ->
                "AI Vision scanned page 1 of the PDF (raw PDFs are never uploaded)."
            else -> null
        }
        if (imagePaths.isEmpty() && pdfPath == null) {
            if (isFromReview) {
                updateReview(reanalyze = false, persist = false) {
                    it.copy(repairErrorMessage = "Original image is no longer available. Please select the file again.")
                }
            }
            return
        }

        // Mark loading state without dropping existing review draft or error context.
        _uiState.update { state ->
            when (val p = state.phase) {
                is TimetableImportPhase.Error -> state.copy(phase = p.copy(isScanningWithAiVision = true))
                is TimetableImportPhase.Review -> state.copy(
                    phase = p.copy(
                        isScanningWithAiVision = true,
                        repairErrorMessage = null,
                        repairRetryAfterSec = null,
                        repairErrorIsDailyQuota = false,
                    ),
                )
                else -> state
            }
        }

        repairJob?.cancel()
        repairJob = viewModelScope.launch {
            val semester = _uiState.value.activeSemester ?: repository.getActiveSemester()
            if (semester == null) {
                restoreAfterAiVisionFailure(
                    ScannerError.InvalidRequest("No active semester found. Create or activate a semester first."),
                )
                return@launch
            }
            _uiState.update { it.copy(activeSemester = semester) }

            val pngInputs = withContext(Dispatchers.Default) {
                when {
                    imagePaths.isNotEmpty() -> imagePaths.mapNotNull { path ->
                        val bytes = imageRasterizer.encodeImageFileAsLosslessPng(path) ?: return@mapNotNull null
                        FullImageParseInput(
                            mimeType = "image/png",
                            base64Data = Base64.getEncoder().encodeToString(bytes),
                        )
                    }
                    pdfPath != null -> {
                        // Rasterize ONLY page 1 locally to lossless PNG — NEVER upload the PDF itself!
                        val bytes = imageRasterizer.renderPdfPageAsLosslessPng(pdfPath, pageIndex = 0)
                        bytes?.let {
                            listOf(
                                FullImageParseInput(
                                    mimeType = "image/png",
                                    base64Data = Base64.getEncoder().encodeToString(it),
                                    pageHint = "Page 1 of rasterized non-standard PDF",
                                ),
                            )
                        }.orEmpty()
                    }
                    else -> emptyList()
                }
            }

            if (pngInputs.isEmpty()) {
                restoreAfterAiVisionFailure(
                    ScannerError.InvalidRequest("Could not prepare a PNG image within upload size limits."),
                )
                return@launch
            }

            when (val outcome = scannerClient.parseTimetableImage(pngInputs)) {
                is AiTimetableOutcome.Failure -> {
                    restoreAfterAiVisionFailure(outcome.error)
                }
                is AiTimetableOutcome.Success -> {
                    val defaultLabUnits = TimetableImportMapper.sanitizeDefaultLabUnits(
                        settingsPreferences.getReminderPreferences().defaultLabUnits,
                    )
                    val existingSubjects = repository.getSubjects(semester.id)
                    val existingSlots = repository.getActiveSlots(semester.id)
                    cachedExistingSubjects = existingSubjects
                    cachedExistingSlots = existingSlots

                    val validatedScan = withContext(Dispatchers.Default) {
                        AiTimetableValidator.validate(
                            payload = outcome.payload,
                            degraded = outcome.meta.degraded,
                            defaultLabUnits = defaultLabUnits,
                        )
                    }
                    val plan = withContext(Dispatchers.Default) {
                        TimetableImportMapper.map(
                            extracted = validatedScan,
                            existingSubjects = existingSubjects,
                            existingSlots = existingSlots,
                            referenceEpochDay = currentTodayEpochDay(),
                            defaultLabUnits = defaultLabUnits,
                        )
                    }
                    if (plan.subjects.isEmpty() && plan.slots.isEmpty()) {
                        restoreAfterAiVisionFailure(
                            ScannerError.UpstreamFailure("AI Vision did not find any valid class slots in this image."),
                        )
                        return@launch
                    }

                    val reviewPhase = TimetableImportPhase.Review(
                        subjects = plan.subjects,
                        slots = plan.slots,
                        warnings = plan.warnings,
                        structuredWarnings = plan.structuredWarnings,
                        baseWarnings = plan.structuredWarnings,
                        defaultLabUnits = defaultLabUnits,
                        effectiveFromStart = false,
                        columns = validatedScan.cellGrid?.columns.orEmpty(),
                        headerWarnings = validatedScan.cellGrid?.headerWarnings.orEmpty(),
                        columnOverrides = emptyMap(),
                        sourcePdfPath = pdfPath,
                        selectedChartIndex = 0,
                        selectedChartTitle = validatedScan.metadata.chartTitle,
                        selectedSectionLabel = validatedScan.metadata.chartTitle,
                        isOfflinePdf = false,
                        repairDegradedModel = if (outcome.meta.degraded) outcome.meta.model else null,
                        canScanWithAiVision = false,
                        isScanningWithAiVision = false,
                        aiVisionScopeNotice = aiVisionScopeNotice,
                    )
                    persistReviewState(reviewPhase, incrementScanCount = true)
                    _stageFlow.value = null
                    _uiState.update { it.copy(phase = reviewPhase) }
                }
            }
        }
    }

    private fun restoreAfterAiVisionFailure(err: ScannerError) {
        val retryAfter = when (err) {
            is ScannerError.QuotaExceeded -> err.retryAfterSec
            is ScannerError.ServiceBusy -> err.retryAfterSec
            is ScannerError.RateLimited -> err.retryAfterSec
            else -> null
        }
        val isDaily = err is ScannerError.QuotaExceeded && err.scope == QuotaScope.DAY
        _uiState.update { state ->
            when (val p = state.phase) {
                is TimetableImportPhase.Error -> state.copy(
                    phase = p.copy(
                        isScanningWithAiVision = false,
                        message = err.userMessage(),
                        canScanWithAiVision = true,
                    ),
                )
                is TimetableImportPhase.Review -> state.copy(
                    phase = p.copy(
                        isScanningWithAiVision = false,
                        repairErrorMessage = err.userMessage(),
                        repairRetryAfterSec = retryAfter,
                        repairErrorIsDailyQuota = isDaily,
                    ),
                )
                else -> state
            }
        }
    }

    private fun applyRepairSuccess(
        results: List<io.github.ksvxydv.bunkmath.domain.scan.RepairedCellResult>,
        degraded: Boolean,
        model: String,
    ) {
        updateReview(reanalyze = true, persist = true) { review ->
            val resultByRef = results.associateBy { it.cellRef }
            val updatedSubjects = review.subjects.toMutableList()
            val newSlots = ArrayList<ImportedSlotDraft>(review.slots.size)
            var repairedCount = 0

            for (slot in review.slots) {
                if (slot.confidence != Confidence.RED) {
                    // Non-negotiable guardrail: NEVER alter GREEN or AMBER on-device slots!
                    newSlots.add(slot)
                    continue
                }
                val key = slot.provenance?.cellRef?.takeIf { it.isNotBlank() } ?: slot.draftId
                val repair = resultByRef[key]
                if (repair == null || repair.unparseable || repair.slots.isEmpty()) {
                    newSlots.add(slot)
                    continue
                }

                repair.slots.forEachIndexed { idx, candidate ->
                    val subjectDraft = findOrCreateSubjectDraft(
                        subjects = updatedSubjects,
                        code = candidate.subjectCode.ifBlank { null },
                        name = candidate.subjectName,
                        instructor = candidate.instructor.ifBlank { null },
                    )
                    val resolvedDay = candidate.dayOfWeek ?: slot.dayOfWeek
                    val resolvedStart = candidate.startTime?.let { parseStrict24hTimeToMinutes(it, allow2400 = false) }
                        ?: slot.startTimeMinutes
                    val resolvedEnd = candidate.endTime?.let { parseStrict24hTimeToMinutes(it, allow2400 = true) }
                        ?: slot.endTimeMinutes
                    val hasComplete = resolvedDay in 1..7 && resolvedEnd > resolvedStart
                    val (nextConfidence, nextFlags) = RepairConfidencePolicy.resolveConfidenceAndFlags(
                        degraded = degraded,
                        existingFlags = slot.flags - ScanFlag.UNKNOWN_COMPONENT_TYPE,
                        hasCompleteSchedule = hasComplete,
                    )
                    val resolvedUnits = if (candidate.componentType == ComponentType.LAB) {
                        review.defaultLabUnits
                    } else {
                        1
                    }
                    newSlots.add(
                        slot.copy(
                            draftId = if (idx == 0) slot.draftId else "${slot.draftId}_r$idx",
                            subjectDraftId = subjectDraft.draftId,
                            subjectName = subjectDraft.name,
                            componentType = candidate.componentType,
                            rawComponentType = candidate.componentType.name,
                            units = resolvedUnits,
                            dayOfWeek = resolvedDay,
                            startTimeMinutes = resolvedStart,
                            endTimeMinutes = if (resolvedEnd > resolvedStart) resolvedEnd else slot.endTimeMinutes,
                            roomNumber = candidate.room.ifBlank { slot.roomNumber },
                            section = candidate.section.ifBlank { slot.section },
                            batch = candidate.batch.ifBlank { slot.batch },
                            instructor = candidate.instructor.ifBlank { slot.instructor },
                            confidence = nextConfidence,
                            flags = nextFlags,
                            warningMessage = if (degraded) {
                                "Repaired with fallback model ($model) — please verify."
                            } else {
                                null
                            },
                            isIncluded = subjectDraft.isIncluded && hasComplete,
                        ),
                    )
                    repairedCount++
                }
            }

            review.copy(
                subjects = updatedSubjects,
                slots = newSlots.sortedWith(SLOT_SORT_ORDER),
                isRepairing = false,
                repairErrorMessage = null,
                repairRetryAfterSec = null,
                repairErrorIsDailyQuota = false,
                repairDegradedModel = if (degraded && repairedCount > 0) model else review.repairDegradedModel,
                repairedCellsCount = review.repairedCellsCount + repairedCount,
                importError = null,
            )
        }
    }

    private fun findOrCreateSubjectDraft(
        subjects: MutableList<ImportedSubjectDraft>,
        code: String?,
        name: String,
        instructor: String?,
    ): ImportedSubjectDraft {
        val normCode = code?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val normName = name.trim().lowercase(Locale.ROOT)
        val existingDraft = subjects.firstOrNull { draft ->
            (normCode != null && draft.code?.trim()?.lowercase(Locale.ROOT) == normCode) ||
                draft.name.trim().lowercase(Locale.ROOT) == normName
        }
        if (existingDraft != null) return existingDraft

        val matchedExisting = cachedExistingSubjects.firstOrNull { ex ->
            (normCode != null && ex.code?.trim()?.lowercase(Locale.ROOT) == normCode) ||
                ex.name.trim().lowercase(Locale.ROOT) == normName
        }
        val created = ImportedSubjectDraft(
            draftId = "sub_repair_${UUID.randomUUID()}",
            code = code?.trim()?.takeIf { it.isNotEmpty() },
            name = name.trim().ifEmpty { "Untitled Subject" },
            instructorName = instructor?.trim()?.takeIf { it.isNotEmpty() },
            colorArgb = matchedExisting?.colorArgb ?: 0xFF38BDF8L,
            matchStatus = if (matchedExisting != null) {
                SubjectMatchStatus.MatchedExisting(matchedExisting.id)
            } else {
                SubjectMatchStatus.NewSubject
            },
            isIncluded = true,
        )
        subjects.add(created)
        return created
    }

    fun retry() {
        if (lastInputs.isNotEmpty()) {
            startScan(
                uris = lastInputs.map { it.first },
                mimeTypes = lastInputs.map { it.second },
                existingSessionId = activeSession?.sessionId,
            )
        }
    }

    fun cancelScan() {
        hasExplicitlyResetOrCompleted = true
        scanJob?.cancel()
        scanJob = null
        repairJob?.cancel()
        repairJob = null
        cachedVectorPages = null
        cachedParsedCharts = null
        deletePreparedImageFiles()
        cachedImageExtraWarnings = emptyList()
        cachedImageRedSlots = emptyList()
        cachedRedCropInputs = emptyList()
        cleanupAllTrackedCaptures()
        deletePdfTempFile(activeSession?.pdfTempFilePath)
        activeSession?.sessionId?.let { scanSessionStore.delete(it) }
        activeSession = null
    }

    override fun onCleared() {
        super.onCleared()
        // Preserve session JSON and temp PDF file across Activity recreation / process death!
        // Only clean up temp camera captures when the flow was explicitly cancelled or completed.
        if (hasExplicitlyResetOrCompleted) {
            deletePreparedImageFiles()
            cleanupAllTrackedCaptures()
            deletePdfTempFile(activeSession?.pdfTempFilePath)
        }
    }

    private fun deletePreparedImageFiles() {
        val paths = cachedPreparedImagePaths
        cachedPreparedImagePaths = emptyList()
        paths.forEach { path ->
            runCatching {
                val file = File(path)
                if (file.isFile &&
                    file.name.startsWith("timetable_img_") &&
                    file.parentFile?.name == io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor.CAPTURES_DIR_NAME
                ) {
                    file.delete()
                }
            }
        }
    }

    private fun cleanupAllTrackedCaptures() {
        if (lastInputs.isNotEmpty()) {
            mediaPreprocessor.cleanupTempCaptures(lastInputs.map { it.first.toString() })
        }
    }

    private fun deletePdfTempFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.isFile &&
                file.name.startsWith("timetable_pdf_") &&
                file.parentFile?.name == io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor.CAPTURES_DIR_NAME
            ) {
                file.delete()
            }
        }
    }

    fun toggleSubjectIncluded(draftId: String) {
        updateReview(reanalyze = true) { review ->
            var newIncludedState = true
            val updatedSubjects = review.subjects.map { subject ->
                if (subject.draftId == draftId) {
                    newIncludedState = !subject.isIncluded
                    subject.copy(isIncluded = newIncludedState)
                } else {
                    subject
                }
            }
            val updatedSlots = review.slots.map { slot ->
                if (slot.subjectDraftId != draftId) {
                    slot
                } else if (!newIncludedState) {
                    slot.copy(isIncluded = false)
                } else if (!slot.isDuplicateOfExisting && slot.componentType != null && slot.confidence != Confidence.RED) {
                    slot.copy(isIncluded = true)
                } else {
                    slot
                }
            }
            review.copy(
                subjects = updatedSubjects,
                slots = updatedSlots,
                hasManualEdits = true,
                importError = null,
            )
        }
    }

    fun updateSubjectDetails(draftId: String, name: String, code: String) {
        val trimmedName = name.replace(Regex("\\s+"), " ").trimStart()
        val trimmedCode = code.replace(Regex("\\s+"), " ").trimStart().ifEmpty { null }
        updateReview(reanalyze = true) { review ->
            val updatedSubjects = review.subjects.map { subject ->
                if (subject.draftId == draftId) {
                    subject.copy(name = trimmedName, code = trimmedCode)
                } else {
                    subject
                }
            }
            val resolvedName = trimmedName.trim().ifEmpty { "Untitled Subject" }
            val updatedSlots = review.slots.map { slot ->
                if (slot.subjectDraftId == draftId) {
                    slot.copy(subjectName = resolvedName)
                } else {
                    slot
                }
            }
            review.copy(subjects = updatedSubjects, slots = updatedSlots, hasManualEdits = true, importError = null)
        }
    }

    fun toggleSlotIncluded(slotDraftId: String) {
        updateReview(reanalyze = true) { review ->
            val targetSlot = review.slots.firstOrNull { it.draftId == slotDraftId } ?: return@updateReview review
            val owningSubject = review.subjects.firstOrNull { it.draftId == targetSlot.subjectDraftId }
            if (owningSubject == null || !owningSubject.isIncluded) {
                return@updateReview review
            }
            if (!targetSlot.isIncluded && targetSlot.componentType == null) {
                return@updateReview review
            }

            val updatedSlots = review.slots.map { slot ->
                if (slot.draftId == slotDraftId) {
                    slot.copy(isIncluded = !slot.isIncluded)
                } else {
                    slot
                }
            }
            review.copy(slots = updatedSlots, hasManualEdits = true, importError = null)
        }
    }

    /** Bulk includes or excludes all slots matching [confidence] (never forces unknown-type slots ON). */
    fun bulkSetConfidenceIncluded(confidence: Confidence, included: Boolean) {
        updateReview(reanalyze = true) { review ->
            val includedSubjectIds = review.subjects.filter { it.isIncluded }.mapTo(HashSet()) { it.draftId }
            val updatedSlots = review.slots.map { slot ->
                if (slot.confidence != confidence) {
                    slot
                } else if (!included) {
                    slot.copy(isIncluded = false)
                } else if (slot.componentType != null && slot.subjectDraftId in includedSubjectIds) {
                    slot.copy(isIncluded = true)
                } else {
                    slot
                }
            }
            review.copy(slots = updatedSlots, hasManualEdits = true, importError = null)
        }
    }

    fun removeSlot(slotDraftId: String) {
        updateReview(reanalyze = true) { review ->
            review.copy(
                slots = review.slots.filterNot { it.draftId == slotDraftId },
                hasManualEdits = true,
                importError = null,
            )
        }
    }

    fun updateSlot(
        slotId: String,
        subjectId: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        componentType: String,
        room: String,
        units: Int? = null,
    ): Boolean {
        if (dayOfWeek !in 1..7) return false
        val startMinutes = parseStrict24hTimeToMinutes(startTime, allow2400 = false) ?: return false
        val endMinutes = parseStrict24hTimeToMinutes(endTime, allow2400 = true) ?: return false
        if (endMinutes <= startMinutes) return false
        val resolvedType = TimetableImportMapper.parseComponentTypeOrNull(componentType) ?: return false

        var updated = false
        updateReview(reanalyze = true) { review ->
            val targetSlot = review.slots.firstOrNull { it.draftId == slotId } ?: return@updateReview review
            val owningSubject = review.subjects.firstOrNull { it.draftId == subjectId } ?: return@updateReview review
            val resolvedName = owningSubject.name.trim().ifEmpty { "Untitled Subject" }
            val resolvedRoom = room.trim().replace(Regex("\\s+"), " ").ifEmpty { null }
            val wasUnknownType = targetSlot.componentType == null
            val typeChanged = targetSlot.componentType != resolvedType

            val explicitUnits = when {
                units != null -> units.coerceIn(1, 3)
                typeChanged -> null
                targetSlot.hasExplicitUnitsOverride -> targetSlot.units
                else -> null
            }
            val resolvedUnits = effectiveUnits(
                componentType = resolvedType,
                explicitUnits = explicitUnits,
                defaultLabUnits = review.defaultLabUnits,
            )
            val explicitOverride = explicitUnits != null

            val updatedSlots = review.slots.map { slot ->
                if (slot.draftId == slotId) {
                    updated = true
                    slot.copy(
                        subjectDraftId = owningSubject.draftId,
                        subjectName = resolvedName,
                        componentType = resolvedType,
                        rawComponentType = componentType.trim(),
                        units = resolvedUnits,
                        hasExplicitUnitsOverride = explicitOverride,
                        dayOfWeek = dayOfWeek,
                        startTimeMinutes = startMinutes,
                        endTimeMinutes = endMinutes,
                        roomNumber = resolvedRoom,
                        isIncluded = if (targetSlot.isDuplicateOfExisting || wasUnknownType) {
                            owningSubject.isIncluded
                        } else {
                            targetSlot.isIncluded && owningSubject.isIncluded
                        },
                    )
                } else {
                    slot
                }
            }.sortedWith(SLOT_SORT_ORDER)

            review.copy(slots = updatedSlots, hasManualEdits = true, importError = null)
        }
        return updated
    }

    fun addSlot(
        subjectId: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        componentType: String,
        room: String,
        units: Int? = null,
    ): Boolean {
        if (dayOfWeek !in 1..7) return false
        val startMinutes = parseStrict24hTimeToMinutes(startTime, allow2400 = false) ?: return false
        val endMinutes = parseStrict24hTimeToMinutes(endTime, allow2400 = true) ?: return false
        if (endMinutes <= startMinutes) return false
        val resolvedType = TimetableImportMapper.parseComponentTypeOrNull(componentType) ?: return false

        var added = false
        updateReview(reanalyze = true) { review ->
            val owningSubject = review.subjects.firstOrNull { it.draftId == subjectId } ?: return@updateReview review
            val resolvedName = owningSubject.name.trim().ifEmpty { "Untitled Subject" }
            val resolvedRoom = room.trim().replace(Regex("\\s+"), " ").ifEmpty { null }
            val resolvedUnits = effectiveUnits(
                componentType = resolvedType,
                explicitUnits = units,
                defaultLabUnits = review.defaultLabUnits,
            )

            val updatedSubjects = if (owningSubject.isIncluded) {
                review.subjects
            } else {
                review.subjects.map { subject ->
                    if (subject.draftId == owningSubject.draftId) subject.copy(isIncluded = true) else subject
                }
            }

            val newSlot = ImportedSlotDraft(
                draftId = "slot_manual_${UUID.randomUUID()}",
                subjectDraftId = owningSubject.draftId,
                subjectName = resolvedName,
                componentType = resolvedType,
                rawComponentType = componentType.trim(),
                units = resolvedUnits,
                hasExplicitUnitsOverride = units != null,
                dayOfWeek = dayOfWeek,
                startTimeMinutes = startMinutes,
                endTimeMinutes = endMinutes,
                roomNumber = resolvedRoom,
                isIncluded = true,
            )

            added = true
            review.copy(
                subjects = updatedSubjects,
                slots = (review.slots + newSlot).sortedWith(SLOT_SORT_ORDER),
                hasManualEdits = true,
                importError = null,
            )
        }
        return added
    }

    /** Updates the review-wide default lab weightage (1 or 2), preserving per-slot overrides. */
    fun updateDefaultLabUnits(labUnits: Int) {
        val sanitized = TimetableImportMapper.sanitizeDefaultLabUnits(labUnits)
        updateReview(reanalyze = true) { review ->
            val updatedSlots = review.slots.map { slot ->
                slot.copy(units = effectiveUnits(slot = slot, defaultLabUnits = sanitized))
            }
            review.copy(
                defaultLabUnits = sanitized,
                slots = updatedSlots,
                hasManualEdits = true,
                importError = null,
            )
        }
    }

    /** Sets an explicit per-slot unit weightage override (`1..3`) and re-runs live review analysis. */
    fun updateSlotUnits(slotDraftId: String, units: Int) {
        val clamped = units.coerceIn(1, 3)
        updateReview(reanalyze = true) { review ->
            val updatedSlots = review.slots.map { slot ->
                if (slot.draftId == slotDraftId) {
                    slot.copy(units = clamped, hasExplicitUnitsOverride = true)
                } else {
                    slot
                }
            }
            review.copy(slots = updatedSlots, hasManualEdits = true, importError = null)
        }
    }

    /**
     * Deterministically remaps column start/end times and every draft slot referencing an edited
     * column (including merged multi-column lab sessions), then re-runs [ReviewAnalyzer].
     */
    fun applyColumnTimeOverrides(overrides: Map<Int, Pair<Int, Int>>): Boolean {
        if (overrides.isEmpty()) return false
        for ((_, range) in overrides) {
            val (start, end) = range
            if (start !in 0..1439 || end !in 1..1440 || end <= start) return false
        }

        var changed = false
        updateReview(reanalyze = true) { review ->
            val updatedColumns = review.columns.map { col ->
                val override = overrides[col.index] ?: return@map col
                if (col.kind == ColumnKind.LUNCH) return@map col
                changed = true
                col.copy(
                    startTimeMinutes = override.first,
                    endTimeMinutes = override.second,
                    startTime = formatMinutesAscii(override.first),
                    endTime = formatMinutesAscii(override.second),
                    warnings = col.warnings.filterNot {
                        it.flag == ScanFlag.HEADER_GAP || it.flag == ScanFlag.HEADER_TIME_ANOMALY
                    },
                )
            }
            if (!changed) return@updateReview review

            val colByIndex = updatedColumns.associateBy { it.index }
            val updatedSlots = review.slots.map { slot ->
                val colIndices = extractColumnIndices(slot.provenance?.cellRef)
                if (colIndices.isEmpty() || colIndices.none { it in overrides.keys }) {
                    return@map slot
                }
                val matchingCols = colIndices.mapNotNull { colByIndex[it] }
                val newStart = matchingCols.mapNotNull { it.startTimeMinutes }.minOrNull()
                    ?: slot.startTimeMinutes
                val newEnd = matchingCols.mapNotNull { it.endTimeMinutes }.maxOrNull()
                    ?: slot.endTimeMinutes
                if (newEnd > newStart) {
                    slot.copy(
                        startTimeMinutes = newStart,
                        endTimeMinutes = newEnd,
                    )
                } else {
                    slot
                }
            }.sortedWith(SLOT_SORT_ORDER)

            val overriddenRefs = overrides.keys.mapTo(HashSet()) { "col$it" }
            val remainingHeaderWarnings = review.headerWarnings.filterNot { warning ->
                warning.cellRef in overriddenRefs &&
                    (warning.flag == ScanFlag.HEADER_GAP || warning.flag == ScanFlag.HEADER_TIME_ANOMALY)
            }
            val remainingBaseWarnings = review.baseWarnings.filterNot { warning ->
                warning.cellRef in overriddenRefs &&
                    (warning.flag == ScanFlag.HEADER_GAP || warning.flag == ScanFlag.HEADER_TIME_ANOMALY)
            }

            review.copy(
                columns = updatedColumns,
                slots = updatedSlots,
                headerWarnings = remainingHeaderWarnings,
                baseWarnings = remainingBaseWarnings,
                columnOverrides = review.columnOverrides + overrides,
                hasManualEdits = true,
                importError = null,
            )
        }
        return changed
    }

    fun setEffectiveFromStart(fromStart: Boolean) {
        updateReview { review ->
            review.copy(effectiveFromStart = fromStart, importError = null)
        }
    }

    fun confirmImport() {
        if (importJob?.isActive == true) return

        var acceptedSemester: Semester? = null
        var acceptedReview: TimetableImportPhase.Review? = null
        val commitTodayEpochDay = currentTodayEpochDay()

        _uiState.update { current ->
            val semester = current.activeSemester ?: return@update current
            val review = current.phase as? TimetableImportPhase.Review ?: return@update current
            if (!review.canImport) return@update current

            acceptedSemester = semester
            acceptedReview = review
            current.copy(
                todayEpochDay = commitTodayEpochDay,
                phase = review.copy(isImporting = true, importError = null),
            )
        }

        val semester = acceptedSemester ?: return
        val review = acceptedReview ?: return

        val effectiveFromEpochDay = if (review.effectiveFromStart) {
            semester.startDateEpochDay
        } else {
            maxOf(commitTodayEpochDay, semester.startDateEpochDay)
        }

        importJob = viewModelScope.launch {
            try {
                repository.importExtractedTimetable(
                    semesterId = semester.id,
                    subjects = review.subjects,
                    slots = review.slots,
                    effectiveFromEpochDay = effectiveFromEpochDay,
                )
                hasExplicitlyResetOrCompleted = true
                deletePreparedImageFiles()
                cleanupAllTrackedCaptures()
                deletePdfTempFile(activeSession?.pdfTempFilePath)
                activeSession?.sessionId?.let { scanSessionStore.delete(it) }
                updateReview(persist = false) { latest ->
                    latest.copy(isImporting = false, importConfirmed = true, importError = null)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                updateReview { latest ->
                    latest.copy(
                        isImporting = false,
                        importError = "Could not save imported timetable. Please try again.",
                    )
                }
            }
        }
    }

    private fun emitStage(step: ScanProgressStep, activeSectionLabel: String? = null) {
        _stageFlow.value = step
        _uiState.update {
            it.copy(
                phase = TimetableImportPhase.Scanning(
                    step = step,
                    activeSectionLabel = activeSectionLabel,
                ),
            )
        }
    }

    private fun isActiveSourcePdf(): Boolean {
        val session = activeSession ?: return false
        if (session.sourceMode == ScanSessionSourceMode.PDF_VECTOR) return true
        if (!session.pdfTempFilePath.isNullOrBlank()) return true
        return session.sources.any { src ->
            src.mimeType.equals("application/pdf", ignoreCase = true) ||
                src.uri.endsWith(".pdf", ignoreCase = true)
        }
    }

    private fun setErrorState(
        message: String,
        canRetry: Boolean,
        persist: Boolean,
        isPdfSource: Boolean = isActiveSourcePdf(),
        canScanWithAiVision: Boolean = false,
    ) {
        _stageFlow.value = null
        if (persist) {
            activeSession?.let { current ->
                val updated = current.copy(
                    pipelinePhase = PersistedSessionPhase.ERROR,
                    errorMessage = message,
                    errorCanRetry = canRetry,
                )
                activeSession = updated
                scanSessionStore.save(updated)
            }
        }
        _uiState.update {
            it.copy(
                phase = TimetableImportPhase.Error(
                    message = message,
                    canRetry = canRetry,
                    isPdfSource = isPdfSource,
                    canScanWithAiVision = canScanWithAiVision,
                ),
            )
        }
    }

    private fun persistConfirmState(confirm: TimetableImportPhase.ConfirmSection) {
        val current = activeSession ?: return
        val updated = current.copy(
            pipelinePhase = PersistedSessionPhase.CONFIRM_SECTION,
            errorMessage = null,
            errorCanRetry = false,
            charts = confirm.availableCharts.map { it.toPersisted() }.ifEmpty { current.charts },
            selectedChartIndex = confirm.selectedChartIndex,
            confirmState = confirm.toPersisted(),
        )
        activeSession = updated
        scanSessionStore.save(updated)
    }

    private fun persistReviewState(
        review: TimetableImportPhase.Review,
        incrementScanCount: Boolean = false,
    ) {
        val current = activeSession ?: return
        val updated = current.copy(
            pipelinePhase = PersistedSessionPhase.REVIEW,
            errorMessage = null,
            errorCanRetry = false,
            selectedChartIndex = review.selectedChartIndex,
            selectedLabWeightage = review.defaultLabUnits,
            columnOverrides = review.columnOverrides.map { (k, v) ->
                k.toString() to PersistedColumnTimeOverride(v.first, v.second)
            }.toMap(),
            reviewState = review.toPersisted(),
            completedScansCount = if (incrementScanCount) current.completedScansCount + 1 else current.completedScansCount,
        )
        activeSession = updated
        scanSessionStore.save(updated)
    }

    private inline fun updateConfirmSection(
        persist: Boolean = false,
        transform: (TimetableImportPhase.ConfirmSection) -> TimetableImportPhase.ConfirmSection,
    ) {
        var nextConfirm: TimetableImportPhase.ConfirmSection? = null
        _uiState.update { current ->
            val confirm = current.phase as? TimetableImportPhase.ConfirmSection ?: return@update current
            val transformed = transform(confirm)
            nextConfirm = transformed
            current.copy(phase = transformed)
        }
        if (persist) {
            nextConfirm?.let(::persistConfirmState)
        }
    }

    private inline fun updateReview(
        reanalyze: Boolean = false,
        persist: Boolean = true,
        transform: (TimetableImportPhase.Review) -> TimetableImportPhase.Review,
    ) {
        var nextToPersist: TimetableImportPhase.Review? = null
        val liveTodayEpochDay = currentTodayEpochDay()
        _uiState.update { current ->
            val review = current.phase as? TimetableImportPhase.Review ?: return@update current
            val transformed = transform(review)
            val nextReview = if (reanalyze && transformed !== review) {
                val analysis = ReviewAnalyzer.analyze(
                    draftSubjects = transformed.subjects,
                    draftSlots = transformed.slots,
                    existingSubjects = cachedExistingSubjects,
                    existingSlots = cachedExistingSlots,
                    referenceEpochDay = liveTodayEpochDay,
                    baseWarnings = transformed.baseWarnings,
                )
                transformed.copy(
                    slots = analysis.slots,
                    warnings = analysis.warningMessages,
                    structuredWarnings = analysis.warnings,
                )
            } else {
                transformed
            }
            nextToPersist = nextReview
            current.copy(todayEpochDay = liveTodayEpochDay, phase = nextReview)
        }
        if (persist) {
            nextToPersist?.let { persistReviewState(it) }
        }
    }

    private fun buildChartOption(index: Int, chart: ChartParseResult): ChartOption {
        val pagesText = when {
            chart.pdfPages.isEmpty() -> "Chart ${index + 1}"
            chart.pdfPages.size == 1 -> "Page ${chart.pdfPages.first()}"
            else -> "Pages ${chart.pdfPages.first()}–${chart.pdfPages.last()}"
        }
        val sections = chart.vocabulary.toDetectedSections()
        val sectionsSummary = if (sections.isNotEmpty()) {
            sections.joinToString(" / ") { it.label }
        } else {
            "Single timetable"
        }
        return ChartOption(
            index = index,
            title = "$pagesText • $sectionsSummary",
            pdfPages = chart.pdfPages,
            isSingleSection = chart.vocabulary.isSingleSection || sections.size <= 1,
            sections = sections,
            columns = chart.columns,
            headerWarnings = chart.headerWarnings,
            usedRulelessFallback = chart.usedRulelessFallback,
        )
    }

    private fun ChartOption.toPersisted(): PersistedChartSummary = PersistedChartSummary(
        chartIndex = index,
        title = title,
        pdfPages = pdfPages,
        isSingleSection = isSingleSection,
        sections = sections.map { it.toPersisted() },
        columns = columns.map { it.toPersisted() },
        headerWarnings = headerWarnings.map { it.toPersisted() },
        usedRulelessFallback = usedRulelessFallback,
    )

    private fun PersistedChartSummary.toChartOption(): ChartOption = ChartOption(
        index = chartIndex,
        title = title,
        pdfPages = pdfPages,
        isSingleSection = isSingleSection,
        sections = sections.map { it.toDomain() },
        columns = columns.map { it.toDomain() },
        headerWarnings = headerWarnings.map { it.toDomain() },
        usedRulelessFallback = usedRulelessFallback,
    )

    private fun TimetableImportPhase.ConfirmSection.toPersisted(): PersistedConfirmState =
        PersistedConfirmState(
            chartTitle = chartTitle,
            isSingleSection = isSingleSection,
            sections = sections.map { it.toPersisted() },
            selectedSection = selectedSection?.toPersisted(),
            selectedBatch = selectedBatch,
            customFilter = customFilter,
            pageCount = pageCount,
            selectedChartIndex = selectedChartIndex,
            availableCharts = availableCharts.map { it.toPersisted() },
        )

    private fun TimetableImportPhase.Review.toPersisted(): PersistedReviewState =
        PersistedReviewState(
            subjects = subjects.map { it.toPersisted() },
            slots = slots.map { it.toPersisted() },
            warnings = warnings,
            structuredWarnings = structuredWarnings.map { it.toPersisted() },
            baseWarnings = baseWarnings.map { it.toPersisted() },
            defaultLabUnits = defaultLabUnits,
            effectiveFromStart = effectiveFromStart,
            importConfirmed = importConfirmed,
            selectedChartIndex = selectedChartIndex,
            selectedChartTitle = selectedChartTitle,
            selectedSectionLabel = selectedSectionLabel,
            columns = columns.map { it.toPersisted() },
            headerWarnings = headerWarnings.map { it.toPersisted() },
            columnOverrides = columnOverrides.map { (k, v) ->
                k.toString() to PersistedColumnTimeOverride(v.first, v.second)
            }.toMap(),
            repairErrorMessage = repairErrorMessage,
            repairRetryAfterSec = repairRetryAfterSec,
            repairErrorIsDailyQuota = repairErrorIsDailyQuota,
            repairDegradedModel = repairDegradedModel,
            repairedCellsCount = repairedCellsCount,
            hasManualEdits = hasManualEdits,
        )

    companion object {
        private val STRICT_24H_REGEX = Regex("""^(\d{2}):(\d{2})$""")
        private val CELL_REF_COL_REGEX = Regex("""col(\d+)""", RegexOption.IGNORE_CASE)

        private object NoOpCellOcrSource : CellOcrSource {
            override suspend fun recognizeCrop(
                crop: GrayscaleImage,
                upscaleFactor: Int,
                paddingPx: Int,
            ): CellOcrResult = CellOcrResult(
                words = emptyList(),
                rawText = "",
                failed = true,
                errorMessage = "OCR source is not configured.",
            )
        }

        private object NoOpImageRasterizer : LocalImageRasterizer {
            override fun decodeImageFile(path: String): GrayscaleImage? = null
            override fun renderPdfPage(pdfPath: String, pageIndex: Int, dpi: Int): GrayscaleImage? = null
        }

        private val SLOT_SORT_ORDER = compareBy<ImportedSlotDraft>(
            { it.dayOfWeek },
            { it.startTimeMinutes },
            { it.endTimeMinutes },
            { it.subjectName },
            { it.componentType?.ordinal ?: Int.MAX_VALUE },
        )

        /** Extracts sorted distinct column indices from a provenance `cellRef` (e.g. `Mon/col2+Mon/col3`). */
        fun extractColumnIndices(cellRef: String?): List<Int> {
            if (cellRef.isNullOrBlank()) return emptyList()
            return CELL_REF_COL_REGEX.findAll(cellRef)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .distinct()
                .sorted()
                .toList()
        }

        /** Parses strict 24-hour `HH:mm` time into minutes since midnight (`0..1439`, or `1440` when [allow2400]). */
        internal fun parseStrict24hTimeToMinutes(raw: String, allow2400: Boolean = false): Int? {
            val match = STRICT_24H_REGEX.matchEntire(raw.trim()) ?: return null
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: return null
            if (minute !in 0..59) return null
            if (hour == 24 && minute == 0 && allow2400) return 1440
            if (hour !in 0..23) return null
            return hour * 60 + minute
        }

        fun formatMinutesAscii(minutes: Int): String {
            val clamped = minutes.coerceIn(0, 1440)
            return String.format(Locale.ROOT, "%02d:%02d", clamped / 60, clamped % 60)
        }

        fun formatSectionDisplay(section: DetectedSection): String {
            val label = section.label.trim()
            val code = section.code.trim()
            return when {
                code.isEmpty() -> label
                label.isEmpty() -> code
                label.contains(code, ignoreCase = true) -> label
                else -> "$label ($code)"
            }
        }

        internal fun buildFilterHint(
            sectionDisplay: String?,
            batchPart: String?,
            customPart: String?,
        ): String {
            val base = buildString {
                if (!sectionDisplay.isNullOrBlank()) {
                    append(sectionDisplay)
                    if (!batchPart.isNullOrBlank()) {
                        append(" - ")
                        append(batchPart)
                    }
                } else if (!batchPart.isNullOrBlank()) {
                    append(batchPart)
                }
            }
            return when {
                base.isNotEmpty() && !customPart.isNullOrBlank() -> "$base, $customPart"
                base.isNotEmpty() -> base
                !customPart.isNullOrBlank() -> customPart
                else -> ""
            }
        }
    }
}
