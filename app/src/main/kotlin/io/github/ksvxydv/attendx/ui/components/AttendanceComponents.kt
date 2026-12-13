package io.github.ksvxydv.attendx.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.domain.AttendanceStanding
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Subject

/** Curated high-contrast subject accent colors persisted as ARGB longs. */
val SubjectColorPalette: List<Long> = listOf(
    0xFF00506E,
    0xFF00796B,
    0xFF2E7D32,
    0xFF558B2F,
    0xFFEF6C00,
    0xFFD84315,
    0xFFC62828,
    0xFFAD1457,
    0xFF6A1B9A,
    0xFF4527A0,
    0xFF283593,
    0xFF1565C0,
)

/**
 * Shared 4-pill status selector for marking or clearing an attendance occurrence.
 * Tapping the active pill unmarks the occurrence instead of writing an UNMARKED row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttendanceStatusPills(
    selectedStatus: AttendanceStatus?,
    onSelectStatus: (AttendanceStatus) -> Unit,
    onClearStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AttendanceStatus.entries.forEach { status ->
            val isSelected = selectedStatus == status
            val selectedContainerColor = when (status) {
                AttendanceStatus.PRESENT -> MaterialTheme.colorScheme.primaryContainer
                AttendanceStatus.ABSENT -> MaterialTheme.colorScheme.errorContainer
                AttendanceStatus.CANCELLED -> MaterialTheme.colorScheme.surfaceVariant
                AttendanceStatus.EXCUSED -> MaterialTheme.colorScheme.tertiaryContainer
            }
            val selectedLabelColor = when (status) {
                AttendanceStatus.PRESENT -> MaterialTheme.colorScheme.onPrimaryContainer
                AttendanceStatus.ABSENT -> MaterialTheme.colorScheme.onErrorContainer
                AttendanceStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                AttendanceStatus.EXCUSED -> MaterialTheme.colorScheme.onTertiaryContainer
            }

            FilterChip(
                selected = isSelected,
                onClick = {
                    if (isSelected) onClearStatus() else onSelectStatus(status)
                },
                label = {
                    Text(
                        text = AttendXFormatters.statusLabel(status),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    null
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = selectedContainerColor,
                    selectedLabelColor = selectedLabelColor,
                    selectedLeadingIconColor = selectedLabelColor,
                ),
            )
        }
    }
}

/**
 * Live safe-skip or recovery badge driven strictly by a domain [AttendanceStanding].
 */
@Composable
fun StandingBadge(
    standing: AttendanceStanding,
    modifier: Modifier = Modifier,
) {
    val (label, containerColor, contentColor) = when (standing) {
        is AttendanceStanding.Safe -> {
            val text = if (standing.canSkipUnits > 0L) {
                "Safe · skip ${standing.canSkipUnits}u"
            } else {
                "On track · 0 skip"
            }
            Triple(
                text,
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        is AttendanceStanding.MustAttend -> Triple(
            "Attend next ${standing.mustAttendUnits}u",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        AttendanceStanding.ImpossibleToRecover -> Triple(
            "Target unreachable",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        AttendanceStanding.NoClasses -> Triple(
            "No classes",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * Shared modal bottom sheet for logging an unscheduled extra class (`slotId == null`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtraClassBottomSheet(
    subjects: List<Subject>,
    epochDay: Long,
    onDismiss: () -> Unit,
    onSave: (
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        status: AttendanceStatus,
        note: String?,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSubject by remember(subjects) { mutableStateOf(subjects.firstOrNull()) }
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var componentType by remember { mutableStateOf(ComponentType.LECTURE) }
    var units by remember { mutableIntStateOf(ComponentType.LECTURE.defaultUnits) }
    var status by remember { mutableStateOf(AttendanceStatus.PRESENT) }
    var note by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Add Extra Class",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = AttendXFormatters.formatWeekdayDate(epochDay),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (subjects.isEmpty()) {
                Text(
                    text = "Add at least one active subject before logging an extra class.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Close")
                }
            } else {
                ExposedDropdownMenuBox(
                    expanded = subjectMenuExpanded,
                    onExpandedChange = { subjectMenuExpanded = it },
                ) {
                    OutlinedTextField(
                        value = selectedSubject?.name.orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Subject") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = subjectMenuExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = subjectMenuExpanded,
                        onDismissRequest = { subjectMenuExpanded = false },
                    ) {
                        subjects.forEach { subject ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(subject.colorArgb)),
                                        )
                                        Text(subject.name)
                                    }
                                },
                                onClick = {
                                    selectedSubject = subject
                                    subjectMenuExpanded = false
                                },
                            )
                        }
                    }
                }

                Text(
                    text = "Component",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComponentType.entries.forEach { type ->
                        FilterChip(
                            selected = componentType == type,
                            onClick = {
                                componentType = type
                                units = type.defaultUnits
                            },
                            label = { Text(AttendXFormatters.componentLabel(type)) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Units",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (units > 1) units-- },
                            enabled = units > 1,
                        ) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Decrease units")
                        }
                        Text(
                            text = "$units",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        IconButton(onClick = { if (units < 10) units++ }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Increase units")
                        }
                    }
                }

                Text(
                    text = "Status",
                    style = MaterialTheme.typography.labelLarge,
                )
                AttendanceStatusPills(
                    selectedStatus = status,
                    onSelectStatus = { status = it },
                    onClearStatus = { /* Extra class requires an initial status */ },
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val chosen = selectedSubject ?: return@Button
                            onSave(
                                chosen.id,
                                componentType,
                                units,
                                status,
                                note.trim().ifEmpty { null },
                            )
                        },
                        enabled = selectedSubject != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Save Class")
                    }
                }
            }
        }
    }
}

/** Material 3 DatePickerDialog returning a UTC-aligned calendar epochDay. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendXDatePickerDialog(
    initialEpochDay: Long,
    onDismiss: () -> Unit,
    onDateSelected: (Long) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = AttendXFormatters.epochDayToUtcMillis(initialEpochDay),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onDateSelected(AttendXFormatters.utcMillisToEpochDay(millis))
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    ) {
        DatePicker(state = state)
    }
}

/** Material 3 TimePicker wrapped in an AlertDialog returning minutes from midnight (`0..1439`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendXTimePickerDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onTimeSelected: (Int) -> Unit,
) {
    val clamped = initialMinutes.coerceIn(0, 1439)
    val state = rememberTimePickerState(
        initialHour = clamped / 60,
        initialMinute = clamped % 60,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onTimeSelected(state.hour * 60 + state.minute) },
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/** Clickable date summary field for forms. */
@Composable
fun DatePickerField(
    label: String,
    epochDay: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = AttendXFormatters.formatEpochDay(epochDay),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/** Integer input helper that filters non-digit characters safely. */
@Composable
fun IntegerOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            if (raw.all { it.isDigit() } && raw.length <= 4) {
                onValueChange(raw)
            }
        },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = supportingText?.let { msg -> { Text(msg) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
