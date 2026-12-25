package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

/**
 * Horizontally scrollable weekly Matrix preview (Days × Time columns).
 * Lunch columns are clearly shaded. Tapping any slot cell opens its source overlay (when PDF
 * provenance is available) or its editor sheet.
 */
@Composable
internal fun ImportMatrixPreview(
    slots: List<ImportedSlotDraft>,
    subjectsById: Map<String, ImportedSubjectDraft>,
    columns: List<ColumnModel>,
    onSlotTap: (ImportedSlotDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val days = slots.map { it.dayOfWeek }.distinct().sorted().ifEmpty { listOf(1, 2, 3, 4, 5) }

    val timeColumns: List<Pair<Int, Int>> = if (columns.isNotEmpty()) {
        columns.mapNotNull { col ->
            val s = col.startTimeMinutes ?: return@mapNotNull null
            val e = col.endTimeMinutes ?: return@mapNotNull null
            s to e
        }.distinct().sortedBy { it.first }
    } else {
        slots.flatMap { listOf(it.startTimeMinutes to it.endTimeMinutes) }
            .distinct()
            .sortedBy { it.first }
    }

    val lunchRanges = columns
        .filter { it.kind == ColumnKind.LUNCH }
        .mapNotNull { col ->
            val s = col.startTimeMinutes ?: return@mapNotNull null
            val e = col.endTimeMinutes ?: return@mapNotNull null
            s to e
        }
        .toSet()

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .testTag("import_matrix_preview"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Header row
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(
                modifier = Modifier.width(56.dp),
                shape = RoundedCornerShape(6.dp),
                color = extColors.subtleSurface,
                border = BorderStroke(1.dp, extColors.border),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Day",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.muted,
                    )
                }
            }
            timeColumns.forEach { range ->
                val isLunch = range in lunchRanges
                Surface(
                    modifier = Modifier.width(if (isLunch) 56.dp else 94.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (isLunch) extColors.canvasDeep else extColors.subtleSurface,
                    border = BorderStroke(1.dp, extColors.border),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isLunch) {
                                "Lunch"
                            } else {
                                "${TimetableImportViewModel.formatMinutesAscii(range.first)}\n${TimetableImportViewModel.formatMinutesAscii(range.second)}"
                            },
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                            maxLines = 2,
                        )
                    }
                }
            }
        }

        // Day rows
        days.forEach { day ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    modifier = Modifier
                        .width(56.dp)
                        .heightIn(min = 56.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = extColors.subtleSurface,
                    border = BorderStroke(1.dp, extColors.border),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = BunkMathFormatters.formatDayOfWeekShort(day),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                timeColumns.forEach { (colStart, colEnd) ->
                    val isLunch = (colStart to colEnd) in lunchRanges
                    val matchingSlots = if (isLunch) {
                        emptyList()
                    } else {
                        slots.filter { slot ->
                            slot.dayOfWeek == day &&
                                slot.startTimeMinutes < colEnd &&
                                colStart < slot.endTimeMinutes
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .width(if (isLunch) 56.dp else 94.dp)
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = if (isLunch) extColors.canvasDeep else extColors.cardBackground,
                        border = BorderStroke(1.dp, extColors.border),
                    ) {
                        Column(
                            modifier = Modifier.padding(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isLunch) {
                                Text(
                                    text = "–",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extColors.muted,
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                )
                            } else {
                                matchingSlots.forEach { slot ->
                                    val owner = subjectsById[slot.subjectDraftId]
                                    val included = slot.isIncluded && owner?.isIncluded == true
                                    val tokens = confidenceVisualTokens(slot.confidence)
                                    val shortLabel = owner?.code?.takeIf { it.isNotBlank() } ?: slot.subjectName
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .alpha(if (included) 1f else 0.5f)
                                            .clip(RoundedCornerShape(5.dp))
                                            .clickable { onSlotTap(slot) }
                                            .testTag("matrix_cell_${slot.draftId}"),
                                        shape = RoundedCornerShape(5.dp),
                                        color = tokens.container,
                                        border = BorderStroke(1.dp, extColors.border),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(tokens.dot),
                                                )
                                                Text(
                                                    text = shortLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = tokens.content,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            val roomNumber = slot.roomNumber
                                            if (!roomNumber.isNullOrBlank()) {
                                                Text(
                                                    text = roomNumber,
                                                    style = BunkMathMetricText.Code,
                                                    color = extColors.muted,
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
                }
            }
        }
    }
}
