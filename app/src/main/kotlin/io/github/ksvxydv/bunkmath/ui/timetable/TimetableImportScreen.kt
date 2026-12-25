package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.ScanDiagnosticExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Timetable Scanner review & import screen.
 * Modular UI pieces live under `ui/timetable/import/`.
 */
@Composable
fun TimetableImportScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRegisterExitAction: ((() -> Unit)?) -> Unit = {},
    viewModel: TimetableImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showReplaceSourceSheet by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val saveDiagnosticLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val review = uiState.phase as? TimetableImportPhase.Review ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = runCatching {
                val json = ScanDiagnosticExporter.exportJson(
                    columns = review.columns,
                    slots = review.slots,
                    subjectCount = review.subjects.size,
                    structuredWarnings = review.structuredWarnings,
                    headerWarnings = review.headerWarnings,
                    isOfflinePdf = review.isOfflinePdf,
                    hasHeaderGapWarning = review.hasHeaderGapWarning,
                )
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open output stream.")
                }
            }.isSuccess
            snackbarHostState.showSnackbar(
                if (saved) "Saved anonymized diagnostic JSON." else "Failed to save diagnostic JSON.",
            )
        }
    }

    val handleExplicitExit: () -> Unit = {
        viewModel.cancelScan()
        onNavigateBack()
    }

    DisposableEffect(onRegisterExitAction, viewModel, onNavigateBack) {
        onRegisterExitAction(handleExplicitExit)
        onDispose { onRegisterExitAction(null) }
    }

    TimetableImportContent(
        uiState = uiState,
        onCancelScan = handleExplicitExit,
        onRetry = viewModel::retry,
        onChooseAnotherFile = { showReplaceSourceSheet = true },
        onSelectChart = viewModel::selectChart,
        onSelectSection = viewModel::selectSection,
        onSelectBatch = viewModel::selectBatch,
        onCustomFilterChange = viewModel::updateCustomFilter,
        onConfirmSection = viewModel::confirmSectionAndExtract,
        onToggleSubject = viewModel::toggleSubjectIncluded,
        onUpdateSubject = viewModel::updateSubjectDetails,
        onToggleSlot = viewModel::toggleSlotIncluded,
        onUpdateSlot = { slotId, subjectId, dayOfWeek, startTime, endTime, componentType, room, units ->
            viewModel.updateSlot(
                slotId = slotId,
                subjectId = subjectId,
                dayOfWeek = dayOfWeek,
                startTime = startTime,
                endTime = endTime,
                componentType = componentType,
                room = room,
                units = units,
            )
        },
        onAddSlot = { subjectId, dayOfWeek, startTime, endTime, componentType, room, units ->
            viewModel.addSlot(
                subjectId = subjectId,
                dayOfWeek = dayOfWeek,
                startTime = startTime,
                endTime = endTime,
                componentType = componentType,
                room = room,
                units = units,
            )
        },
        onRemoveSlot = viewModel::removeSlot,
        onEffectiveFromStartChange = viewModel::setEffectiveFromStart,
        onDefaultLabUnitsChange = viewModel::updateDefaultLabUnits,
        onBulkSetConfidenceIncluded = viewModel::bulkSetConfidenceIncluded,
        onApplyColumnTimeOverrides = viewModel::applyColumnTimeOverrides,
        onRepairFlaggedCells = viewModel::repairFlaggedCells,
        onDismissRepairError = viewModel::dismissRepairError,
        onScanWithAiVision = { viewModel.scanWithAiVision() },
        onConfirmAiVisionOverwrite = viewModel::confirmAiVisionOverwrite,
        onDismissAiVisionOverwrite = viewModel::dismissAiVisionOverwriteConfirmation,
        onConfirmImport = viewModel::confirmImport,
        onImportCompleted = onNavigateBack,
        onSaveDiagnosticJson = {
            saveDiagnosticLauncher.launch("bunkmath-scan-diagnostic.json")
        },
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    )

    if (showReplaceSourceSheet) {
        TimetableSourcePickerSheet(
            onDismiss = { showReplaceSourceSheet = false },
            onSourcesSelected = { uris, mimes ->
                showReplaceSourceSheet = false
                viewModel.startScan(uris, mimes)
            },
        )
    }
}

@Composable
internal fun TimetableImportContent(
    uiState: TimetableImportUiState,
    onCancelScan: () -> Unit,
    onRetry: () -> Unit,
    onChooseAnotherFile: () -> Unit,
    onSelectSection: (DetectedSection) -> Unit,
    onSelectBatch: (String) -> Unit,
    onCustomFilterChange: (String) -> Unit,
    onConfirmSection: () -> Unit,
    onToggleSubject: (String) -> Unit,
    onUpdateSubject: (String, String, String) -> Unit,
    onToggleSlot: (String) -> Unit,
    onRemoveSlot: (String) -> Unit,
    onEffectiveFromStartChange: (Boolean) -> Unit,
    onConfirmImport: () -> Unit,
    onImportCompleted: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectChart: (Int) -> Unit = {},
    onDefaultLabUnitsChange: (Int) -> Unit = {},
    onBulkSetConfidenceIncluded: (Confidence, Boolean) -> Unit = { _, _ -> },
    onApplyColumnTimeOverrides: (Map<Int, Pair<Int, Int>>) -> Unit = {},
    onRepairFlaggedCells: () -> Unit = {},
    onDismissRepairError: () -> Unit = {},
    onScanWithAiVision: () -> Unit = {},
    onConfirmAiVisionOverwrite: () -> Unit = {},
    onDismissAiVisionOverwrite: () -> Unit = {},
    onSaveDiagnosticJson: () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    onUpdateSlot: (
        slotId: String,
        subjectId: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        componentType: String,
        room: String,
        units: Int?,
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onAddSlot: (
        subjectId: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        componentType: String,
        room: String,
        units: Int?,
    ) -> Unit = { _, _, _, _, _, _, _ -> },
) {
    val reviewPhase = uiState.phase as? TimetableImportPhase.Review
    var activeSlotEditorKey by rememberSaveable { mutableStateOf<String?>(null) }
    var activePdfOverlaySlotId by rememberSaveable { mutableStateOf<String?>(null) }
    var showColumnTimeEditor by rememberSaveable { mutableStateOf(false) }

    BackHandler(onBack = onCancelScan)

    LaunchedEffect(reviewPhase?.importConfirmed) {
        if (reviewPhase?.importConfirmed == true) {
            onImportCompleted()
        }
    }

    LaunchedEffect(reviewPhase, activeSlotEditorKey) {
        val key = activeSlotEditorKey ?: return@LaunchedEffect
        if (reviewPhase == null) {
            activeSlotEditorKey = null
        } else if (key != SLOT_EDITOR_ADD_KEY && reviewPhase.slots.none { it.draftId == key }) {
            activeSlotEditorKey = null
        }
    }

    LaunchedEffect(reviewPhase, activePdfOverlaySlotId) {
        val id = activePdfOverlaySlotId ?: return@LaunchedEffect
        if (reviewPhase == null || reviewPhase.slots.none { it.draftId == id }) {
            activePdfOverlaySlotId = null
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = {
            if (snackbarHostState != null) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        bottomBar = {
            if (reviewPhase != null) {
                ImportReviewBottomBar(
                    review = reviewPhase,
                    onConfirmImport = onConfirmImport,
                )
            }
        },
    ) { innerPadding ->
        when (val phase = uiState.phase) {
            is TimetableImportPhase.Scanning -> {
                ScanningProgressView(
                    currentStep = phase.step,
                    activeSectionLabel = phase.activeSectionLabel,
                    onCancel = onCancelScan,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(20.dp),
                )
            }

            is TimetableImportPhase.ConfirmSection -> {
                SectionConfirmationView(
                    phase = phase,
                    onSelectChart = onSelectChart,
                    onSelectSection = onSelectSection,
                    onSelectBatch = onSelectBatch,
                    onCustomFilterChange = onCustomFilterChange,
                    onConfirmSection = onConfirmSection,
                    onChooseAnotherFile = onChooseAnotherFile,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(20.dp),
                )
            }

            is TimetableImportPhase.Error -> {
                ScanErrorView(
                    message = phase.message,
                    canRetry = phase.canRetry,
                    isPdfSource = phase.isPdfSource,
                    canScanWithAiVision = phase.canScanWithAiVision,
                    isScanningWithAiVision = phase.isScanningWithAiVision,
                    onScanWithAiVision = onScanWithAiVision,
                    onRetry = onRetry,
                    onChooseAnotherFile = onChooseAnotherFile,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(20.dp),
                )
            }

            is TimetableImportPhase.Review -> {
                ImportReviewList(
                    review = phase,
                    onToggleSubject = onToggleSubject,
                    onUpdateSubject = onUpdateSubject,
                    onToggleSlot = onToggleSlot,
                    onEditSlot = { slotId -> activeSlotEditorKey = slotId },
                    onViewSlotInPdf = { slot -> activePdfOverlaySlotId = slot.draftId },
                    onAddClassClick = { activeSlotEditorKey = SLOT_EDITOR_ADD_KEY },
                    onRemoveSlot = onRemoveSlot,
                    onEffectiveFromStartChange = onEffectiveFromStartChange,
                    onDefaultLabUnitsChange = onDefaultLabUnitsChange,
                    onBulkSetConfidenceIncluded = onBulkSetConfidenceIncluded,
                    onOpenColumnTimesEditor = { showColumnTimeEditor = true },
                    onRepairFlaggedCells = onRepairFlaggedCells,
                    onDismissRepairError = onDismissRepairError,
                    onScanWithAiVision = onScanWithAiVision,
                    onSaveDiagnosticJson = onSaveDiagnosticJson,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                )
            }
        }
    }

    val editorKey = activeSlotEditorKey
    if (editorKey != null && reviewPhase != null && reviewPhase.subjects.isNotEmpty()) {
        val editingSlot = if (editorKey == SLOT_EDITOR_ADD_KEY) {
            null
        } else {
            reviewPhase.slots.firstOrNull { it.draftId == editorKey }
        }
        if (editorKey == SLOT_EDITOR_ADD_KEY || editingSlot != null) {
            EditDraftSlotSheet(
                subjects = reviewPhase.subjects,
                initialSlot = editingSlot,
                defaultLabUnits = reviewPhase.defaultLabUnits,
                onDismiss = { activeSlotEditorKey = null },
                onSave = { subjectId, dayOfWeek, startTime, endTime, componentType, room, units ->
                    if (editingSlot == null) {
                        onAddSlot(subjectId, dayOfWeek, startTime, endTime, componentType, room, units)
                    } else {
                        onUpdateSlot(
                            editingSlot.draftId,
                            subjectId,
                            dayOfWeek,
                            startTime,
                            endTime,
                            componentType,
                            room,
                            units,
                        )
                    }
                    activeSlotEditorKey = null
                },
            )
        }
    }

    val overlaySlot = activePdfOverlaySlotId?.let { id ->
        reviewPhase?.slots?.firstOrNull { it.draftId == id }
    }
    if (overlaySlot != null && reviewPhase != null) {
        PdfSourceOverlaySheet(
            slot = overlaySlot,
            pdfPath = reviewPhase.sourcePdfPath,
            onEditSlot = { activeSlotEditorKey = overlaySlot.draftId },
            onDismiss = { activePdfOverlaySlotId = null },
        )
    }

    if (showColumnTimeEditor && reviewPhase != null && reviewPhase.columns.isNotEmpty()) {
        ColumnTimeEditorSheet(
            columns = reviewPhase.columns,
            onDismiss = { showColumnTimeEditor = false },
            onSave = { overrides ->
                onApplyColumnTimeOverrides(overrides)
            },
        )
    }

    if (reviewPhase?.pendingAiVisionOverwriteConfirmation == true) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissAiVisionOverwrite,
            title = { androidx.compose.material3.Text("Replace your edits?") },
            text = {
                androidx.compose.material3.Text(
                    "Scanning with AI Vision will replace the current review draft, including your manual edits.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = onConfirmAiVisionOverwrite) {
                    androidx.compose.material3.Text("Replace & Scan")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismissAiVisionOverwrite) {
                    androidx.compose.material3.Text("Keep Draft")
                }
            },
        )
    }
}
