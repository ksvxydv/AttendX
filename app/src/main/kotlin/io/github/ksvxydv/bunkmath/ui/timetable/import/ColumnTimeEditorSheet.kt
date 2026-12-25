package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.CosmicModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassSurface
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

/**
 * Clean `CosmicModalBottomSheet` allowing 1-tap editing of detected timetable column hours.
 * Saving remaps every draft slot belonging to modified columns deterministically and re-runs
 * [io.github.ksvxydv.bunkmath.domain.scan.ReviewAnalyzer].
 */
@Composable
internal fun ColumnTimeEditorSheet(
    columns: List<ColumnModel>,
    onDismiss: () -> Unit,
    onSave: (overrides: Map<Int, Pair<Int, Int>>) -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val startEdits = remember(columns) {
        mutableStateMapOf<Int, String>().apply {
            columns.forEach { col ->
                val initial = col.startTimeMinutes?.let(TimetableImportViewModel::formatMinutesAscii)
                    ?: col.startTime
                put(col.index, initial)
            }
        }
    }
    val endEdits = remember(columns) {
        mutableStateMapOf<Int, String>().apply {
            columns.forEach { col ->
                val initial = col.endTimeMinutes?.let(TimetableImportViewModel::formatMinutesAscii)
                    ?: col.endTime
                put(col.index, initial)
            }
        }
    }

    val editableColumns = columns.filter { it.kind == ColumnKind.SLOT }
    val validationErrors = mutableMapOf<Int, String>()
    val pendingOverrides = mutableMapOf<Int, Pair<Int, Int>>()

    for (col in editableColumns) {
        val startRaw = startEdits[col.index].orEmpty()
        val endRaw = endEdits[col.index].orEmpty()
        val startMin = TimetableImportViewModel.parseStrict24hTimeToMinutes(startRaw, allow2400 = false)
        val endMin = TimetableImportViewModel.parseStrict24hTimeToMinutes(endRaw, allow2400 = true)
        when {
            startMin == null -> validationErrors[col.index] = "Invalid start (HH:mm)"
            endMin == null -> validationErrors[col.index] = "Invalid end (HH:mm)"
            endMin <= startMin -> validationErrors[col.index] = "End must be after start"
            startMin != col.startTimeMinutes || endMin != col.endTimeMinutes -> {
                pendingOverrides[col.index] = startMin to endMin
            }
        }
    }

    val isValid = validationErrors.isEmpty()

    CosmicModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Column Times",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Edit any column's start or end time (24h HH:mm). Every class from that column updates immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = extColors.muted,
            )

            columns.forEach { col ->
                val isLunch = col.kind == ColumnKind.LUNCH
                val hasGap = col.warnings.any {
                    it.flag == ScanFlag.HEADER_GAP || it.flag == ScanFlag.HEADER_TIME_ANOMALY
                }
                val rowError = validationErrors[col.index]

                val rowCardContent: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Col ${col.index}",
                                style = BunkMathMetricText.Code,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (isLunch) "Lunch (${col.headerText.ifBlank { "break" }})" else col.headerText.ifBlank { "Period" },
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                                modifier = Modifier.weight(1f),
                            )
                            if (hasGap) {
                                Icon(
                                    imageVector = BunkMathIcons.Warning,
                                    contentDescription = "Header gap warning",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        if (!isLunch) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = startEdits[col.index].orEmpty(),
                                    onValueChange = { startEdits[col.index] = it },
                                    label = { Text("Start") },
                                    singleLine = true,
                                    isError = rowError != null,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("col_start_${col.index}"),
                                )
                                OutlinedTextField(
                                    value = endEdits[col.index].orEmpty(),
                                    onValueChange = { endEdits[col.index] = it },
                                    label = { Text("End") },
                                    singleLine = true,
                                    isError = rowError != null,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("col_end_${col.index}"),
                                )
                            }
                            if (rowError != null) {
                                Text(
                                    text = rowError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (hasGap) {
                                val gapMsg = col.warnings.firstOrNull {
                                    it.flag == ScanFlag.HEADER_GAP || it.flag == ScanFlag.HEADER_TIME_ANOMALY
                                }?.message ?: "Header time sequence gap detected."
                                Text(
                                    text = gapMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                if (hasGap) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = extColors.subtleSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                        ),
                        content = rowCardContent,
                    )
                } else {
                    ObsidianGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        level = ObsidianGlassLevel.Subtle,
                    ) {
                        rowCardContent()
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        if (pendingOverrides.isNotEmpty()) {
                            onSave(pendingOverrides)
                        }
                        onDismiss()
                    },
                    enabled = isValid,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_column_times_button"),
                ) {
                    Text("Apply Times", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
