package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.SkeletonBone
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberSkeletonShimmerBrush
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

/** Semantic monochrome-safe palette pair for confidence badges (zero blue/indigo). */
internal data class ConfidenceVisualTokens(
    val container: Color,
    val content: Color,
    val dot: Color,
    val label: String,
)

@Composable
internal fun confidenceVisualTokens(confidence: Confidence): ConfidenceVisualTokens {
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    return when (confidence) {
        Confidence.GREEN -> ConfidenceVisualTokens(
            container = statusColors.presentSoftContainer,
            content = statusColors.onPresentSoft,
            dot = statusColors.presentAccent,
            label = "Verified",
        )
        Confidence.AMBER -> ConfidenceVisualTokens(
            container = if (extColors.isDark) Color(0x33F59E0B) else Color(0xFFFEF3C7),
            content = if (extColors.isDark) Color(0xFFFCD34D) else Color(0xFF92400E),
            dot = if (extColors.isDark) Color(0xFFF59E0B) else Color(0xFFB45309),
            label = "Check",
        )
        Confidence.RED -> ConfidenceVisualTokens(
            container = statusColors.absentSoftContainer,
            content = statusColors.onAbsentSoft,
            dot = statusColors.absentAccent,
            label = "Flagged",
        )
    }
}

/** Human-readable explanation for each structured [ScanFlag]. */
internal fun scanFlagExplanation(flag: ScanFlag): String = when (flag) {
    ScanFlag.UNKNOWN_COMPONENT_TYPE -> "Unknown class type (pick L, T, or P)"
    ScanFlag.HEADER_GAP -> "Column time header gap detected"
    ScanFlag.HEADER_TIME_ANOMALY -> "Column time label looks out of sequence"
    ScanFlag.FUSED_TOKEN -> "Split fused section/room text"
    ScanFlag.FUZZY_INSTRUCTOR -> "Fuzzy-matched faculty initials"
    ScanFlag.PAGE_BREAK_PAIRED -> "Stitched across page break"
    ScanFlag.PAGE_BREAK_PAIRED_FIFO -> "Paired across page break (FIFO order)"
    ScanFlag.PAGE_BREAK_ORPHAN_TAIL -> "Orphan continuation text across page break"
    ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE -> "Details continued on next page"
    ScanFlag.FROM_CONTINUATION_PAGE -> "Read from continuation page"
    ScanFlag.STRAY_OPEN_PAREN -> "Source text had an unclosed parenthesis"
    ScanFlag.EXTRA_CLOSE_PAREN -> "Source text had an extra parenthesis"
    ScanFlag.PUNCTUATION_TAIL -> "Source cell had trailing punctuation"
    ScanFlag.BATCH_LAB_NO_SECTION -> "Batch lab listed without section prefix"
    ScanFlag.LEGEND_MISMATCH -> "Instructor does not match course legend"
    ScanFlag.HOURS_MISMATCH -> "Weekly hours differ from legend"
    ScanFlag.SECTION_MISSING -> "Section tag missing from cell"
    ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY -> "Faculty initials not found in legend"
    ScanFlag.NO_RULING_LINES_FALLBACK -> "Estimated columns without table borders"
    ScanFlag.DEGRADED_MODEL -> "Repaired using a fallback model — please verify"
    ScanFlag.OCR_DEGRADED -> "Degraded OCR result"
    ScanFlag.DUPLICATE_OF_EXISTING -> "Already exists in timetable"
    ScanFlag.DUPLICATE_IN_DRAFT -> "Duplicate inside this import"
    ScanFlag.TIME_OVERLAP -> "Overlaps another included class"
    ScanFlag.AI_VISION_PARSED -> "Parsed with AI Vision — please verify before importing"
}

@Composable
internal fun ConfidenceBadge(
    confidence: Confidence,
    count: Int? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val tokens = confidenceVisualTokens(confidence)
    val text = if (count != null) "${tokens.label} $count" else tokens.label
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else extColors.border

    val surfaceModifier = modifier
        .then(if (onClick != null) Modifier.heightIn(min = 36.dp) else Modifier)
        .clip(CircleShape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    Surface(
        modifier = surfaceModifier,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else tokens.container,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else tokens.content,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = if (onClick != null) 6.dp else 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.onPrimary else tokens.dot),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun SelectableMonochromeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = if (selected) "$label, selected" else label
            },
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else extColors.subtleSurface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else extColors.border,
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ScanningProgressView(
    currentStep: ScanProgressStep,
    activeSectionLabel: String?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val shimmerBrush = rememberSkeletonShimmerBrush()
    val steps = if (currentStep.isPdfStage) {
        listOf(
            ScanProgressStep.OPENING_PDF,
            ScanProgressStep.EXTRACTING_GEOMETRY,
            ScanProgressStep.DETECTING_GRID,
            ScanProgressStep.PARSING_CLASSES,
            ScanProgressStep.CHECKING_CONFLICTS,
        )
    } else if (currentStep == ScanProgressStep.PREPARING || currentStep == ScanProgressStep.DETECTING) {
        listOf(ScanProgressStep.PREPARING, ScanProgressStep.DETECTING)
    } else {
        listOf(ScanProgressStep.READING, ScanProgressStep.ORGANIZING)
    }
    val currentIndex = steps.indexOf(currentStep).coerceAtLeast(0)

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StripeCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        color = extColors.subtleSurface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.dp, extColors.border),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = BunkMathIcons.ScanTimetable,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Scanning Timetable",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = currentStep.labelFor(activeSectionLabel),
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                    }
                }

                SkeletonBone(
                    modifier = Modifier.fillMaxWidth(),
                    height = 6.dp,
                    cornerRadius = 99.dp,
                    brush = shimmerBrush,
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    steps.forEachIndexed { index, step ->
                        val isDone = index < currentIndex
                        val isActive = index == currentIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isDone -> BunkMathThemeTokens.statusColors.presentSoftContainer
                                            isActive -> MaterialTheme.colorScheme.primary
                                            else -> extColors.subtleSurface
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    isDone -> Icon(
                                        imageVector = BunkMathIcons.Check,
                                        contentDescription = null,
                                        tint = BunkMathThemeTokens.statusColors.onPresentSoft,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    isActive -> Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.onPrimary),
                                    )
                                    else -> Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(extColors.muted.copy(alpha = 0.4f)),
                                    )
                                }
                            }
                            Text(
                                text = step.labelFor(activeSectionLabel),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                                color = if (isActive || isDone) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    extColors.muted
                                },
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun SectionConfirmationView(
    phase: TimetableImportPhase.ConfirmSection,
    onSelectChart: (Int) -> Unit,
    onSelectSection: (DetectedSection) -> Unit,
    onSelectBatch: (String) -> Unit,
    onCustomFilterChange: (String) -> Unit,
    onConfirmSection: () -> Unit,
    onChooseAnotherFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val selectedDisplay = phase.selectedSection?.let(TimetableImportViewModel::formatSectionDisplay)
    val customTrimmed = phase.customFilter.trim()

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StripeCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (phase.isSingleSection) {
                                "Single timetable detected"
                            } else {
                                "Which section is yours?"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (phase.chartTitle.isNotBlank()) {
                            Text(
                                text = phase.chartTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (phase.isOfflinePdf) {
                        Surface(
                            shape = CircleShape,
                            color = BunkMathThemeTokens.statusColors.presentSoftContainer,
                            contentColor = BunkMathThemeTokens.statusColors.onPresentSoft,
                        ) {
                            Text(
                                text = "Offline PDF",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else if (phase.pageCount > 1) {
                        Surface(
                            shape = CircleShape,
                            color = extColors.subtleSurface,
                            contentColor = extColors.muted,
                            border = BorderStroke(1.dp, extColors.border),
                        ) {
                            Text(
                                text = "${phase.pageCount} pages",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Multi-chart picker for PDFs containing several branch/group charts (e.g. CSE A/B/C, D/E/F, EE, ECE).
                if (phase.availableCharts.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Select Chart (${phase.pageCount} pages)",
                            style = MaterialTheme.typography.labelMedium,
                            color = extColors.muted,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            phase.availableCharts.forEach { chart ->
                                SelectableMonochromeChip(
                                    label = chart.title,
                                    selected = phase.selectedChartIndex == chart.index,
                                    onClick = { onSelectChart(chart.index) },
                                    modifier = Modifier.testTag("chart_chip_${chart.index}"),
                                )
                            }
                        }
                    }
                }

                if (phase.isSingleSection) {
                    val subtitle = selectedDisplay ?: "Ready to extract subjects and weekly classes from this timetable."
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = extColors.subtleSurface,
                        border = BorderStroke(1.dp, extColors.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (phase.availableCharts.size > 1) {
                            Text(
                                text = "Select Section",
                                style = MaterialTheme.typography.labelMedium,
                                color = extColors.muted,
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            phase.sections.forEach { section ->
                                val isSelected = phase.selectedSection == section
                                val label = TimetableImportViewModel.formatSectionDisplay(section)
                                SelectableMonochromeChip(
                                    label = label,
                                    selected = isSelected,
                                    onClick = { onSelectSection(section) },
                                )
                            }
                        }
                    }
                }

                val batches = phase.selectedSection?.batches.orEmpty()
                if (batches.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Select Batch / Group (optional)",
                            style = MaterialTheme.typography.labelMedium,
                            color = extColors.muted,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            batches.forEach { batch ->
                                SelectableMonochromeChip(
                                    label = batch,
                                    selected = phase.selectedBatch == batch,
                                    onClick = { onSelectBatch(batch) },
                                )
                            }
                        }
                    }
                }

                if (!phase.isSingleSection) {
                    OutlinedTextField(
                        value = phase.customFilter,
                        onValueChange = onCustomFilterChange,
                        shape = RoundedCornerShape(8.dp),
                        label = { Text("Custom filter (optional)") },
                        placeholder = { Text("e.g., Elective AI, Lab Group 2") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val ctaLabel = when {
                    phase.isSingleSection -> "Confirm & Load Timetable"
                    selectedDisplay != null -> "Load $selectedDisplay"
                    customTrimmed.isNotEmpty() -> "Load $customTrimmed"
                    else -> "Select a Section to Continue"
                }

                Button(
                    onClick = onConfirmSection,
                    enabled = phase.canProceed,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("confirm_section_button"),
                ) {
                    Text(
                        text = ctaLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onChooseAnotherFile,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Change File", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun ScanErrorView(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onChooseAnotherFile: () -> Unit,
    modifier: Modifier = Modifier,
    isPdfSource: Boolean = false,
    canScanWithAiVision: Boolean = false,
    isScanningWithAiVision: Boolean = false,
    onScanWithAiVision: () -> Unit = {},
) {
    val extColors = BunkMathThemeTokens.colors
    val sourceHint = if (isPdfSource) {
        "Check that the file is a valid, non-empty, password-free timetable PDF."
    } else {
        "Check that the photo has even lighting, no glare, and a sharp view of the timetable grid."
    }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StripeCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = BunkMathIcons.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Couldn't Read Timetable",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = extColors.muted,
                )

                Text(
                    text = sourceHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                    modifier = Modifier.testTag("error_source_hint"),
                )

                if (canScanWithAiVision) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = onScanWithAiVision,
                            enabled = !isScanningWithAiVision,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("error_ai_vision_button"),
                        ) {
                            Text(
                                text = if (isScanningWithAiVision) "Scanning with AI Vision…" else "Scan with AI Vision",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "Sends up to 2 PNG images (or PDF page 1 only — never a raw PDF) to Gemini or your BYOK key. All results open in Review before import.",
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.muted,
                            modifier = Modifier.testTag("error_ai_vision_privacy_note"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onChooseAnotherFile,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, extColors.border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("error_pick_different_file_button"),
                    ) {
                        Text(
                            text = "Pick Different File",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (canRetry) {
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("error_retry_scan_button"),
                        ) {
                            Text(
                                text = "Retry Scan",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImportReviewBottomBar(
    review: TimetableImportPhase.Review,
    onConfirmImport: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val buttonState = when {
        review.importConfirmed -> PulseConfirmState.CONFIRMED
        review.isImporting -> PulseConfirmState.SAVING
        else -> PulseConfirmState.IDLE
    }
    val subjectsCount = review.newSubjectsCount
    val slotsCount = review.includedSlotsCount
    val ctaText = when {
        subjectsCount == 0 && slotsCount == 0 -> "Select classes to import"
        slotsCount == 0 -> buildString {
            append("Import ")
            append("$subjectsCount ")
            append(if (subjectsCount == 1) "Subject" else "Subjects")
        }
        subjectsCount == 0 -> buildString {
            append("Import ")
            append("$slotsCount ")
            append(if (slotsCount == 1) "Class" else "Classes")
        }
        else -> buildString {
            append("Import ")
            append("$subjectsCount ")
            append(if (subjectsCount == 1) "Subject" else "Subjects")
            append(" & ")
            append("$slotsCount ")
            append(if (slotsCount == 1) "Class" else "Classes")
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = extColors.navOverlay,
        border = BorderStroke(1.dp, extColors.border),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            PulseConfirmButton(
                text = ctaText,
                confirmedText = "Imported",
                savingText = "Importing…",
                state = buttonState,
                enabled = review.canImport,
                onClick = onConfirmImport,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("import_confirm_button"),
            )
        }
    }
}
