package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

@Composable
internal fun ImportReviewList(
    review: TimetableImportPhase.Review,
    onToggleSubject: (String) -> Unit,
    onUpdateSubject: (String, String, String) -> Unit,
    onToggleSlot: (String) -> Unit,
    onEditSlot: (String) -> Unit,
    onViewSlotInPdf: (ImportedSlotDraft) -> Unit,
    onAddClassClick: () -> Unit,
    onRemoveSlot: (String) -> Unit,
    onEffectiveFromStartChange: (Boolean) -> Unit,
    onDefaultLabUnitsChange: (Int) -> Unit,
    onBulkSetConfidenceIncluded: (Confidence, Boolean) -> Unit,
    onOpenColumnTimesEditor: () -> Unit,
    onRepairFlaggedCells: () -> Unit = {},
    onDismissRepairError: () -> Unit = {},
    onScanWithAiVision: () -> Unit = {},
    onSaveDiagnosticJson: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    var selectedFilterName by rememberSaveable { mutableStateOf<String?>(null) }
    var showMatrixPreview by rememberSaveable { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }

    val activeFilter = remember(selectedFilterName) {
        selectedFilterName?.let { runCatching { Confidence.valueOf(it) }.getOrNull() }
    }
    val filteredSlots = remember(review.slots, activeFilter) {
        if (activeFilter == null) review.slots else review.slots.filter { it.confidence == activeFilter }
    }
    val groupedByDay = remember(filteredSlots) {
        filteredSlots.groupBy { it.dayOfWeek }.toSortedMap()
    }
    val subjectById = remember(review.subjects) {
        review.subjects.associateBy { it.draftId }
    }

    LazyColumn(
        modifier = modifier
            .rubberBandOverscroll()
            .testTag("import_review_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header toolbar: 1-tap Lab weightage toggle + Column times button
        item(key = "review_controls_bar") {
            StripeCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = review.selectedSectionLabel
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "Review Imported Timetable",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (review.isOfflinePdf) {
                                Text(
                                    text = "Parsed offline on-device",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BunkMathThemeTokens.statusColors.onPresentSoft,
                                )
                            }
                        }

                        if (review.columns.isNotEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onOpenColumnTimesEditor)
                                    .testTag("open_column_times_button"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (review.hasHeaderGapWarning) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    extColors.subtleSurface
                                },
                                contentColor = if (review.hasHeaderGapWarning) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (review.hasHeaderGapWarning) {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                                    } else {
                                        extColors.border
                                    },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (review.hasHeaderGapWarning) {
                                        Icon(
                                            imageVector = BunkMathIcons.Warning,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        text = if (review.hasHeaderGapWarning) "Fix Times" else "Column Times",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { overflowMenuExpanded = true },
                                modifier = Modifier.testTag("review_overflow_menu_button"),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.MoreHoriz,
                                    contentDescription = "Review options",
                                    tint = extColors.muted,
                                )
                            }
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Save diagnostic JSON") },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onSaveDiagnosticJson()
                                    },
                                )
                            }
                        }
                    }

                    // 1-tap Lab weightage toggle: Lab weight: 1x | 2x
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Lab weight",
                            style = MaterialTheme.typography.labelMedium,
                            color = extColors.muted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1, 2).forEach { weight ->
                                val selected = review.defaultLabUnits == weight
                                Surface(
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .clip(CircleShape)
                                        .clickable { onDefaultLabUnitsChange(weight) }
                                        .testTag("lab_weight_toggle_${weight}x"),
                                    shape = CircleShape,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        extColors.subtleSurface
                                    },
                                    contentColor = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else extColors.border,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${weight}x",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Confidence summary & filter chips (GREEN / AMBER / RED)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ConfidenceBadge(
                            confidence = Confidence.GREEN,
                            count = review.greenCount,
                            selected = activeFilter == Confidence.GREEN,
                            onClick = {
                                selectedFilterName = if (activeFilter == Confidence.GREEN) null else Confidence.GREEN.name
                            },
                            modifier = Modifier.testTag("confidence_chip_GREEN"),
                        )
                        ConfidenceBadge(
                            confidence = Confidence.AMBER,
                            count = review.amberCount,
                            selected = activeFilter == Confidence.AMBER,
                            onClick = {
                                selectedFilterName = if (activeFilter == Confidence.AMBER) null else Confidence.AMBER.name
                            },
                            modifier = Modifier.testTag("confidence_chip_AMBER"),
                        )
                        ConfidenceBadge(
                            confidence = Confidence.RED,
                            count = review.redCount,
                            selected = activeFilter == Confidence.RED,
                            onClick = {
                                selectedFilterName = if (activeFilter == Confidence.RED) null else Confidence.RED.name
                            },
                            modifier = Modifier.testTag("confidence_chip_RED"),
                        )
                    }

                    // Bulk include/exclude toggles for AMBER / RED slots when present
                    if (review.amberCount > 0 || review.redCount > 0) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (review.amberCount > 0) {
                                val allAmberIncluded = review.slots
                                    .filter { it.confidence == Confidence.AMBER && it.componentType != null }
                                    .all { it.isIncluded }
                                BulkToggleChip(
                                    label = if (allAmberIncluded) "Exclude Check" else "Include Check",
                                    onClick = { onBulkSetConfidenceIncluded(Confidence.AMBER, !allAmberIncluded) },
                                    modifier = Modifier.testTag("bulk_toggle_AMBER"),
                                )
                            }
                            if (review.redCount > 0) {
                                val selectableRed = review.slots
                                    .filter { it.confidence == Confidence.RED && it.componentType != null }
                                if (selectableRed.isNotEmpty()) {
                                    val anyRedIncluded = selectableRed.any { it.isIncluded }
                                    BulkToggleChip(
                                        label = if (anyRedIncluded) "Exclude Flagged" else "Include Flagged",
                                        onClick = { onBulkSetConfidenceIncluded(Confidence.RED, !anyRedIncluded) },
                                        modifier = Modifier.testTag("bulk_toggle_RED"),
                                    )
                                }
                            }
                        }
                    }

                    // Opt-in full-image AI Vision fallback when Tier-1 returned empty or high-RED output
                    val shouldOfferAiVision = review.canScanWithAiVision && (
                        review.slots.isEmpty() ||
                            review.redCount >= 3 ||
                            (review.slots.isNotEmpty() && review.redCount * 2 >= review.slots.size)
                        )
                    if (shouldOfferAiVision || review.isScanningWithAiVision) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(
                                onClick = onScanWithAiVision,
                                enabled = !review.isScanningWithAiVision && !review.isRepairing,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .testTag("review_ai_vision_button"),
                            ) {
                                Text(
                                    text = if (review.isScanningWithAiVision) "Scanning with AI Vision…" else "Scan with AI Vision",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Sends up to 2 PNG images (or PDF page 1 only, never raw PDF) to Gemini or your BYOK key for review.",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.muted,
                            )
                        }
                    }

                    review.aiVisionScopeNotice?.let { scopeNotice ->
                        Text(
                            text = scopeNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("ai_vision_scope_notice"),
                        )
                    }

                    // Opt-in RED-cell / crop cloud repair action (never blocks manual editing or import)
                    if (review.redCount > 0 || review.isRepairing) {
                        OutlinedButton(
                            onClick = onRepairFlaggedCells,
                            enabled = !review.isRepairing && review.redCount > 0,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, extColors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("repair_flagged_cells_button"),
                        ) {
                            Text(
                                text = when {
                                    review.isRepairing -> "Repairing flagged cells..."
                                    review.redCount == 1 -> "Repair 1 flagged cell"
                                    else -> "Repair ${review.redCount} flagged cells"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (review.repairDegradedModel != null) {
            item(key = "repair_degraded_banner") {
                val amberTokens = confidenceVisualTokens(Confidence.AMBER)
                StripeCard(
                    borderColor = amberTokens.dot.copy(alpha = 0.75f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.testTag("repair_degraded_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = BunkMathIcons.Warning,
                            contentDescription = null,
                            tint = amberTokens.content,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Repaired using fallback model (${review.repairDegradedModel}). Affected slots are capped at AMBER — please verify before importing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (review.repairErrorMessage != null) {
            item(key = "repair_error_banner") {
                StripeCard(
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.testTag("repair_error_banner"),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = review.repairErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (review.repairRetryAfterSec != null && !review.repairErrorIsDailyQuota) {
                            Text(
                                text = "Retry hint: wait ~${review.repairRetryAfterSec}s before trying again. On-device results remain safe.",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.muted,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = onDismissRepairError) {
                                Text("Dismiss", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        if (review.warnings.isNotEmpty()) {
            item(key = "warnings_card") {
                WarningsCard(warnings = review.warnings)
            }
        }

        if (review.importError != null) {
            item(key = "import_error") {
                StripeCard(
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = review.importError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        item(key = "effective_from_section") {
            StripeCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Schedule Effective Date",
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.muted,
                    )
                    GlidingSegmentedControl(
                        options = listOf(false, true),
                        selectedIndex = if (review.effectiveFromStart) 1 else 0,
                        onSelect = { _, fromStart -> onEffectiveFromStartChange(fromStart) },
                        labelProvider = { fromStart ->
                            if (fromStart) "From Semester Start" else "Active from Today"
                        },
                    )
                }
            }
        }

        item(key = "subjects_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Subjects (${review.subjects.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Tap a subject to edit",
                    style = MaterialTheme.typography.labelSmall,
                    color = extColors.muted,
                )
            }
        }

        items(
            items = review.subjects,
            key = { "subj_${it.draftId}" },
        ) { subject ->
            ImportedSubjectCard(
                subject = subject,
                onToggle = { onToggleSubject(subject.draftId) },
                onUpdateDetails = { newName, newCode ->
                    onUpdateSubject(subject.draftId, newName, newCode)
                },
            )
        }

        item(key = "schedule_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Weekly Schedule Preview (${review.includedSlotsCount} selected)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        item(key = "preview_mode_toggle") {
            GlidingSegmentedControl(
                options = listOf(false, true),
                selectedIndex = if (showMatrixPreview) 1 else 0,
                onSelect = { _, isMatrix -> showMatrixPreview = isMatrix },
                labelProvider = { isMatrix -> if (isMatrix) "Matrix" else "List" },
                modifier = Modifier.testTag("preview_mode_toggle"),
            )
        }

        if (showMatrixPreview) {
            item(key = "matrix_preview_grid") {
                ImportMatrixPreview(
                    slots = filteredSlots,
                    subjectsById = subjectById,
                    columns = review.columns,
                    onSlotTap = { slot ->
                        if (review.sourcePdfPath != null && slot.provenance != null) {
                            onViewSlotInPdf(slot)
                        } else {
                            onEditSlot(slot.draftId)
                        }
                    },
                )
            }
        } else {
            groupedByDay.forEach { (dayOfWeek, daySlots) ->
                item(key = "day_header_$dayOfWeek") {
                    Text(
                        text = BunkMathFormatters.formatDayOfWeekFull(dayOfWeek),
                        style = MaterialTheme.typography.labelLarge,
                        color = extColors.muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(
                    items = daySlots,
                    key = { "slot_${it.draftId}" },
                ) { slot ->
                    val owningSubject = subjectById[slot.subjectDraftId]
                    val accentColor = owningSubject?.let { Color(it.colorArgb) }
                        ?: MaterialTheme.colorScheme.primary
                    val isSubjectIncluded = owningSubject?.isIncluded == true
                    val isEffectivelyIncluded = slot.isIncluded && isSubjectIncluded
                    ImportedSlotCard(
                        slot = slot,
                        accentColor = accentColor,
                        isSubjectIncluded = isSubjectIncluded,
                        isEffectivelyIncluded = isEffectivelyIncluded,
                        canViewInPdf = review.sourcePdfPath != null && slot.provenance != null,
                        onToggle = { onToggleSlot(slot.draftId) },
                        onEdit = { onEditSlot(slot.draftId) },
                        onViewInPdf = { onViewSlotInPdf(slot) },
                        onRemove = { onRemoveSlot(slot.draftId) },
                    )
                }
            }
        }

        if (review.subjects.isNotEmpty()) {
            item(key = "add_class_action") {
                OutlinedButton(
                    onClick = onAddClassClick,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .heightIn(min = 48.dp)
                        .testTag("add_class_button"),
                ) {
                    Icon(
                        imageVector = BunkMathIcons.Plus,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Add Class",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BulkToggleChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    Surface(
        modifier = modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = extColors.subtleSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, extColors.border),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun WarningsCard(warnings: List<String>) {
    val extColors = BunkMathThemeTokens.colors
    StripeCard(
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.42f),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = BunkMathIcons.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Review Notes",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            warnings.forEach { warning ->
                Text(
                    text = "• $warning",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
            }
        }
    }
}

@Composable
private fun ImportedSubjectCard(
    subject: ImportedSubjectDraft,
    onToggle: () -> Unit,
    onUpdateDetails: (String, String) -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val reducedMotion = rememberReducedMotion()
    var isEditing by rememberSaveable(subject.draftId) { mutableStateOf(false) }
    val isMatched = subject.matchStatus is SubjectMatchStatus.MatchedExisting

    StripeCard(
        modifier = Modifier
            .animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(120)
                } else {
                    spring(dampingRatio = 0.82f, stiffness = 380f)
                },
            )
            .alpha(if (subject.isIncluded) 1f else 0.62f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isMatched) { isEditing = !isEditing },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val resolvedSubjectName = subject.name.ifBlank { "Untitled Subject" }
                Checkbox(
                    checked = subject.isIncluded,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.semantics {
                        contentDescription = "Include $resolvedSubjectName"
                    },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(subject.colorArgb)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = resolvedSubjectName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subjectCode = subject.code
                    if (!subjectCode.isNullOrBlank()) {
                        Text(
                            text = subjectCode,
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = if (isMatched) {
                        extColors.subtleSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    contentColor = if (isMatched) {
                        extColors.muted
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    },
                    border = if (isMatched) BorderStroke(1.dp, extColors.border) else null,
                ) {
                    Text(
                        text = if (isMatched) "Existing" else "New",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                if (!isMatched) {
                    IconButton(
                        onClick = { isEditing = !isEditing },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = BunkMathIcons.Edit,
                            contentDescription = "Edit $resolvedSubjectName",
                            tint = extColors.muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isEditing && !isMatched,
                enter = fadeIn(tween(if (reducedMotion) 80 else 150)),
                exit = fadeOut(tween(if (reducedMotion) 60 else 100)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subject.name,
                        onValueChange = { newName ->
                            onUpdateDetails(newName, subject.code.orEmpty())
                        },
                        label = { Text("Subject Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = subject.code.orEmpty(),
                            onValueChange = { newCode ->
                                onUpdateDetails(subject.name, newCode)
                            },
                            label = { Text("Course Code") },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { isEditing = false },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportedSlotCard(
    slot: ImportedSlotDraft,
    accentColor: Color,
    isSubjectIncluded: Boolean,
    isEffectivelyIncluded: Boolean,
    canViewInPdf: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onViewInPdf: () -> Unit,
    onRemove: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    StripeCard(
        modifier = Modifier
            .alpha(if (isEffectivelyIncluded) 1f else 0.58f)
            .clickable(onClick = onEdit)
            .heightIn(min = 48.dp)
            .testTag("slot_row_${slot.draftId}"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = isEffectivelyIncluded,
                enabled = isSubjectIncluded && slot.componentType != null,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics {
                    val typeLabel = slot.componentType?.let { BunkMathFormatters.componentLabel(it) }
                        ?: "Unknown type"
                    contentDescription = "Include ${slot.subjectName} $typeLabel"
                },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentColor),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = slot.subjectName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (slot.confidence != Confidence.GREEN) {
                        ConfidenceBadge(confidence = slot.confidence)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val componentType = slot.componentType
                    if (componentType != null) {
                        ComponentShortBadge(componentType = componentType, count = slot.units)
                    } else {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Text(
                                text = slot.rawComponentType?.takeIf { it.isNotBlank() }?.let { "$it (?)" } ?: "?",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = BunkMathFormatters.formatTimeRange(
                            slot.startTimeMinutes,
                            slot.endTimeMinutes,
                        ),
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                }
                val trimmedRoom = slot.roomNumber?.trim()?.takeIf { it.isNotEmpty() }
                if (trimmedRoom != null) {
                    Text(
                        text = trimmedRoom,
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.muted,
                    )
                }
                val provenance = slot.provenance
                if (canViewInPdf && provenance != null) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onViewInPdf)
                            .testTag("view_in_pdf_${slot.draftId}"),
                        shape = RoundedCornerShape(6.dp),
                        color = extColors.subtleSurface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, extColors.border),
                    ) {
                        Text(
                            text = "View in PDF · p.${provenance.page} ${provenance.cellRef}",
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                val nonDupFlags = slot.flags.filter {
                    it != io.github.ksvxydv.bunkmath.domain.scan.ScanFlag.DUPLICATE_OF_EXISTING &&
                        it != io.github.ksvxydv.bunkmath.domain.scan.ScanFlag.DUPLICATE_IN_DRAFT &&
                        it != io.github.ksvxydv.bunkmath.domain.scan.ScanFlag.TIME_OVERLAP
                }
                val warningMessage = slot.warningMessage
                val overlapWarning = slot.overlapWarning
                if (!isSubjectIncluded) {
                    Text(
                        text = "Excluded with subject",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.muted,
                    )
                } else if (warningMessage != null) {
                    Text(
                        text = warningMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (slot.isDuplicateOfExisting) {
                    Text(
                        text = "Already in timetable",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.muted,
                    )
                } else if (overlapWarning != null) {
                    Text(
                        text = overlapWarning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (nonDupFlags.isNotEmpty()) {
                    val tokens = confidenceVisualTokens(slot.confidence)
                    Text(
                        text = nonDupFlags.joinToString(" • ") { scanFlagExplanation(it) },
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.content,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = BunkMathIcons.Edit,
                contentDescription = "Edit ${slot.subjectName} class",
                tint = extColors.muted,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(16.dp),
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = BunkMathIcons.Close,
                    contentDescription = "Remove ${slot.subjectName} class",
                    tint = extColors.muted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
